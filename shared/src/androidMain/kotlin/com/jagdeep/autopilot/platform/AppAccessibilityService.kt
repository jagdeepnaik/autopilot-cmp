package com.jagdeep.autopilot.platform

// Shipped component name: this class stays in the old `com.jagdeep.autopilot.platform` package on purpose. Its fully
// qualified name is stored on people's phones (enabled accessibility service, scheduled jobs, pending intents) and in
// the manifest, so renaming the code package must not rename it. `./dev check` pins the names (check_android_components.py).

import com.amc.autopilot.automation.InputAccessibilityService

/**
 * The app's Accessibility service, declared in androidApp's manifest. All of its behaviour is in
 * autopilot:automation; this class gives the shell a name it can see through its one dependency.
 */
class AppAccessibilityService : InputAccessibilityService()
