package id.monev.widget.data.repository

import id.monev.widget.data.local.OfflineSnapshotStore
import id.monev.widget.data.local.SessionStore
import id.monev.widget.data.remote.MonevApiClient
import id.monev.widget.data.remote.UserProfileDto
import id.monev.widget.domain.model.DashboardSnapshot
import id.monev.widget.domain.model.ParticipantProfile
import id.monev.widget.domain.repository.MonevException
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.usecase.AttendanceRecord
import id.monev.widget.domain.usecase.DailyLogRecord
import id.monev.widget.domain.usecase.HolidayRecord
import id.monev.widget.domain.usecase.HomeStatusRecord
import id.monev.widget.domain.usecase.MonevStatsCalculator
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow

/**
 * Single source of truth [MonevRepository] combining [MonevApiClient], [EncryptedSessionStore]/[SessionStore],
 * [OfflineSnapshotStore], and [MonevStatsCalculator] with offline snapshot fallback.
 */
class MonevRepositoryImpl(
    private val apiClient: MonevApiClient,
    private val sessionStore: SessionStore,
    private val snapshotStore: OfflineSnapshotStore,
    private val statsCalculator: MonevStatsCalculator = MonevStatsCalculator(),
    private val cacheFreshnessMillis: Long = DEFAULT_CACHE_FRESHNESS_MILLIS,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
) : MonevRepository {

    override val snapshotFlow: Flow<DashboardSnapshot?> = snapshotStore.snapshotFlow

    override suspend fun getCachedSnapshot(): DashboardSnapshot? = snapshotStore.getSnapshot()

    override suspend fun refreshSnapshot(forceRefresh: Boolean): Result<DashboardSnapshot> {
        if (sessionStore.getSession() == null) {
            return Result.failure(MonevException.UnauthenticatedException())
        }

        val cached = snapshotStore.getSnapshot()
        if (!forceRefresh && cached != null && !cached.sessionExpired) {
            val ageMillis = clockMillis() - cached.lastSyncedEpochMillis
            if (ageMillis in 0..cacheFreshnessMillis) {
                return Result.success(cached.copy(isFromCache = true))
            }
        }

        return try {
            val freshSnapshot = syncRemoteSnapshot()
            snapshotStore.saveSnapshot(freshSnapshot)
            Result.success(freshSnapshot)
        } catch (e: CancellationException) {
            throw e
        } catch (e: MonevException.SessionExpiredException) {
            if (cached != null) {
                snapshotStore.saveSnapshot(cached.copy(isFromCache = true, sessionExpired = true))
            }
            Result.failure(e)
        } catch (e: MonevException.UnauthenticatedException) {
            Result.failure(e)
        } catch (e: MonevException.NetworkUnavailableException) {
            fallbackToCache(cached, e)
        } catch (e: MonevException.ApiException) {
            if (e.statusCode >= 500) {
                fallbackToCache(cached, e)
            } else {
                Result.failure(e)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun saveAuthSession(
        accessToken: String,
        cookieHeader: String,
        userAgent: String,
    ) {
        sessionStore.saveSession(
            accessToken = accessToken,
            cookieHeader = cookieHeader,
            userAgent = userAgent,
        )
        val cached = snapshotStore.getSnapshot()
        if (cached != null && cached.sessionExpired) {
            snapshotStore.saveSnapshot(cached.copy(sessionExpired = false))
        }
    }

    override suspend fun hasValidSession(): Boolean =
        sessionStore.getSession()?.accessToken?.isNotBlank() == true

    override suspend fun clearSession() {
        sessionStore.clear()
        snapshotStore.clearSnapshot()
    }

    override suspend fun getParticipantUserHash(): String? {
        sessionStore.getUserHash()?.let { return it }
        val cachedId = snapshotStore.getSnapshot()?.profile?.id?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        val hash = sha256Hex(cachedId)
        sessionStore.saveUserHash(hash)
        return hash
    }

    private suspend fun syncRemoteSnapshot(): DashboardSnapshot {
        var userDto = apiClient.getMe()
        sessionStore.saveUserHash(sha256Hex(userDto.id))

        val nowMillis = clockMillis()
        val zoneId = MonevStatsCalculator.resolveZoneId(userDto.internshipLocationProvinceCode)
        val today = LocalDate.ofInstant(Instant.ofEpochMilli(nowMillis), zoneId)
        val startDate = MonevStatsCalculator.parseLocalDate(userDto.internshipStartDate)
        val endDate = MonevStatsCalculator.parseLocalDate(userDto.internshipEndDate)

        val (queryStart, queryEnd) = resolveQueryBounds(startDate, endDate, today)
        val participantInactiveConflict = AtomicBoolean(false)

        val (homeDto, holidaysDto, attendancesDto, dailyLogsDto) = coroutineScope {
            val homeDeferred = async {
                runOrNullOnInactiveConflict(participantInactiveConflict) { apiClient.getHome() }
            }
            val holidaysDeferred = async { apiClient.fetchAllHolidays() }
            val attendancesDeferred = async {
                if (queryStart != null && queryEnd != null && !queryEnd.isBefore(queryStart)) {
                    runOrNullOnInactiveConflict(participantInactiveConflict) {
                        apiClient.getAttendances(
                            participantId = userDto.id,
                            startDate = queryStart.toString(),
                            endDate = queryEnd.toString(),
                        )
                    }.orEmpty()
                } else {
                    emptyList()
                }
            }
            val dailyLogsDeferred = async {
                if (queryStart != null && queryEnd != null && !queryEnd.isBefore(queryStart)) {
                    runOrNullOnInactiveConflict(participantInactiveConflict) {
                        apiClient.getDailyLogsInRange(
                            participantId = userDto.id,
                            startDate = queryStart,
                            endDate = queryEnd,
                        )
                    }.orEmpty()
                } else {
                    emptyList()
                }
            }
            RemoteBundle(
                home = homeDeferred.await(),
                holidays = holidaysDeferred.await(),
                attendances = attendancesDeferred.await(),
                dailyLogs = dailyLogsDeferred.await(),
            )
        }

        if (participantInactiveConflict.get()) {
            userDto = apiClient.getMe()
        }

        val profile = mapProfile(userDto, today)
        return statsCalculator.calculate(
            profile = profile,
            homeStatus = homeDto?.let {
                HomeStatusRecord(
                    date = it.date,
                    hasAttendance = it.hasAttendance,
                    isHoliday = it.isHoliday,
                    isScheduledOffDay = it.isScheduledOffDay,
                    holidayName = it.holiday?.name,
                )
            },
            attendances = attendancesDto.map {
                AttendanceRecord(
                    date = it.date,
                    status = it.status,
                    approvalStatus = it.approvalStatus,
                    createdAt = it.createdAt,
                )
            },
            dailyLogs = dailyLogsDto.map {
                DailyLogRecord(
                    date = it.date,
                    state = it.state,
                    activityLog = it.activityLog,
                    createdAt = it.createdAt,
                )
            },
            holidays = holidaysDto.map {
                HolidayRecord(
                    date = it.date,
                    name = it.name,
                    type = it.type,
                    scope = it.scope,
                    provinceCode = it.provinceCode,
                    regencyCode = it.regencyCode,
                )
            },
            lastSyncedEpochMillis = nowMillis,
            isFromCache = false,
            sessionExpired = false,
        )
    }

    private suspend fun fallbackToCache(
        cached: DashboardSnapshot?,
        cause: MonevException,
    ): Result<DashboardSnapshot> {
        if (cached == null) {
            return Result.failure(cause)
        }
        val cachedMarked = if (cached.isFromCache) cached else cached.copy(isFromCache = true)
        if (!cached.isFromCache) {
            snapshotStore.saveSnapshot(cachedMarked)
        }
        return Result.success(cachedMarked)
    }

    private fun mapProfile(dto: UserProfileDto, today: LocalDate): ParticipantProfile {
        val lifecycle = MonevStatsCalculator.resolveParticipantLifecycle(
            startDate = dto.internshipStartDate,
            endDate = dto.internshipEndDate,
            activeInternship = dto.participantStatus?.activeInternship,
            statusReason = dto.participantStatus?.reason,
            today = today,
        )
        return ParticipantProfile(
            id = dto.id,
            fullName = dto.name,
            email = dto.email,
            companyName = dto.internshipCompany,
            positionName = dto.jobRole,
            startDate = dto.internshipStartDate?.take(10).orEmpty(),
            endDate = dto.internshipEndDate?.take(10).orEmpty(),
            participantStatus = lifecycle,
            provinceCode = dto.internshipLocationProvinceCode,
            regencyCode = dto.internshipLocationRegencyCode,
            photoUrl = dto.photoUrl,
            offDays = dto.offDays.orEmpty(),
            programParticipantId = dto.programParticipantId,
            batchName = dto.internshipBatchName,
        )
    }

    private fun resolveQueryBounds(
        startDate: LocalDate?,
        endDate: LocalDate?,
        today: LocalDate,
    ): Pair<LocalDate?, LocalDate?> {
        if (startDate == null || endDate == null || endDate.isBefore(startDate)) {
            return today.minusDays(DEFAULT_FALLBACK_RANGE_DAYS) to today
        }
        if (today.isBefore(startDate)) {
            return null to null
        }
        return startDate to minOf(today, endDate)
    }

    private suspend inline fun <T> runOrNullOnInactiveConflict(
        conflictFlag: AtomicBoolean,
        block: () -> T,
    ): T? {
        return try {
            block()
        } catch (e: MonevException.ApiException) {
            if (e.statusCode == 409 && isInactiveConflictMessage(e.message)) {
                conflictFlag.set(true)
                null
            } else {
                throw e
            }
        }
    }

    private fun isInactiveConflictMessage(message: String?): Boolean {
        val upper = message?.uppercase().orEmpty()
        return INACTIVE_ERROR_CODES.any { code -> code in upper }
    }

    private data class RemoteBundle<A, B, C, D>(
        val home: A,
        val holidays: B,
        val attendances: C,
        val dailyLogs: D,
    )

    companion object {
        const val DEFAULT_CACHE_FRESHNESS_MILLIS = 5 * 60 * 1000L
        private const val DEFAULT_FALLBACK_RANGE_DAYS = 30L
        private val INACTIVE_ERROR_CODES = listOf(
            "PARTICIPANT_INACTIVE",
            "PARTICIPANT_DEACTIVATED",
            "PARTICIPANT_RESIGNED",
        )

        fun sha256Hex(raw: String): String {
            val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
