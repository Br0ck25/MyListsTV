package tv.myliststv.launcher.data

/**
 * Two places that each keep a copy of some settings, told apart from "who changed it" by what they last agreed on: a value that differs from the agreed one has
 * been changed on that side. A change on one side goes to the other; when both changed the same one, [remote] wins (an account's value is what the other apps show).
 * A first join ([synced] null) takes the account's value where it has one and sends this box's where it has none.
 */
object ThreeWay {
    /** [local] and [remote]: the values each side should now hold (only the ones that differ). [next]: what both now agree on. */
    class Result(val local: Map<String, String>, val remote: Map<String, String>, val next: Map<String, String>)

    fun resolve(synced: Map<String, String>?, remote: Map<String, String>, local: Map<String, String>): Result {
        val setLocal = HashMap<String, String>(); val setRemote = HashMap<String, String>(); val next = HashMap<String, String>()
        for (k in remote.keys + local.keys) {
            val r = remote[k]; val l = local[k]; val s = synced?.get(k)
            val v = when {
                synced == null -> r ?: l
                r != null && r != s -> r
                l != null && l != s -> l
                else -> r ?: l
            } ?: continue
            next[k] = v
            if (v != l) setLocal[k] = v
            if (v != r) setRemote[k] = v
        }
        return Result(setLocal, setRemote, next)
    }
}
