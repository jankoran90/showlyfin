package com.github.jankoran90.showlyfin.feature.listen.kit

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import com.github.jankoran90.showlyfin.feature.listen.search.SpokenBrowseViewModel

/**
 * FOLIANT (SHW-125) JD1 / C6 — jeden slovník obsazení pro celou appku: **Autor · Čte · Hrají · Režie**
 * (dřív „Hrají“, „Herci a čtenáři“, „Čte:“, „Hraje X“). [prefix] = stránka člověka (`autor:` / `herec:`).
 */
enum class CreditRole(val label: String, val prefix: String) {
    AUTHOR("Autor", SpokenBrowseViewModel.AUTHOR_PREFIX),
    READS("Namluvil", SpokenBrowseViewModel.ACTOR_PREFIX),
    CAST("Hrají", SpokenBrowseViewModel.ACTOR_PREFIX),
    DIRECTOR("Režie", SpokenBrowseViewModel.ACTOR_PREFIX),
}

/** Rejstřík lidí, kteří čtou a hrají (Hledat, Procházet). */
const val PEOPLE_INDEX_LABEL = "Čtou a hrají"

/** „Jan Pivec, Hana Maciuchová & Josef Somr a další“ → jména (ABS má čtenáře jako jeden řetězec). */
fun splitPeople(raw: String?): List<String> =
    raw.orEmpty()
        .split(',', ';', '&', '/')
        .flatMap { it.split(Regex("\\s+a\\s+")) }
        .map { it.trim().trimEnd('.') }
        .filter { it.isNotBlank() && !it.equals("další", ignoreCase = true) && !it.equals("a další", ignoreCase = true) }
        .distinct()

/** Tester 2.0.3 (Boj o ostrov „Namluvil Arthur Ransome“): ABS má u části knih v čtenáři autora → autora vynech. */
fun readersOf(narrator: String?, author: String?): List<String> {
    val authors = splitPeople(author).map { it.lowercase() }.toSet()
    return splitPeople(narrator).filter { it.lowercase() !in authors }
}

/**
 * Řádek „Čte Jan Pivec, Hana Maciuchová“ — každé jméno je odkaz na stránku člověka
 * ([onOpenPerson] (cid, jméno)); bez [onOpenPerson] jen text. Prázdné jméno → nic.
 */
@Composable
fun CreditsLine(
    role: CreditRole,
    people: List<String>,
    onOpenPerson: ((cid: String, name: String) -> Unit)?,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    textAlign: TextAlign? = null,
    maxLines: Int = 2,
    /** Za jmény (hlavička detailu: „Steinbeck ›“ = proklik na autora). */
    trailing: String? = null,
) {
    if (people.isEmpty()) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.onSurface))
    val text = buildAnnotatedString {
        if (showLabel) append(role.label + " ")
        people.forEachIndexed { i, name ->
            if (i > 0) append(", ")
            if (onOpenPerson != null) {
                withLink(LinkAnnotation.Clickable(tag = role.prefix + name, styles = link) { onOpenPerson(role.prefix + name, name) }) {
                    append(name)
                }
            } else append(name)
        }
        trailing?.let { append(it) }
    }
    Text(text, modifier = modifier, style = style, color = muted, textAlign = textAlign, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
