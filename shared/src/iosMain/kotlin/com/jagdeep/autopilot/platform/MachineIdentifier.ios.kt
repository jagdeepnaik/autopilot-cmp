package com.jagdeep.autopilot.platform

import com.jagdeep.home.domain.cosmos.MachineIdentifierSource
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIDevice

// The identifier for this app's vendor: the same while any of the vendor's apps stays installed on this iPhone
// (04_SIGN_IN_AND_SESSIONS.md, "Machine ID per platform"). Only its hash leaves the phone.
internal actual fun createMachineIdentifierSource(): MachineIdentifierSource = object : MachineIdentifierSource {
    override val platform = "ios"
    override fun rawIdentifier(): String? = UIDevice.currentDevice.identifierForVendor?.UUIDString
}

internal actual suspend fun openInBrowser(url: String): Boolean {
    val link = NSURL.URLWithString(url) ?: return false
    if (link.scheme != "https" && link.scheme != "http") return false
    UIApplication.sharedApplication.openURL(link, emptyMap<Any?, Any>(), null)
    return true
}
