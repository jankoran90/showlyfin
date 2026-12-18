package com.github.jankoran90.showlyfin.feature.listen.books

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.github.jankoran90.showlyfin.data.abs.model.BatchDownloadProgress
import com.github.jankoran90.showlyfin.feature.listen.ui.RowSize

/** ⋮ v liště Knih: mřížka / seznam ve 3 velikostech a Stáhnout vše (dřív ikony staré lišty knihovny). */
@Composable
internal fun KnihyMoreMenu(
    listMode: Boolean,
    rowSize: RowSize,
    onView: (list: Boolean, size: RowSize) -> Unit,
    batch: BatchDownloadProgress?,
    onDownloadAll: (() -> Unit)?,
    onOpenCollections: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "Zobrazení a další volby") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Mřížka obalů") },
                leadingIcon = { if (!listMode) Icon(Icons.Rounded.Check, contentDescription = null) },
                onClick = { open = false; onView(false, rowSize) },
            )
            RowSize.entries.forEach { size ->
                DropdownMenuItem(
                    text = { Text("Seznam – ${size.label.lowercase()}") },
                    leadingIcon = { if (listMode && size == rowSize) Icon(Icons.Rounded.Check, contentDescription = null) },
                    onClick = { open = false; onView(true, size) },
                )
            }
            onOpenCollections?.let { go ->
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Moje kolekce") },
                    leadingIcon = { Icon(Icons.Rounded.CollectionsBookmark, contentDescription = null) },
                    onClick = { open = false; go() },
                )
            }
            if (batch != null || onDownloadAll != null) HorizontalDivider()
            if (batch != null) {
                DropdownMenuItem(
                    text = { Text("Stahuji ${batch.completed}/${batch.total}…") },
                    leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    enabled = false,
                    onClick = {},
                )
            } else if (onDownloadAll != null) {
                DropdownMenuItem(
                    text = { Text("Stáhnout všechny audioknihy") },
                    leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                    onClick = { open = false; onDownloadAll() },
                )
            }
        }
    }
}
