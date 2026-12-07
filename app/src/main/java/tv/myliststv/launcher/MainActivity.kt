package tv.myliststv.launcher

import tv.myliststv.launcher.screens.*
import tv.myliststv.launcher.services.*

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.ui.*

/** Asks ProfilesActivity (the "who is watching" screen) which profile to switch to. */
private const val PROFILE_REQUEST = 52

/**
 * The home screen. Plain Views only: a top bar with tabs, and one screen at a time below it.
 * Screens are rebuilt when selected, because their data comes from the cache and a screen left in memory costs RAM.
 */
class MainActivity : Activity() {

    /** The pages the top bar shows, in the owner's order (Settings > Arrange pages). Rebuilt if that changes. */
    private val tabs by lazy { shownPages() }
    private val pageSig by lazy { Pages.signature(tabs) }
    /** The pages to show: an upright phone has no Apps page (it has no apps to launch). */
    private fun shownPages() = Prefs.pages().filter { !(Phone.portrait(this) && it == "Apps") } + (if (Phone.portrait(this)) emptyList() else Prefs.pinnedApps.filter { packageManager.getLaunchIntentForPackage(it) != null }.map { PIN + it })
    /** The tab's own name: a page's, or a pinned app's (the name the owner gave it, else its own). */
    private fun tabName(t: String): String = if (t.startsWith(PIN)) t.removePrefix(PIN).let { pkg -> Prefs.appNames[pkg] ?: try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg } } else t
    private val backdropPages = setOf("Home", "Search", "Library")
    private val tabViews = ArrayList<TextView>()
    private lateinit var content: FrameLayout
    private lateinit var settingsBtn: View
    private lateinit var profileAvatar: TextView
    private lateinit var profileName: TextView
    private var current = -1
    private var screen: Any? = null
    private val handler = Handler(Looper.getMainLooper())
    private var pendingSelect: Runnable? = null
    private var ready = false
    private lateinit var bg: ImageView
    private lateinit var scrims: List<View>
    /** The glow over the backdrop: the room takes on the focused title's colours. */
    private lateinit var tint: View
    private lateinit var bellBtn: View
    private lateinit var side: LinearLayout
    private lateinit var clock: TextView
    private val clockTick = object : Runnable { override fun run() { clock.text = android.text.format.DateFormat.getTimeFormat(this@MainActivity).format(java.util.Date()); handler.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L) } }
    private lateinit var topBar: LinearLayout
    /** True while an app is being moved with the D-pad (hold OK on an app, Move). */
    private var moving = false
    /** Upright phone: the pages go in a bar along the upright edge (see Phone). */
    private val upright by lazy { Phone.portrait(this) }
    private val navStyle by lazy { if (upright) 0 else Prefs.navStyle }
    private lateinit var bottomBar: LinearLayout
    /** The upright phone's bar was set to stay hidden (Settings, Layout); [navHandle] brings it up. */
    private val hideNav by lazy { upright && Prefs.hideNav }
    private var navHandle: View? = null
    private var barInset = 0

    /** Shows or hides the phone's page bar, and the handle that brings it back is there while it is hidden. */
    private fun showBar(on: Boolean) {
        bottomBar.visibility = if (on) View.VISIBLE else View.GONE
        navHandle?.visibility = if (on) View.GONE else View.VISIBLE
    }
    private val accent = Prefs.accent
    private val sideWidth get() = Ui.dp(this, 200)
    private lateinit var bellBadge: TextView
    private var backdropUrl: String? = null

    private fun updateBell() { val n = Notices.list(this).size + Alerts.all().size; bellBadge.text = n.toString(); bellBadge.visibility = if (n > 0) View.VISIBLE else View.GONE }

    private fun updateProfile() {
        val p = Profiles.active(); profileName.text = p.name
        // The profile's picture when it has one; otherwise its first letter on the brand colour.
        val pic = tv.myliststv.launcher.ui.Avatars.drawable(p.avatar)
        profileAvatar.text = if (pic != null) "" else p.name.take(1).uppercase()
        profileAvatar.background = pic ?: Ui.rounded(this, Ui.BRAND_FILL, Ui.R_PILL)
    }

    /** Who is watching: the current profile at the top right; OK switches. */
    private var profileChipView: View? = null

    private fun profileChip(): View = Ui.hbox(this, if (navStyle != 0) 14 else 8).apply {
        profileChipView = this
        gravity = Gravity.CENTER_VERTICAL
        // In the side menu the picture lines up with the page icons below it: the same left edge and the same size as their square.
        setPadding(Ui.dp(this@MainActivity, if (navStyle != 0) 16 else 6), Ui.dp(this@MainActivity, if (navStyle != 0) 3 else 5), Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, if (navStyle != 0) 3 else 5))
        background = Ui.pillBg(this@MainActivity); isFocusable = true; isClickable = true
        profileAvatar = Ui.text(this@MainActivity, "", 14f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; background = Ui.rounded(this@MainActivity, Ui.BRAND_FILL, Ui.R_PILL) }
        profileName = Ui.text(this@MainActivity, "", 14f, Ui.TEXT, true, 1)
        val face = if (navStyle != 0) 34 else 30
        addView(profileAvatar, LinearLayout.LayoutParams(Ui.dp(this@MainActivity, face), Ui.dp(this@MainActivity, face)))
        addView(profileName, Ui.wrap())
        setOnClickListener { pickProfile() }
    }



    /** "Who's watching?": a whole screen of round avatars; the choice comes back to [onActivityResult]. */
    private fun pickProfile() = startActivityForResult(Intent(this, ProfilesActivity::class.java), PROFILE_REQUEST)

    private fun switchProfile(id: String, force: Boolean) {
        if (id == Profiles.activeId && !force) return
        Profiles.switchTo(this, id); updateProfile(); AddonStore.needsRefresh = false; AddonStore.load { dropPages(); select(0, force = true) }; Library.pull { }; SetupSync.pull { reloadAddons() }; Progress.pull { (screen as? BrowseScreen)?.refreshContinue() }
    }

    /** The bell: a panel down the right edge. New-episode alerts for your Library first, then the TV's own notifications when access is given. */
    private fun showNotices() {
        val c = this
        val panel = SidePanel(c)
        val list = Ui.vbox(c)
        val page = SidePanel.page(c)
        page.addView(SidePanel.header(c, "Notifications", R.drawable.ic_bell, Ui.button(c, "Clear all") { Alerts.clear(); Notices.dismissAll(); updateBell(); fill(list, panel) }))
        page.addView(android.widget.ScrollView(c).apply { addView(list); isVerticalScrollBarEnabled = false; clipToPadding = false }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = Ui.dp(c, 14) })
        panel.show(page)
        fill(list, panel)
    }

    private fun fill(list: LinearLayout, panel: SidePanel) {
        val c = this
        list.removeAllViews()
        val allowed = Notices.allowed(c)
        val own = Alerts.all(); val sys = if (allowed) Notices.list(c) else emptyList()
        fun card(pkg: String, app: String, time: Long, title: String, text: String, open: () -> Unit, clear: () -> Unit) {
            val row = Ui.hbox(c, 10).apply { gravity = Gravity.CENTER_VERTICAL }
            val body = Ui.vbox(c).apply {
                setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 12)); background = Ui.menuRowBg(c); isFocusable = true; isClickable = true
                setOnClickListener { open(); panel.dismiss() }
                val top = Ui.hbox(c, 8)
                top.addView(android.widget.ImageView(c).apply { try { setImageDrawable(if (pkg.isEmpty()) getDrawable(R.drawable.ic_launcher) else packageManager.getApplicationIcon(pkg)) } catch (_: Exception) { } }, LinearLayout.LayoutParams(Ui.dp(c, 18), Ui.dp(c, 18)))
                top.addView(Ui.text(c, app, 12f, Ui.DIM, false, 1), LinearLayout.LayoutParams(0, -2, 1f))
                if (time > 0) top.addView(Ui.text(c, android.text.format.DateFormat.format("HH:mm", time).toString(), 12f, Ui.DIM))
                addView(top); addView(Ui.text(c, title, 16f, Ui.TEXT, true, 1), Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
                if (text.isNotEmpty()) addView(Ui.text(c, text, 14f, Ui.TEXT2, false, 2))
            }
            row.addView(body, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(Ui.iconButton(c, R.drawable.ic_close, "Clear") { clear(); updateBell(); fill(list, panel) }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)))
            list.addView(row, Ui.matchWrap().apply { bottomMargin = Ui.dp(c, 10) })
        }
        own.forEach { a -> card("", "My Lists TV", 0L, a.title, a.text, { if (a.type == "sports") { Alerts.remove(a.id); updateBell(); go("Sports") } else openMeta(Library.all().firstOrNull { it.id == a.metaId } ?: Meta(a.metaId, a.type, a.title)) }, { Alerts.remove(a.id) }) }
        sys.forEach { n -> card(n.pkg, n.app, n.time, n.title, n.text, { try { n.open?.send() } catch (_: Exception) {}; Notices.dismiss(n.key) }, { Notices.dismiss(n.key) }) }
        if (own.isEmpty() && sys.isEmpty()) list.addView(Ui.text(c, if (allowed) "Nothing new. New episodes of series in your Library show up here." else "Nothing new yet.", 14f, Ui.DIM, false, 3))
        if (!allowed) list.addView(Ui.button(c, "Show the TV's own notifications too") {
            try { startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } catch (_: Exception) { Pop.toast(c, "This TV has no such setting. See Settings, Launcher setup, for the phone steps.", true) }
        }, Ui.wrap().apply { topMargin = Ui.dp(c, 8) })
    }

    private var backdropJob: Runnable? = null

    /** Shows [url] behind the screen after the focus has rested for a moment, so scrolling fast does not load every picture. A null leaves the current one. */
    private fun setBackdrop(url: String?) {
        if (upright) return   // nothing is highlighted on a touch screen: the pages stay black
        if (url == "") { clearBackdrop(); return }    // "" means no title: show the wallpaper, or nothing (never the last title's picture)
        if (url != null && url.startsWith("app:")) { appBackdrop(url.removePrefix("app:")); return }
        if (url == null || url == backdropUrl) return
        backdropJob?.let { handler.removeCallbacks(it) }
        backdropJob = Runnable { backdropUrl = url; ImageLoader.load(bg, url, Ui.dp(this, if (Prefs.lite()) 640 else 960), Ui.dp(this, if (Prefs.lite()) 360 else 540), fade = !Prefs.lite()) { ok -> if (ok) glowFromBackdrop() } }.also { handler.postDelayed(it, 250) }
    }

    /** Nothing is highlighted that has a picture: the wallpaper if there is one, else a plain page. */
    private fun clearBackdrop() {
        backdropJob?.let { handler.removeCallbacks(it) }
        if (Pictures.wallpaperFile(this).exists()) { idleBackdrop(); return }
        backdropUrl = null; bg.setImageDrawable(null); tint.background = null
    }

    /** An app is highlighted: the picture or colour the owner gave it (Change background), else the same as no title. */
    private fun appBackdrop(token: String) {
        backdropJob?.let { handler.removeCallbacks(it) }
        val comp = android.content.ComponentName.unflattenFromString(token)
        val pkg = comp?.packageName ?: token
        val pic = AppBackgrounds.picture(pkg)
        val color = AppBackgrounds.of(pkg)
        backdropUrl = null
        when {
            pic != null -> { bg.setImageBitmap(pic); glowFromBackdrop() }
            color != null -> { bg.setImageDrawable(android.graphics.drawable.ColorDrawable(color)); tint.background = null }
            comp != null -> { val t = tileBackdrop(comp); if (t != null) { bg.setImageBitmap(t); glowFromBackdrop() } else clearBackdrop() }   // no picture of the owner's: the app's own tile
            else -> clearBackdrop()
        }
    }

    /** The app's tile (its banner, else its icon on a plain page) as a picture to put behind the screen. */
    private fun tileBackdrop(c: android.content.ComponentName): android.graphics.Bitmap? {
        val (d, banner) = AppRepository.look(this, c)
        d ?: return null
        val w = 960; val h = 540
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val cv = android.graphics.Canvas(bmp)
        if (banner) {
            // fill the screen from the middle of the banner
            val dw = d.intrinsicWidth.coerceAtLeast(1); val dh = d.intrinsicHeight.coerceAtLeast(1)
            val k = maxOf(w / dw.toFloat(), h / dh.toFloat()); val nw = (dw * k).toInt(); val nh = (dh * k).toInt()
            d.setBounds((w - nw) / 2, (h - nh) / 2, (w + nw) / 2, (h + nh) / 2)
        } else {
            val s = 220
            d.setBounds((w - s) / 2, (h - s) / 2, (w + s) / 2, (h + s) / 2)
        }
        d.draw(cv)
        return bmp
    }

    /** Tints the room with the colour of the backdrop that just arrived. */
    private fun glowFromBackdrop() {
        val bmp = (bg.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return
        tint.background = Ui.glow(this, Ui.ambient(bmp))
        if (!Prefs.lite()) { tint.alpha = 0f; tint.animate().alpha(1f).setDuration(300).start() }
    }

    private fun showBackdrop(on: Boolean) {
        if (upright) {   // nothing is highlighted on a touch screen: black, or the wallpaper the owner picked
            val wall = Pictures.wallpaperFile(this).exists()
            val v = if (wall) View.VISIBLE else View.GONE
            bg.visibility = v; tint.visibility = View.VISIBLE; scrims.forEach { it.visibility = View.GONE }
            if (wall && bg.drawable == null) idleBackdrop()
            tint.background = if (wall) android.graphics.drawable.ColorDrawable(Ui.SCRIM_SLATE) else Ui.wash()   // dimmed so the text stays readable, or the same wash as a collection folder
            return
        }
        val wall = Pictures.wallpaperFile(this).exists()
        val v = if (on || wall) View.VISIBLE else View.GONE
        bg.visibility = v; tint.visibility = v; scrims.forEach { it.visibility = v }
        if (!on) { backdropJob?.let { handler.removeCallbacks(it) }; backdropUrl = null; bg.setImageDrawable(null) }
        if (wall && bg.drawable == null) idleBackdrop()
    }

    /** No title is highlighted: the owner's wallpaper, if they picked one. */
    private fun idleBackdrop() {
        backdropJob?.let { handler.removeCallbacks(it) }; backdropUrl = null; tint.background = null
        val f = Pictures.wallpaperFile(this).takeIf { it.exists() } ?: return
        Http.background {
            val bmp = try { android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.RGB_565 }) } catch (_: Throwable) { null }
            Http.post { if (bmp != null && backdropUrl == null) bg.setImageBitmap(bmp) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notices.onChange = bell
        // Layers, back to front: the focused title's backdrop, two dark fades for readability, the screen, then the tab bar.
        val root = FrameLayout(this).apply { setBackgroundColor(Ui.BG) }
        bg = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        scrims = listOf(
            View(this).apply { background = Ui.scrimLeft() },
            View(this).apply { background = Ui.scrimBottom() },
        )
        tint = View(this)
        root.addView(bg, FrameLayout.LayoutParams(-1, -1))
        root.addView(tint, FrameLayout.LayoutParams(-1, -1))
        root.addView(scrims[0], FrameLayout.LayoutParams(-1, -1))
        root.addView(scrims[1], FrameLayout.LayoutParams(-1, Ui.dp(this, 420), Gravity.BOTTOM))
        content = FrameLayout(this).apply { setPadding(0, Ui.dp(this@MainActivity, 64), 0, 0) }
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        topBar = Ui.hbox(this, 8).apply {
            if (upright) setPadding(Ui.dp(this@MainActivity, 10), Ui.dp(this@MainActivity, 6), Ui.dp(this@MainActivity, 10), Ui.dp(this@MainActivity, 4))
            else setPadding(Ui.dp(this@MainActivity, 40), Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 40), Ui.dp(this@MainActivity, 8))
            background = Ui.scrimTop()
        }
        side = Ui.vbox(this).apply {
            val p = Ui.dp(this@MainActivity, 10); setPadding(p, Ui.dp(this@MainActivity, 16), p, p)
            background = Ui.rounded(this@MainActivity, Ui.CARD, Ui.R_DIALOG)
            visibility = if (navStyle == 1) View.VISIBLE else View.GONE
        }
        bottomBar = Phone.bar(this)
        tabs.forEachIndexed { i, t ->
            val v = tabView(t)
            v.setOnFocusChangeListener { view, f ->
                (view as TextView).setTextColor(if (f || i == current) Ui.TEXT else Ui.DIM)
            }
            v.setOnClickListener { if (t.startsWith(PIN)) { openPinned(t); if (navStyle == 2) closeSide() } else { select(i, force = true); if (navStyle == 2) closeSide(); if (hideNav) showBar(false) } }
            if (t.startsWith(PIN)) v.setOnLongClickListener { Sheet.menu(this, tabName(t), "Pinned to the navigation bar", listOf("Remove from the navigation bar" to { Prefs.pinnedApps = Prefs.pinnedApps - t.removePrefix(PIN); recreate() })); true }
            tabViews += v
            if (upright) bottomBar.addView(v) else if (navStyle == 0) topBar.addView(v) else side.addView(v, LinearLayout.LayoutParams(-1, -2))
        }
        topBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        val icon = Ui.dp(this, 40)
        bellBadge = Ui.text(this, "", 11f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; background = Ui.rounded(this@MainActivity, Ui.BRAND_FILL, Ui.R_PILL); visibility = View.GONE; setPadding(Ui.dp(this@MainActivity, 5), 0, Ui.dp(this@MainActivity, 5), 0) }
        bellBtn = FrameLayout(this).apply {
            addView(Ui.iconButton(this@MainActivity, R.drawable.ic_bell, "Notifications") { showNotices() }, FrameLayout.LayoutParams(icon, icon))
            addView(bellBadge, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this@MainActivity, 16), Gravity.TOP or Gravity.END))
        }
        settingsBtn = Ui.iconButton(this, R.drawable.ic_settings, "Settings") { startActivity(Intent(this, SettingsActivity::class.java)) }
        if (navStyle == 0) topBar.addView(profileChip(), LinearLayout.LayoutParams(-2, icon).apply { rightMargin = Ui.dp(this@MainActivity, 8) })
        else side.addView(profileChip(), 0, LinearLayout.LayoutParams(-1, icon).apply { bottomMargin = Ui.dp(this@MainActivity, 10) })
        if (upright) bellBtn.visibility = View.GONE
        topBar.addView(bellBtn, LinearLayout.LayoutParams(icon, icon));  topBar.addView(settingsBtn, LinearLayout.LayoutParams(icon, icon))
        clock = Ui.text(this, "", 16f, Ui.TEXT2, true).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(this@MainActivity, 14), 0, 0, 0) }
        if (!upright) topBar.addView(clock, LinearLayout.LayoutParams(-2, icon))
        updateProfile()
        root.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        if (upright) { root.addView(bottomBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(Ui.dp(this@MainActivity, 12), 0, Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 10)) }); content.setPadding(0, Ui.dp(this, 52), 0, 0); content.viewTreeObserver.addOnGlobalLayoutListener { underBar(content) } }
        if (navStyle != 0) {
            root.addView(side, FrameLayout.LayoutParams(sideWidth, -1, Gravity.START).apply { setMargins(Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 12), 0, Ui.dp(this@MainActivity, 12)) })
            if (navStyle == 1) { content.setPadding(slimWidth - Ui.dp(this, 12), Ui.dp(this, 64), 0, 0); setSideOpen(false) }
        }
        if (hideNav) {
            val h = Ui.dp(this, 36)
            navHandle = FrameLayout(this).apply {
                contentDescription = "Show navigation bar"; isClickable = true
                addView(View(this@MainActivity).apply { background = Ui.rounded(this@MainActivity, Ui.TEXT2, Ui.R_PILL) }, FrameLayout.LayoutParams(Ui.dp(this@MainActivity, 44), Ui.dp(this@MainActivity, 5), Gravity.CENTER))
                setOnClickListener { showBar(true) }
            }
            root.addView(navHandle, FrameLayout.LayoutParams(Ui.dp(this, 120), h, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Ui.dp(this@MainActivity, 4) })
            showBar(false)
        }
        if (Phone.isPhone(this)) Phone.edgeToEdge(this)
        setContentView(root)
        if (Phone.isPhone(this)) Phone.fitBars(root, listOf(topBar, content), listOf(content)) { _, b -> if (upright) { barInset = b; barRoom = (if (hideNav) Ui.dp(this, 40) else Ui.dp(this, 84)) + b; (navHandle?.layoutParams as? FrameLayout.LayoutParams)?.let { it.bottomMargin = Ui.dp(this, 4) + b; navHandle?.requestLayout() }; (bottomBar.layoutParams as FrameLayout.LayoutParams).let { it.bottomMargin = Ui.dp(this, 10) + b; bottomBar.requestLayout() } } }
        // Moving along the tabs switches page; coming up from a page onto the tabs does not (OK does).
        root.viewTreeObserver.addOnGlobalFocusChangeListener { old, new ->
            val i = tabViews.indexOf(new)
            if (navStyle == 1) { val inSide = new != null && isIn(new, side); if (inSide != sideOpen) setSideOpen(inSide) else refreshRailTint() }
            if (navStyle != 0 && i >= 0) tabViews.forEachIndexed { k, v -> v.isSelected = k == i }   // the highlight follows the focus at once, no trail
            if (navStyle == 1) refreshRailTint()
            if (i >= 0 && old != null && old in tabViews && !tabs[i].startsWith(PIN)) { pendingSelect?.let { handler.removeCallbacks(it) }; pendingSelect = Runnable { select(i) }.also { handler.postDelayed(it, 140) } }   // a pinned app opens with OK, never by passing over it
        }
        content.addView(Ui.text(this, "Loading…", 16f, Ui.DIM).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
        val safe = CrashGuard.safeMode(this)
        val start = { ready = true; select(0, force = true); tabViews[0].requestFocus(); afterStart(safe); if (!safe) syncAccount(); intent.getStringExtra("go")?.let { go(it) } }
        if (safe) start() else AddonStore.load { start() }
        handler.postDelayed({ CrashGuard.clear(this) }, 30_000)
    }

    /** Safe mode, first-run welcome, or the "who is watching" question, whichever applies. */
    private fun afterStart(safe: Boolean) {
        // A phone asks once, up front, whether the app may post new-episode notifications.
        if (Phone.isPhone(this) && !Prefs.askedNotes) { Prefs.askedNotes = true; tv.myliststv.launcher.services.PhonePermissions.ask(this) }
        if (safe) Sheet.message(this, "Safe mode", "My Lists TV stopped several times in a row, so addons are off for this start.",
            Sheet.Act("Start normally", true) { CrashGuard.clear(this); recreate() },
            Sheet.Act("Reset addons and caches") { AddonStore.reset(); Http.clear(); ImageLoader.clearDisk(); CrashGuard.clear(this); recreate() }, cancelable = false)
        else if (AddonStore.locked()) Sheet.message(this, "Your addons are locked",
            "This box can no longer open its saved addon list (Android lost the key that protects it), so it is showing the default catalogs. Your list is kept as it was: restore a backup, or sign in again, to bring it back.")
        else if (!Prefs.setupDone && Phone.isPhone(this)) Prefs.setupDone = true   // a phone has no Home app or Home button to set up
        else if (!Prefs.setupDone) welcome()
        else if (Profiles.all().size > 1 && !Profiles.askedThisRun) {
            Profiles.askedThisRun = true
            pickProfile()
        }
        Profiles.askedThisRun = true
    }

    /** First run: the setup screens (Home app, Home button, notifications, addons), each one skippable. */
    private fun welcome() = startActivity(Intent(this, SetupActivity::class.java))

    private var sideOpen = true
    private val slimWidth get() = Ui.dp(this, 72)

    /** Up and down room round each name in the side bar: tighter when there are many pages, so all of them fit on the screen. */
    private fun railPad() = if (tabs.size > 7) 6 else 12

    /** Side bar (always there): a slim strip of icons that opens into the labelled panel while the focus is on it. */
    private fun setSideOpen(open: Boolean) {
        if (navStyle != 1 || !::side.isInitialized) return
        sideOpen = open
        side.layoutParams = (side.layoutParams as FrameLayout.LayoutParams).apply { width = if (open) sideWidth else slimWidth }
        side.background = if (open) Ui.rounded(this, Ui.CARD, Ui.R_DIALOG) else android.graphics.drawable.ColorDrawable(Ui.CLEAR)
        sideItems().forEach { it.showLabel(open, Ui.dp(this, 14)) }
        if (::profileName.isInitialized) profileName.visibility = if (open) View.VISIBLE else View.GONE
        // Slim: no pills, just the icons; the one that is focused gets a ring. Open: the names, and the open page outlined.
        sideItems().forEach {
            it.background = Ui.menuRowBg(this, selectedToo = open)
            it.setPadding(Ui.dp(this, if (open) 16 else 18), Ui.dp(this, railPad()), Ui.dp(this, 16), Ui.dp(this, railPad()))
        }
        profileChipView?.apply {
            background = Ui.menuRowBg(this@MainActivity, normal = if (open) Ui.FILL else Ui.CLEAR)
            (this as LinearLayout).gravity = Gravity.CENTER_VERTICAL
            // The same left edge as the page icons below it, open or slim (they use 16 open and 18 slim), so the picture sits right above them.
            setPadding(Ui.dp(this@MainActivity, if (open) 16 else 18), Ui.dp(this@MainActivity, 3), Ui.dp(this@MainActivity, if (open) 16 else 0), Ui.dp(this@MainActivity, 3))
        }
        refreshRailTint()
    }

    /** While the strip is slim only the icons show: the open page's is blue, the others dim. */
    private fun refreshRailTint() {
        if (navStyle != 1 || sideOpen) return
        tabViews.forEach { it.compoundDrawableTintList = android.content.res.ColorStateList.valueOf(if (it.isSelected) Ui.BRAND else Ui.DIM) }
    }

    private fun sideItems(): List<TabText> = tabViews.map { it as TabText }

    /** The icon of each page, by its name (not by its place in the list, which changes when a page is added or removed). */
    private val tabIcons = mapOf("Home" to R.drawable.ic_home, "Live TV" to R.drawable.ic_live, "Sports" to R.drawable.ic_sports, "Search" to R.drawable.ic_search, "Library" to R.drawable.ic_bookmark, "Apps" to R.drawable.ic_apps, "Media" to R.drawable.ic_media)
    private fun iconOf(page: String) = tabIcons[page] ?: if (page.startsWith(PIN)) R.drawable.ic_apps else R.drawable.ic_home

    private fun tabView(t: String) = TabText(this).apply {
        text = tabName(t); label = tabName(t); Ui.size(this, if (navStyle != 0) 20f else 15f); typeface = android.graphics.Typeface.DEFAULT_BOLD
        val v = if (navStyle != 0) railPad() else 8
        val h = if (navStyle == 0 && tabs.size > 8) 9 else 16   // nine pages in the top bar need tighter tabs to leave room for the bell, settings and clock
        setPadding(Ui.dp(this@MainActivity, h), Ui.dp(this@MainActivity, v), Ui.dp(this@MainActivity, h), Ui.dp(this@MainActivity, v))
        background = if (navStyle != 0) Ui.menuRowBg(this@MainActivity) else Ui.pillBg(this@MainActivity, Ui.CLEAR); isFocusable = true; isClickable = true
        // The side bar shows an icon before each name, on a small rounded square, in the same colour as the name.
        if (navStyle != 0) {
            val d = getDrawable(iconOf(t))!!.mutate(); val s = Ui.dp(this@MainActivity, 34); val inset = Ui.dp(this@MainActivity, 7)
            val tile = android.graphics.drawable.LayerDrawable(arrayOf(Ui.rounded(this@MainActivity, Ui.FILL, Ui.R_TILE), d)).apply { setLayerInset(1, inset, inset, inset, inset); setBounds(0, 0, s, s) }
            setCompoundDrawables(tile, null, null, null); compoundDrawablePadding = Ui.dp(this@MainActivity, 14); gravity = Gravity.CENTER_VERTICAL
        }
        if (upright) Phone.styleTab(this@MainActivity, this, iconOf(t))
        setTextColor(Ui.DIM)
    }

    /** Home and Search stay built for a few minutes, so going back to one is not a reload and keeps its place and its focus. */
    private class Kept(val screen: Any, val view: View, val at: Long)
    private val pages = HashMap<Int, Kept>()
    private val PAGE_KEEP_MS = 5 * 60_000L
    /** What a pinned app's tab is called in [tabs], before the package. */
    private val PIN = "app:"

    /** What the pages show changed (addons, profile, settings): none of the built pages is right any more. */
    private fun dropPages() = pages.clear()

    /** A pinned app's tab: open the app. */
    private fun openPinned(t: String) {
        val pkg = t.removePrefix(PIN)
        try { startActivity(packageManager.getLaunchIntentForPackage(pkg)!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { Pop.toast(this, "Could not open " + tabName(t)) }
    }

    private fun select(i: Int, force: Boolean = false) {
        if (!ready || tabs[i].startsWith(PIN)) return
        if (i == current && !force) return
        if (force) pages.remove(i)
        current = i
        tabViews.forEachIndexed { idx, v -> v.isSelected = (navStyle != 0 || upright) && idx == i; if (!v.isFocused || upright) v.setTextColor(if (idx == i) (if (upright) Ui.BRAND else Ui.TEXT) else Ui.DIM) }
        refreshRailTint()
        (screen as? SearchScreen)?.stop()
        (screen as? LiveScreen)?.stop()
        (screen as? SportsScreen)?.stop()
        (screen as? DownloadsScreen)?.stop()
        content.removeAllViews()
        screen = null
        showBackdrop(tabs[i] in backdropPages)
        val kept = pages[i]
        if (kept != null && System.currentTimeMillis() - kept.at < PAGE_KEEP_MS) {
            screen = kept.screen; content.addView(kept.view)
            (kept.screen as? BrowseScreen)?.refreshContinue()   // only what changed while you were away
            return
        }
        fun keep(s: Any, v: View) {
            pages[i] = Kept(s, v, System.currentTimeMillis())
            // Only the four newest pages stay built (a small box has little memory to spare).
            while (pages.size > 4) pages.minByOrNull { it.value.at }?.let { pages.remove(it.key) }
        }
        when (tabs[i]) {
            "Home" -> {
                val s = BrowseScreen(this, withContinue = true, withApps = true,
                    onMeta = ::openMeta, onResume = ::resumeEntry, onApp = ::launch, onAppMenu = ::appMenu, onBackdrop = ::setBackdrop, onFolder = ::openFolder)
                screen = s; content.addView(s.view); s.start(); keep(s, s.view)
            }
            "Sports" -> { val s = SportsScreen(this); screen = s; content.addView(s.view); s.start() }
            "Live TV" -> { val s = LiveScreen(this); screen = s; content.addView(s.view); s.start() }
            "Search" -> { val s = SearchScreen(this, ::openMeta, ::setBackdrop); screen = s; content.addView(s.view); s.start(); keep(s, s.view) }
            "Library" -> { val s = LibraryScreen(this, ::openMeta, ::setBackdrop); screen = s; content.addView(s.view); s.start() }
            "Apps" -> { val s = AppsScreen(this, ::launch, ::appMenu); screen = s; content.addView(s.view); s.start() }
            "Media" -> { val s = DownloadsScreen(this); screen = s; content.addView(s.view); s.start() }
        }
    }

    private var lastHome = 0L
    private var lastSync = 0L

    private fun reloadAddons() { AddonStore.needsRefresh = false; AddonStore.load { dropPages(); select(current.coerceAtLeast(0), force = true) } }

    /** Where a mapped remote button sends the launcher. */
    private fun go(where: String) {
        val tab = tabs.indexOfFirst { it.equals(where, true) }   // a page the owner hid is simply not there
        when {
            tab >= 0 -> { select(tab); tabViews[tab].requestFocus() }
            where == "settings" -> startActivity(Intent(this, SettingsActivity::class.java))
            where == "profiles" -> pickProfile()
        }
    }

    private fun openFolder(f: Collections.Folder) { Collections.opened = f; startActivity(Intent(this, tv.myliststv.launcher.screens.CollectionActivity::class.java)) }

    private fun openMeta(m: Meta) {
        startActivity(Intent(this, DetailsActivity::class.java).putExtra("meta", Json.metaToJson(m)))
    }

    private fun resumeEntry(e: WatchStore.Entry) {
        if (e.metaId.startsWith("file:")) { FilesPlay.resume(this, e); return }   // a video from Files: no title page, just play it
        val m = Meta(e.metaId, e.type, e.name, e.poster, e.background)
        startActivity(Intent(this, DetailsActivity::class.java).putExtra("meta", Json.metaToJson(m)).putExtra("play", e.videoId))
    }

    private fun launch(a: AppEntry) {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            component = a.component
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            addCategory(if (a.sideloaded) Intent.CATEGORY_LAUNCHER else Intent.CATEGORY_LEANBACK_LAUNCHER)
        }
        try { startActivity(intent) } catch (e: Exception) { Pop.toast(this, "Could not open ${a.label}") }
    }

    private fun appMenu(a: AppEntry) {
        val pkg = a.component.packageName
        val system = { intent: Intent -> try { startActivity(intent) } catch (e: Exception) { Pop.toast(this, "Not available on this device") } }
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (tabs.getOrNull(current) == "Home") {
            items += "Move" to { moving = true; Pop.toast(this, "Move it with Left and Right, then press OK", true) }
            items += "Hide from Home" to { Prefs.appHidden = Prefs.appHidden + pkg; if ((screen as? BrowseScreen)?.hideApp(pkg) != true) select(current, force = true) }
        }
        if (!upright) { val pinned = pkg in Prefs.pinnedApps; items += (if (pinned) "Remove from the navigation bar" else "Pin to the navigation bar") to { Prefs.pinnedApps = if (pinned) Prefs.pinnedApps - pkg else Prefs.pinnedApps + pkg; recreate() } }
        items += "Rename" to { Sheet.ask(this, "Rename app", "Name", "Save", "Leave it empty to use the app's own name.", initial = a.label) { Prefs.setAppName(pkg, it); select(current, force = true) } }
        items += "Change icon" to { iconMenu(a) }
        items += "Change background" to {
            val f = AppBackgrounds.file(this, pkg); val redraw = { dropPages(); select(current, force = true) }
            AppBackgrounds.menu(this, a.label, pkg, listOf(
                "Choose a picture" to { pictures.pick { uri -> Http.background { val ok = Pictures.save(this, uri, f, 480, 270, png = false); Http.post { if (ok) redraw() else Pop.toast(this, "That file is not a picture this TV can read.", true) } } } },
                "Send from my phone" to { PhonePicture.receive(this, "Send a background for ${a.label}", f, 480, 270, false, redraw) },
            ), redraw)
        }
        items += "App info" to { system(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }
        items += "Uninstall" to { system(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))) }
        Sheet.menu(this, a.label, "Installed app", items)
    }

    private val pictures = PicturePicker(this, 42)
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == FilesScreen.REQ) (screen as? DownloadsScreen)?.onPermission()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data); pictures.result(requestCode, resultCode, data)
        if (requestCode == PROFILE_REQUEST && resultCode == RESULT_OK) data?.getStringExtra("id")?.let { switchProfile(it, data.getBooleanExtra("force", false)) }
    }

    /** A picture of the owner's own for one app (an icon pack changes them all, in Settings). */
    private fun iconMenu(a: AppEntry) {
        val file = Pictures.iconFile(this, a.component.packageName)
        val redraw = { dropPages(); select(current, force = true) }
        val items = ArrayList<Pair<String, () -> Unit>>()
        items += "Choose a picture" to { pictures.pick { uri ->
            Http.background { val ok = Pictures.save(this, uri, file, 480, 270, png = true); Http.post { if (ok) redraw() else Pop.toast(this, "That file is not a picture this TV can read.", true) } }
        } }
        items += "Send from my phone" to { PhonePicture.receive(this, "Send an icon for ${a.label}", file, 480, 270, true, redraw) }
        if (file.exists()) items += "Back to the usual icon" to { file.delete(); redraw() }
        Sheet.menu(this, "Icon for ${a.label}", "Pick any picture on the TV. Square ones look best; wide ones fill the whole card.", items)
    }

    private var seenEpoch = Prefs.epoch
    private var seenLink = Prefs.accountLink

    override fun onPause() { handler.removeCallbacks(clockTick); Recs.unlisten(recDot); (screen as? LiveScreen)?.pause(); (screen as? SportsScreen)?.pause(); super.onPause() }

    /** Pulls what the account holds (Library, addons, Continue Watching, Airing Next) at most every five minutes; also right after the first load, which onResume cannot do as the pages are not ready yet. */
    private fun syncAccount() {
        val t = System.currentTimeMillis()
        if (t - lastSync <= 5 * 60_000L) return
        lastSync = t
        Http.background { RecStatus.publish() }   // tells the account what this box has scheduled, for the viewer's other devices
        Library.pull { if (tabs.getOrNull(current) == "Library") select(current, force = true) }
        SetupSync.pull { reloadAddons() }
        Progress.pull { (screen as? BrowseScreen)?.refreshContinue() }
        NuvioSync.pull { summary -> Http.post { (screen as? BrowseScreen)?.refreshContinue(); (screen as? BrowseScreen)?.refreshChecks(); if (summary.contains("add-on") || summary.contains("Home rows")) reloadAddons() else if (tabs.getOrNull(current) == "Library") select(current, force = true) } }
        StremioSync.pull { summary -> Http.post { (screen as? BrowseScreen)?.refreshContinue(); (screen as? BrowseScreen)?.refreshChecks(); if (summary.contains("add-on")) reloadAddons() else if (tabs.getOrNull(current) == "Library") select(current, force = true) } }
        TrackingSync.pull { (screen as? BrowseScreen)?.refreshContinue(); (screen as? BrowseScreen)?.refreshChecks(); if (tabs.getOrNull(current) == "Library") select(current, force = true) }
        AccountWatched.pull { (screen as? BrowseScreen)?.refreshChecks(); if (tabs.getOrNull(current) in setOf("Library", "Apps")) select(current, force = true) }
    }

    /** How far the page's lists must stop short of the screen's bottom edge for their last row to clear the floating bar. */
    private var barRoom = 0

    /** The page's scrolling lists run behind the floating bar (seen round it) and end with room to clear it: a bottom padding they do not clip to. */
    private fun underBar(v: View) {
        val room = if (barRoom > 0) barRoom else Ui.dp(this, if (hideNav) 40 else 84)
        val vertical = (v is androidx.recyclerview.widget.RecyclerView && (v.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager)?.orientation == androidx.recyclerview.widget.RecyclerView.VERTICAL) || v is android.widget.ScrollView || v is androidx.core.widget.NestedScrollView
        if (vertical) {
            val had = v.getTag(R.id.tag_under_bar) as? Int ?: 0
            if (had != room) { v.clipToPadding = false; v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingBottom + room - had); v.setTag(R.id.tag_under_bar, room) }
        } else if (v is android.view.ViewGroup && v !is androidx.recyclerview.widget.RecyclerView) for (i in 0 until v.childCount) underBar(v.getChildAt(i))
    }

    private val bell: () -> Unit = { handler.post { if (::bellBadge.isInitialized) updateBell() } }

    /** A red dot on the Media tab while something is recording. */
    private val recDot: () -> Unit = {
        val on = Recs.all().any { it.state == Rec.RECORDING }
        tabViews.forEach { t -> if ((t as? TabText)?.label == "Media" && t.text.isNotEmpty()) t.text = if (on) RecordSheet.dotted("Media") else "Media" }
    }

    override fun onResume() {
        Recs.unlisten(recDot); Recs.listen(recDot); recDot()
        if (::clock.isInitialized) { handler.removeCallbacks(clockTick); clockTick.run() }
        super.onResume()
        if (Profiles.askWho) { Profiles.askWho = false; pickProfile() }   // left for a while: the next person chooses who they are
        (screen as? LiveScreen)?.resume(); (screen as? SportsScreen)?.resume()
        if ((if (upright) 0 else Prefs.navStyle) != navStyle || Prefs.accent != accent || (upright && Prefs.hideNav) != hideNav) { recreate(); return }
        // Just signed in or out (in Settings or the setup screens): pull the account now, not at the next five-minute sync.
        if (Prefs.accountLink != seenLink) { seenLink = Prefs.accountLink; lastSync = 0L }
        if (ready) {
            Alerts.check { if (::bellBadge.isInitialized) updateBell() }
            if (SportsFollow.fireReminders() && ::bellBadge.isInitialized) updateBell()
            syncAccount()
        }
        if (Pages.signature(shownPages()) != pageSig) { recreate(); return }   // the owner hid or moved a page
        if (::bellBadge.isInitialized) updateBell()
        if (::profileName.isInitialized) updateProfile()
        if (Prefs.epoch != seenEpoch) { seenEpoch = Prefs.epoch; dropPages(); bg.setImageDrawable(null); backdropUrl = null; if (ready && current >= 0) select(current, force = true) }
        if (AddonStore.needsRefresh) { AddonStore.needsRefresh = false; AddonStore.load { dropPages(); select(current.coerceAtLeast(0), force = true) } }
        (screen as? BrowseScreen)?.refreshContinue()
        // Back from a details page: nothing is focused now, so put the focus where it was (otherwise Down lands on whatever sits under the pointer).
        // A finger has no focus to put back, and asking for one would scroll the page to its first row: the page stays where it was.
        if (!Phone.isPhone(this)) content.post { if (ready && currentFocus == null) { if ((screen as? BrowseScreen)?.restoreFocus() != true) tabViews.getOrNull(current)?.requestFocus() } }
    }

    private var pendingHome: Runnable? = null
    private var lastHomeSeen = 0L

    /** One of the Home button's jobs: to the top of Home, to another page, or any job the button mapper can do. */
    private fun runHome(action: String) {
        when (action) {
            "home" -> { val h = tabs.indexOf("Home"); if (current != h) select(h); tabViews[h].requestFocus() }
            "library", "apps", "search", "files", "settings", "profiles" -> go(action)
            else -> ButtonMap.run(this, action)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            // Home goes to the Home page; pressing it twice quickly asks who is watching.
            val t = System.currentTimeMillis()
            // One press can arrive twice (from the system and from the fallback service); anything this close is the same press.
            if (t - lastHomeSeen < 300) return
            lastHomeSeen = t
            val double = ButtonMap.homeAction("double")
            if (double != null && t - lastHome < 700) { lastHome = 0; pendingHome?.let { handler.removeCallbacks(it) }; pendingHome = null; runHome(double); return }
            lastHome = t
            val single = ButtonMap.homeAction("single") ?: "home"
            // Going Home is harmless to repeat, so it happens at once. Any other job waits to see whether a second press makes it a double press.
            if (single == "home" || double == null) runHome(single)
            else Runnable { pendingHome = null; runHome(single) }.also { pendingHome = it; handler.postDelayed(it, 700) }
        }
        intent.getStringExtra("go")?.let { go(it) }
    }

    @Deprecated("Back walks toward the top; the launcher itself never closes.")
    override fun onBackPressed() {
        if ((screen as? DownloadsScreen)?.back() == true) return   // up one folder first
        val f = currentFocus
        val inBar = f != null && (f.parent === tabViews[0].parent)
        if (inBar || current < 0) return   // On the tab bar, Back does nothing: this is the home screen.
        val strip = f?.parent as? androidx.recyclerview.widget.RecyclerView
        val pos = if (f != null) strip?.getChildAdapterPosition(f) ?: -1 else -1
        // Not on the first tile: go to the first tile of this row (or of this grid).
        if (strip != null && pos > 0) { focusItem(strip, 0); return }
        // On the first tile of a row: go to the first tile of the page, unless this already is it.
        var list: View? = strip?.parent as? View
        while (list != null && list !is RowsList) list = list.parent as? View
        if (list is RowsList) {
            val first = list.findViewHolderForAdapterPosition(0)?.itemView as? RowView
            if (first == null || strip !== first.strip) {
                list.scrollToPosition(0)
                afterLayout(list) { (list.findViewHolderForAdapterPosition(0)?.itemView as? RowView)?.strip?.let { focusItem(it, 0) } }
                return
            }
        }
        tabViews[current.coerceIn(0, tabViews.size - 1)].requestFocus()
    }

    /** Scrolls [rv] to [pos] and puts the focus on that item once it exists. */
    private fun focusItem(rv: androidx.recyclerview.widget.RecyclerView, pos: Int) {
        rv.setTag(R.id.tag_row_pos, pos)
        rv.scrollToPosition(pos)
        afterLayout(rv) { rv.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus() }
    }

    /** Runs [then] after [rv]'s next layout, when the item it scrolled to exists. */
    private fun afterLayout(rv: androidx.recyclerview.widget.RecyclerView, then: () -> Unit) {
        rv.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View?, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) { rv.removeOnLayoutChangeListener(this); rv.post(then) }
        })
        rv.requestLayout()
    }

    /** Side bars: Left from the left edge of a page goes to the side bar (and opens it when hidden); Right, or Back, closes a hidden one. While moving an app, Left and Right move it. */
    /** Mapped buttons inside the launcher: the Only-in-My-Lists-TV rules, plus the Everywhere ones while the fallback service is not there to catch them. */
    private val launcherKeys = ButtonGestures({ ButtonMap.rules().filter { ButtonMap.active(it) && (it.scope == "launcher" || (it.scope == "all" && !HomeSetup.fallbackOn(this))) } }) { ButtonMap.run(this, it) }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (launcherKeys.onKey(e)) return true
        if (e.action == KeyEvent.ACTION_DOWN) {
            val f = currentFocus
            if (moving && f != null && moveApp(e, f)) return true
            // Up from a page onto the top bar lands on the tab you are on, not on whichever tab lies above the card.
            if (navStyle == 0 && e.keyCode == KeyEvent.KEYCODE_DPAD_UP && f != null && isInContent(f) && ready) {
                val up = f.focusSearch(View.FOCUS_UP)
                if (up != null && isIn(up, topBar)) { tabViews[current.coerceIn(0, tabViews.size - 1)].requestFocus(); return true }
            }
            // Down from the top bar's pages goes to the first row's remembered card, as Up and Down do between rows.
            if (navStyle == 0 && e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && f != null && f in tabViews && ready && ((screen as? BrowseScreen)?.enter() == true || (screen as? LiveScreen)?.enter() == true || (screen as? SportsScreen)?.enter() == true || (screen as? DownloadsScreen)?.enter() == true)) return true
            // With a side bar, Up from the top row goes to the bell, search and settings at the top right (the one nearest across), not into the side bar.
            if (navStyle != 0 && e.keyCode == KeyEvent.KEYCODE_DPAD_UP && f != null && isInContent(f) && ready) {
                val up = f.focusSearch(View.FOCUS_UP)
                if (up != null && !isInContent(up)) { nearestTopIcon(f).requestFocus(); return true }
            }
            if (navStyle != 0 && f != null) {
                if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    if (isInContent(f) && atLeftEdge(f)) { openSide(); return true }
                    // In the top bar, Left stops at its first button instead of dropping into a row or opening the side bar.
                    if (isIn(f, topBar) && f.focusSearch(View.FOCUS_LEFT).let { it == null || !isIn(it, topBar) }) return true
                }
                if (navStyle == 2 && side.visibility == View.VISIBLE && (e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || e.keyCode == KeyEvent.KEYCODE_BACK)) { closeSide(); return true }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    /** Of the three buttons at the top right, the one whose middle is nearest across to [from]. */
    private fun nearestTopIcon(from: View): View {
        fun midX(v: View): Int { val p = IntArray(2); v.getLocationOnScreen(p); return p[0] + v.width / 2 }
        val x = midX(from)
        return listOf((bellBtn as ViewGroup).getChildAt(0), settingsBtn).minByOrNull { Math.abs(midX(it) - x) }!!
    }

    private fun isIn(v: View, container: View): Boolean { var p: android.view.ViewParent? = v.parent; while (p != null) { if (p === container) return true; p = p.parent }; return false }
    private fun isInContent(v: View) = isIn(v, content)

    /** Is this card the first one in its strip, or in the first column of its grid? */
    private fun atLeftEdge(f: View): Boolean {
        val rv = f.parent as? androidx.recyclerview.widget.RecyclerView ?: return false
        val pos = rv.getChildAdapterPosition(f)
        return when (val lm = rv.layoutManager) { is androidx.recyclerview.widget.GridLayoutManager -> pos % lm.spanCount == 0; else -> pos == 0 }
    }

    private fun openSide() { side.visibility = View.VISIBLE; tabViews[current.coerceIn(0, tabViews.size - 1)].requestFocus() }
    private fun closeSide() { side.visibility = View.GONE; content.requestFocus() }

    /** Moving an app: Left and Right swap it with its neighbour and save the order; OK or Back puts it down. Returns true when the key was used. */
    private fun moveApp(e: KeyEvent, f: View): Boolean {
        val rv = f.parent as? androidx.recyclerview.widget.RecyclerView
        val adapter = rv?.adapter as? CardAdapter
        if (rv == null || adapter == null) { moving = false; return false }
        val pos = rv.getChildAdapterPosition(f)
        return when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val to = pos + if (e.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (to in 0 until (rv.adapter?.itemCount ?: 0)) {
                    adapter.move(pos, to)
                    Prefs.appOrder = adapter.payloads().mapNotNull { (it as? AppEntry)?.component?.packageName }
                    rv.post { rv.findViewHolderForAdapterPosition(to)?.itemView?.requestFocus() }
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK -> { moving = false; Pop.toast(this, "Placed"); true }
            else -> { moving = false; false }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_SEARCH) { go("search"); return true }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        (screen as? SearchScreen)?.stop(); (screen as? LiveScreen)?.stop(); (screen as? SportsScreen)?.stop(); (screen as? DownloadsScreen)?.stop()
        if (Notices.onChange === bell) Notices.onChange = null   // a rebuilt Home has already put its own in
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= TRIM_MEMORY_UI_HIDDEN) ImageLoader.trim() }
}

/** A tab label whose icon follows the text colour. */
private class TabText(c: android.content.Context) : TextView(c) {
    var label = ""
    /** The side bar is a slim strip of icons until it opens; then each icon gets its name. */
    fun showLabel(on: Boolean, gap: Int) { text = if (on) label else ""; compoundDrawablePadding = if (on) gap else 0; gravity = if (on) Gravity.CENTER_VERTICAL else Gravity.CENTER }
    override fun setTextColor(color: Int) { super.setTextColor(color); compoundDrawableTintList = android.content.res.ColorStateList.valueOf(color) }
}
