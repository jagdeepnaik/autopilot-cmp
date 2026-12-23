package com.amc.persistence.preferences

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFMutableDictionaryRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

/**
 * [SecurePreferencesStore] in the iOS Keychain: one generic password ([service], [account]), readable after the first
 * unlock, on this device only (never in a backup or iCloud). A value that can't be read counts as nothing stored.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
class KeychainSecurePreferencesStore<T>(
    private val service: String,
    private val account: String,
    private val serializer: KSerializer<T>,
    private val json: Json = Json { ignoreUnknownKeys = true },
) : SecurePreferencesStore<T> {
    private val mutex = Mutex()
    private val current = MutableStateFlow<Holder<T>?>(null)

    override val data: Flow<T?> = current.onStart { load() }.filterNotNull().map { it.value }

    override suspend fun save(value: T) = mutex.withLock {
        write(json.encodeToString(serializer, value))
        current.value = Holder(value)
    }

    override suspend fun clear() = mutex.withLock {
        runCatching { delete() }
        current.value = Holder(null)
    }

    private suspend fun load() = mutex.withLock {
        if (current.value != null) return@withLock
        val stored = runCatching { read() }.getOrNull()
        current.value =
            Holder(stored?.let { text -> runCatching { json.decodeFromString(serializer, text) }.getOrNull() })
    }

    private fun read(): String? = memScoped {
        val query = query().apply {
            add(kSecReturnData, kCFBooleanTrue)
            add(kSecMatchLimit, kSecMatchLimitOne)
        }
        val result = alloc<CFTypeRefVar>()
        val status = SecItemCopyMatching(query as CFDictionaryRef, result.ptr)
        if (status == errSecItemNotFound) return@memScoped null
        check(status == errSecSuccess) { "Keychain read failed ($status)" }
        val data = CFBridgingRelease(result.value) as? NSData ?: return@memScoped null
        NSString.create(data = data, encoding = NSUTF8StringEncoding)?.toString()
    }

    private fun write(value: String) {
        runCatching { delete() }
        @Suppress("CAST_NEVER_SUCCEEDS")
        val data = (value as NSString).dataUsingEncoding(NSUTF8StringEncoding) ?: error("The value couldn't be encoded")
        val attributes = query().apply {
            add(kSecValueData, CFBridgingRetain(data))
            add(kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
        }
        val status = SecItemAdd(attributes as CFDictionaryRef, null)
        check(status == errSecSuccess) { "Keychain write failed ($status)" }
    }

    private fun delete() {
        val status = SecItemDelete(query() as CFDictionaryRef)
        check(status == errSecSuccess || status == errSecItemNotFound) { "Keychain delete failed ($status)" }
    }

    private fun query(): CFMutableDictionaryRef {
        val dictionary = CFDictionaryCreateMutable(null, 0, null, null)!!
        dictionary.add(kSecClass, kSecClassGenericPassword)
        dictionary.add(kSecAttrService, CFBridgingRetain(service))
        dictionary.add(kSecAttrAccount, CFBridgingRetain(account))
        return dictionary
    }

    private fun CFMutableDictionaryRef.add(key: CFTypeRef?, value: CFTypeRef?) {
        CFDictionaryAddValue(this, key, value)
    }

    private class Holder<T>(val value: T?)
}
