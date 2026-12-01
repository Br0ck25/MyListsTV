package tv.myliststv.launcher.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.ui.*

/**
 * One whole list (a row's arrow, or a genre in Discover): every title in it as tall posters in a grid that scrolls down, a page of the
 * catalog at a time as you reach the end. OK on a poster opens its page.
 */
class ListActivity : Activity() {
    private val seen = HashSet<String>()
    private val models = ArrayList<CardModel>()
    private lateinit var grid: RecyclerView
    private lateinit var note: android.widget.TextView
    private lateinit var adapter: CardAdapter
    private var loading = false
    private var more = true
    private var skip = 0
    private lateinit var base: String
    private lateinit var type: String
    private lateinit var catalog: String
    private var genre: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = this
        base = intent.getStringExtra("base") ?: run { finish(); return }
        type = intent.getStringExtra("type") ?: "movie"; catalog = intent.getStringExtra("catalog") ?: ""; genre = intent.getStringExtra("genre")
        val root = FrameLayout(c).apply { setBackgroundColor(Ui.BG) }
        root.addView(View(c).apply { background = Ui.wash() }, FrameLayout.LayoutParams(-1, -1))
        val page = Ui.vbox(c)
        val head = Ui.hbox(c, 10).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, Phone.edge(c, 48)), Ui.dp(c, if (Phone.isPhone(c)) 12 else 28), Ui.dp(c, Phone.edge(c, 48)), Ui.dp(c, 8)) }
        if (Phone.isPhone(c)) head.addView(Ui.iconButton(c, R.drawable.ic_back, "Back") { finish() }, LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40)))
        head.addView(Ui.text(c, intent.getStringExtra("title") ?: "", 30f, Ui.TEXT, true, 1), LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(head, Ui.matchWrap())
        note = Ui.text(c, "Loading…", 14f, Ui.DIM).apply { setPadding(Ui.dp(c, Phone.edge(c, 48)), 0, 0, Ui.dp(c, 6)) }
        page.addView(note, Ui.matchWrap())
        grid = RecyclerView(c)
        CardGrid.apply(grid, c, 118, 24, 56)
        grid.clipChildren = false
        adapter = CardGrid.fit(CardAdapter(CardKind.POSTER, models, Prefs.lite(), { }, { m -> (m.payload as? Meta)?.let { startActivity(Intent(c, DetailsActivity::class.java).putExtra("meta", Json.metaToJson(it))) } }), c, 118)
        grid.adapter = adapter
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as? GridLayoutManager ?: return
                if (lm.findLastVisibleItemPosition() >= models.size - lm.spanCount * 2) loadPage()
            }
        })
        page.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(page, FrameLayout.LayoutParams(-1, -1))
        if (Phone.isPhone(c)) Phone.edgeToEdge(this)
        setContentView(root)
        if (Phone.isPhone(c)) Phone.fitBars(root, listOf(head), listOf(grid))
        loadPage()
    }

    /** Asks for the next page (the catalog's own paging: skip = how many came before). */
    private fun loadPage() {
        if (loading || !more) return
        loading = true
        val at = skip
        Http.get(Urls.catalog(base, type, catalog, skip = at, genre = genre), 30L * 60_000) { body, fromCache, _ ->
            val metas = body?.let { try { Json.parseMetas(it).filter(Profiles::allows) } catch (_: Exception) { null } }
            if (fromCache && metas != null) { /* the saved copy: shown now, a fresh one may follow */ }
            if (metas == null) { if (!fromCache) { loading = false; if (models.isEmpty()) note.text = "Could not load this list." } ; return@get }
            val fresh = metas.filter { seen.add(it.type + ":" + it.id) }
            if (fresh.isEmpty()) { more = false; loading = false; if (models.isEmpty()) note.text = "Nothing in this list yet." else note.visibility = View.GONE; return@get }
            val from = models.size
            models += fresh.map { CardModel(it.name, it.poster, payload = it, done = Watched.titleDone(it)) }
            adapter.notifyItemRangeInserted(from, fresh.size)
            skip = at + metas.size; note.visibility = View.GONE; loading = false
            // A short first page does not fill the screen, so there is nothing to scroll: ask for the next at once.
            grid.post { if (!grid.canScrollVertically(1)) loadPage() }
        }
    }

    companion object {
        /** Opens the whole list of [catalog] ([genre] narrows it) as a page of posters. */
        fun open(c: Context, title: String, base: String, type: String, catalog: String, genre: String? = null) =
            c.startActivity(Intent(c, ListActivity::class.java).putExtra("title", title).putExtra("base", base).putExtra("type", type).putExtra("catalog", catalog).apply { genre?.let { putExtra("genre", it) } })
    }
}
