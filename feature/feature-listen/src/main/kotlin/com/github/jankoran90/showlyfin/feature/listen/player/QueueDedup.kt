package com.github.jankoran90.showlyfin.feature.listen.player

/**
 * Katalog #25 OP3 (tester FS1: „Babička je ve frontě dvakrát i s kapitolami“): fronta bez dvojitých položek.
 * Táž položka = stejné id dílu, stejná síťová adresa nahrávky, nebo (mimo díly knihy, ty mají dané pořadí)
 * stejný název v témže pořadu. Ponechá se první výskyt; právě hraný díl má přednost před svou kopií.
 */
internal fun dedupQueue(list: List<QueuedEpisode>, currentId: String?): List<QueuedEpisode> {
    if (list.size < 2) return list
    val currentKeys = list.firstOrNull { it.episodeId == currentId }?.let(::sameItemKeys).orEmpty()
    val seen = HashSet<String>()
    val out = ArrayList<QueuedEpisode>(list.size)
    var currentKept = false
    for (q in list) {
        val keys = sameItemKeys(q)
        val isCurrent = q.episodeId == currentId && !currentKept
        if (!isCurrent && (keys.any { it in seen } || keys.any { it in currentKeys })) continue
        if (isCurrent) currentKept = true
        seen += keys
        out += q
    }
    return if (out.size == list.size) list else out
}

private fun sameItemKeys(q: QueuedEpisode): List<String> = buildList {
    add("id:" + q.episodeId)
    q.direct?.url?.takeIf { it.startsWith("http") }?.let { add("url:$it") }
    if (!q.bookPart) {
        val title = norm(q.title)
        if (title.isNotEmpty()) add("t:$title|" + (q.podcastTitle?.let(::norm)?.takeIf { it.isNotEmpty() } ?: q.itemId))
    }
}

private fun norm(s: String): String = s.trim().lowercase().replace(Regex("\\s+"), " ")
