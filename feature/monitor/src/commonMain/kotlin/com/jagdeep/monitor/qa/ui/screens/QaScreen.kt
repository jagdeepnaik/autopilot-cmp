package com.jagdeep.monitor.qa.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.jagdeep.monitor.qa.domain.CopiesViewModel
import com.jagdeep.monitor.qa.domain.DatabaseViewModel
import com.jagdeep.monitor.qa.domain.ReviewViewModel
import com.jagdeep.monitor.kit.MonitorTopBar
import com.jagdeep.ui.components.LocalTopAppBarManager
import com.jagdeep.monitor.kit.ReloadWhenShownAgain
import com.jagdeep.monitor.kit.SectionTabs
import com.jagdeep.ui.components.TopAppBarState

/**
 * Q&A review for the admin and the AutoPilot reviewers (contracts 01 and 06), as three tabs: Review (answers waiting), Database (every entry) and Copies (where the apps'
 * answers differ from Cosmos).
 */
@Composable
fun QaScreen(
    review: ReviewViewModel,
    database: DatabaseViewModel,
    copies: CopiesViewModel,
    initialTab: Int,
    onBack: (() -> Unit)?,
    onOpenEntry: (String) -> Unit,
) {
    var tab by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(initialTab) }
    val bars = LocalTopAppBarManager.current
    val reviewState by review.state.collectAsStateWithLifecycle()
    SideEffect {
        bars.value = TopAppBarState(content = {
            MonitorTopBar("Review", onBack) {
                IconButton(
                    onClick = {
                        when (tab) {
                            0 -> review.refresh()
                            1 -> database.refresh()
                            else -> copies.refresh()
                        }
                    },
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
                }
            }
        })
    }
    ReloadWhenShownAgain {
        review.refresh()
        database.refresh()
        copies.refresh()
    }
    Column(Modifier.fillMaxSize()) {
        SectionTabs(listOf("Review", "Database", "Copies"), tab, onSelect = { tab = it })
        when (tab) {
            0 -> ReviewContent(review, onOpenEntry)
            1 -> DatabaseContent(database, reviewState.banks, onOpenEntry)
            else -> CopiesContent(copies, reviewState.banks)
        }
    }
}
