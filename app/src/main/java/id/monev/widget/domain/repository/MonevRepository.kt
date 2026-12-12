package id.monev.widget.domain.repository

import id.monev.widget.domain.model.DashboardSnapshot
import kotlinx.coroutines.flow.Flow

/** Typed repository errors so UI and background workers can react deterministically. */
sealed class MonevException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class UnauthenticatedException(message: String = "Belum login SiapKerja.") : MonevException(message)
    class SessionExpiredException(message: String = "Sesi kedaluwarsa, silakan login ulang.") : MonevException(message)
    class NetworkUnavailableException(message: String = "Tidak ada koneksi internet.", cause: Throwable? = null) : MonevException(message, cause)
    class ApiException(
        val statusCode: Int,
        message: String,
        /** `x-request-id` of the failed response, useful when reporting a problem to Monev. */
        val requestId: String? = null,
        /** The server's own `error` string, such as `license_moved`, when it sent one. */
        val errorCode: String? = null,
    ) : MonevException(message)
}

/** Single source of truth for Monev authentication, remote sync, and offline snapshot cache. */
interface MonevRepository {
    val snapshotFlow: Flow<DashboardSnapshot?>

    suspend fun getCachedSnapshot(): DashboardSnapshot?

    suspend fun refreshSnapshot(forceRefresh: Boolean = false): Result<DashboardSnapshot>

    suspend fun saveAuthSession(
        accessToken: String,
        cookieHeader: String,
        userAgent: String,
    )

    suspend fun hasValidSession(): Boolean

    suspend fun clearSession()

    suspend fun getParticipantUserHash(): String?
}
