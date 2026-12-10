package id.monev.widget.data.update

import id.monev.widget.domain.update.ReleaseLookup
import id.monev.widget.domain.update.UpdateException
import id.monev.widget.domain.update.UpdateFailure
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class GitHubReleaseSourceTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun source() = GitHubReleaseSource(OkHttpClient(), server.url("/repos/o/r/releases/latest").toString())

    private val digest = "983a3cb62d07142761ff31e174c0d47ad9cea99200900985e3222135b36a5ba0"

    private fun releaseJson(
        tag: String = "v1.1.0",
        extra: String = "",
        assets: String = """
            {"name":"MonevWidget-1.1.0.apk","size":2797312,"state":"uploaded","digest":"sha256:$digest",
             "browser_download_url":"https://github.com/o/r/releases/download/v1.1.0/MonevWidget-1.1.0.apk"},
            {"name":"SHA256SUMS.txt","size":88,"state":"uploaded","digest":"sha256:856e",
             "browser_download_url":"https://github.com/o/r/releases/download/v1.1.0/SHA256SUMS.txt"}
        """,
    ) = """
        {"tag_name":"$tag","name":"$tag","draft":false,"prerelease":false,
         "html_url":"https://github.com/o/r/releases/tag/$tag","body":"Catatan rilis",
         $extra "assets":[$assets]}
    """.trimIndent()

    @Test
    fun `reads the app APK, its size and its digest, and ignores the checksum file`() = runTest {
        server.enqueue(MockResponse().setBody(releaseJson()))
        val found = source().latestRelease() as ReleaseLookup.Found
        val r = found.release
        assertEquals("v1.1.0", r.tag)
        assertEquals("1.1.0", r.versionName)
        assertEquals("MonevWidget-1.1.0.apk", r.apkName)
        assertEquals("https://github.com/o/r/releases/download/v1.1.0/MonevWidget-1.1.0.apk", r.apkUrl)
        assertEquals(2797312L, r.apkSizeBytes)
        assertEquals(digest, r.apkSha256)
        assertEquals("Catatan rilis", r.notes)
        assertEquals("https://github.com/o/r/releases/tag/v1.1.0", r.pageUrl)

        val request = server.takeRequest()
        assertEquals("/repos/o/r/releases/latest", request.path)
        assertEquals("application/vnd.github+json", request.getHeader("Accept"))
        assertNull("nothing about the user is sent", request.getHeader("Authorization"))
        assertNull(request.getHeader("Cookie"))
    }

    @Test
    fun `an unsigned APK is never offered`() = runTest {
        val assets = """{"name":"MonevWidget-1.1.0-unsigned.apk","size":10,"state":"uploaded","browser_download_url":"https://x/u.apk"}"""
        server.enqueue(MockResponse().setBody(releaseJson(assets = assets)))
        assertEquals(ReleaseLookup.NoRelease, source().latestRelease())
    }

    @Test
    fun `a release without an APK, a draft or a pre-release is not an update`() = runTest {
        server.enqueue(MockResponse().setBody(releaseJson(assets = "")))
        assertEquals(ReleaseLookup.NoRelease, source().latestRelease())
        server.enqueue(MockResponse().setBody(releaseJson().replace("\"draft\":false", "\"draft\":true")))
        assertEquals(ReleaseLookup.NoRelease, source().latestRelease())
        server.enqueue(MockResponse().setBody(releaseJson().replace("\"prerelease\":false", "\"prerelease\":true")))
        assertEquals(ReleaseLookup.NoRelease, source().latestRelease())
    }

    @Test
    fun `a release published before digests existed has none`() = runTest {
        val assets = """{"name":"MonevWidget-1.1.0.apk","size":5,"browser_download_url":"https://x/a.apk"}"""
        server.enqueue(MockResponse().setBody(releaseJson(assets = assets)))
        val found = source().latestRelease() as ReleaseLookup.Found
        assertNull(found.release.apkSha256)
    }

    @Test
    fun `a repository with no release yet is not an error`() = runTest {
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"Not Found"}"""))
        assertEquals(ReleaseLookup.NoRelease, source().latestRelease())
    }

    @Test
    fun `rate limiting, server errors and garbage each get their own failure`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"API rate limit exceeded"}"""))
        assertFailure(UpdateFailure.RATE_LIMITED)
        server.enqueue(MockResponse().setResponseCode(429))
        assertFailure(UpdateFailure.RATE_LIMITED)
        server.enqueue(MockResponse().setResponseCode(502))
        assertFailure(UpdateFailure.SERVER)
        server.enqueue(MockResponse().setBody("<html>not json</html>"))
        assertFailure(UpdateFailure.SERVER)
    }

    @Test
    fun `no connection is reported as offline`() = runTest {
        val dead = GitHubReleaseSource(OkHttpClient(), server.url("/x").toString())
        server.shutdown()
        try {
            dead.latestRelease()
            fail("expected a failure")
        } catch (e: UpdateException) {
            assertEquals(UpdateFailure.OFFLINE, e.failure)
        }
    }

    @Test
    fun `a malformed digest is ignored instead of trusted`() = runTest {
        val assets = """{"name":"MonevWidget-1.1.0.apk","size":5,"digest":"sha256:abc","browser_download_url":"https://x/a.apk"}"""
        server.enqueue(MockResponse().setBody(releaseJson(assets = assets)))
        val found = source().latestRelease() as ReleaseLookup.Found
        assertNull(found.release.apkSha256)
        assertTrue(found.release.apkUrl.endsWith("a.apk"))
    }

    private suspend fun assertFailure(expected: UpdateFailure) {
        try {
            source().latestRelease()
            fail("expected $expected")
        } catch (e: UpdateException) {
            assertEquals(expected, e.failure)
        }
    }
}
