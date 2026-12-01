package com.jagdeep.monitor.kit

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.jagdeep.monitor.kit.Loadable

/**
 * Shows [content] once [state] is loaded, and the standard loading and error states before that ([onRetry] tries
 * again).
 */
@Composable
fun <T> LoadableContent(
    state: Loadable<T>,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    when (state) {
        Loadable.Loading -> LoadingState(modifier)
        is Loadable.Failed -> ErrorState(state.message, onRetry, modifier)
        is Loadable.Loaded -> content(state.value)
    }
}
