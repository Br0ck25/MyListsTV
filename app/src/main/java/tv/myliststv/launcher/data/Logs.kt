package tv.myliststv.launcher.data

import tv.myliststv.launcher.BuildConfig

/** The app's only way to the system log, and only in a debug build: a published one keeps server answers and errors to itself (anyone with adb can read the log). */
object Logs {
    fun d(msg: String) { if (BuildConfig.DEBUG) android.util.Log.d("MyListsTV", msg) }
}
