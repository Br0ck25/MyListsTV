package tv.myliststv.launcher.data

import android.content.Context
import tv.myliststv.launcher.App

/**
 * What a sync remembers (the time it last agreed with the account, and that a change is still unsent) belongs to the pairing it was made with. Sign out and
 * back in and the box has a new pairing: the old marks must not carry over, or a change that could never be sent while the old pairing was refused
 * (the server answers "not paired") would be sent as the account's whole list and replace what the account has. A box that has not agreed with the account
 * under its new pairing joins it again the first time: both lists are merged, and nothing on either side is lost.
 */
object SyncJoin {
    private fun sp() = App.instance.getSharedPreferences("syncjoin", Context.MODE_PRIVATE)

    /** The pairing of the signed-in account: the secret in its link ("" when signed out). */
    private fun pairing() = Prefs.accountLink.takeIf { it.isNotEmpty() }?.let { Pairing.targetOf(it) }.orEmpty()

    /** Decides from the pairing [then] this [part] last synced under and the pairing [now]: true when they are different and [then] is known. */
    internal fun differs(then: String, now: String) = then.isNotEmpty() && now.isNotEmpty() && then != now

    /**
     * True once when [part] (a kind of sync, for this profile) was last synced under another pairing than the one in use now, and the pairing is remembered. The caller then
     * forgets its marks so the next pull is a first join. The first time a part is seen it is only remembered (a box from before this check keeps its marks).
     */
    fun repaired(part: String): Boolean {
        val k = Profiles.key("for:$part"); val now = pairing()
        if (now.isEmpty()) return false
        val then = sp().getString(k, "").orEmpty()
        if (then == now) return false
        sp().edit().putString(k, now).apply()
        return differs(then, now)
    }
}
