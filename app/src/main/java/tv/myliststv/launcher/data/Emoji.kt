package tv.myliststv.launcher.data

/** Addons decorate names with emoji (a trophy before a league, a TV before a channel). They are taken out of what an addon names: its own name, its catalogs, its titles and its channels. */
object Emoji {
    private fun picture(cp: Int) = cp in 0x1F000..0x1FFFF || cp in 0x2300..0x23FF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF || cp == 0xFE0F || cp == 0x200D || cp == 0x20E3

    /** [s] without its emoji (and the spaces they leave); unchanged when nothing else would be left. */
    fun strip(s: String): String {
        if (s.isEmpty()) return s
        val out = StringBuilder()
        s.codePoints().forEach { if (!picture(it)) out.appendCodePoint(it) }
        return out.toString().replace(Regex(" {2,}"), " ").trim().ifEmpty { s }
    }
}
