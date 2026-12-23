package com.amc.shared.amc

/**
 * The admin's account and machine administration on AMC (private/docs/shared/03_ACCOUNTS_AND_MACHINES_API.md).
 * AMC checks the admin role on every request; the app only hides the pages from other accounts.
 * Temporary passwords are returned once and must never be logged or stored.
 */
interface AmcAdmin {
    suspend fun accounts(query: AmcAccountQuery): AmcAdminResult<AmcPage<AmcAdminAccount>>
    suspend fun createAccount(name: String, email: String, machineLimit: Int): AmcAdminResult<AmcCreatedAccount>

    /** Null fields stay as they are. */
    suspend fun updateAccount(
        id: String,
        name: String? = null,
        machineLimit: Int? = null,
        status: AmcAccountStatus? = null,
    ): AmcAdminResult<AmcAdminAccount>
    suspend fun resetPassword(id: String): AmcAdminResult<AmcTemporaryPassword>
    suspend fun machines(status: AmcMachineStatus?, page: Int, pageSize: Int): AmcAdminResult<AmcPage<AmcAdminMachine>>

    /** [AmcProblem.Conflict] means the account already has its limit of approved machines. */
    suspend fun approveMachine(id: String): AmcAdminResult<AmcAdminMachine>
    suspend fun revokeMachine(id: String): AmcAdminResult<AmcAdminMachine>

    companion object {
        const val DEFAULT_MACHINE_LIMIT = 1
        const val MAX_MACHINE_LIMIT = 20
    }
}

sealed interface AmcAdminResult<out T> {
    data class Done<T>(val value: T) : AmcAdminResult<T>
    data class Failed(val problem: AmcProblem) : AmcAdminResult<Nothing>
}

data class AmcPage<T>(val items: List<T>, val page: Int, val pageSize: Int, val total: Int)

data class AmcAccountQuery(
    val status: AmcAccountStatus? = null,
    val search: String = "",
    val page: Int = 1,
    val pageSize: Int = 50,
)

enum class AmcAccountStatus(val wire: String) {
    Active("active"),
    Disabled("disabled"),
    ;

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire }
    }
}

enum class AmcMachineStatus(val wire: String) {
    Pending("pending"),
    Approved("approved"),
    Revoked("revoked"),
    ;

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire }
    }
}

data class AmcAdminAccount(
    val id: String,
    val name: String,
    val email: String,
    val role: String?,
    val status: AmcAccountStatus?,
    val machineLimit: Int,
    val approvedMachines: Int,
    val pendingMachines: Int,
    val mustChangePassword: Boolean,
    val createdAt: String?,
    val lastSignInAt: String?,
) {
    val isAdmin: Boolean get() = role == AmcAccount.ADMIN_ROLE
}

/** A machine as the admin sees it. The machine's hashed identifier is deliberately left out. */
data class AmcAdminMachine(
    val id: String,
    val label: String,
    val platform: String?,
    val status: AmcMachineStatus?,
    val firstSeenAt: String?,
    val lastSeenAt: String?,
    val approvedAt: String?,
    val accountId: String?,
    val accountName: String?,
    val accountEmail: String?,
    /** The AutoPilot version it last reported, for example `1.22.2+build.297.g6b7b851`, or null. */
    val appVersion: String? = null,
)

/** Shown once to the admin; [toString] never prints the password. */
class AmcTemporaryPassword(val value: String) {
    override fun toString() = "AmcTemporaryPassword(…)"
}

data class AmcCreatedAccount(val account: AmcAdminAccount, val temporaryPassword: AmcTemporaryPassword)

object NoAmcAdmin : AmcAdmin {
    private val unavailable = AmcAdminResult.Failed(AmcProblem.Unavailable)
    override suspend fun accounts(query: AmcAccountQuery) = unavailable
    override suspend fun createAccount(name: String, email: String, machineLimit: Int) = unavailable
    override suspend fun updateAccount(id: String, name: String?, machineLimit: Int?, status: AmcAccountStatus?) =
        unavailable
    override suspend fun resetPassword(id: String) = unavailable
    override suspend fun machines(status: AmcMachineStatus?, page: Int, pageSize: Int) = unavailable
    override suspend fun approveMachine(id: String) = unavailable
    override suspend fun revokeMachine(id: String) = unavailable
}
