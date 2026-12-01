package com.jagdeep.monitor.kit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * Calls [reload] each time this screen comes back into view, for example after Back from a screen that changed
 * something it lists; not the first time, when its view model has just loaded. Nothing is cached, so a list shown
 * again reads Cosmos again.
 */
@Composable
fun ReloadWhenShownAgain(reload: () -> Unit) {
    var shownBefore by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (shownBefore) reload() else shownBefore = true
    }
}
