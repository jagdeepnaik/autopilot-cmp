package com.amc.settings.ui.util

import com.amc.shared.amc.AmcAccountStatus
import com.amc.shared.amc.AmcAdminAccount
import com.amc.shared.amc.AmcAdminMachine
import com.amc.shared.amc.AmcMachineStatus

/** One account's row: email, status, approved computers against the limit, and what's waiting. */
internal fun accountSummary(account: AmcAdminAccount): String = listOfNotNull(
    account.email,
    when (account.status) {
        AmcAccountStatus.Disabled -> "Disabled"
        AmcAccountStatus.Active -> if (account.isAdmin) "Admin" else "Active"
        null -> null
    },
    "${account.approvedMachines} of ${account.machineLimit} ${if (account.machineLimit == 1) "computer" else "computers"}",
    account.pendingMachines.takeIf { it > 0 }?.let { "$it waiting" },
    "New password needed".takeIf { account.mustChangePassword },
).joinToString(" · ")

internal fun machineStatusText(status: AmcMachineStatus?): String = when (status) {
    AmcMachineStatus.Pending -> "Waiting for approval"
    AmcMachineStatus.Approved -> "Approved"
    AmcMachineStatus.Revoked -> "Revoked"
    null -> "Unknown status"
}

internal fun platformName(platform: String?): String? = when (platform) {
    "macos" -> "macOS"
    "windows" -> "Windows"
    "linux" -> "Linux"
    "android" -> "Android"
    else -> null
}

/** One machine's row: whose it is, its platform and status, and when it was last seen. */
internal fun machineSummary(machine: AmcAdminMachine, nowMillis: Long): String = listOfNotNull(
    listOfNotNull(
        machine.accountName,
        machine.accountEmail?.let {
            "($it)"
        },
    ).joinToString(" ").takeIf { it.isNotEmpty() },
    platformName(machine.platform),
    machine.appVersion?.let(::appVersionText),
    machineStatusText(machine.status),
    (machine.lastSeenAt ?: machine.firstSeenAt)?.let(::epochMillis)?.let { "last seen ${timeAgo(nowMillis - it)}" },
).joinToString(" · ")

/** "version 1.22.2 (297)" from a reported version such as `1.22.2+build.297.g6b7b851`; anything else as sent. */
internal fun appVersionText(version: String): String {
    val match =
        Regex("^(\\d+\\.\\d+\\.\\d+)(?:\\+build\\.(\\d+))?").find(version) ?: return "version ${version.take(40)}"
    val (name, build) = match.destructured
    return if (build.isEmpty()) "version $name" else "version $name ($build)"
}

/** Milliseconds for an ISO-8601 instant from AMC, or null when it can't be read. */
internal fun epochMillis(iso: String): Long? =
    runCatching { kotlin.time.Instant.parse(iso).toEpochMilliseconds() }.getOrNull()
