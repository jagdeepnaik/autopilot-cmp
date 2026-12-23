package com.amc.monitor.ui

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.amc.monitor.data.QaApi
import com.amc.monitor.data.SmyApi
import com.amc.monitor.live.domain.LiveMonitor
import com.amc.monitor.live.ui.LiveHubScreen
import com.amc.monitor.live.ui.LiveLogScreen
import com.amc.monitor.live.ui.LiveScreen
import com.amc.monitor.qa.data.AmcQaRepository
import com.amc.monitor.qa.domain.CopiesViewModel
import com.amc.monitor.qa.domain.DatabaseViewModel
import com.amc.monitor.qa.domain.EntryViewModel
import com.amc.monitor.qa.domain.ReviewViewModel
import com.amc.monitor.qa.ui.screens.EntryScreen
import com.amc.monitor.qa.ui.screens.QaScreen
import com.amc.monitor.smy.data.AmcSmyRepository
import com.amc.monitor.smy.domain.SmyListViewModel
import com.amc.monitor.smy.domain.SmyProfileViewModel
import com.amc.monitor.smy.ui.screens.ProgressScreen
import com.amc.monitor.smy.ui.screens.RoutineRunsScreen
import com.amc.monitor.smy.ui.screens.SmyProfileScreen
import com.amc.monitor.smy.ui.screens.SmyProgressScreen
import com.amc.shared.amc.AmcSync
import com.amc.shared.notifications.BackgroundMonitoring
import com.amc.shared.notifications.NoBackgroundMonitoring
import com.amc.shared.notifications.NoProgressAlerts
import com.amc.shared.notifications.ProgressAlerts
import com.amc.ui.navigation.Navigator
import com.amc.ui.navigation.RouteTopLevel
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.PolymorphicModuleBuilder

/**
 * The phone app's destinations (owner decision, 1 December 2026): AutoPilot on Android and iOS is a monitor. Progress
 * (SMY progress, everyone's for a reviewer, else the account's own), Review (reviewers only) and Account. Android also
 * has Routines (owner decision, 1 December 2026), so there Account opens from SMY progress instead of being a tab.
 */
interface RouteMonitor : NavKey {
    @Serializable data object Progress : RouteMonitor, RouteTopLevel

    @Serializable data object Review : RouteMonitor, RouteTopLevel

    @Serializable data object Account : RouteMonitor, RouteTopLevel

    /** Sagar Mein Yog's profiles, opened from its card on Progress (owner request, 4 December 2026). */
    @Serializable data object SmyRoutine : RouteMonitor

    /** Another routine's runs, opened from its card on Progress. */
    @Serializable data class RoutineRuns(val routine: String, val title: String) : RouteMonitor

    /** What the live connection hears, while the app is open (owner request, 4 December 2026). */
    @Serializable data object Activity : RouteMonitor, RouteTopLevel

    @Serializable data class SmyProfile(val id: String, val name: String) : RouteMonitor

    @Serializable data class QaEntry(val id: String) : RouteMonitor

    /** Live assessments, opened from SMY progress or a question's notification (phones that offer it). */
    @Serializable data object Live : RouteMonitor

    /** What the live connection hears, opened from the icon in Live's top bar (owner request, 5 December 2026). */
    @Serializable data object LiveActivity : RouteMonitor

    /** The account screen opened from SMY progress, where Account isn't a tab (Android, which has Routines). */
    @Serializable data object Accounts : RouteMonitor
}

/** The tabs, in order (owner requests, 4 and 5 December 2026): Progress, Review for the admin or a reviewer, Live (with Activity inside), Account last. */
fun monitorTopLevelRoutes(canReview: Boolean): List<NavKey> = listOfNotNull(
    RouteMonitor.Progress,
    RouteMonitor.Review.takeIf {
        canReview
    },
    RouteMonitor.Activity,
    RouteMonitor.Account,
)

/** Every tab, whether shown or not, so each keeps its back stack when the reviewer permission changes. */
val MONITOR_ROUTES: Set<NavKey> =
    setOf(RouteMonitor.Progress, RouteMonitor.Review, RouteMonitor.Activity, RouteMonitor.Account)

/**
 * [account] is the signed-in account's id: every view model is keyed by it, so switching accounts never shows the
 * previous account's data. [routinesHere]: Android, where Routines are tabs and Account opens from SMY progress.
 */
fun EntryProviderScope<NavKey>.monitorEntryProvider(
    navigator: Navigator,
    amc: AmcSync,
    account: String = "",
    routinesHere: Boolean = false,
    alerts: ProgressAlerts = NoProgressAlerts,
    live: LiveMonitor? = null,
    background: BackgroundMonitoring = NoBackgroundMonitoring,
    /** Opens the app's settings from the Account screen's top bar (Android, where routines run). */
    onOpenSettings: (() -> Unit)? = null,
) {
    val smy = AmcSmyRepository(SmyApi(amc.requests))
    val qa = AmcQaRepository(QaApi(amc.requests))
    entry<RouteMonitor.Progress> {
        val list: SmyListViewModel =
            viewModel(key = "$account-smy", factory = viewModelFactory { initializer { SmyListViewModel(smy) } })
        ProgressScreen(
            list,
            // Every tab but the first has a back arrow to it: on Android Home comes first, elsewhere this tab.
            onBack = if (routinesHere) navigator::goBack else null,
            onOpenRoutine = { routine, title ->
                navigator.navigate(
                    if (routine ==
                        "smy"
                    ) {
                        RouteMonitor.SmyRoutine
                    } else {
                        RouteMonitor.RoutineRuns(routine, title)
                    },
                )
            },
            // Live is a bottom tab now (owner request, 5 December 2026), so no Live button here.
            onOpenLive = null,
            live = live,
        )
    }
    entry<RouteMonitor.SmyRoutine> {
        val list: SmyListViewModel =
            viewModel(key = "$account-smy", factory = viewModelFactory { initializer { SmyListViewModel(smy) } })
        SmyProgressScreen(
            list,
            onBack = navigator::goBack,
            onOpenProfile = { navigator.navigate(RouteMonitor.SmyProfile(it.id, it.displayName)) },
            // Live is a bottom tab now (owner request, 5 December 2026), so no Live button here.
            onOpenLive = null,
            live = live,
        )
    }
    entry<RouteMonitor.RoutineRuns> { route ->
        RoutineRunsScreen(route.title, route.routine, live, onBack = navigator::goBack)
    }
    if (live != null) entry<RouteMonitor.LiveActivity> { LiveLogScreen(live, onBack = navigator::goBack) }
    if (live != null) entry<RouteMonitor.Live> { LiveScreen(live, background, onBack = navigator::goBack) }
    // The bottom tab still named Activity in the code (saved places keep working) is the Live tab; its top bar opens
    // Activity.
    entry<RouteMonitor.Activity> {
        // A back arrow to Home on Android, like Progress and Account.
        if (live != null) {
            LiveHubScreen(
                live,
                background,
                onBack = if (routinesHere) navigator::goBack else null,
                onOpenActivity = { navigator.navigate(RouteMonitor.LiveActivity) },
            )
        } else {
            com.amc.monitor.kit.EmptyState("Not available", message = "Live activity isn't offered on this device.")
        }
    }
    entry<RouteMonitor.SmyProfile> { route ->
        val profile: SmyProfileViewModel =
            viewModel(
                key = "$account-smy-${route.id}",
                factory = viewModelFactory {
                    initializer { SmyProfileViewModel(route.id, smy) }
                },
            )
        SmyProfileScreen(profile, route.name, onBack = navigator::goBack)
    }
    entry<RouteMonitor.Review> {
        QaScreen(
            review = viewModel(
                key = "$account-review",
                factory = viewModelFactory {
                    initializer { ReviewViewModel(qa) }
                },
            ),
            database = viewModel(
                key = "$account-database",
                factory = viewModelFactory {
                    initializer { DatabaseViewModel(qa) }
                },
            ),
            copies = viewModel(
                key = "$account-copies",
                factory = viewModelFactory {
                    initializer { CopiesViewModel(qa) }
                },
            ),
            initialTab = 0,
            onBack = navigator::goBack,
            onOpenEntry = { navigator.navigate(RouteMonitor.QaEntry(it)) },
        )
    }
    entry<RouteMonitor.QaEntry> { route ->
        val entry: EntryViewModel =
            viewModel(
                key = "$account-entry-${route.id}",
                factory = viewModelFactory {
                    initializer { EntryViewModel(route.id, qa) }
                },
            )
        EntryScreen(entry, onBack = navigator::goBack, onOpenEntry = { navigator.navigate(RouteMonitor.QaEntry(it)) })
    }
    entry<RouteMonitor.Account> {
        AccountScreen(amc, routinesHere, onBack = navigator::goBack, alerts = alerts, onOpenSettings = onOpenSettings)
    }
    entry<RouteMonitor.Accounts> { AccountScreen(amc, routinesHere, onBack = navigator::goBack) }
}

fun PolymorphicModuleBuilder<NavKey>.monitorSavedStateSerializer() {
    subclass(RouteMonitor.Progress::class, RouteMonitor.Progress.serializer())
    subclass(RouteMonitor.Review::class, RouteMonitor.Review.serializer())
    subclass(RouteMonitor.Account::class, RouteMonitor.Account.serializer())
    subclass(RouteMonitor.SmyProfile::class, RouteMonitor.SmyProfile.serializer())
    subclass(RouteMonitor.QaEntry::class, RouteMonitor.QaEntry.serializer())
    subclass(RouteMonitor.Live::class, RouteMonitor.Live.serializer())
    subclass(RouteMonitor.Accounts::class, RouteMonitor.Accounts.serializer())
    subclass(RouteMonitor.Activity::class, RouteMonitor.Activity.serializer())
    subclass(RouteMonitor.LiveActivity::class, RouteMonitor.LiveActivity.serializer())
    subclass(RouteMonitor.SmyRoutine::class, RouteMonitor.SmyRoutine.serializer())
    subclass(RouteMonitor.RoutineRuns::class, RouteMonitor.RoutineRuns.serializer())
}
