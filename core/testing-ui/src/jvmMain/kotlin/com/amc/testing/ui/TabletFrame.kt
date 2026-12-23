package com.amc.testing.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import com.amc.shell.SignedInFrame
import com.amc.ui.components.LocalTopAppBarManager
import com.amc.ui.components.TopAppBarState
import com.amc.ui.layout.LayoutClass
import com.amc.ui.layout.ProvideLayoutClass
import com.amc.ui.navigation.MainNavigationItem
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A screen as a tablet user sees it, for picture tests: the tablet frame with its rail ([items], [selected] marked) and
 * the top bar the screen sets, around [content].
 */
@Composable
fun TabletFrame(selected: NavKey, items: Map<NavKey, MainNavigationItem>, content: @Composable () -> Unit) {
    val bar = remember { MutableStateFlow(TopAppBarState()) }
    val state by bar.collectAsState()
    CompositionLocalProvider(LocalTopAppBarManager provides bar) {
        ProvideLayoutClass(LayoutClass.Tablet) {
            SignedInFrame(selected, items, onNavigate = {}, topBar = { state.content() }) { padding ->
                Box(Modifier.padding(padding)) { content() }
            }
        }
    }
}
