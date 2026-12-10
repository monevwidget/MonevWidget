package id.monev.widget.data.update

import id.monev.widget.BuildConfig
import id.monev.widget.domain.update.ApkFetcher
import id.monev.widget.domain.update.AppRelease
import id.monev.widget.domain.update.AppVersion
import id.monev.widget.domain.update.UpdateException
import id.monev.widget.domain.update.UpdateFailure
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Streams the release APK into [directory] and checks its size and SHA-256 against what GitHub lists. The address must
 * start with [allowedPrefix] (the repository's release downloads); redirects are followed, but never down to plain http.
 */
class ApkDownloader(
    private val directory: File,
    private val okHttpClient: OkHttpClient = defaultClient(),
    private val allowedPrefix: String = BuildConfig.UPDATE_DOWNLOAD_PREFIX,
) : ApkFetcher {

    override suspend fun fetch(release: AppRelease, onProgress: (Long, Long) -> Unit): File = withContext(Dispatchers.IO) {
        if (!release.apkUrl.startsWith(allowedPrefix)) throw UpdateException(UpdateFailure.UNTRUSTED_URL)
        val request = try {
            Request.Builder().url(release.apkUrl).get().build()
        } catch (e: IllegalArgumentException) {
            throw UpdateException(UpdateFailure.UNTRUSTED_URL, e)
        }
        if (!directory.isDirectory && !directory.mkdirs()) throw UpdateException(UpdateFailure.DISK_FULL)
        val target = File(directory, fileNameFor(release.versionName))
        val partial = File(directory, target.name + PARTIAL_SUFFIX)
        partial.delete()
        try {
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw UpdateException(UpdateFailure.DOWNLOAD)
                if (request.url.isHttps && !response.request.url.isHttps) throw UpdateException(UpdateFailure.UNTRUSTED_URL)
                val body = response.body ?: throw UpdateException(UpdateFailure.DOWNLOAD)
                val total = body.contentLength().takeIf { it > 0 } ?: release.apkSizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                var reported = 0L
                body.byteStream().use { input ->
                    partial.outputStream().buffered().use { output ->
                        val buffer = ByteArray(BUFFER_BYTES)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            written += n
                            if (written - reported >= PROGRESS_STEP_BYTES) {
                                reported = written
                                onProgress(written, total)
                            }
                        }
                    }
                }
                onProgress(written, total)
                if (release.apkSizeBytes > 0 && written != release.apkSizeBytes) throw UpdateException(UpdateFailure.CORRUPT)
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (release.apkSha256 != null && !actual.equals(release.apkSha256, ignoreCase = true)) {
                    throw UpdateException(UpdateFailure.CORRUPT)
                }
            }
            target.delete()
            if (!partial.renameTo(target)) throw UpdateException(UpdateFailure.DISK_FULL)
            target
        } catch (e: UpdateException) {
            partial.delete()
            throw e
        } catch (e: IOException) {
            partial.delete()
            throw UpdateException(failureFor(e), e)
        } catch (e: Throwable) {
            partial.delete()
            throw e
        }
    }

    override fun clearStale(installedVersionName: String) {
        directory.listFiles()?.forEach { file ->
            val stale = file.name.endsWith(PARTIAL_SUFFIX) || !AppVersion.isNewer(versionOf(file.name), installedVersionName)
            if (stale) file.delete()
        }
    }

    private fun failureFor(e: IOException): UpdateFailure = when {
        e is UnknownHostException || e is ConnectException || e is SocketTimeoutException -> UpdateFailure.OFFLINE
        e.message?.contains("ENOSPC", ignoreCase = true) == true -> UpdateFailure.DISK_FULL
        else -> UpdateFailure.DOWNLOAD
    }

    internal companion object {
        private const val BUFFER_BYTES = 32 * 1024
        private const val PROGRESS_STEP_BYTES = 64 * 1024L
        private const val PARTIAL_SUFFIX = ".part"
        private const val NAME_PREFIX = "MonevWidget-"

        fun fileNameFor(versionName: String): String = NAME_PREFIX + versionName.replace(Regex("[^0-9A-Za-z._-]"), "_") + ".apk"

        fun versionOf(fileName: String): String = fileName.removePrefix(NAME_PREFIX).removeSuffix(".apk")

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
