package com.jagdeep.autopilot.platform

import com.jagdeep.persistence.preferences.InMemoryPreferencesStore
import com.jagdeep.persistence.preferences.PreferencesStore
import com.jagdeep.shared.preferences.AppPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import platform.Foundation.NSUserDefaults

// iOS can't click in other apps, so no app preference is worth keeping between launches yet.
actual fun createAppPreferencesStore(): PreferencesStore<AppPreferences> = InMemoryPreferencesStore(AppPreferences())

/** Kept in the app's own user defaults (non-sensitive), for example the progress notifications' setting. */
actual fun createDocumentStore(name: String): PreferencesStore<String> = UserDefaultsDocumentStore("document.$name")

private class UserDefaultsDocumentStore(private val key: String) : PreferencesStore<String> {
    private val defaults = NSUserDefaults.standardUserDefaults
    override val data = MutableStateFlow(defaults.stringForKey(key).orEmpty())

    override suspend fun save(preferences: String) {
        defaults.setObject(preferences, key)
        data.value = preferences
    }
}
