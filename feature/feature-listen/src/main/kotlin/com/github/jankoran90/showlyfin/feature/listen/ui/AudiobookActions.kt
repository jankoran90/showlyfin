package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.jankoran90.showlyfin.data.abs.model.Audiobook
import com.github.jankoran90.showlyfin.data.abs.model.BatchDownloadProgress

/**
 * User (2026-08-15) — long press na audioknihu dřív rovnou otevřel editaci; teď nabídne menu:
 * „Stáhnout" (jen když online a ještě není stažená) a „Upravit" (metadata/obálka/vyhledání, dřívější
 * chování). Sdílený sheet [ListenEpisodeActionSheet] (stejný jako u epizod podcastů).
 * User (2026-08-15 16:49) — u rozposlouchané knihy (progress>0, nedočtená) navíc „Reset poslechu"
 * (smaže progress) / „Označit jako poslechnuté", decentně schované za long-press, ne jako tlačítko
 * přímo na kartě (ať se nedá omylem trefit).
 */
@Composable
fun AudiobookActionSheet(
    book: Audiobook,
    canDownload: Boolean,
    onDownload: () -> Unit,
    /** null = „Upravit" se nenabídne (dětský profil, audit 2026-10-12). */
    onEdit: (() -> Unit)?,
    onResetProgress: (() -> Unit)?,
    onMarkFinished: (() -> Unit)?,
    onDismiss: () -> Unit,
    /** PROFIL (2026-08-16) — „Sdílet s…"/„Přestat sdílet" akce, jedna na ostatní dospělý profil. */
    shareActions: List<ListenEpisodeAction> = emptyList(),
    /** User (2026-08-16) — „V knihovně: …" info řádek (vlastník + komu je nasdíleno). */
    infoLine: String? = null,
    /** EXCISE (2026-08-19) — „Smazat" (soft, archivováno na serveru); null = akce se vůbec nenabídne
     * (server-side ownership check appku ochrání i kdyby klient omylem dovolil víc, tohle je jen UI). */
    onDelete: (() -> Unit)? = null,
    /** User 2026-10-13 („long-press nabízí jen stažení, ne odstranění") — práce se staženou knihou. */
    isDownloaded: Boolean = false,
    onDeleteDownload: (() -> Unit)? = null,
    onRedownload: (() -> Unit)? = null,
    /** MA2: akce na začátek nabídky (Knihy s čipem Maty: Otevřít detail, Pustit sobě). */
    leadingActions: List<ListenEpisodeAction> = emptyList(),
) {
    val inProgress = book.progress > 0.001 && !book.isFinished
    ListenEpisodeActionSheet(
        title = book.title,
        infoLine = infoLine,
        actions = leadingActions + listOfNotNull(
            if (!isDownloaded) ListenEpisodeAction(Icons.Rounded.Download, "Stáhnout", enabled = canDownload, onClick = onDownload) else null,
            if (isDownloaded) onRedownload?.let {
                ListenEpisodeAction(Icons.Rounded.Refresh, "Stáhnout znovu", onClick = it)
            } else null,
            if (isDownloaded) onDeleteDownload?.let {
                ListenEpisodeAction(
                    Icons.Rounded.DeleteOutline, "Odstranit z telefonu",
                    confirmMessage = "Stažená kniha se smaže z telefonu. Na serveru zůstane, poslouchat jde dál online.",
                    onClick = it,
                )
            } else null,
            onEdit?.let { ListenEpisodeAction(Icons.Rounded.Edit, "Upravit", onClick = it) },
            if (inProgress && onResetProgress != null) {
                ListenEpisodeAction(
                    Icons.Rounded.Close, "Ukončit poslech",
                    confirmMessage = "Smaže se uložená pozice poslechu a kniha zmizí z Domů z „Pokračovat“.",
                    onClick = onResetProgress,
                )
            } else null,
            if (inProgress && onMarkFinished != null) {
                ListenEpisodeAction(
                    Icons.Rounded.CheckCircle, "Označit jako poslechnuté",
                    confirmMessage = "Kniha se označí jako dočtená a zmizí z Domů z „Pokračovat“.",
                    onClick = onMarkFinished,
                )
            } else null,
        ) + shareActions + listOfNotNull(
            onDelete?.let {
                ListenEpisodeAction(
                    Icons.Rounded.Delete, "Smazat",
                    confirmMessage = "Kniha zmizí z appky. Soubory zůstanou na serveru, dá se vrátit zpět.",
                    onClick = it,
                )
            },
        ),
        onDismiss = onDismiss,
    )
}

/**
 * User (2026-08-15) — „stáhnout vše": řádek nad gridem, viditelný jen když je co stahovat a je se
 * čím připojit. Během dávky (user: „kde vidím místo stáhnout vše staženo 20/50") se tlačítko
 * nahradí textem s průběhem, dokud [progress] neskončí (null).
 */
@Composable
fun DownloadAllRow(progress: BatchDownloadProgress?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        if (progress != null) {
            Text(
                "Stahuji ${progress.completed}/${progress.total}…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp),
            )
        } else {
            TextButton(onClick = onClick) {
                Text("Stáhnout vše", color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
