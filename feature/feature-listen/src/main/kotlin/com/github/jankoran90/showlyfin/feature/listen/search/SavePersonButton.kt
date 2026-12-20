package com.github.jankoran90.showlyfin.feature.listen.search

import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** N58: „Do knihovny“ v liště karty autora / čtenáře (záložka jako u her a humoru). */
@Composable
fun SavePersonButton(cid: String, name: String, photo: String?) {
    val vm: SavedPeopleViewModel = hiltViewModel(key = "saved-people")
    val people by vm.people.collectAsStateWithLifecycle()
    val saved = people.any { it.cid == cid }
    val ctx = LocalContext.current
    LaunchedEffect(saved, photo) { if (saved) vm.updatePhoto(cid, photo) }
    // P209 / N62: otevřená karta uloženého člověka = jeho novinky na Domů jsou viděné (i na ostatních zařízeních).
    LaunchedEffect(saved, cid) { if (saved) vm.markSeen(cid) }
    IconButton(onClick = {
        when (vm.toggle(SavedPerson(cid, name, photo))) {
            true -> Toast.makeText(ctx, "$name je v Knihovně", Toast.LENGTH_SHORT).show()
            false -> Toast.makeText(ctx, "$name odebrán z Knihovny", Toast.LENGTH_SHORT).show()
            null -> Unit
        }
    }) {
        Icon(
            if (saved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
            contentDescription = if (saved) "Odebrat z Knihovny" else "Do knihovny",
            tint = if (saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}
