package com.amc.autopilot.platform

import com.amc.automation.DesktopAutomation
import com.amc.home.domain.AssessmentAlerts

internal actual fun withAlertSound(automation: DesktopAutomation): DesktopAutomation = automation
internal actual fun createAssessmentAlerts(automation: DesktopAutomation): AssessmentAlerts = AssessmentAlerts { automation.playAlert() }
