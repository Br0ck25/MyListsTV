package tv.myliststv.launcher.ui

import android.app.Activity
import android.content.Intent
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.recyclerview.widget.RecyclerView
import tv.myliststv.launcher.R
import tv.myliststv.launcher.data.*
import tv.myliststv.launcher.screens.PlayerActivity

/**
 * "Files": videos on this box, on a USB drive, or on a NAS or computer on the network, and Play on any of them. Folders open with OK,
 * Back goes up one, and hold OK on a network share to change or remove it. What you watch here shows in Continue Watching.
 */
class FilesScreen(private val act: Activity) {
    private enum class Kind { LOCAL, SMB }

    /** One level of folders you have opened. [focus] is the row to come back to when you go up. */
    private class Page(val title: String, val kind: Kind, val path: String, val share: SmbShare? = null, var focus: String? = null)

    private val stack = ArrayList<Page>()
    private val heading = Ui.text(act, "Files", 24f, Ui.TEXT, true, 1)
    private val where = Ui.text(act, "", 14f, Ui.DIM, false, 1)
    private val body = Ui.vbox(act).apply { setPadding(Ui.dp(act, Phone.edge(act, 42)), Ui.dp(act, 6), Ui.dp(act, Phone.edge(act, 42)), Ui.dp(act, 56)) }
    private var videos: List<LocalFiles.Video> = emptyList()
    private var generation = 0
    /** The pages of folders and videos are a grid of posters, like Search: it follows the tall or wide picture setting and the card size. */
    private val scroll = ScrollView(act).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(body) }
    private val grid = RecyclerView(act).apply { visibility = View.GONE }
    private var adapter: CardAdapter? = null
    /** True when focus was already on this page before it was redrawn. Coming onto the Files tab from the tab bar is not that: the focus stays on the tab until Down is pressed. */
    private var wantFocus = false

    val view: View = Ui.vbox(act).also {
        val head = Ui.hbox(act, 12).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(act, Phone.edge(act, 48)), Ui.dp(act, 10), Ui.dp(act, Phone.edge(act, 48)), Ui.dp(act, 6)) }
        val titles = Ui.vbox(act); titles.addView(heading, Ui.matchWrap()); titles.addView(where, Ui.matchWrap())
        head.addView(Ui.button(act, "‹  Back") { if (!back()) onExit?.invoke() }, Ui.wrap())
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        it.addView(head, Ui.matchWrap())
        it.addView(android.widget.FrameLayout(act).apply { addView(scroll, android.widget.FrameLayout.LayoutParams(-1, -1)); addView(grid, android.widget.FrameLayout.LayoutParams(-1, -1)) }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    /** Opens a drive on this box ([share] null, [path] its root) or a network share at its start folder. */
    /** What the Back button does at the first folder (the page that opened the files takes over). */
    var onExit: (() -> Unit)? = null

    fun startAt(title: String, path: String, share: SmbShare?) { stack.clear(); stack += Page(title, if (share == null) Kind.LOCAL else Kind.SMB, path, share); render() }

    /** Hands the scan of the drives (already made) over, so a local drive opens at once. */
    fun useVideos(v: List<LocalFiles.Video>) { videos = v }

    /** Back goes up a folder. False when already at the top, so the launcher's own Back applies. */
    fun back(): Boolean {
        if (stack.size <= 1) return false
        val gone = stack.removeAt(stack.size - 1)
        stack.last().focus = gone.title
        render()
        return true
    }

    // ---------------------------------------------------------------- pages

    private fun render() {
        val page = stack.last()
        val gen = ++generation
        wantFocus = view.hasFocus()
        heading.text = page.title
        where.text = crumb()
        body.removeAllViews(); scroll.visibility = View.VISIBLE; grid.visibility = View.GONE; adapter = null
        when (page.kind) {
            Kind.LOCAL -> { add(info("Loading…")); background(gen) { LocalFiles.children(videos.ifEmpty { LocalFiles.scan(act).also { v -> videos = v } }, page.path) } }
            Kind.SMB -> { add(info("Loading…")); background(gen, onError = { e -> showError(page, e) }) { SmbClients.list(page.share!!, page.path) } }
        }
    }

    /** The drive or share, then each folder you opened, in the order you opened them. */
    private fun crumb() = stack.drop(1).ifEmpty { stack }.joinToString("  ›  ") { it.title }

    /** Runs [work] off the main thread and lists what it returns, unless the page has moved on. */
    private fun background(gen: Int, onError: ((Throwable) -> Unit)? = null, work: () -> List<FileItem>) {
        Http.background {
            val result = try { Result.success(work()) } catch (e: Throwable) { Result.failure(e) }
            Http.post {
                if (gen != generation) return@post
                result.onSuccess { list(it) }.onFailure { onError?.invoke(it) ?: showError(stack.last(), it) }
            }
        }
    }

    /** The folders and videos as cards in a grid. A poster and proper name come in as each lookup answers; only that card is redrawn. */
    private fun list(items: List<FileItem>) {
        val page = stack.last()
        body.removeAllViews()
        if (items.isEmpty()) { add(info("No videos in this folder.")); focusFirst(page); return }
        val wide = Prefs.horizontalPosters
        val gen = generation
        val models = items.map { f ->
            if (f.isDir) CardModel(f.name, null, if (f.count > 0) "${f.count} video${if (f.count == 1) "" else "s"}" else null, payload = f, folder = true)
            else {
                val seen = WatchStore.forMeta(VideoFiles.playId(f.uri))?.takeIf { it.fraction in 0.02f..0.93f }
                CardModel(VideoFiles.title(f.name), null, listOfNotNull(VideoFiles.sizeText(f.size).ifEmpty { null }, seen?.let { "Resume at ${(it.fraction * 100).toInt()}%" }).joinToString("  \u00b7  ").ifEmpty { null }, seen?.fraction ?: 0f, payload = f)
            }
        }
        CardGrid.apply(grid, act, if (wide) 208 else 118, 14, 56)
        val a = CardAdapter(if (wide) CardKind.WIDE else CardKind.POSTER, models, Prefs.lite(), { }, { m ->
            (m.payload as? FileItem)?.let { f -> if (f.isDir) openFolder(f, page) else openFile(f) }
        }, { m ->
            // Hold: the folder or the file itself, without the title's page.
            (m.payload as? FileItem)?.let { f -> if (f.isDir) open(Page(f.name, page.kind, f.path, page.share)) else FilesPlay.play(act, f) }
        })
        adapter = a; grid.adapter = a
        scroll.visibility = View.GONE; grid.visibility = View.VISIBLE
        if (page.kind != Kind.LOCAL) items.forEachIndexed { i, f -> details(f, i, models[i], gen) }   // a drive of this box keeps its own file and folder names; only a network share is matched to shows and films
        if (wantFocus) {
            val at = items.indexOfFirst { it.name == page.focus }.coerceAtLeast(0)
            grid.scrollToPosition(at)
            val take = { grid.findViewHolderForAdapterPosition(at)?.itemView?.requestFocus() }
            grid.postDelayed({ if (take() != true) grid.postDelayed({ take() }, 250) }, 80)
        }
    }

    /** A film's or episode's poster, name and story, put onto its card when the lookup answers. A folder is looked up only when its name has a year (a film's folder). */
    private fun details(f: FileItem, i: Int, card: CardModel, gen: Int) {
        if (f.isDir && FileMeta.showTitle(f.name) != null && FileMeta.guess(f.name)?.year == null) {   // a folder named for a show
            val gen2 = gen
            FileMeta.lookupShow(f.name) { m -> if (gen2 == generation && m != null) { card.title = m.name; card.image = if (Prefs.horizontalPosters) (m.background ?: m.poster) else m.poster; adapter?.refresh(i) { } } }
            return
        }
        val g = FileMeta.guess(f.name)?.takeIf { !f.isDir || it.year != null } ?: return
        val wide = Prefs.horizontalPosters
        val show = { m: FileMeta.Match? ->
            if (m != null && !f.isDir && m.meta.id.startsWith("tt")) LocalMedia.record(m.meta.id, f, !g.isEpisode)   // the title's page can then play this file
            if (gen == generation && m != null) {
                val ep = if (g.isEpisode) "S${"%02d".format(g.season)}E${"%02d".format(g.episode)}" + (m.episodeTitle?.let { "  \u00b7  $it" } ?: "") else null
                card.title = m.meta.name + (m.meta.year?.takeIf { !g.isEpisode && it.isNotBlank() }?.let { " ($it)" } ?: "")
                card.sub = listOfNotNull(ep, card.sub).joinToString("  \u00b7  ").ifEmpty { null }
                card.image = if (wide) (m.still?.takeIf { g.isEpisode } ?: m.meta.background ?: m.meta.poster) else (m.meta.poster ?: m.still)
                adapter?.refresh(i) { }
            }
        }
        FileMeta.peek(f.name)?.let { show(it); return }
        FileMeta.lookup(g, show)
    }

    private fun openFolder(f: FileItem, page: Page) {
        val show = FileMeta.peekShow(f.name)?.takeIf { it.id.startsWith("tt") }
        if (page.kind == Kind.LOCAL) { open(Page(f.name, page.kind, f.path, page.share)); return }
        if (show == null) { openFilm(f, page); return }
        Pop.toast(act, "Opening " + show.name + "…")
        Http.background {
            if (page.kind == Kind.LOCAL) LocalMedia.indexLocal(show.id, videos.ifEmpty { LocalFiles.scan(act).also { v -> videos = v } }, f.path)
            else LocalMedia.indexShare(show.id, page.share!!, f.path)
            Http.post { act.startActivity(Intent(act, tv.myliststv.launcher.screens.DetailsActivity::class.java).putExtra("meta", Json.metaToJson(show))) }
        }
    }

    /** A folder that holds one film opens that film's page (the way a show's folder opens the show), so there is no folder to go through; any other folder is opened to see what is in it. */
    private fun openFilm(f: FileItem, page: Page) {
        val plain = { open(Page(f.name, page.kind, f.path, page.share)) }
        Pop.toast(act, "Opening " + VideoFiles.title(f.name) + "…")
        Http.background {
            val main = try { LocalLookup.movieFile(if (page.kind == Kind.LOCAL) LocalFiles.children(videos.ifEmpty { LocalFiles.scan(act).also { v -> videos = v } }, f.path) else SmbClients.list(page.share!!, f.path)) } catch (_: Exception) { null }
            val g = if (main == null) null else FileMeta.guess(f.name)?.takeIf { it.year != null && !it.isEpisode } ?: FileMeta.guess(main.name)?.takeIf { !it.isEpisode }
            if (main == null || g == null) { Http.post { plain() }; return@background }
            Http.post {
                FileMeta.lookup(g) { m ->
                    if (m != null && m.meta.id.startsWith("tt") && LocalMedia.record(m.meta.id, main, true)) act.startActivity(Intent(act, tv.myliststv.launcher.screens.DetailsActivity::class.java).putExtra("meta", Json.metaToJson(m.meta)))
                    else plain()
                }
            }
        }
    }

    private fun openFile(f: FileItem) {
        val m = FileMeta.peek(f.name); val g = FileMeta.guess(f.name)
        if (m != null && g != null && m.meta.id.startsWith("tt") && LocalMedia.record(m.meta.id, f, !g.isEpisode))
            act.startActivity(Intent(act, tv.myliststv.launcher.screens.DetailsActivity::class.java).putExtra("meta", Json.metaToJson(m.meta)))
        else FilesPlay.play(act, f)
    }

    private fun open(p: Page) { stack.last().focus = p.title; stack += p; render() }

    private fun showError(page: Page, e: Throwable) {
        body.removeAllViews()
        add(info(friendly(e)))
        add(row(R.drawable.ic_refresh, "Try again", null, null, { render() }))
        focusFirst(page)
    }

    // ---------------------------------------------------------------- rows

    private fun rowParams() = Ui.matchWrap().apply { topMargin = Ui.dp(act, 2) }

    private fun add(v: View, topDp: Int = 0) { body.addView(v, rowParams().apply { if (topDp > 0) topMargin = Ui.dp(act, topDp) }) }

    private fun info(text: String) = Ui.text(act, text, 14f, Ui.DIM, false).apply { setPadding(Ui.dp(act, 14), Ui.dp(act, 10), Ui.dp(act, 14), Ui.dp(act, 10)); setLineSpacing(0f, 1.1f) }

    private fun row(icon: Int, title: String, sub: String?, trailing: String?, onClick: () -> Unit, onLong: (() -> Unit)? = null, tag: String? = null): View {
        val c = act
        val r = Ui.hbox(c).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10)); background = Ui.menuRowBg(c); isFocusable = true; isClickable = true }
        val left = android.widget.FrameLayout(c).apply { addView(Ui.iconTile(c, icon, 32), android.widget.FrameLayout.LayoutParams(Ui.dp(c, 32), Ui.dp(c, 32), Gravity.CENTER)) }
        r.addView(left, LinearLayout.LayoutParams(Ui.dp(c, 32), Ui.dp(c, 32)).apply { rightMargin = Ui.dp(c, 14) })
        val mid = Ui.vbox(c)
        val titleView = Ui.text(c, title, 16f, Ui.TEXT, true, 2)
        mid.addView(titleView)
        val subView = Ui.text(c, sub ?: "", 12f, Ui.DIM, false, 2)
        if (sub.isNullOrEmpty()) subView.visibility = View.GONE
        mid.addView(subView, Ui.matchWrap().apply { topMargin = Ui.dp(c, 2) })
        r.addView(mid, LinearLayout.LayoutParams(0, -2, 1f))
        if (trailing != null) r.addView(Ui.text(c, trailing, 14f, Ui.TEXT2), LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.dp(c, 16) })
        r.setOnClickListener { onClick() }
        if (onLong != null) r.setOnLongClickListener { onLong(); true }
        r.tag = tag ?: title
        return r
    }

    /** Focus goes to the row you came back to, else the first row you can act on. */
    private fun focusFirst(page: Page) {
        if (!wantFocus) return
        body.post {
            val rows = (0 until body.childCount).map { body.getChildAt(it) }.filter { it.isFocusable }
            (rows.firstOrNull { it.tag == page.focus } ?: rows.firstOrNull())?.requestFocus()
        }
    }

    companion object {
        const val REQ = 4721

        /** A message written for programmers (class names, constructors, stack-like text) is not one a person can act on. */
        internal fun technical(m: String) = Regex("""\b[a-z]\d?\.[a-z]\d?:|constructor|invocation|Exception|\bat [a-z]+\.[a-z]""").containsMatchIn(m)

        /** What went wrong, in words a person can act on. */
        fun friendly(e: Throwable): String {
            val m = generateSequence(e) { it.cause }.mapNotNull { it.message }.joinToString(" ")
            return when {
                "LOGON_FAILURE" in m || "ACCESS_DENIED" in m || "WRONG_PASSWORD" in m -> "The username or password was not accepted. Check them, or try a guest login."
                "BAD_NETWORK_NAME" in m || "OBJECT_PATH_NOT_FOUND" in m || "OBJECT_NAME_NOT_FOUND" in m -> "The share name was not found on that address. Check its spelling."
                "NO_SUCH_FILE" in m -> "That folder is no longer there."
                "refused" in m || "Connection" in m || "timed out" in m || "Unable to resolve" in m || "UnknownHost" in m || "failed to connect" in m -> "Could not reach that address. Check it, and that the NAS or computer is on."
                technical(m) -> "Something went wrong reading that share. Try again, and if it keeps happening, update the app."
                m.isNotBlank() -> m.take(160)
                else -> "That did not work."
            }
        }
    }
}

/** Starts a file in the player: the same player as everything else, with its resume point and Continue Watching entry kept under the file. */
object FilesPlay {
    fun play(act: Activity, f: FileItem) {
        val id = VideoFiles.playId(f.uri)
        val resume = WatchStore.forMeta(id)
        val stream = StreamItem("Files", "", f.uri, f.name, "", f.name, null, 0, f.size, false, false, null)
        // Looked up already (the Files page does it as you browse)? Then Continue Watching shows its poster and proper name.
        val known = FileMeta.peek(f.name)
        val g = FileMeta.guess(f.name)
        val shown = if (known == null) VideoFiles.title(f.name) else known.meta.name + (if (g?.isEpisode == true) " S${"%02d".format(g.season)}E${"%02d".format(g.episode)}" else known.meta.year?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
        PlaySession.apply {
            meta = Meta(id, "movie", shown, known?.meta?.poster, known?.meta?.background ?: known?.still, description = known?.overview ?: known?.meta?.description, year = known?.meta?.year)
            videoId = f.uri; season = -1; episode = -1; episodeTitle = null
            ranked = listOf(stream); current = stream; autoSelected = false; resolving = false; noStreams = null
            resumeMs = if (resume != null && resume.fraction in 0.02f..0.93f) resume.positionMs else 0L
        }
        act.startActivity(Intent(act, PlayerActivity::class.java))
    }

    /** A file played from its title's page: the title's own id and episode, so progress and Continue Watching belong to the title. */
    fun playFor(act: Activity, f: FileItem, meta: Meta, videoId: String, v: Video?) {
        val resume = WatchStore.forMeta(meta.id)
        val stream = StreamItem("Files", "", f.uri, f.name, "", f.name, null, 0, f.size, false, false, null)
        PlaySession.apply {
            this.meta = meta; this.videoId = videoId; season = v?.season ?: -1; episode = v?.episode ?: -1; episodeTitle = v?.title
            ranked = listOf(stream); current = stream; autoSelected = false; resolving = false; noStreams = null
            resumeMs = if (resume != null && resume.videoId == videoId && resume.fraction in 0.02f..0.93f) resume.positionMs else 0L
        }
        act.startActivity(Intent(act, PlayerActivity::class.java))
    }

    /** Continue Watching on Home: the file is opened again from where it stopped. */
    fun resume(act: Activity, e: WatchStore.Entry) = play(act, FileItem(e.name, false, 0, uri = e.videoId))
}
