package com.amc.ui.navigation

import androidx.navigation3.runtime.NavKey

/**
 * A destination that is not top-level: a page opened from another page, with Back to return. The feature that owns the
 * page declares its keys; other features navigate by key without importing the page.
 */
interface RouteFlow : NavKey
