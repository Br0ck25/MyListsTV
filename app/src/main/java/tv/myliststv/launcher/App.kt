package tv.myliststv.launcher

import android.app.Application
import android.content.ComponentCallbacks2
import tv.myliststv.launcher.data.*

class App : Application() {
    companion object { lateinit var instance: App; private set }

    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        CrashGuard.install(this)
        Http.init(this)
        SportsData.init(this)
        ImageLoader.init(cacheDir, Prefs.memoryCacheBytes())
        AddonStore.init(this)
        SmbShares.init(this)
        Recs.init(this)
        RecRules.init(this)
        tv.myliststv.launcher.services.RecService.armRules(this)
        tv.myliststv.launcher.services.RecService.arm(this)
        RecJobs.install(); RecStatus.install(); RecJobs.arm(this); tv.myliststv.launcher.services.RecListenService.ensure(this)   // recordings left on the account for this TV
        if (Recs.all().any { it.live || it.waiting }) tv.myliststv.launcher.services.RecService.kick(this)   // cut off by the app being closed: carry on
        FileIndex.init(this)
        Profiles.init(this)
        WatchStore.init(this)
        tv.myliststv.launcher.ui.SportsHostUi.install(this)
        PrefsSync.install(); SettingsSync.install(); ProfileCopy.install(); NuvioLink.install()
        Alerts.onNew = { tv.myliststv.launcher.services.EpisodeNotifier.post(this, it) }
        tv.myliststv.launcher.services.EpisodeNotifier.apply(this)
        tv.myliststv.launcher.services.SportsReminderNotifier.arm(this)
        // On a phone the pages draw behind the status and navigation bars. Main, Details and the player place themselves; these just keep their content clear of the bars.
        registerActivityLifecycleCallbacks(object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: android.app.Activity, b: android.os.Bundle?) {
                if (a !is tv.myliststv.launcher.screens.StreamsActivity && a !is tv.myliststv.launcher.screens.ProfilesActivity && a !is tv.myliststv.launcher.screens.ProfileEditActivity && a !is tv.myliststv.launcher.screens.SetupActivity) return
                if (!tv.myliststv.launcher.ui.Phone.isPhone(a)) return
                tv.myliststv.launcher.ui.Phone.edgeToEdge(a)
                a.window.setBackgroundDrawable(android.graphics.drawable.LayerDrawable(arrayOf(android.graphics.drawable.ColorDrawable(tv.myliststv.launcher.ui.Ui.BG), tv.myliststv.launcher.ui.Ui.wash())))   // the same wash as a collection folder
                val content = a.window.decorView.findViewById<android.view.View>(android.R.id.content)
                tv.myliststv.launcher.ui.Phone.fitBars(content, listOf(content), listOf(content))
            }
            private var started = 0
            override fun onActivityStarted(a: android.app.Activity) {
                if (started++ > 0) return
                val left = Prefs.profileLeftAt; val m = Prefs.profileTimeoutMin
                if (left > 0 && m > 0 && Profiles.all().size > 1 && System.currentTimeMillis() - left > m * 60_000L && a !is tv.myliststv.launcher.screens.ProfilesActivity && a !is tv.myliststv.launcher.screens.SetupActivity) {
                    Profiles.askWho = true
                    if (a !is MainActivity) a.startActivity(android.content.Intent(a, MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
            }
            override fun onActivityResumed(a: android.app.Activity) {}
            override fun onActivityPaused(a: android.app.Activity) {}
            override fun onActivityStopped(a: android.app.Activity) { if (--started <= 0) { started = 0; Prefs.profileLeftAt = System.currentTimeMillis() } }
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: android.os.Bundle) {}
            override fun onActivityDestroyed(a: android.app.Activity) {}
        })
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) ImageLoader.trim()
    }
}
