package id.monev.widget.ui

import id.monev.widget.BuildConfig
import id.monev.widget.domain.repository.AlarmHeartbeatStore
import id.monev.widget.domain.repository.AutoSubmitScheduler
import id.monev.widget.domain.repository.AutoSubmitStore
import id.monev.widget.domain.repository.AutoSubmitUseCase
import id.monev.widget.domain.repository.BuddyRepository
import id.monev.widget.domain.repository.DonationRepository
import id.monev.widget.domain.repository.MonevRepository
import id.monev.widget.domain.repository.PlatformProbe
import id.monev.widget.domain.repository.ReadinessStore
import id.monev.widget.domain.repository.ThemePreferenceRepository
import id.monev.widget.domain.scheduler.ReminderScheduler
import id.monev.widget.domain.scheduler.WidgetUpdater
import id.monev.widget.domain.update.UpdateManager

/** Dependency container consumed by [MonevAppRoot] and constructed by the application/activity. */
data class MonevUiDependencies(
    val monevRepository: MonevRepository,
    val themeRepository: ThemePreferenceRepository,
    val donationRepository: DonationRepository,
    val buddyRepository: BuddyRepository,
    val platformProbe: PlatformProbe,
    val readinessStore: ReadinessStore,
    val alarmHeartbeatStore: AlarmHeartbeatStore,
    val autoSubmitStore: AutoSubmitStore,
    val autoSubmitRunner: AutoSubmitUseCase,
    val autoSubmitScheduler: AutoSubmitScheduler,
    val reminderScheduler: ReminderScheduler,
    val widgetUpdater: WidgetUpdater,
    val updateManager: UpdateManager,
    val ed25519PublicKeyConfigured: Boolean = BuildConfig.ED25519_PUBLIC_KEY_B64.isNotBlank(),
)
