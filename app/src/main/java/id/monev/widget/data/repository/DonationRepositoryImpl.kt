package id.monev.widget.data.repository

import id.monev.widget.data.remote.DonationApiClient
import id.monev.widget.domain.model.ThemeTier
import id.monev.widget.domain.repository.DonationOrder
import id.monev.widget.domain.repository.DonationRepository
import id.monev.widget.domain.repository.DonationStatusResult
import kotlin.coroutines.cancellation.CancellationException

/** [DonationRepository] backed by [DonationApiClient]. */
class DonationRepositoryImpl(
    private val apiClient: DonationApiClient,
) : DonationRepository {

    override suspend fun createDonation(
        userHash: String,
        tier: ThemeTier,
    ): Result<DonationOrder> = runSuspendCatching {
        apiClient.createDonation(userHash = userHash, tier = tier)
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
