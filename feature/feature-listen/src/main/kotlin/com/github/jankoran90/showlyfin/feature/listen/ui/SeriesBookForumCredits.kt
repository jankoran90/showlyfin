package com.github.jankoran90.showlyfin.feature.listen.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.jankoran90.showlyfin.data.uploader.warforum.WfRecording
import com.github.jankoran90.showlyfin.feature.listen.books.KnihaSeed
import com.github.jankoran90.showlyfin.feature.listen.kit.CreditRole
import com.github.jankoran90.showlyfin.feature.listen.kit.CreditsLine
import com.github.jankoran90.showlyfin.feature.listen.kit.LocalOpenBook
import com.github.jankoran90.showlyfin.feature.listen.kit.LocalOpenPerson
import com.github.jankoran90.showlyfin.feature.listen.kit.splitPeople

/**
 * Hlavička knihy z dílů, když jde o nahrávku z fóra (user 20. 12. „vše musí být s vazbou, je to jako album pod
 * umělcem“): autor ›, čte ›, a „Karta knihy · Verze ›“ = karta knihy s jinými verzemi téhož díla.
 */
@Composable
internal fun SeriesBookForumCredits(r: WfRecording) {
    val openPerson = LocalOpenPerson.current
    CreditsLine(
        CreditRole.AUTHOR, splitPeople(r.author), openPerson,
        modifier = Modifier.fillMaxWidth(), showLabel = false, textAlign = TextAlign.Center, maxLines = 1,
        trailing = if (openPerson != null) " ›" else null,
    )
    CreditsLine(
        CreditRole.READS, splitPeople(r.interpret), openPerson,
        modifier = Modifier.fillMaxWidth(), showLabel = true, textAlign = TextAlign.Center, maxLines = 1,
        style = MaterialTheme.typography.bodySmall,
    )
    LocalOpenBook.current?.let { open ->
        Text(
            "Karta knihy · Verze ›",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clickable { open(KnihaSeed.of(r)) }.padding(vertical = 6.dp),
        )
    }
}
