package com.amc.autopilot.platform

import com.amc.autopilot.automation.DesktopAutomation
import com.amc.home.domain.AssessmentAlerts

/** Adds app-owned audible alerts without changing shared platform automation. */
internal expect fun withAlertSound(automation: DesktopAutomation): DesktopAutomation
internal expect fun createAssessmentAlerts(automation: DesktopAutomation): AssessmentAlerts
