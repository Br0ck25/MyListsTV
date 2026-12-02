package tv.myliststv.launcher.data

/**
 * "Channels from": which region's (or language's) channels a game lists. A channel says where it is from in its name ("UK: Sky Sports", "ES | ESPN", "[UK]") or its
 * group; it counts as from a language other than English when that says so, else from a region. Worked out from the names alone, so changing it is instant.
 */
object SportsRegions {
    const val ENGLISH = "EN"
    private val ENGLISH_REGIONS = setOf("UK", "US", "IE", "CA", "AU")

    private val REGION_WORDS = mapOf(
        "UK" to listOf("uk", "gb", "united kingdom", "britain", "england", "scotland"),
        "IE" to listOf("ie", "ireland", "irish", "irl", "eir"),
        "US" to listOf("us", "usa", "united states"),
        "CA" to listOf("ca", "canada", "can"),
        "AU" to listOf("au", "aus", "australia", "nz", "new zealand"),
    )
    private val LANGUAGE_WORDS = mapOf(
        "es" to listOf("es", "esp", "spain", "spanish", "espanol", "latino", "latin", "latam", "mx", "mexico", "argentina", "deportes"),
        "fr" to listOf("fr", "fra", "france", "french", "francais"),
        "de" to listOf("de", "ger", "germany", "german", "deutsch", "deutschland"),
        "it" to listOf("it", "ita", "italy", "italia", "italian", "italiano"),
        "pt" to listOf("pt", "por", "portugal", "portuguese", "br", "brasil", "brazil"),
        "nl" to listOf("nl", "netherlands", "dutch", "nederland"),
        "pl" to listOf("pl", "poland", "polish", "polska"),
        "tr" to listOf("tr", "turkey", "turkish", "turkiye"),
        "ar" to listOf("arabic", "arab", "mena"),
        "ru" to listOf("ru", "russia", "russian"),
    )
    private val TAG = Regex("[\\[(]([A-Za-z]{2,3})[\\])]")

    /** Every choice for Sports settings. */
    val all: List<Pair<String, String>> = listOf(
        "" to "All regions", ENGLISH to "English (UK, US, Ireland, Canada, Australia)", "UK" to "United Kingdom", "US" to "United States", "IE" to "Ireland", "CA" to "Canada", "AU" to "Australia & New Zealand",
        "lang:es" to "Spanish", "lang:fr" to "French", "lang:de" to "German", "lang:it" to "Italian", "lang:pt" to "Portuguese", "lang:nl" to "Dutch", "lang:pl" to "Polish", "lang:tr" to "Turkish", "lang:ar" to "Arabic", "lang:ru" to "Russian",
    )

    fun name(code: String): String = all.firstOrNull { it.first == code }?.second ?: code
    fun shortName(code: String): String = when (code) { "" -> "All regions"; ENGLISH -> "English"; "US" -> "USA"; "AU" -> "Australia"; else -> if (code.startsWith("lang:")) name(code) else code }

    private fun norm(s: String) = " " + s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim() + " "
    private fun has(text: String, w: String) = text.contains(" $w ")
    private fun prefix(ch: LiveTv.Channel) = if (ch.name.contains(':') || ch.name.contains('|')) norm(ch.name.substringBefore(':').substringBefore('|').take(16)) else " "
    private fun tags(ch: LiveTv.Channel) = norm(TAG.findAll(ch.name).joinToString(" ") { it.groupValues[1] })

    private fun language(ch: LiveTv.Channel): String? {
        val p = prefix(ch); val t = tags(ch); val g = norm(ch.group.substringBefore('|').substringBefore(':'))
        return LANGUAGE_WORDS.entries.firstOrNull { (_, w) -> w.any { has(p, it) || has(t, it) || (it.length > 3 && has(g, it)) } }?.key
    }

    /** A language ("lang:es"), else a region ("UK"), as the channel's name or group says; null when it does not say. */
    fun code(ch: LiveTv.Channel): String? {
        language(ch)?.let { return "lang:$it" }
        val p = prefix(ch); val t = tags(ch); val g = norm(ch.group)
        return REGION_WORDS.entries.firstOrNull { (_, w) -> w.any { has(p, it) || has(t, it) || has(g, it) } }?.key
    }

    fun includes(ch: LiveTv.Channel, choice: String): Boolean = choice.isBlank() || code(ch).let { c -> when { c == null -> false; choice == ENGLISH -> c in ENGLISH_REGIONS; else -> c == choice } }

    /** How much a channel is preferred for any game: 2 in a group the viewer chose, 1 from the chosen region, -1 in another language than the TV's, else 0. */
    fun rank(ch: LiveTv.Channel, groups: Set<String>, region: String, myLanguage: String = java.util.Locale.getDefault().language.lowercase()): Int = when {
        groups.isNotEmpty() && ch.group.lowercase().trim() in groups -> 2
        region.isNotBlank() && includes(ch, region) -> 1
        language(ch)?.let { it != myLanguage } == true -> -1
        else -> 0
    }
}
