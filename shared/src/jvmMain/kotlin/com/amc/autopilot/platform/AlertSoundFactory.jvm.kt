package com.amc.autopilot.platform

import com.amc.autopilot.automation.DesktopAutomation
import com.amc.home.domain.AssessmentAlertKind
import com.amc.home.domain.AssessmentAlerts
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import javax.sound.sampled.LineEvent
import kotlin.math.PI
import kotlin.math.sin

internal actual fun withAlertSound(automation: DesktopAutomation): DesktopAutomation =
    AudibleDesktopAutomation(automation)

internal actual fun createAssessmentAlerts(automation: DesktopAutomation): AssessmentAlerts = AssessmentAlerts { kind ->
    if (automation is AudibleDesktopAutomation) automation.play(kind) else automation.playAlert()
}

/** Two short notes use normal audio output rather than the separately muted system beep. */
internal fun assessmentAlertPcm(kind: AssessmentAlertKind = AssessmentAlertKind.Question): ByteArray {
    val rate = 22_050
    val noteSamples = rate / 5
    val gapSamples = rate / 12
    val notes = when (kind) {
        AssessmentAlertKind.Question -> listOf(880.0, 1_175.0)
        AssessmentAlertKind.Failure -> listOf(660.0, 520.0, 390.0)
        AssessmentAlertKind.Stalled -> listOf(440.0, 880.0, 440.0, 880.0)
    }
    val samples = ShortArray(noteSamples * notes.size + gapSamples * (notes.size - 1))
    for ((note, frequency) in notes.withIndex()) {
        val start = note * (noteSamples + gapSamples)
        for (i in 0 until noteSamples) {
            val envelope = minOf(1.0, i / 220.0, (noteSamples - 1 - i) / 220.0)
            samples[start + i] = (sin(2 * PI * frequency * i / rate) * envelope * 16_000).toInt().toShort()
        }
    }
    return ByteArray(samples.size * 2).also { bytes ->
        samples.forEachIndexed { index, sample ->
            bytes[index * 2] = sample.toByte()
            bytes[index * 2 + 1] = (sample.toInt() shr 8).toByte()
        }
    }
}

private class AudibleDesktopAutomation(private val delegate: DesktopAutomation) : DesktopAutomation by delegate {
    private val clips = mutableSetOf<Clip>()
    private var closed = false
    private var pendingInactivity = false

    override fun playAlert() = play(AssessmentAlertKind.Question)

    @Synchronized
    fun play(kind: AssessmentAlertKind) {
        check(!closed) { "Audio output is closed" }
        // A second request must not overlap an alert still playing.
        if (clips.isNotEmpty()) {
            // A five-minute warning must not disappear behind a simultaneous question reminder.
            if (kind == AssessmentAlertKind.Stalled) pendingInactivity = true
            return
        }
        val clip = AudioSystem.getClip()
        try {
            val bytes = assessmentAlertPcm(kind)
            clip.open(AudioFormat(22_050f, 16, 1, true, false), bytes, 0, bytes.size)
            clip.addLineListener { event ->
                if (event.type == LineEvent.Type.STOP) {
                    val playInactivity = synchronized(this) {
                        clips.remove(clip)
                        clip.close()
                        (pendingInactivity && !closed).also { if (it) pendingInactivity = false }
                    }
                    if (playInactivity) {
                        runCatching { play(AssessmentAlertKind.Stalled) }.onFailure {
                            com.amc.logger.Log.w("Queued inactivity sound unavailable", "AlertSound")
                        }
                    }
                }
            }
            clips.add(clip)
            clip.start()
        } catch (error: Exception) {
            clips.remove(clip)
            clip.close()
            throw error
        }
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        pendingInactivity = false
        clips.toList().forEach { it.close() }
        clips.clear()
        delegate.close()
    }
}
