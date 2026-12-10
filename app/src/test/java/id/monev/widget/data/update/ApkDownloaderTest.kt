package id.monev.widget.data.update

import id.monev.widget.domain.update.AppRelease
import id.monev.widget.domain.update.UpdateException
import id.monev.widget.domain.update.UpdateFailure
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkDownloaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var directory: File
    private val bytes = ByteArray(300_000) { (it % 251).toByte() }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        directory = File(folder.root, "updates")
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }

    private fun downloader(prefix: String = server.url("/").toString()) =
        ApkDownloader(directory, OkHttpClient(), allowedPrefix = prefix)

    private fun release(
        url: String = server.url("/dl/MonevWidget-1.1.0.apk").toString(),
        size: Long = bytes.size.toLong(),
        digest: String? = sha256(bytes),
    ) = AppRelease("v1.1.0", "1.1.0", "", "", "MonevWidget-1.1.0.apk", url, size, digest)

    private fun serve(data: ByteArray = bytes) {
        server.enqueue(MockResponse().setBody(Buffer().write(data)))
    }

    private suspend fun assertFailure(expected: UpdateFailure, release: AppRelease, fetcher: ApkDownloader = downloader()) {
        try {
            fetcher.fetch(release) { _, _ -> }
            fail("expected $expected")
        } catch (e: UpdateException) {
            assertEquals(expected, e.failure)
        }
    }

    @Test
    fun `downloads the file, reports progress and keeps nothing but the finished file`() = runTest {
        serve()
        val reported = mutableListOf<Long>()
        val file = downloader().fetch(release()) { done, _ -> reported += done }
        assertEquals("MonevWidget-1.1.0.apk", file.name)
        assertTrue(bytes.contentEquals(file.readBytes()))
        assertEquals(bytes.size.toLong(), reported.last())
        assertTrue("progress only goes forward", reported == reported.sorted())
        assertEquals(listOf("MonevWidget-1.1.0.apk"), directory.list()!!.toList())
    }

    @Test
    fun `a file whose digest does not match is thrown away`() = runTest {
        serve()
        assertFailure(UpdateFailure.CORRUPT, release(digest = sha256(byteArrayOf(1, 2, 3))))
        assertEquals(emptyList<String>(), directory.list()!!.toList())
    }

    @Test
    fun `a file of the wrong size is thrown away`() = runTest {
        serve()
        assertFailure(UpdateFailure.CORRUPT, release(size = bytes.size - 1L))
        assertEquals(emptyList<String>(), directory.list()!!.toList())
    }

    @Test
    fun `a release without a digest is still checked by size`() = runTest {
        serve()
        val file = downloader().fetch(release(digest = null)) { _, _ -> }
        assertTrue(file.exists())
    }

    @Test
    fun `an address outside the repository's downloads is refused before any request`() = runTest {
        assertFailure(UpdateFailure.UNTRUSTED_URL, release(url = "https://evil.example.com/MonevWidget-1.1.0.apk"))
        assertFailure(UpdateFailure.UNTRUSTED_URL, release(url = server.url("/dl/x.apk").toString()), downloader(prefix = "https://github.com/o/r/releases/download/"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an error status is a failed download`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404))
        assertFailure(UpdateFailure.DOWNLOAD, release())
    }

    @Test
    fun `a connection that drops half way leaves nothing behind`() = runTest {
        server.enqueue(
            MockResponse()
                .setBody(Buffer().write(bytes))
                .setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
        )
        try {
            downloader().fetch(release()) { _, _ -> }
            fail("expected a failure")
        } catch (e: UpdateException) {
            assertTrue(e.failure == UpdateFailure.DOWNLOAD || e.failure == UpdateFailure.OFFLINE)
        }
        assertEquals(emptyList<String>(), directory.list()!!.toList())
    }

    @Test
    fun `stale files go but a newer download is kept`() {
        directory.mkdirs()
        File(directory, "MonevWidget-1.0.3.apk").writeText("old")
        File(directory, "MonevWidget-1.0.2.apk").writeText("older")
        File(directory, "MonevWidget-1.2.0.apk").writeText("new")
        File(directory, "MonevWidget-1.2.0.apk.part").writeText("half")
        downloader().clearStale("1.0.3-dbg")
        assertEquals(listOf("MonevWidget-1.2.0.apk"), directory.list()!!.toList())
        assertFalse(File(directory, "MonevWidget-1.2.0.apk.part").exists())
    }

    @Test
    fun `file names keep only safe characters`() {
        assertEquals("MonevWidget-1.1.0.apk", ApkDownloader.fileNameFor("1.1.0"))
        assertEquals("MonevWidget-1.1.0_x_.apk", ApkDownloader.fileNameFor("1.1.0/x\\"))
        assertEquals("1.1.0", ApkDownloader.versionOf("MonevWidget-1.1.0.apk"))
    }
}
