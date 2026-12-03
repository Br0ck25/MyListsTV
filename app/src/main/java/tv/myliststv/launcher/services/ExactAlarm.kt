package tv.myliststv.launcher.services

import android.app.Activity
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import tv.myliststv.launcher.data.Prefs

/** Android 14 and newer keep exact alarms off until the viewer allows them; without it a scheduled recording can start late, or not at all. */
object ExactAlarm {
    fun allowed(c: Context): Boolean = Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() != false

    /** Opens the system screen to allow it, once (the first time something is scheduled); the warning on the recording stays until it is allowed. */
    fun askOnce(act: Activity) { if (!allowed(act) && !Prefs.exactAlarmAsked) { Prefs.exactAlarmAsked = true; open(act) } }

    fun open(act: Activity) {
        try { act.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + act.packageName))) } catch (_: Exception) { }
    }
}
