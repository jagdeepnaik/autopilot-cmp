package com.amc.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.amc.settings.domain.AmcSignInModel
import com.amc.settings.ui.components.PasswordField
import com.amc.shared.amc.AmcSessionEnd
import com.amc.shared.amc.AmcSync
import com.amc.shared.amc.AmcSyncState

/**
 * The app's first screen until it is signed in to AMC (owner decision, 1 December 2026): AMC keeps the Q&A every
 * app uses, so nothing else is shown before. It also asks for a new password after a temporary one, and says what to
 * install where this computer can't keep a sign-in. Passwords live only in these fields while typed; while the computer
 * waits for the admin's approval the password stays in its field (on screen only) so Try again can resend it.
 */
@Composable
fun AmcSignInScreen(sync: AmcSync, appName: String, appIcon: @Composable () -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val model = remember(sync) { AmcSignInModel(sync, scope) }
    val ui by model.state.collectAsState()
    val amc by sync.state.collectAsState()
    // Centred in the window, and scrollable when the window (or the space above a phone's keyboard) is short.
    BoxWithConstraints(modifier.imePadding()) {
        Column(
            Modifier.fillMaxWidth().heightIn(
                min = maxHeight,
            ).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 420.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                appIcon()
                Text(
                    appName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    !amc.available -> NoSecureStorage()

                    amc.account != null && amc.passwordChangeRequired -> NewPasswordForm(
                        name = amc.account?.name.orEmpty(),
                        changing = ui.changingPassword,
                        finished = ui.passwordChangesFinished,
                        problem = ui.passwordProblem,
                        onChange = model::changePassword,
                        onSignOut = model::signOut,
                    )

                    else -> {
                        SignInForm(
                            amc,
                            ui.signingIn,
                            ui.signInsFinished,
                            ui.signInProblem,
                            ui.machinePending,
                            model::signIn,
                        )
                        KeptAccounts(
                            amc,
                            enabled = !ui.signingIn,
                            onSwitch = model::switchTo,
                            onCancel = model::cancelAdding,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(
        text,
        Modifier.semantics {
            heading()
        },
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun Explanation(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun Problem(text: String?) {
    text ?: return
    Text(
        text,
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun SignInForm(
    amc: AmcSyncState,
    signingIn: Boolean,
    finished: Int,
    problem: String?,
    machinePending: Boolean,
    onSignIn: (String, String) -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val canSubmit = !signingIn && email.isNotBlank() && password.isNotEmpty()
    val submit = { if (canSubmit) onSignIn(email, password) }
    // Cleared once each request finishes, unless Try again will need it.
    LaunchedEffect(finished) { if (finished > 0 && !machinePending) password = "" }
    Title("Sign in to AMC")
    Explanation(
        when {
            amc.sessionEnd == AmcSessionEnd.MachineRevoked ->
                "The admin removed this computer from your AMC account, so you were signed out. Ask the admin to approve it again."

            amc.sessionEnd == AmcSessionEnd.AccountDisabled ->
                "Your AMC account was disabled, so you were signed out. Ask the admin to enable it."

            amc.signInExpired -> "Your AMC session ended. Sign in again."

            else -> "AutoPilot uses the answers kept on AMC. Sign in with the account the admin gave you."
        },
    )
    OutlinedTextField(
        email,
        {
            email = it
        },
        Modifier.fillMaxWidth(),
        label = { Text("Email") },
        singleLine = true,
        enabled = !signingIn,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
    )
    PasswordField(
        password,
        {
            password = it
        },
        "Password",
        enabled = !signingIn,
        imeAction = ImeAction.Done,
        modifier = Modifier.fillMaxWidth(),
        onDone = { submit() },
    )
    Problem(problem)
    Button(onClick = submit, enabled = canSubmit, modifier = Modifier.fillMaxWidth()) {
        Text(
            when {
                signingIn -> "Signing in…"
                machinePending -> "Waiting for approval…"
                else -> "Sign in"
            },
        )
    }
    Text(
        "Only your email, password and an anonymous ID for this device are sent. The password isn't kept. Accounts are created by the admin.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** On a phone that keeps several accounts: continue as one of the others, or cancel adding one. */
@Composable
private fun KeptAccounts(amc: AmcSyncState, enabled: Boolean, onSwitch: (String) -> Unit, onCancel: () -> Unit) {
    val others = amc.otherAccounts.filter { it.id != null }
    if (others.isNotEmpty()) {
        Text("Or continue as", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        others.forEach { account ->
            OutlinedButton(onClick = {
                onSwitch(account.id!!)
            }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Text("${account.name} · ${account.roleLabel}")
            }
        }
    }
    if (amc.addingAccount) TextButton(onClick = onCancel, enabled = enabled) { Text("Cancel") }
}

/** The first sign-in with a temporary password: choose a new one before the app opens. */
@Composable
private fun NewPasswordForm(
    name: String,
    changing: Boolean,
    finished: Int,
    problem: String?,
    onChange: (String, String) -> Unit,
    onSignOut: () -> Unit,
) {
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    val canSubmit = !changing && current.isNotEmpty() && new.length >= AmcSync.MIN_PASSWORD_LENGTH
    val submit = { if (canSubmit) onChange(current, new) }
    // Both fields are emptied once the request finishes, whatever its result.
    LaunchedEffect(finished) {
        if (finished > 0) {
            current = ""
            new = ""
        }
    }
    Title("Choose a new AMC password")
    Explanation("Signed in as $name with a temporary password. Choose your own password to start using AutoPilot.")
    PasswordField(current, {
        current = it
    }, "Current password", enabled = !changing, imeAction = ImeAction.Next, modifier = Modifier.fillMaxWidth())
    PasswordField(
        new,
        {
            new = it
        },
        "New password",
        enabled = !changing,
        imeAction = ImeAction.Done,
        modifier = Modifier.fillMaxWidth(),
        supportingText = "At least ${AmcSync.MIN_PASSWORD_LENGTH} characters.",
        onDone = { submit() },
    )
    Problem(problem)
    Button(onClick = submit, enabled = canSubmit, modifier = Modifier.fillMaxWidth()) {
        Text(if (changing) "Changing…" else "Change password")
    }
    TextButton(onClick = onSignOut) { Text("Sign out") }
}

/** No secure storage for the sign-in on this computer (for example Linux without a keyring): what to install. */
@Composable
private fun NoSecureStorage() {
    Title("AutoPilot can't keep a sign-in here")
    Explanation(
        "AutoPilot needs an AMC sign-in, and keeps it only in the system's secure storage. On Linux, install a " +
            "keyring " +
            "and its secret-tool command (for example GNOME Keyring and libsecret-tools), then open AutoPilot again.",
    )
}
