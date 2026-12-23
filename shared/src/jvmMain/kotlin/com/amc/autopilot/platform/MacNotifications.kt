package com.amc.autopilot.platform

import com.amc.logger.Log
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer

/**
 * AutoPilot's own Mac notifications (owner request, 5 December 2026): posted through the Mac's notification centre from
 * the app itself, so they carry AutoPilot's name and icon and a click brings AutoPilot forward. Before, they went through
 * `osascript`, which macOS shows as Script Editor's. Only works from the installed app (it needs the app bundle's id);
 * [post] returns false otherwise, and the caller falls back to `osascript`.
 */
internal object MacNotifications {
    /** The Objective-C runtime. Every method has fixed arguments: objc_msgSend must never be called as varargs on Apple silicon. */
    @Suppress("FunctionName")
    private interface ObjC : Library {
        fun objc_getClass(name: String): Pointer?
        fun sel_registerName(name: String): Pointer
        fun objc_msgSend(receiver: Pointer?, selector: Pointer): Pointer?
        fun objc_msgSend(receiver: Pointer?, selector: Pointer, argument: Pointer?): Pointer?
        fun objc_msgSend(receiver: Pointer?, selector: Pointer, argument: String): Pointer?
    }

    private val objc: ObjC? by lazy { runCatching { Native.load("objc", ObjC::class.java) }.getOrNull() }

    /** Shows [title] and [message] as AutoPilot; false when this isn't possible here. */
    fun post(title: String, message: String, sound: String = "Glass"): Boolean {
        val runtime = objc ?: return false
        return try {
            fun cls(name: String) = runtime.objc_getClass(name)
            fun sel(name: String) = runtime.sel_registerName(name)
            fun text(value: String) = runtime.objc_msgSend(cls("NSString"), sel("stringWithUTF8String:"), value)
            // No bundle id (a development run): the centre isn't available to this process.
            val bundle = runtime.objc_msgSend(cls("NSBundle"), sel("mainBundle"))
            if (runtime.objc_msgSend(bundle, sel("bundleIdentifier")) == null) return false
            val center =
                runtime.objc_msgSend(cls("NSUserNotificationCenter"), sel("defaultUserNotificationCenter"))
                    ?: return false
            val notice =
                runtime.objc_msgSend(runtime.objc_msgSend(cls("NSUserNotification"), sel("alloc")), sel("init"))
                    ?: return false
            runtime.objc_msgSend(notice, sel("setTitle:"), text(title.take(200)))
            runtime.objc_msgSend(notice, sel("setInformativeText:"), text(message.take(400)))
            runtime.objc_msgSend(notice, sel("setSoundName:"), text(sound))
            runtime.objc_msgSend(center, sel("deliverNotification:"), notice)
            runtime.objc_msgSend(notice, sel("release"))
            true
        } catch (e: Throwable) {
            Log.w("Mac notification not posted: ${e.message}", "MacNotifications")
            false
        }
    }
}
