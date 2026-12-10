package id.monev.widget.data.update

import id.monev.widget.BuildConfig
import id.monev.widget.data.remote.MonevApiClient
import id.monev.widget.data.remote.executeSuspended
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.update.AppRelease
import id.monev.widget.domain.update.ReleaseLookup
import id.monev.widget.domain.update.ReleaseSource
import id.monev.widget.domain.update.UpdateException
import id.monev.widget.domain.update.UpdateFailure
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Reads the newest published GitHub release of the app. GitHub's "latest" already skips drafts and pre-releases;
 * anonymous calls are enough (60 an hour per address) and nothing about the user is sent.
 */
class GitHubReleaseSource(
    private val okHttpClient: OkHttpClient = MonevApiClient.defaultOkHttpClient(),
    private val latestUrl: String = BuildConfig.UPDATE_API_URL,
    private val json: Json = Json { ignoreUnknownKeys = true; coerceInputValues = true },
) : ReleaseSource {

    override suspend fun latestRelease(): ReleaseLookup {
        val request = Request.Builder()
            .url(latestUrl.toHttpUrl())
            .get()
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .build()
        val response = try {
            okHttpClient.executeSuspended(request, "Tidak dapat terhubung ke GitHub.")
        } catch (e: MonevException.NetworkUnavailableException) {
            throw UpdateException(UpdateFailure.OFFLINE, e)
        }
        return when {
            response.code == 404 -> ReleaseLookup.NoRelease
            response.code == 403 || response.code == 429 -> throw UpdateException(UpdateFailure.RATE_LIMITED)
            !response.isSuccessful -> throw UpdateException(UpdateFailure.SERVER)
            else -> parse(response.body)
        }
    }

    internal fun parse(body: String): ReleaseLookup {
        val dto = try {
            json.decodeFromString(ReleaseDto.serializer(), body)
        } catch (e: Exception) {
            throw UpdateException(UpdateFailure.SERVER, e)
        }
        if (dto.draft || dto.prerelease || dto.tagName.isBlank()) return ReleaseLookup.NoRelease
        val asset = dto.assets.firstOrNull { it.isAppApk() } ?: return ReleaseLookup.NoRelease
        return ReleaseLookup.Found(
            AppRelease(
                tag = dto.tagName,
                versionName = dto.tagName.trim().removePrefix("v").removePrefix("V"),
                notes = dto.body.orEmpty(),
                pageUrl = dto.htmlUrl,
                apkName = asset.name,
                apkUrl = asset.downloadUrl,
                apkSizeBytes = asset.size,
                apkSha256 = asset.digest?.removePrefix("sha256:")?.takeIf { it.length == SHA256_HEX_LENGTH }?.lowercase(),
            ),
        )
    }

    private fun AssetDto.isAppApk(): Boolean {
        val lower = name.lowercase()
        return lower.startsWith("monevwidget-") && lower.endsWith(".apk") && "unsigned" !in lower &&
            downloadUrl.isNotBlank() && (state == null || state == "uploaded")
    }

    @Serializable
    private data class ReleaseDto(
        @SerialName("tag_name") val tagName: String = "",
        val body: String? = null,
        @SerialName("html_url") val htmlUrl: String = "",
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val assets: List<AssetDto> = emptyList(),
    )

    @Serializable
    private data class AssetDto(
        val name: String = "",
        val size: Long = 0L,
        val digest: String? = null,
        val state: String? = null,
        @SerialName("browser_download_url") val downloadUrl: String = "",
    )

    private companion object {
        const val SHA256_HEX_LENGTH = 64
    }
}
