package com.amc.settings.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.amc.autopilot.navigation.TopLevel
import com.amc.shared.browser.BrowserExtensionStatus
import com.amc.ui.components.AppBarTop
import com.amc.ui.components.LocalToastManager
import com.amc.ui.components.LocalTopAppBarManager
import com.amc.ui.components.TopAppBarState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/**
 * How to set up and use AutoPilot Page Helper in each browser (owner request, 3 December 2026): Chrome, Edge and
 * Firefox, keeping it up to date, what each routine needs from the browser, and fixes for common problems.
 */
@Composable
fun HelpScreen(
    onBack: () -> Unit,
    /** Writes the extension folder and opens it; returns a problem to explain, or null when shown. */
    onShowExtensionFolder: suspend () -> String?,
    extensionStatus: Flow<BrowserExtensionStatus> = flowOf(BrowserExtensionStatus()),
    browserConnected: Flow<Boolean> = flowOf(false),
    browsers: Flow<List<com.amc.shared.browser.KnownBrowser>> = flowOf(emptyList()),
    onRenameBrowser: (id: String, name: String) -> Unit = { _, _ -> },
) {
    val knownBrowsers by browsers.collectAsState(emptyList())
    val topBarManager = LocalTopAppBarManager.current
    val toast = LocalToastManager.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val extension by extensionStatus.collectAsState(BrowserExtensionStatus())
    val connected by browserConnected.collectAsState(false)
    SideEffect {
        topBarManager.value = TopAppBarState(TopLevel.Help) { AppBarTop("Help", TopLevel.Help, onBack, {}, {}) }
    }
    val showFolder: () -> Unit = { scope.launch { onShowExtensionFolder()?.let { toast.show(it) } } }
    val copy: (String) -> Unit = { address ->
        clipboard.setText(AnnotatedString(address))
        scope.launch { toast.show("Copied $address. Paste it in the browser's address bar.") }
    }
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().padding(bottom = 24.dp)) {
            // Rewritten in plain words on owner request, 4 December 2026: first-time setup, then how things work.
            Title("Start here: set up once", first = true)
            Steps(
                "Sign in to AMC. Your answers come from AMC and go back to it. A new computer or phone waits for the " +
                    "admin's approval; keep the sign-in screen open and AutoPilot signs in by itself once approved.",
                "When asked, download the Q&A databases. Routines need them.",
                "Add AutoPilot Page Helper to your browser (steps below). Keep the browser open.",
                "Allow notifications from your browser, so you see AutoPilot's notices.",
                "In Settings, turn on Keep the display on while running.",
                "On Home, make a routine and press Start.",
            )
            Note(
                "Optional: install AutoPilot on your phone and sign in with the same AMC account. You can then watch " +
                    "runs, " +
                    "answer questions and give approvals from the phone.",
            )

            Title("AutoPilot Page Helper")
            Para(
                "Browser routines need this extension. It reads the course page and clicks for AutoPilot. It talks " +
                    "only " +
                    "to AutoPilot on this computer.",
            )
            Para(
                listOf(
                    "In AutoPilot: ${extension.latestVersion ?: "unknown"}",
                    "In the browser: ${extension.connectedVersion ?: "not connected"}",
                    when {
                        extension.folderProblem != null -> extension.folderProblem
                        !connected -> "Not connected. Set it up below, then keep the browser open."
                        extension.warning != null -> extension.warning
                        else -> "Connected and up to date."
                    },
                ).joinToString("\n"),
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Button(onClick = showFolder) { Text("Show extension folder") }
            }

            Title("Add it to Chrome")
            Steps(
                "Press Show extension folder above.",
                "Open chrome://extensions.",
                "Turn on Developer mode (top right).",
                "Press Load unpacked and pick the chrome folder.",
                "Pin it: puzzle icon in the toolbar, then the pin next to AutoPilot Page Helper.",
            )
            AddressRow("chrome://extensions", copy)
            Topic("Edge", "The same steps at edge://extensions. Developer mode is on the left.")
            AddressRow("edge://extensions", copy)
            Topic(
                "Firefox",
                "Open the address below, press Load Temporary Add-on, open the firefox folder (next to the chrome one) and pick manifest.json.",
                "Firefox removes it when it quits. Load it again each time.",
            )
            AddressRow("about:debugging#/runtime/this-firefox", copy)
            Note("DGS e-learning needs Chrome or Edge.")

            Title("After updating AutoPilot")
            Para(
                "Press reload on AutoPilot Page Helper on the extensions page, in every browser profile. Then check " +
                    "the " +
                    "two versions above match.",
            )

            Title("How a Sagar Mein Yog run works")
            Steps(
                "Before it starts, AutoPilot gets the latest answers from AMC (up to half a minute). If AMC can't be " +
                    "reached, it uses the answers on this computer.",
                "It watches the videos and does the chapter quizzes. A quiz shows the right answer, and AutoPilot saves it.",
                "Assessments are answered only from saved answers. AutoPilot never guesses.",
                "A question with no saved answer waits for you: answer it on your phone or in the browser. Your " +
                    "answer is " +
                    "saved and used from then on.",
                "Every saved answer goes to AMC within seconds. While a routine runs, answers sync every two " +
                    "minutes, and " +
                    "AMC's answer always replaces the one on this computer.",
            )
            Para(
                "Before it answers a quiz or an assessment, a notice says the course comes to the front in 5 " +
                    "seconds. " +
                    "Keep the course alone in its own window. It can stay behind other windows.",
            )

            Title("Routine settings")
            Topic(
                "Assessments",
                "Manual: you do them in the browser.",
                "Review approvals: asks you before each assessment starts.",
                "Automatic: starts each assessment by itself.",
            )
            Topic(
                "Submit automatically",
                "On: submits at the end only when every answer came from saved answers.",
                "If you or your phone answered any question, it asks first. Off: it always asks.",
            )
            Topic(
                "Answer and monitor remotely",
                "Shows the assessment on your phone and asks it the questions with no saved answer. An assessment " +
                    "starts " +
                    "only while your phone is connected.",
            )
            Topic(
                "Videos first",
                "Watches every video, then does the assessments. Review approvals asks once before them.",
            )
            Topic("Retry after a fail", "Always asks you, in every mode, because it uses another attempt.")

            Title("Approvals")
            Para(
                "When a run needs your decision (start, submit, retry, save an answer, which profile), it shows in " +
                    "red on " +
                    "the computer and on your phone. Decide in either place. The first decision counts; the other closes.",
            )

            Title("Your phone")
            Steps(
                "Open AutoPilot on the phone, signed in to the same AMC account.",
                "Tabs: Home (routines on the phone), Progress (one card per routine), Live and Account (Settings is " +
                    "in " +
                    "its top bar).",
                "Live has two tabs. Live shows every running routine by computer and browser: what it is doing, " +
                    "which " +
                    "module and what it needs. Activity lists what your routines did, newest first.",
                "Approvals and questions show on the run's card. Tap to decide or answer.",
                "Each run also shows where its answers came from: saved answers, the phone or the browser, and how " +
                    "many it " +
                    "learned from each quiz or assessment.",
                "Refresh page reloads that run's course tab. It is refused during an assessment.",
            )

            Title("If a run gets stuck")
            Para(
                "After five minutes without progress, AutoPilot rings, warns you and reloads the course page by " +
                    "itself. " +
                    "It tries again every five minutes. An assessment is never reloaded. After a reload the video " +
                    "may play " +
                    "muted; click the page to get the sound back.",
            )

            Title("Browsers")
            Para(
                "Each browser profile with Page Helper is one browser. AutoPilot names it after its Chrome or Edge " +
                    "profile, for example \"Your Chrome\". Rename it here if you like. The name shows on every run, " +
                    "on your " +
                    "phone and in the run records.",
            )
            if (knownBrowsers.isEmpty()) Note("None yet. A browser shows here once its Page Helper connects.")
            knownBrowsers.forEach { browser -> BrowserRow(browser, onRenameBrowser) }

            Title("Several routines at once")
            Steps(
                "In Chrome, add one profile per course user (profile picture, top right, Add).",
                "In each profile: add Page Helper, sign in to the course site as that user, and open the dashboard.",
                "On Home press Start. AutoPilot lists the browsers. Tick each one to use.",
                "Under each ticked browser, type when it starts: empty or 0 for now, minutes (45) or hours:minutes " +
                    "(1:30). AutoPilot remembers it for that browser next time.",
                "A start set for later happens once. It shows under Starting later, with Cancel. Keep AutoPilot and " +
                    "that " +
                    "browser open, and the computer awake.",
                "Running routine lists every run. Show opens its details; Stop on a row stops only that run.",
            )
            Topic(
                "Rules",
                "Up to five browser routines at once, one per profile.",
                "Only one browser answers a graded assessment at a time. The others wait their turn and carry on " +
                    "with " +
                    "videos and quizzes meanwhile.",
                "An answer one browser saves is used by the others at once.",
                "Click routines and Scroll and click run alone: they use the real mouse.",
                "Don't use the same course user in two profiles: the site may sign one out.",
                "A run that starts later confirms the profile by itself when the signed-in person is a saved " +
                    "profile. " +
                    "Anyone else: it waits for you.",
                "If that browser isn't open and free at its time, AutoPilot waits 10 minutes, then skips it and tells you.",
            )

            Title("Other routines")
            Topic(
                "DGS e-learning",
                "Chrome or Edge only. Select the course tab, then start. The tab can then stay behind.",
            )
            Topic("OLP", "Select the routine's tab, then start. The tab can then stay behind.")
            Topic(
                "Scroll and click",
                "Runs in the background, except a click at a picked screen spot: that brings the " +
                    "page to the front after a 5-second notice.",
            )

            Title("Troubleshooting")
            Topic("Not connected", "Check AutoPilot is open and Page Helper is on. Press reload on it.")
            Topic("Old version", "Press reload on Page Helper on the extensions page.")
            Topic("A browser is missing", "Reload Page Helper in that profile.")
            Topic("Waiting for the course page", "Select the course tab, then refresh the dashboard.")
            Topic("No 5-second notice", "Allow notifications for your browser in the computer's settings.")
            Topic("Video won't start", "Click once on the course page, or press play.")
            Topic("Screen goes off during a run", "Turn on Keep the display on while running in Settings.")
            Topic("Couldn't reach AMC", "The run carries on with this computer's answers and syncs when AMC is back.")
            Topic("Gone from Firefox", "Firefox removed it on quitting. Load it again.")
        }
    }
}

@Composable
private fun Title(text: String, first: Boolean = false) {
    if (!first) HorizontalDivider(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun Para(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Steps(vararg steps: String) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        steps.forEachIndexed { index, step -> Text("${index + 1}. $step", style = MaterialTheme.typography.bodyMedium) }
    }
}

/** One browser profile: its name (renamable), whether it's connected, and the course user it showed. */
@Composable
private fun BrowserRow(browser: com.amc.shared.browser.KnownBrowser, onRename: (String, String) -> Unit) {
    var editing by androidx.compose.runtime.saveable.rememberSaveable(browser.id) {
        androidx.compose.runtime.mutableStateOf(false)
    }
    var name by androidx.compose.runtime.saveable.rememberSaveable(browser.id, browser.name) {
        androidx.compose.runtime.mutableStateOf(browser.name)
    }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            if (editing) {
                androidx.compose.material3.OutlinedTextField(
                    name,
                    { name = it.take(60) },
                    singleLine = true,
                    label = { Text("Browser name") },
                )
            } else {
                Text(browser.name, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                listOfNotNull(
                    if (browser.connected) "Connected" else "Not connected",
                    browser.smyUser?.let {
                        "course user $it"
                    },
                )
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (editing) {
            Button(onClick = {
                onRename(browser.id, name)
                editing = false
            }, enabled = name.isNotBlank()) { Text("Save") }
            OutlinedButton(onClick = {
                name = browser.name
                editing = false
            }) { Text("Cancel") }
        } else {
            OutlinedButton(onClick = { editing = true }) { Text("Rename") }
        }
    }
}

/** A heading with short lines under it. */
@Composable
private fun Topic(title: String, vararg lines: String) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        lines.forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Browsers don't open their own pages from another app, so the address is copied for pasting. */
@Composable
private fun AddressRow(address: String, onCopy: (String) -> Unit) {
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SelectionContainer {
            Text(address, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick = { onCopy(address) }) { Text("Copy address") }
    }
}
