package tv.myliststv.launcher.ui

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.*

/**
 * "Search" as a page like the others: a field to type in with the system keyboard. Until something is typed, Discover (movies or series, by genre) fills the page and
 * series sit below it; then the matches from the catalog addons replace them in a poster grid.
 */
class SearchScreen(private val act: Activity, private val onMeta: (Meta) -> Unit, private val onBackdrop: (String?) -> Unit = {}) {
    private val handler = Handler(Looper.getMainLooper())
    private var wanted = ""
    private val box = EditText(act).apply {
        hint = "Search titles and your files"; setHintTextColor(Ui.DIM); setTextColor(Ui.TEXT); Ui.size(this, 20f)
        inputType = InputType.TYPE_CLASS_TEXT; setSingleLine(true); background = null
    }
    private val status = Ui.text(act, "", 13f, Ui.DIM)
    private val wide = Prefs.horizontalPosters
    private val grid = RecyclerView(act).apply { CardGrid.apply(this, act, if (Prefs.horizontalPosters) 208 else 118, 22, 40); isNestedScrollingEnabled = false }
    /** The results: files first, then titles, in one page that scrolls together (so scrolling down pushes the files up). */
    private val results = android.widget.ScrollView(act).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; visibility = View.GONE }
    private val holder = FrameLayout(act)
    /** Discover: Movies or Series, then a genre; a genre opens its whole list as a page of posters. */
    private val kinds = Ui.hbox(act, 8)
    private val genreRow = Ui.hbox(act, 8)
    private val discover = Ui.vbox(act).apply { visibility = View.GONE }
    private var kind = "movie"
    /** Discover: the titles of the kind and genre chosen above, as tall posters that scroll down, a page of the catalog at a time. */
    private val browse = RecyclerView(act).apply { CardGrid.apply(this, act, 118, 12, 56) }
    private val browseModels = ArrayList<CardModel>()
    private val browseSeen = HashSet<String>()
    private var genre: String? = null
    private var browseSkip = 0
    private var browseMore = true
    private var browseBusy = false
    private var browseKey = ""
    /** Files on this box, drives and network shares whose names match, as one row above the catalog results. */
    private val fileRows = ArrayList<RowModel>()
    private val fileList = RowsList(act, fileRows, Prefs.lite(), { results.post { results.smoothScrollTo(0, 0) } }, { m -> (m.payload as? FileItem)?.let { FilesPlay.play(act, it) } }).apply {
        visibility = View.GONE; isNestedScrollingEnabled = false
        setPadding(0, 0, 0, Ui.dp(act, 2))   // the row's usual space underneath is for Home; here the results follow right after it
    }

    val view: View = Ui.vbox(act).also { root ->
        // The field is a rounded pill with a search icon; it lights up with a white ring while you type.
        val field = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(act, 18), Ui.dp(act, 6), Ui.dp(act, 18), Ui.dp(act, 6))
            background = Ui.rounded(act, Ui.CARD, Ui.R_PILL)
            addView(ImageView(act).apply { setImageResource(R.drawable.ic_search); setColorFilter(Ui.DIM) }, LinearLayout.LayoutParams(Ui.dp(act, 26), Ui.dp(act, 26)).apply { rightMargin = Ui.dp(act, 12) })
            addView(box, LinearLayout.LayoutParams(0, -2, 1f))
        }
        box.setOnFocusChangeListener { _, f -> field.background = Ui.rounded(act, if (f) Ui.ELEVATED else Ui.CARD, Ui.R_PILL, if (f) Ui.TEXT else Ui.CLEAR) }
        root.addView(field, Ui.matchWrap().apply { leftMargin = Ui.dp(act, Phone.edge(act, 48)); rightMargin = Ui.dp(act, Phone.edge(act, 48)); topMargin = Ui.dp(act, 10) })
        root.addView(status, Ui.wrap().apply { topMargin = Ui.dp(act, 10); leftMargin = Ui.dp(act, 66) })
        val stack = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        stack.addView(fileList, LinearLayout.LayoutParams(-1, -2))
        stack.addView(grid, LinearLayout.LayoutParams(-1, -2))
        results.addView(stack)
        holder.addView(results, FrameLayout.LayoutParams(-1, -1))
        val side = Ui.dp(act, Phone.edge(act, 48))
        kinds.setPadding(side, Ui.dp(act, 6), side, 0)
        discover.addView(kinds, Ui.matchWrap())
        discover.addView(android.widget.HorizontalScrollView(act).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; setPadding(side, Ui.dp(act, 8), side, Ui.dp(act, 4)); addView(genreRow) }, Ui.matchWrap())
        root.addView(discover, Ui.matchWrap())
        root.addView(holder, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    /** The Movies / Series pills and the genres of the one chosen. Hidden when no catalog addon offers genres. */
    private fun buildDiscover() {
        val types = listOf("movie" to "Movies", "series" to "Series").filter { Catalogs.genres(it.first).isNotEmpty() }
        if (types.isEmpty()) { discover.visibility = View.GONE; return }
        if (types.none { it.first == kind }) kind = types.first().first
        kinds.removeAllViews(); genreRow.removeAllViews()
        kinds.addView(Ui.text(act, "Discover", 14f, Ui.TEXT, true), LinearLayout.LayoutParams(-2, -2).apply { rightMargin = Ui.dp(act, 8); gravity = Gravity.CENTER_VERTICAL })
        types.forEach { (k, label) -> kinds.addView(Ui.button(act, label) { kind = k; buildDiscover() }.also { it.isSelected = k == kind }) }
        if (genre != null && Catalogs.genres(kind).none { it.equals(genre, true) }) genre = null
        (listOf<String?>(null) + Catalogs.genres(kind)).forEach { g ->
            genreRow.addView(Ui.button(act, g ?: "All") { genre = g; buildDiscover() }.also { it.isSelected = g.equals(genre, true) })
        }
        discover.visibility = if (results.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        loadBrowse(false)
    }

    /** The catalog Discover reads for the kind and genre chosen: the genre's own catalog, else the first browse catalog of that kind. */
    private fun browseSource(): Triple<String, String, String?>? {
        val g = genre
        if (g != null) return Catalogs.sourceFor(kind, g)?.let { Triple(it.base, it.cat.id, it.cat.genres.first { x -> x.equals(g, true) }) }
        return Catalogs.browseRows(kind, 1).firstOrNull()?.let { (a, c) -> Triple(a.baseUrl, c.id, null) }
    }

    /** Fills the poster grid: from the start when the kind or genre changed, else the next page. */
    private fun loadBrowse(next: Boolean) {
        val key = kind + "|" + genre
        if (!next && key != browseKey) { browseKey = key; browseModels.clear(); browseSeen.clear(); browseSkip = 0; browseMore = true; browseBusy = false; browse.adapter?.notifyDataSetChanged() }
        else if (!next) return   // already showing this one
        if (browseBusy || !browseMore) return
        val (base, id, g) = browseSource() ?: run { status.text = "Type at least 2 letters."; return }
        browseBusy = true
        val at = browseSkip
        Http.get(Urls.catalog(base, kind, id, skip = at, genre = g), 30L * 60_000) { body, fromCache, _ ->
            if (key != browseKey) return@get
            val metas = body?.let { try { Json.parseMetas(it).filter(Profiles::allows) } catch (_: Exception) { null } }
            if (metas == null) { if (!fromCache) browseBusy = false; return@get }
            val fresh = metas.filter { browseSeen.add(it.type + ":" + it.id) }
            if (fresh.isEmpty()) { browseMore = false; browseBusy = false; return@get }
            val from = browseModels.size
            browseModels += fresh.map { CardModel(it.name, it.poster, payload = it, done = Watched.titleDone(it)) }
            browse.adapter?.notifyItemRangeInserted(from, fresh.size)
            browseSkip = at + metas.size; browseBusy = false
            browse.post { if (browse.visibility == View.VISIBLE && !browse.canScrollVertically(1)) loadBrowse(true) }   // a short page leaves nothing to scroll: ask for the next
        }
    }

    private fun card(m: Meta) = if (wide) CardModel(m.name, m.background ?: m.poster, m.year, payload = m, done = Watched.titleDone(m)) else CardModel(m.name, m.poster, payload = m, done = Watched.titleDone(m))

    fun start() {
        browse.adapter = CardGrid.fit(CardAdapter(CardKind.POSTER, browseModels, Prefs.lite(), { m -> (m.payload as? Meta)?.let { onBackdrop(it.background ?: it.poster) } }, { m -> (m.payload as? Meta)?.let(onMeta) }), act, 118)
        browse.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as? GridLayoutManager ?: return
                if (lm.findLastVisibleItemPosition() >= browseModels.size - lm.spanCount * 2) loadBrowse(true)
            }
        })
        holder.addView(browse, 0, FrameLayout.LayoutParams(-1, -1))
        browse.visibility = if (results.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        buildDiscover()
        box.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val q = s.toString().trim(); wanted = q
                handler.removeCallbacksAndMessages(null)
                if (q.length < 2) {
                    status.text = ""
                    results.visibility = View.GONE; browse.visibility = View.VISIBLE; fileList.visibility = View.GONE; if (genreRow.childCount > 0) discover.visibility = View.VISIBLE
                    return
                }
                discover.visibility = View.GONE
                handler.postDelayed({
                    status.text = "Searching…"
                    Http.background { val found = FileIndex.search(act, q); Http.post { if (q == wanted) showFiles(q, found) } }
                    Catalogs.search(q) { list ->
                        if (q != wanted) return@search
                        status.text = if (list.isEmpty()) "No matches for “$q”." else "${list.size} results"
                        results.visibility = View.VISIBLE; browse.visibility = View.GONE
                        grid.adapter = CardGrid.fit(CardAdapter(if (wide) CardKind.WIDE else CardKind.POSTER, list.filter(Profiles::allows).map(::card), Prefs.lite(),
                            { m -> (m.payload as? Meta)?.let { onBackdrop(it.background ?: it.poster) } }, { m -> (m.payload as? Meta)?.let(onMeta) }), act, if (wide) 208 else 118)
                    }
                }, 450)
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
    }

    /** The files that match, as one row of cards. A poster and proper name come in as each lookup answers. */
    private fun showFiles(q: String, found: List<FileItem>) {
        fileRows.clear()
        if (found.isEmpty()) { fileList.visibility = View.GONE; fileList.changedAll(); return }
        // Tall posters or wide pictures, as the rest of the app is set.
        val wide = Prefs.horizontalPosters
        fun cards() = found.map { f ->
            val m = FileMeta.peek(f.name)
            val name = m?.meta?.name ?: VideoFiles.title(f.name)
            val image = if (wide) m?.meta?.background ?: m?.meta?.poster else m?.meta?.poster
            CardModel(name, image, VideoFiles.sizeText(f.size).ifEmpty { null }, payload = f)
        }
        val row = RowModel("On your devices", if (FileIndex.busy()) "Still looking through your network: more may appear" else "Files on this box and your network", if (wide) CardKind.WIDE else CardKind.POSTER, cards())
        fileRows += row
        fileList.visibility = View.VISIBLE; fileList.changedAll()
        results.visibility = View.VISIBLE; browse.visibility = View.GONE   // files alone are results too, even when the catalogs are slow or empty
        // Ask for posters for the first few; the row is redrawn once as they arrive.
        found.take(12).forEach { f ->
            val g = FileMeta.guess(f.name) ?: return@forEach
            if (FileMeta.peek(f.name) == null) FileMeta.lookup(g) { m -> if (m != null && q == wanted && fileRows.firstOrNull() === row) { row.items = cards(); fileList.changed(0) } }
        }
    }

    fun stop() { handler.removeCallbacksAndMessages(null) }
}
