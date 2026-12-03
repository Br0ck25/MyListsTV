package tv.myliststv.launcher.services

import android.app.Activity
import android.os.Build
import tv.myliststv.launcher.data.LocalFiles

/** A phone skips the launcher setup screens, so the two permissions the app wants are asked for once, up front: notifications and access to videos on the phone. */
object PhonePermissions {
    fun ask(a: Activity) {
        val need = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) need += android.Manifest.permission.POST_NOTIFICATIONS
        if (!LocalFiles.allowed(a)) need += LocalFiles.permission
        if (need.isNotEmpty()) a.requestPermissions(need.toTypedArray(), EpisodeNotifier.REQ_PERMISSION)
    }
}
