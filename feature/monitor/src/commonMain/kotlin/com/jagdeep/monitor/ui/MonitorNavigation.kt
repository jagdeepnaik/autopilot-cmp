package com.jagdeep.monitor.ui

import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import com.jagdeep.monitor.data.QaApi
import com.jagdeep.monitor.data.SmyApi
import com.jagdeep.monitor.qa.data.CosmosQaRepository
import com.jagdeep.monitor.qa.domain.CopiesViewModel
import com.jagdeep.monitor.qa.domain.DatabaseViewModel
import com.jagdeep.monitor.qa.domain.EntryViewModel
import com.jagdeep.monitor.qa.domain.ReviewViewModel
import com.jagdeep.monitor.qa.ui.screens.EntryScreen
import com.jagdeep.monitor.qa.ui.screens.QaScreen
import com.jagdeep.monitor.smy.data.CosmosSmyRepository
import com.jagdeep.monitor.smy.domain.SmyListViewModel
import com.jagdeep.monitor.smy.domain.SmyProfileViewModel
import com.jagdeep.monitor.smy.ui.screens.SmyProfileScreen
import com.jagdeep.monitor.smy.ui.screens.SmyProgressScreen
import com.jagdeep.shared.cosmos.CosmosSync
import com.jagdeep.ui.navigation.Navigator
import com.jagdeep.ui.navigation.RouteTopLevel
import kotlinx.serialization.Serializable
import kotlinx.serialization.modules.PolymorphicModuleBuilder

/**
 * The phone app's destinations (owner decision, 1 December 2026): AutoPilot on Android and iOS is a monitor. Progress
 * (SMY progress, everyone's for a reviewer, else the account's own), Review (reviewers only) and Account.
 */
interface RouteMonitor : NavKey {
    @Serializable data object Progress : RouteMonitor, RouteTopLevel

    @Serializable data object Review : RouteMonitor, RouteTopLevel

    @Serializable data object Account : RouteMonitor, RouteTopLevel

    @Serializable data class SmyProfile(val id: String, val name: String) : RouteMonitor

    @Serializable data class QaEntry(val id: String) : RouteMonitor
}

/** The tabs, in order; Review only for the admin or a reviewer. */
fun monitorTopLevelRoutes(canReview: Boolean): List<NavKey> =
    listOfNotNull(RouteMonitor.Progress, RouteMonitor.Review.takeIf { canReview }, RouteMonitor.Account)

/** Every tab, whether shown or not, so each keeps its back stack when the reviewer permission changes. */
val MONITOR_ROUTES: Set<NavKey> = setOf(RouteMonitor.Progress, RouteMonitor.Review, RouteMonitor.Account)

fun EntryProviderScope<NavKey>.monitorEntryProvider(navigator: Navigator, cosmos: CosmosSync) {
    val smy = CosmosSmyRepository(SmyApi(cosmos.requests))
    val qa = CosmosQaRepository(QaApi(cosmos.requests))
    entry<RouteMonitor.Progress> {
        val list: SmyListViewModel = viewModel(factory = viewModelFactory { initializer { SmyListViewModel(smy) } })
        SmyProgressScreen(list, onBack = null, onOpenProfile = { navigator.navigate(RouteMonitor.SmyProfile(it.id, it.displayName)) })
    }
    entry<RouteMonitor.SmyProfile> { route ->
        val profile: SmyProfileViewModel = viewModel(key = "smy-${route.id}", factory = viewModelFactory { initializer { SmyProfileViewModel(route.id, smy) } })
        SmyProfileScreen(profile, route.name, onBack = navigator::goBack)
    }
    entry<RouteMonitor.Review> {
        QaScreen(
            review = viewModel(factory = viewModelFactory { initializer { ReviewViewModel(qa) } }),
            database = viewModel(factory = viewModelFactory { initializer { DatabaseViewModel(qa) } }),
            copies = viewModel(factory = viewModelFactory { initializer { CopiesViewModel(qa) } }),
            initialTab = 0,
            onBack = null,
            onOpenEntry = { navigator.navigate(RouteMonitor.QaEntry(it)) },
        )
    }
    entry<RouteMonitor.QaEntry> { route ->
        val entry: EntryViewModel = viewModel(key = "entry-${route.id}", factory = viewModelFactory { initializer { EntryViewModel(route.id, qa) } })
        EntryScreen(entry, onBack = navigator::goBack, onOpenEntry = { navigator.navigate(RouteMonitor.QaEntry(it)) })
    }
    entry<RouteMonitor.Account> { AccountScreen(cosmos) }
}

fun PolymorphicModuleBuilder<NavKey>.monitorSavedStateSerializer() {
    subclass(RouteMonitor.Progress::class, RouteMonitor.Progress.serializer())
    subclass(RouteMonitor.Review::class, RouteMonitor.Review.serializer())
    subclass(RouteMonitor.Account::class, RouteMonitor.Account.serializer())
    subclass(RouteMonitor.SmyProfile::class, RouteMonitor.SmyProfile.serializer())
    subclass(RouteMonitor.QaEntry::class, RouteMonitor.QaEntry.serializer())
}
