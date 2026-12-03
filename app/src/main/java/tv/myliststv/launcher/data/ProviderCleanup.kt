package tv.myliststv.launcher.data

/**
 * Signing out of Stremio or Nuvio, with the choice to take away what came from it: the add-ons it brought (so their rows leave Home), the library titles
 * it synced, Continue Watching and the watched marks. Without the choice the account just stops syncing and everything stays.
 */
object ProviderCleanup {
    fun stremio() {
        val addons = StremioApi.getSet("addonsSeen").orEmpty(); val titles = StremioApi.getSet("synced").orEmpty()
        StremioSync.signOut(); wipe(addons, titles)
    }

    fun nuvio() {
        val addons = NuvioApi.getSet("addonsSeen").orEmpty(); val titles = NuvioApi.getSet("synced").orEmpty()
        NuvioSync.signOut(); wipe(addons, titles)
    }

    private fun wipe(addons: Set<String>, titles: Set<String>) {
        addons.forEach { u -> AddonStore.remove(u); AddonStore.normalize(u)?.let { AddonStore.remove(it) } }
        if (titles.isNotEmpty()) Library.setFromAccount(Library.all().filter { it.id !in titles })
        WatchStore.all().forEach { WatchStore.remove(it.metaId) }
        Watched.clearAll()
        AddonStore.needsRefresh = true
    }
}
