package id.monev.widget.data.repository

import id.monev.widget.data.remote.DonationApiClient
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationRepository
import id.monev.widget.domain.repository.DonationStatusResult
import id.monev.widget.domain.repository.MonevException
import kotlin.coroutines.cancellation.CancellationException

/** [DonationRepository] backed by [DonationApiClient]. */
class DonationRepositoryImpl(
    private val apiClient: DonationApiClient,
) : DonationRepository {

    override suspend fun createDonation(
        userHash: String,
        tier: ThemeTier,
    ): Result<DonationOrder> = createDonation(userHash, tier, deviceKey = null)

    /**
     * Sends the phone's public point so the license is bound to this phone. If the server will not take the
     * key, the order is placed once more without it: a donor must still be able to pay.
     */
    override suspend fun createDonation(
        userHash: String,
        tier: ThemeTier,
        deviceKey: String?,
    ): Result<DonationOrder> {
        if (deviceKey.isNullOrBlank()) {
            return runSuspendCatching { apiClient.createDonation(userHash = userHash, tier = tier) }
        }
        val first = runSuspendCatching {
            apiClient.createDonation(userHash = userHash, tier = tier, deviceKey = deviceKey)
        }
        val failure = first.exceptionOrNull()
        // The server refuses the key before it creates anything, so the second request cannot double the order.
        if (failure is MonevException.ApiException && failure.errorCode == "invalid_device_key") {
            return runSuspendCatching { apiClient.createDonation(userHash = userHash, tier = tier) }
        }
        return first
    }

    override suspend fun checkDonationStatus(
        transactionId: String,
    ): Result<DonationStatusResult> = runSuspendCatching {
        apiClient.checkDonationStatus(transactionId = transactionId)
    }

    private inline fun <T> runSuspendCatching(block: () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
