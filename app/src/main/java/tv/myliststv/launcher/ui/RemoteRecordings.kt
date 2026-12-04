package tv.myliststv.launcher.ui

import android.app.Activity
import tv.myliststv.launcher.data.*
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * The recordings this box left on the viewer's account for the TV to make onto a network share ([RecJobs]): how each is going, cancelling one, and the switch that
 * makes this box record on itself when the TV has not taken one by the time it is due.
 */
object RemoteRecordings {
    private fun clock(ms: Long): String = SimpleDateFormat("EEE h:mm a", Locale.getDefault()).format(ms)
    private fun active(j: RecJobs.Sent) = j.state in setOf("PENDING", "CLAIMED", "SCHEDULED", "RECORDING")

    internal fun status(j: RecJobs.Sent): String = when (j.state) {
        "PENDING" -> "Waiting for your TV to take it"
        "CLAIMED", "SCHEDULED" -> "Scheduled on " + j.byName.ifEmpty { "your TV" }
        "RECORDING" -> "Recording on " + j.byName.ifEmpty { "your TV" }
        "DONE" -> "Saved"
        "CANCELLED" -> "Cancelled"
        else -> "Failed" + if (j.error.isNotEmpty()) ": " + j.error else ""
    }

    /** What the Network shares page shows beside the entry that opens this. */
    fun summary(): String = RecJobs.sent().count { active(it) }.let { if (it == 0) "None waiting" else "$it waiting" }

    fun open(act: Activity, changed: () -> Unit = {}) {
        val s = Sheet(act, "Recordings sent to your TV", "A recording for a network share this box cannot reach is left on your account, and your TV records it onto the share.")
        fun fill() {
            val at = s.focusIndex(); s.clear()
            val list = RecJobs.sent().sortedByDescending { it.startMs }
            if (list.isEmpty()) s.text("Nothing has been sent.")
            list.forEach { j ->
                s.card(j.title, clock(j.startMs) + "  ·  " + status(j)) {
                    if (active(j)) Sheet.confirm(act, "Cancel ${j.title}?", "It will not be recorded. Anything already saved stays.", "Cancel recording", "Keep") {
                        RecJobs.cancel(act, j.id) { err -> Pop.toast(act, err ?: "Cancelled", err != null); fill(); changed() }
                    }
                }
            }
            s.card("If your TV does not take it", "Record on this box instead, saved here, when the time comes and your TV has not taken the recording", if (RecJobs.fallback) "Record here" else "Off") { RecJobs.fallback = !RecJobs.fallback; fill() }
            s.card("Done") { s.dismiss(); changed() }
            s.focusAt(at)
        }
        fill(); s.show(); s.focusAt(0)
        RecJobs.refresh { fill() }
    }
}
