package tv.myliststv.launcher.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import tv.myliststv.launcher.data.Prefs
import tv.myliststv.launcher.data.ProfileCopy
import tv.myliststv.launcher.data.Profiles
import tv.myliststv.launcher.ui.Avatars
import tv.myliststv.launcher.ui.Phone
import tv.myliststv.launcher.ui.Ui

/**
 * A whole screen for making a profile (or changing one): a big preview that follows what you pick, the name, a kids switch,
 * and every picture to choose from, grouped, with the focused one named. Create works even with no name typed (the picture's
 * name is used), and "Surprise me" picks a picture for you. Replaces the small pop-up the old Add profile used.
 */
class ProfileEditActivity : Activity() {
    companion object {
        const val EXTRA_ID = "id"        // present: change this profile; absent: make a new one
        const val EXTRA_KIDS = "kids"    // a new profile starts as a kids profile
    }

    private var editing: Profiles.P? = null
    private var chosen = Avatars.all.first().id
    private var kids = false
    private var group: String? = null
    private var armed = false   // Remove profile has been pressed once

    private lateinit var preview: ImageView
    private lateinit var nameField: EditText
    private lateinit var kidsBtn: TextView
    private lateinit var heading: TextView
    private lateinit var focusedName: TextView
    private lateinit var chips: LinearLayout
    private lateinit var grid: LinearLayout
    private val checks = HashMap<String, View>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        editing = intent.getStringExtra(EXTRA_ID)?.let { id -> Profiles.all().firstOrNull { it.id == id } }
        kids = editing?.kids ?: intent.getBooleanExtra(EXTRA_KIDS, false)
        chosen = editing?.avatar?.takeIf { Avatars.byId(it) != null } ?: Avatars.pick(System.currentTimeMillis().toInt()).id

        val root = FrameLayout(c).apply { setBackgroundColor(Ui.BG) }
        root.addView(View(c).apply { background = Ui.wash() }, FrameLayout.LayoutParams(-1, -1))
        if (Phone.portrait(c)) {
            // Upright on a phone: the preview, name and buttons, then the pictures below them, all in one page that scrolls.
            val page = Ui.vbox(c).apply { setPadding(Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 16), Ui.dp(c, 24)) }
            page.addView(Ui.hbox(c, 8).apply { gravity = Gravity.CENTER_VERTICAL; addView(Ui.iconButton(c, tv.myliststv.launcher.R.drawable.ic_back, "Back") { finish() }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40))) }, Ui.matchWrap())
            page.addView(left(), Ui.matchWrap())
            page.addView(right(), Ui.matchWrap().apply { topMargin = Ui.dp(c, 20) })
            val scroll = ScrollView(c).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(page) }
            root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        } else {
            val page = Ui.hbox(c, 40).apply { setPadding(Ui.dp(c, 56), Ui.dp(c, 24), Ui.dp(c, 56), Ui.dp(c, 16)); gravity = Gravity.TOP }
            page.addView(ScrollView(c).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(left()) }, LinearLayout.LayoutParams(Ui.dp(c, 300), -1))   // the buttons can be taller than the screen: this column scrolls
            page.addView(right(), LinearLayout.LayoutParams(0, -1, 1f))
            root.addView(page, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(root)

        nameField.setText(editing?.name ?: ""); nameField.setSelection(nameField.text.length)
        showPicture(); showGroup(null)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        // The picture grid is where people start: focus the chosen one, so OK and Create are a short way off.
        checks[chosen]?.let { (it.parent as View).requestFocus() }
    }

    private fun left(): View {
        val c = this
        val col = Ui.vbox(c).apply { gravity = Gravity.CENTER_HORIZONTAL; clipChildren = false }
        heading = Ui.text(c, if (editing == null) "Create profile" else "Edit profile", 30f, Ui.TEXT, true)
        col.addView(heading, Ui.wrap().apply { gravity = Gravity.START; bottomMargin = Ui.dp(c, 12) })
        preview = ImageView(c).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        col.addView(preview, LinearLayout.LayoutParams(Ui.dp(c, 116), Ui.dp(c, 116)))
        focusedName = Ui.text(c, " ", 16f, Ui.DIM, true).apply { gravity = Gravity.CENTER }
        col.addView(focusedName, Ui.wrap().apply { topMargin = Ui.dp(c, 6); bottomMargin = Ui.dp(c, 10) })

        nameField = EditText(c).apply {
            hint = "Name"; setHintTextColor(Ui.DIM); setTextColor(Ui.TEXT); setSingleLine(true); Ui.size(this, 16f); gravity = Gravity.CENTER
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(Ui.dp(c, 16), Ui.dp(c, 12), Ui.dp(c, 16), Ui.dp(c, 12))
            background = Ui.rounded(c, Ui.BG, Ui.R_CARD, Ui.FILL_STRONG); foreground = Ui.focusBg(c, Ui.R_CARD, Ui.CLEAR)
            setOnEditorActionListener { v, id, _ -> if (id == EditorInfo.IME_ACTION_DONE) { (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0); v.clearFocus(); true } else false }
        }
        col.addView(nameField, Ui.matchWrap())
        kidsBtn = Ui.button(c, "", false) { kids = !kids; showKids() }
        col.addView(kidsBtn, Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) })
        if (editing == null && Profiles.all().isNotEmpty()) addCopyOptions(col)
        col.addView(Ui.button(c, "Surprise me") { pick(Avatars.pick(System.nanoTime().toInt())) }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) })
        col.addView(Ui.button(c, if (editing == null) "Create" else "Save", primary = true) { save() }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 14) })
        col.addView(Ui.button(c, "Cancel") { finish() }, Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) })
        // Remove lives here too (two presses, no pop-up). The last profile cannot be removed.
        val who = editing
        if (who != null && Profiles.all().size > 1) {
            lateinit var rm: TextView
            rm = Ui.button(c, "Remove profile") {
                if (!armed) { armed = true; rm.text = "Press again: removes its addons, Library and history" }
                else remove(who)
            }
            rm.setOnFocusChangeListener { _, f -> if (!f && armed) { armed = false; rm.text = "Remove profile" } }
            col.addView(rm, Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) })
        }
        showKids()
        return col
    }

    private fun right(): View {
        val c = this
        val col = Ui.vbox(c).apply { clipChildren = false }
        col.addView(Ui.text(c, "Choose a picture", 20f, Ui.TEXT, true), Ui.wrap())
        chips = Ui.hbox(c, 10).apply { clipChildren = false }
        val chipBox = if (Phone.portrait(c)) android.widget.HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; addView(chips) } else chips
        col.addView(chipBox, Ui.wrap().apply { topMargin = Ui.dp(c, 14); bottomMargin = Ui.dp(c, 8) })
        grid = Ui.vbox(c).apply { if (Phone.portrait(c)) gravity = Gravity.CENTER_HORIZONTAL; clipChildren = false; clipToPadding = false; setPadding(Ui.dp(c, 18), Ui.dp(c, 14), Ui.dp(c, 18), Ui.dp(c, 28)) }
        if (Phone.portrait(c)) { col.addView(grid, Ui.matchWrap()); }
        else col.addView(ScrollView(c).apply { isVerticalScrollBarEnabled = false; clipToPadding = false;   // clips at its own edge, so scrolled rows never draw over the chips
                 addView(grid) }, LinearLayout.LayoutParams(-1, 0, 1f))
        return col
    }

    // ---- start from another profile (new profiles only; see ProfileCopy)
    private var copyFrom: String? = null
    private val copyParts = HashSet<ProfileCopy.Part>()
    private var keepSynced = false
    private val copyViews = ArrayList<View>()
    private lateinit var fromBtn: TextView
    private val partBtns = HashMap<ProfileCopy.Part, TextView>()
    private lateinit var syncBtn: TextView

    private fun addCopyOptions(col: LinearLayout) {
        val c = this
        fromBtn = Ui.button(c, "", false) {
            val others = Profiles.all().map { it.id }; val i = others.indexOf(copyFrom)
            copyFrom = if (i + 1 < others.size) others[i + 1] else null
            if (copyFrom == null) { copyParts.clear(); keepSynced = false }
            showCopy()
        }
        col.addView(fromBtn, Ui.matchWrap().apply { topMargin = Ui.dp(c, 10) })
        ProfileCopy.Part.values().forEach { part ->
            val b = Ui.button(c, "", false) { if (!copyParts.remove(part)) copyParts += part; showCopy() }
            partBtns[part] = b; copyViews += b; col.addView(b, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
        }
        syncBtn = Ui.button(c, "", false) { keepSynced = !keepSynced; showCopy() }
        copyViews += syncBtn; col.addView(syncBtn, Ui.matchWrap().apply { topMargin = Ui.dp(c, 6) })
        showCopy()
    }

    private fun showCopy() {
        val from = copyFrom?.let { id -> Profiles.all().firstOrNull { it.id == id } }
        fromBtn.text = if (from == null) "Copy from another profile: No" else "Copy from: ${from.name}"
        copyViews.forEach { it.visibility = if (from == null) View.GONE else View.VISIBLE }
        partBtns.forEach { (p, b) -> b.text = "${p.label}: ${if (p in copyParts) "Copy" else "Off"}" }
        syncBtn.text = if (keepSynced) "Keep in sync: On, ${from?.name ?: ""}'s changes reach this profile" else "Keep in sync: Off"
        syncBtn.alpha = if (copyParts.isEmpty()) 0.5f else 1f
    }

    private fun showKids() { kidsBtn.text = if (kids) "Kids profile: On" else "Kids profile: Off" }

    private fun showPicture() { preview.setImageDrawable(Avatars.drawable(chosen)); focusedName.text = Avatars.byId(chosen)?.name ?: " " }

    private fun pick(a: Avatars.Avatar) {
        chosen = a.id; showPicture()
        checks.forEach { (id, v) -> v.visibility = if (id == a.id) View.VISIBLE else View.GONE }
        checks[a.id]?.let { (it.parent as View).requestFocus() }
    }

    /** The filter chips ("All" and each group) and the picture grid under them. */
    private fun showGroup(g: String?) {
        val c = this
        group = g
        chips.removeAllViews()
        (listOf<String?>(null) + Avatars.groups).forEach { name ->
            val on = name == g
            chips.addView(Ui.button(c, name ?: "All", primary = on) { showGroup(name) }.apply { if (on) tag = "on" })
        }
        grid.removeAllViews(); checks.clear()
        val list = Avatars.all.filter { g == null || it.group == g }
        list.chunked(if (Phone.portrait(c)) 4 else 5).forEach { rowItems ->
            val row = Ui.hbox(c, 14).apply { clipChildren = false }
            rowItems.forEach { row.addView(tile(it)) }
            grid.addView(row, Ui.wrap().apply { bottomMargin = Ui.dp(c, 14) })
        }
    }

    private fun tile(a: Avatars.Avatar): View {
        val c = this
        val size = if (Phone.portrait(c)) 76 else 84
        val frame = FrameLayout(c).apply {
            isFocusable = true; isClickable = true
            addView(ImageView(c).apply { setImageDrawable(Avatars.drawable(a.id)) }, FrameLayout.LayoutParams(Ui.dp(c, size - 10), Ui.dp(c, size - 10), Gravity.CENTER))
            // The ring is its own layer (it follows the tile's focus), so the tick added after it stays on top.
            addView(View(c).apply { background = Ui.ovalFocusBg(c); isDuplicateParentStateEnabled = true }, FrameLayout.LayoutParams(-1, -1))
            setOnClickListener { pick(a) }
            setOnFocusChangeListener { _, f -> if (f) focusedName.text = a.name else focusedName.text = Avatars.byId(chosen)?.name ?: " " }
        }
        val tick = Ui.text(c, "✓", 13f, Ui.TEXT, true).apply { gravity = Gravity.CENTER; background = Ui.oval(Ui.BRAND_FILL); visibility = if (a.id == chosen) View.VISIBLE else View.GONE }
        frame.addView(tick, FrameLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24), Gravity.BOTTOM or Gravity.END).apply { rightMargin = Ui.dp(c, 4); bottomMargin = Ui.dp(c, 4) })
        checks[a.id] = tick
        Ui.focusScale(frame, Prefs.lite(), 1.1f)
        return frame.also { it.layoutParams = LinearLayout.LayoutParams(Ui.dp(c, size), Ui.dp(c, size)) }
    }

    private fun remove(p: Profiles.P) {
        val wasActive = p.id == Profiles.activeId
        Profiles.remove(p.id)
        if (wasActive) Profiles.switchTo(this, Profiles.activeId)
        setResult(RESULT_OK, Intent().putExtra("id", Profiles.activeId).putExtra("wasActive", wasActive)); finish()
    }

    private fun save() {
        val typed = nameField.text.toString().trim()
        val name = typed.ifEmpty { Avatars.byId(chosen)?.name ?: "Profile" }   // no name typed: use the picture's
        val id = editing?.let { Profiles.update(it.id, name, kids, chosen); it.id } ?: Profiles.add(name, kids, chosen).also { n -> copyFrom?.let { f -> ProfileCopy.start(f, n, copyParts.toSet(), keepSynced) } }
        setResult(RESULT_OK, Intent().putExtra("id", id)); finish()
    }
}
