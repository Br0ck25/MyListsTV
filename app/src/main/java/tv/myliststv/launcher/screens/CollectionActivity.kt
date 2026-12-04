package tv.myliststv.launcher.screens

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.ui.*

/**
 * One folder of a collection: a row for each list inside it (Disney+ Top 10, Movies, Series...). The rows fill in as their catalogs answer,
 * a few at a time, and a list with nothing in it leaves no empty row. OK on a title opens its page.
 */
class CollectionActivity : Activity() {
    private val rows = ArrayList<RowModel>()
    private lateinit var list: RowsList
    private lateinit var note: android.widget.TextView
    private var shown = 0
    private var pending = 0
    private var finished = false
    private var backdrop: android.widget.ImageView? = null
    private var backdropUrl: String? = null
    private val backdropHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var backdropJob: Runnable? = null

    /** Shows [url] behind the rows once the focus has rested a moment, so moving fast does not load every picture. */
    private fun showBackdrop(url: String?) {
        val v = backdrop ?: return
        if (url.isNullOrEmpty() || url == backdropUrl) return
        backdropJob?.let { backdropHandler.removeCallbacks(it) }
        backdropJob = Runnable { backdropUrl = url; ImageLoader.load(v, url, Ui.dp(this, if (Prefs.lite()) 640 else 960), Ui.dp(this, if (Prefs.lite()) 360 else 540), fade = !Prefs.lite()) }.also { backdropHandler.postDelayed(it, 180) }
    }

    override fun onDestroy() { backdropJob?.let { backdropHandler.removeCallbacks(it) }; super.onDestroy() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        val folder = Collections.opened ?: run { finish(); return }
        val root = FrameLayout(c).apply { setBackgroundColor(Ui.BG) }
        root.addView(View(c).apply { background = Ui.wash() }, FrameLayout.LayoutParams(-1, -1))
        // On a TV the highlighted title's picture runs behind the rows, as on Home.
        if (!Phone.isPhone(c)) {
            backdrop = android.widget.ImageView(c).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP }
            root.addView(backdrop, FrameLayout.LayoutParams(-1, -1))
            root.addView(View(c).apply { background = Ui.scrimLeft() }, FrameLayout.LayoutParams(-1, -1))
            root.addView(View(c).apply { background = Ui.scrimBottom() }, FrameLayout.LayoutParams(-1, Ui.dp(c, 420), android.view.Gravity.BOTTOM))
        }
        val page = Ui.vbox(c)
        // The collection's picture runs across the top and fades into the page; the name sits low on it, with the rows below.
        val cover = FrameLayout(c)
        val tall = (resources.displayMetrics.heightPixels * (if (Phone.portrait(c)) 0.26f else 0.34f)).toInt()
        if (!folder.cover.isNullOrEmpty()) cover.addView(android.widget.ImageView(c).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP; ImageLoader.load(this, folder.cover, resources.displayMetrics.widthPixels, tall) }, FrameLayout.LayoutParams(-1, -1))
        cover.addView(View(c).apply { background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Ui.CLEAR, Ui.BG)) }, FrameLayout.LayoutParams(-1, -1))
        val head = Ui.vbox(c).apply { setPadding(Ui.dp(c, Phone.edge(c, 48)), Ui.dp(c, if (Phone.isPhone(c)) 12 else 28), Ui.dp(c, Phone.edge(c, 48)), Ui.dp(c, 8)); gravity = android.view.Gravity.BOTTOM }
        if (Phone.isPhone(c)) head.addView(Ui.iconButton(c, tv.myliststv.launcher.R.drawable.ic_back, "Back") { finish() }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)))
        head.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))
        if (!folder.hideTitle && !folder.nameIsOnCover || folder.cover.isNullOrEmpty()) head.addView(Ui.text(c, folder.title, 34f, Ui.TEXT, true, 1))
        note = Ui.text(c, "Loading…", 14f, Ui.DIM)
        head.addView(note, Ui.wrap().apply { topMargin = Ui.dp(c, 6) })
        cover.addView(head, FrameLayout.LayoutParams(-1, -1))
        page.addView(cover, LinearLayout.LayoutParams(-1, tall))
        list = RowsList(c, rows, Prefs.lite(), { m -> (m.payload as? Meta)?.let { showBackdrop(it.background ?: it.poster) } }, { m -> (m.payload as? Meta)?.let { startActivity(Intent(c, DetailsActivity::class.java).putExtra("meta", Json.metaToJson(it))) } })
        page.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        if (Phone.isPhone(c)) Phone.edgeToEdge(this)   // the wash reaches up under the status bar
        setContentView(root)
        if (Phone.isPhone(c)) Phone.fitBars(root, listOf(head), listOf(list))
        load(folder)
    }

    /** Asks for the folder's lists three at a time, so a folder with dozens does not send them all at once. */
    private fun load(folder: Collections.Folder) {
        val c = this
        val queue = ArrayDeque(folder.sources)
        pending = queue.size
        val wide = Prefs.horizontalPosters
        fun next() {
            val s = queue.removeFirstOrNull() ?: return
            var counted = false   // an answer may come twice (the saved copy, then a fresh one), but the list is counted once
            Http.get(Urls.catalog(Collections.baseFor(s), s.type, s.catalogId), 2L * 60_000) { body, fromCache, _ ->
                val metas = body?.let { try { Json.parseMetas(it).filter(Profiles::allows) } catch (_: Exception) { null } }.orEmpty()
                val title = Collections.rowName(s, folder.sources)
                val at = rows.indexOfFirst { it.title == title }
                if (metas.isNotEmpty()) {
                    val items = metas.take(30).map { if (wide) CardModel(it.name, it.background ?: it.poster, listOfNotNull(it.year, it.rating?.let { r -> "★ $r" }).joinToString("  ·  "), payload = it, done = Watched.titleDone(it)) else CardModel(it.name, it.poster, payload = it, done = Watched.titleDone(it)) }
                    if (at >= 0) { rows[at].items = items; list.changed(at) }
                    else { rows += RowModel(title, null, if (wide) CardKind.WIDE else CardKind.POSTER, items, more = { ListActivity.open(c, title, Collections.baseFor(s), s.type, s.catalogId) }); list.inserted(rows.size - 1); shown++ }
                    note.visibility = View.GONE
                } else if (at >= 0 && !fromCache) { rows.removeAt(at); list.removed(at); shown-- }
                if (!counted) { counted = true; pending--; next(); if (pending <= 0) done() }
            }
        }
        repeat(3) { next() }
    }

    private fun done() {
        if (finished) return
        finished = true
        if (shown == 0) { note.text = "Nothing in this collection yet."; note.visibility = View.VISIBLE }
    }
}
