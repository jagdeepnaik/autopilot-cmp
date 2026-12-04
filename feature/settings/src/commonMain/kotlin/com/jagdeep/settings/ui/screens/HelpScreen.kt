package com.jagdeep.settings.ui.screens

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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.jagdeep.shared.browser.BrowserExtensionStatus
import com.jagdeep.ui.components.AppBarTop
import com.jagdeep.ui.components.LocalToastManager
import com.jagdeep.ui.components.LocalTopAppBarManager
import com.jagdeep.ui.components.TopAppBarState
import com.jagdeep.ui.navigation.RouteTopLevel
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
    browsers: Flow<List<com.jagdeep.shared.browser.KnownBrowser>> = flowOf(emptyList()),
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
        topBarManager.value = TopAppBarState(RouteTopLevel.Help) { AppBarTop("Help", RouteTopLevel.Help, onBack, {}, {}) }
    }
    val showFolder: () -> Unit = { scope.launch { onShowExtensionFolder()?.let { toast.show(it) } } }
    val copy: (String) -> Unit = { address ->
        clipboard.setText(AnnotatedString(address))
        scope.launch { toast.show("Copied $address. Paste it in the browser's address bar.") }
    }
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().padding(bottom = 24.dp)) {
            Title("AutoPilot Page Helper", first = true)
            Para("Browser routines need this extension. It lets AutoPilot read the course page and click for you. " +
                "It talks only to AutoPilot on this computer.")
            Para(listOf(
                "Version in AutoPilot: ${extension.latestVersion ?: "unknown"}",
                "Loaded in the browser: ${extension.connectedVersion ?: "not connected"}",
                when {
                    extension.folderProblem != null -> extension.folderProblem
                    !connected -> "Not connected. Set it up below, then keep the browser open."
                    extension.warning != null -> extension.warning
                    else -> "Connected and up to date."
                },
            ).joinToString("\n"))
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Button(onClick = showFolder) { Text("Show extension folder") } }

            Title("Browsers")
            Para("Each Chrome profile with AutoPilot Page Helper is one browser. Use a profile per course user to run " +
                "routines side by side; only one answers an assessment at a time. The full guide is under " +
                "\"Several routines at once: tutorial\" below.")
            if (knownBrowsers.isEmpty()) Note("None yet. A browser appears here once its Page Helper (1.19.0 or later) connects.")
            knownBrowsers.forEach { browser -> BrowserRow(browser, onRenameBrowser) }

            Title("Set up in Chrome")
            Steps(
                "Choose Show extension folder above.",
                "Open chrome://extensions in Chrome.",
                "Turn on Developer mode (top right).",
                "Choose Load unpacked and select the extension folder.",
                "Pin it: click the puzzle icon in the toolbar, then the pin next to AutoPilot Page Helper.",
            )
            AddressRow("chrome://extensions", copy)

            Title("Set up in Microsoft Edge")
            Steps(
                "Choose Show extension folder above.",
                "Open edge://extensions in Edge.",
                "Turn on Developer mode (left side).",
                "Choose Load unpacked and select the extension folder.",
            )
            AddressRow("edge://extensions", copy)

            Title("Set up in Firefox")
            Steps(
                "Choose Show extension folder above.",
                "Open about:debugging#/runtime/this-firefox in Firefox.",
                "Choose Load Temporary Add-on. In the extension folder, open the firefox folder and select manifest.json.",
                "Firefox removes it when it quits. Load it again after each restart.",
            )
            AddressRow("about:debugging#/runtime/this-firefox", copy)
            Note("DGS e-learning needs Chrome or Edge. Internet Explorer can't run extensions.")

            Title("After updating AutoPilot")
            Steps(
                "Chrome or Edge: open the extensions page and press reload on AutoPilot Page Helper.",
                "Firefox: open the debugging page above and press Reload.",
                "Check the version above matches.",
            )

            Title("Using it with each routine")
            Topic("Sagar Mein Yog",
                "Sign in on the course site, open the dashboard, select that tab, then start the routine.",
                "After that the tab can stay in the background. Videos keep playing while you work.",
                "Before a quiz or assessment is answered, a notice says the course comes to the front in 5 seconds.",
                "Keep the course alone in its own window. Don't minimise it or switch tabs inside it.",
                "Allow notifications from the browser so you see the notice.")
            Topic("DGS e-learning", "Chrome or Edge only. Select the course tab, then start the routine.",
                "After that the tab can stay in the background. Keep it open.",
                "If a plain click doesn't move the page, Chrome may show \"started debugging this browser\" while AutoPilot clicks.")
            Topic("OLP and MarineSamraj", "Select the routine's tab, then start it. After that it can stay in the background.")
            Topic("Scroll and click", "Scrolling, videos and button-text steps run in the background.",
                "A click at a picked screen spot needs the page in front: a notice says it comes to the front in 5 seconds, then it does.")

            // A full guide to running routines in several browsers at once (owner request, 4 December 2026).
            Title("Several routines at once: tutorial")
            Para("AutoPilot can run browser routines side by side, one in each Chrome profile, each signed in as a " +
                "different course user. Up to five run at once.")

            Topic("1. Set up a profile for each user (once)")
            Steps(
                "In Chrome, click the profile picture at the top right, then Add. Make one profile per course user.",
                "In each profile, load AutoPilot Page Helper: Show extension folder above, then chrome://extensions, " +
                    "Developer mode, Load unpacked.",
                "In each profile, sign in to the course site as that user and leave its dashboard open.",
                "Come back here: each profile appears under Browsers above as Browser 1, Browser 2… Rename them, for " +
                    "example after the user, so you know which is which.",
            )
            Note("Use profiles of one Chrome (or Edge). Separate copies of Chrome started another way aren't supported. " +
                "Keep each profile's course window open; it can stay behind other windows.")

            Topic("2. Start routines")
            Steps(
                "Select a routine on Home and press Start.",
                "With more than one browser connected, AutoPilot asks where: Start here runs it in that browser; " +
                    "Start in all free browsers runs it in every free one at once.",
                "To add another while routines run, go to Home and press Choose browser on \"Start … in another browser\".",
                "With only one browser connected, Start works exactly as before, with no question.",
            )

            Topic("3. Watch and control them")
            Steps(
                "Running routine shows a Runs list: browser, course user, what it is doing, and its place for an assessment.",
                "A run that needs you is in red at the top. Press Show to see its details, answers and approvals below.",
                "Stop on a row stops only that run. Stop all or the hot key stops every run.",
                "Each run's quiz and assessment log, module progress and alerts are its own.",
            )

            Topic("What can run together",
                "Yes: up to five browser routines at once, one per profile, in any mix.",
                "• Sagar Mein Yog in Browser 1 and Sagar Mein Yog in Browser 2 (different users).",
                "• Sagar Mein Yog with DGS e-learning, OLP or MarineSamraj in other profiles.",
                "• DGS, OLP and MarineSamraj side by side.",
                "No: two routines in the same profile.",
                "No: click routines (mouse and keyboard) or Scroll and click together with anything else. They run alone, " +
                    "because they use the real mouse and screen.",
                "Avoid: the same course user in two profiles. The course site may sign one of them out.",
                "DGS e-learning needs Chrome or Edge profiles.")

            Topic("What happens by itself",
                "Assessments take turns: one Sagar Mein Yog browser at a time answers a graded assessment, with its tab " +
                    "brought to the front after a 5-second notice.",
                "That browser keeps its turn until the assessment is done and its certificates are saved; then the next " +
                    "one in line goes, first come first served.",
                "A browser waiting for its turn never takes focus. It carries on with other modules' videos and answers " +
                    "chapter quizzes in the background, and waits only when assessments are all that's left.",
                "An answer one browser saves is used at once by the others.",
                "A run that makes no progress for five minutes rings, shows a warning and sends a notification naming " +
                    "its browser, and its course page is reloaded by itself. If that doesn't help, it's reloaded again " +
                    "after every further five minutes, as long as the run goes. An assessment is never reloaded.",
                "After a reload Chrome won't start a video with sound until the page is clicked, so the video plays " +
                    "muted instead and the run carries on. Click the page to get the sound back.",
                "DGS, OLP and MarineSamraj leave their assessments to you, so they never wait for a turn.")

            Topic("Your phone",
                "Open AutoPilot on the phone, signed in to the same AMC account.",
                "Each user card in SMY progress shows that user's running routine with Refresh page. The Live screen lists " +
                    "every routine running.",
                "Refresh page reloads only that routine's course tab. The computer refuses it during an assessment and says why.",
                "Turn on \"Answer and monitor remotely\" in a Sagar Mein Yog routine to answer unknown assessment " +
                    "questions from the phone.",
                "The phone tells you when a routine needs you, stops moving or fails, while AutoPilot is open on it.")

            Topic("If something's wrong",
                "A browser is missing from the list: reload Page Helper in that profile and check it shows 1.19.0 or later.",
                "\"Every connected browser already runs a routine\": stop one, or open another profile.",
                "\"The running routine was started without choosing a browser\": stop it, then start each routine from " +
                    "the Start dialog.",
                "A browser shows \"Waiting for the assessment turn\": another browser is answering. It goes next by itself.")

            Title("Troubleshooting")
            Topic("Not connected", "Check AutoPilot is open, the extension is turned on, and press reload on it.")
            Topic("Old version", "Reload the extension on the browser's extensions page.")
            Topic("Waiting for the course page", "Select the course tab, then refresh the dashboard.")
            Topic("No 5-second notice", "Allow notifications for your browser in the computer's settings.")
            Topic("Video won't start", "AutoPilot plays it muted when the browser refuses sound. If it still won't start, " +
                "click once on the course page or press play.")
            Topic("Video plays without sound", "The page was reloaded, so the browser refused sound. Click once on the page.")
            Topic("Screen goes off during a run", "Turn on Keep the display on while running in Settings.")
            Topic("Gone from Firefox", "Firefox removed it on quitting. Load it again.")
        }
    }
}

@Composable
private fun Title(text: String, first: Boolean = false) {
    if (!first) HorizontalDivider(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp).semantics { heading() })
}

@Composable
private fun Para(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Note(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Steps(vararg steps: String) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        steps.forEachIndexed { index, step -> Text("${index + 1}. $step", style = MaterialTheme.typography.bodyMedium) }
    }
}

/** One browser profile: its name (renamable), whether it's connected, and the course user it showed. */
@Composable
private fun BrowserRow(browser: com.jagdeep.shared.browser.KnownBrowser, onRename: (String, String) -> Unit) {
    var editing by androidx.compose.runtime.saveable.rememberSaveable(browser.id) { androidx.compose.runtime.mutableStateOf(false) }
    var name by androidx.compose.runtime.saveable.rememberSaveable(browser.id, browser.name) { androidx.compose.runtime.mutableStateOf(browser.name) }
    Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            if (editing) androidx.compose.material3.OutlinedTextField(name, { name = it.take(60) }, singleLine = true,
                label = { Text("Browser name") })
            else Text(browser.name, style = MaterialTheme.typography.bodyMedium)
            Text(listOfNotNull(if (browser.connected) "Connected" else "Not connected", browser.smyUser?.let { "course user $it" })
                .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (editing) {
            Button(onClick = { onRename(browser.id, name); editing = false }, enabled = name.isNotBlank()) { Text("Save") }
            OutlinedButton(onClick = { name = browser.name; editing = false }) { Text("Cancel") }
        } else OutlinedButton(onClick = { editing = true }) { Text("Rename") }
    }
}

/** A heading with short lines under it. */
@Composable
private fun Topic(title: String, vararg lines: String) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Browsers don't open their own pages from another app, so the address is copied for pasting. */
@Composable
private fun AddressRow(address: String, onCopy: (String) -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SelectionContainer { Text(address, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
        OutlinedButton(onClick = { onCopy(address) }) { Text("Copy address") }
    }
}
