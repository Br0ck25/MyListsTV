package tv.myliststv.launcher.ui

import android.app.Activity
import android.view.inputmethod.InputMethodManager
import tv.myliststv.launcher.data.*
import java.io.File

/**
 * Where files live, set up from Settings: the network shares (as many as the viewer keeps media on, each shown on the Media page or hidden), the drives on this
 * box (shown or hidden the same way), and the folder that recordings go into and the one that downloads go into, for each place.
 */
object StorageSettings {
    private fun addressOf(s: SmbShare) = s.host + (if (s.port != 445) ":${s.port}" else "") + "/" + s.share + (if (s.startPath.isNotEmpty()) "/" + s.startPath.trim('/') else "")

    /** Short kind of a place for a settings row (the full name and folder go in the row's description, so the title keeps its room). */
    fun kind(act: Activity, id: String): String = RecStorage.resolve(act, id).let { if (it.isSmb) "Network share" else if (it.isDevice) "This device" else "USB drive" }

    /** "place, folder" for the recordings or the downloads. */
    fun where(act: Activity, forRec: Boolean): String { val p = RecStorage.resolve(act, if (forRec) Recs.recTarget else Recs.dlTarget); return p.label + ", folder " + (if (forRec) Recs.recFolder(p.id) else Recs.dlFolder(p.id)) }

    // ------------------------------------------------------------ shares

    fun shares(act: Activity, changed: () -> Unit) {
        val s = Sheet(act, "Network shares", "Add every folder on a NAS or computer that holds your media. Each one you leave shown is listed on the Media page.")
        fun fill() {
            val at = s.focusIndex(); s.clear()
            val all = SmbShares.all()
            if (all.isEmpty()) s.text("No shares yet.")
            all.forEach { sh -> s.card(sh.label, addressOf(sh), if (sh.shown) "Shown" else "Hidden") { shareMenu(act, sh) { fill(); changed() } } }
            s.card("Add a network share", "A NAS or another computer. You need its address and the folder it shares.", highlighted = true) { editShare(act, null) { fill(); changed() } }
            if (RecJobs.canSend()) s.card("Recordings sent to your TV", "For a share this box cannot reach, such as a phone away from home", RemoteRecordings.summary()) { RemoteRecordings.open(act) { fill() } }
            s.card("Done") { s.dismiss(); changed() }
            s.focusAt(at)
        }
        fill(); s.show(); s.focusAt(0)
    }

    private fun shareMenu(act: Activity, sh: SmbShare, done: () -> Unit) {
        Sheet.menu(act, sh.name, sh.host, listOf(
            (if (sh.shown) "Hide from Downloads" else "Show in Downloads") to { SmbShares.save(sh.copy(shown = !sh.shown)); done() },
            "Change" to { editShare(act, sh, done) },
            "Remove" to { Sheet.confirm(act, "Remove ${sh.name}?", "The box forgets its address and password. Nothing on the share changes. Recordings and downloads saved there stay listed until you delete them.", "Remove", "Keep") {
                SmbShares.remove(sh.id); if (Recs.recTarget == "smb:" + sh.id) Recs.recTarget = Rec.DEVICE; if (Recs.dlTarget == "smb:" + sh.id) Recs.dlTarget = Rec.DEVICE; done() } },
        ))
    }

    /** Address, share name and sign-in on one sheet; the connection is tried before it is kept. */
    fun editShare(act: Activity, existing: SmbShare?, done: () -> Unit) {
        val s = Sheet(act, if (existing == null) "Add a network share" else "Change ${existing.name}",
            "Address is the NAS or computer (nas, or 192.168.1.20). Share is the folder it offers (Movies). Start folder is where to open inside it (media). Leave the username empty to join as a guest.")
        lateinit var share: android.widget.EditText; lateinit var start: android.widget.EditText; lateinit var user: android.widget.EditText; lateinit var pass: android.widget.EditText; lateinit var go: android.view.View
        val addr = s.field("Address", existing?.let { it.host + if (it.port != 445) ":${it.port}" else "" }.orEmpty()) { share.requestFocus() }
        share = s.field("Share name", existing?.share.orEmpty()) { start.requestFocus() }
        start = s.field("Start folder (optional, such as media)", existing?.startPath.orEmpty()) { user.requestFocus() }
        user = s.field("Username (empty for guest)", existing?.user.orEmpty()) { pass.requestFocus() }
        pass = s.field("Password", existing?.password.orEmpty()) {
            (act.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(pass.windowToken, 0)
            go.requestFocus()
        }.apply { inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD; transformationMethod = android.text.method.PasswordTransformationMethod.getInstance() }
        go = s.card("Connect and save", highlighted = true) {
            val (host, port, inAddress) = SmbShares.parseAddress(addr.text.toString())
            val (name, startIn) = SmbShares.splitShare(share.text.toString(), inAddress, start.text.toString())
            if (host.isEmpty() || name.isEmpty()) { Pop.toast(act, "Both the address and the share name are needed", true); return@card }
            s.dismiss()
            tryShare(act, SmbShare(existing?.id ?: SmbShares.newId(), "$name on $host", host, name, user.text.toString().trim(), pass.text.toString(), "", port, startIn, existing?.shown ?: true), done)
        }
        s.card("Cancel") { s.dismiss() }
        s.show(); addr.requestFocus()
    }

    private fun tryShare(act: Activity, sh: SmbShare, done: () -> Unit) {
        Pop.toast(act, "Connecting to ${sh.host}…")
        Http.background {
            val error = try { SmbClients.forget(sh); SmbClients.list(sh, sh.startPath); null } catch (e: Throwable) { e }
            Http.post {
                if (error == null) { SmbShares.save(sh); Pop.toast(act, "Connected"); done() }
                else Sheet.message(act, "Could not connect", FilesScreen.friendly(error),
                    Sheet.Act("Change it", true) { editShare(act, sh, done) }, Sheet.Act("Save anyway") { SmbShares.save(sh); done() }, Sheet.Act("Cancel"))
            }
        }
    }

    // ------------------------------------------------------------ drives on this box

    fun local(act: Activity, changed: () -> Unit) {
        if (!LocalFiles.allowed(act)) {
            act.requestPermissions(arrayOf(LocalFiles.permission), FilesScreen.REQ)
            Pop.toast(act, "Allow access to videos, then open this again", true); return
        }
        Pop.toast(act, "Looking for drives…")
        Http.background {
            val roots = try { LocalFiles.roots(LocalFiles.scan(act), LocalFiles.labels(act)) } catch (_: Throwable) { emptyList() }
            Http.post {
                val s = Sheet(act, "Drives on this box", "Videos on a drive you leave shown are listed on the Media page.")
                fun fill() {
                    val at = s.focusIndex(); s.clear()
                    if (roots.isEmpty()) s.text("No videos found. Plug in a USB drive and give the box a minute to scan it.")
                    roots.forEach { r ->
                        val hidden = r.path in Recs.hiddenSources
                        s.card(r.name, "${r.count} video${if (r.count == 1) "" else "s"}", if (hidden) "Hidden" else "Shown") { Recs.hiddenSources = if (hidden) Recs.hiddenSources - r.path else Recs.hiddenSources + r.path; fill(); changed() }
                    }
                    s.card("Done") { s.dismiss(); changed() }
                    s.focusAt(at)
                }
                fill(); s.show(); s.focusAt(0)
            }
        }
    }

    // ------------------------------------------------------------ folders for recordings and downloads

    /** The place and the folder inside it that [forRec] (recordings) or downloads are saved to. */
    fun saveTo(act: Activity, forRec: Boolean, changed: () -> Unit) {
        val what = if (forRec) "Recordings" else "Downloads"
        val s = Sheet(act, "$what go to", "A place, then the folder inside it. Each place remembers its own folder.")
        fun place() = RecStorage.resolve(act, if (forRec) Recs.recTarget else Recs.dlTarget)
        fun folder(id: String) = if (forRec) Recs.recFolder(id) else Recs.dlFolder(id)
        fun fill() {
            val at = s.focusIndex(); s.clear()
            val places = RecStorage.choices(act)
            val p = place()
            s.card("Place", if (p.isSmb) "A folder on a network share" else if (p.isDevice) "This box's own storage" else "A USB drive or card", p.label + (if (p.free > 0) " · " + VideoFiles.sizeText(p.free) + " free" else "")) {
                val n = places[(places.indexOfFirst { it.id == p.id }.coerceAtLeast(0) + 1) % places.size].id
                if (forRec) Recs.recTarget = n else Recs.dlTarget = n; fill()
            }
            s.card("Folder", "Tap to choose or make one", folder(p.id)) { browse(act, p, folder(p.id)) { f -> if (forRec) Recs.setRecFolder(p.id, f) else Recs.setDlFolder(p.id, f); fill() } }
            if (!p.isSmb) s.text("On this box and on drives, folders are inside the app's own storage space.")
            s.card("Done", highlighted = true) { s.dismiss(); changed() }
            s.focusAt(at)
        }
        fill(); s.show(); s.focusAt(0)
    }

    private fun dos(p: String) = p.trim('/').replace('/', '\\')

    private fun subfolders(act: Activity, p: RecStorage.Choice, path: String): List<String> = try {
        if (p.share != null) SmbClients.share(p.share).list(dos(path)).filter { (it.fileAttributes and com.hierynomus.msfscc.FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L && it.fileName != "." && it.fileName != ".." && !it.fileName.startsWith("$") && !it.fileName.startsWith(".") }.map { it.fileName }.sorted()
        else (File(p.dir ?: act.filesDir, path).listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.map { it.name } ?: emptyList()).sorted()
    } catch (_: Throwable) { emptyList() }

    private fun make(act: Activity, p: RecStorage.Choice, path: String) {
        if (p.share != null) { val d = SmbClients.share(p.share); var acc = ""; for (seg in path.split('/').filter { it.isNotEmpty() }) { acc = if (acc.isEmpty()) seg else "$acc/$seg"; if (!d.folderExists(dos(acc))) d.mkdir(dos(acc)) } }
        else File(p.dir ?: act.filesDir, path).mkdirs()
    }

    /** Folders one level at a time: open one, go up, make a new one, or use the one shown. */
    private fun browse(act: Activity, p: RecStorage.Choice, start: String, chosen: (String) -> Unit) {
        fun open(path0: String) {
            val path = RecStorage.clean(path0)
            val s = Sheet(act, p.label, "/" + path)
            s.card("Use this folder", "Files are saved in /$path", highlighted = true) { s.dismiss(); chosen(path) }
            if (path.isNotEmpty()) s.card("Up one folder") { s.dismiss(); open(path.substringBeforeLast('/', "")) }
            s.card("New folder here…") {
                s.dismiss()
                val n = Sheet(act, "New folder", "In /$path")
                val f = n.field("Folder name") { }
                n.card("Make it", highlighted = true) {
                    val name = RecStorage.safe(f.text.toString()).takeIf { f.text.isNotBlank() }
                    n.dismiss()
                    if (name == null) { open(path); return@card }
                    val target = if (path.isEmpty()) name else "$path/$name"
                    Http.background { val ok = try { make(act, p, target); true } catch (_: Throwable) { false }; Http.post { if (ok) open(target) else { Pop.toast(act, "Could not make that folder", true); open(path) } } }
                }
                n.card("Cancel") { n.dismiss(); open(path) }
                n.show(); f.requestFocus()
            }
            s.show(); s.focusAt(0)
            Http.background {
                val names = subfolders(act, p, path)
                Http.post { names.forEach { n -> s.card(n, null) { s.dismiss(); open(if (path.isEmpty()) n else "$path/$n") } } }
            }
        }
        open(start)
    }
}
