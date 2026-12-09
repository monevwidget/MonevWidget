package id.monev.widget.data.repository

import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.MonevRepository
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Wraps the real [MonevRepository] so that every successful sync (dashboard, widget, alarm worker) also reports
 * today's status to friends, without touching those callers. [BuddyRepository.pushStatus] returns at once when
 * Tracking Teman is off, and the push is bounded so it can never hold up a sync.
 */
class BuddyAwareMonevRepository(
    private val delegate: MonevRepository,
    private val buddyRepository: BuddyRepository,
    private val pushTimeoutMillis: Long = DEFAULT_PUSH_TIMEOUT_MILLIS,
) : MonevRepository by delegate {

    override suspend fun refreshSnapshot(forceRefresh: Boolean): Result<DashboardSnapshot> {
        val result = delegate.refreshSnapshot(forceRefresh)
        val snapshot = result.getOrNull()
        if (snapshot != null) {
            try {
                withTimeoutOrNull(pushTimeoutMillis) { buddyRepository.pushStatus(snapshot) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Reporting to friends is best effort and must never turn a good sync into a failure.
            }
        }
        return result
    }

    companion object {
        const val DEFAULT_PUSH_TIMEOUT_MILLIS = 6_000L
    }
}
