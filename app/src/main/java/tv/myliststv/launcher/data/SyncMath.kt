package tv.myliststv.launcher.data

/** The rule both Stremio and Nuvio use to keep a set (the watched marks of a title) the same on this box and in the account. */
object SyncMath {
    /** What to change where. */
    class Delta(val localAdd: Set<String>, val localRemove: Set<String>, val remoteAdd: Set<String>, val remoteRemove: Set<String>) {
        val none get() = localAdd.isEmpty() && localRemove.isEmpty() && remoteAdd.isEmpty() && remoteRemove.isEmpty()
    }

    /**
     * [local] is what this box holds, [remote] what the account holds, [last] what both held after the last sync (null the first time).
     * What was added or removed on one side since [last] is done on the other, so a mark taken off in the Stremio or Nuvio app is taken off here too, and the other way round.
     * The first time the two are joined (nothing is removed from either side).
     */
    fun delta(local: Set<String>, remote: Set<String>, last: Set<String>?): Delta {
        if (last == null) return Delta(remote - local, emptySet(), local - remote, emptySet())
        val addedLocal = local - last; val removedLocal = last - local
        val addedRemote = remote - last; val removedRemote = last - remote
        return Delta(
            localAdd = addedRemote - local, localRemove = removedRemote.filter { it in local && it !in addedLocal }.toSet(),
            remoteAdd = addedLocal - remote, remoteRemove = removedLocal.filter { it in remote && it !in addedRemote }.toSet(),
        )
    }

    /** What both sides hold once [d] is done (and the pushes went through): the set to remember as "last". */
    fun after(local: Set<String>, d: Delta): Set<String> = (local + d.localAdd) - d.localRemove
}
