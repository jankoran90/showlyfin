package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.jankoran90.showlyfin.core.ui.tokens.Spacing
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook
import com.github.jankoran90.showlyfin.data.uploader.model.SourceSearchResult

/**
 * Samostatná stránka Procházet — cíl „Vše ›“ z polic u titulu a z Audioteky (user 2026-12-14 19:05: „proklik do
 * daného žánru / autora / hlavních herců“): kategorie, herec (`herec:`) nebo autor (`autor:`), s podsekcemi,
 * řazením, hledáním jen v ní a u člověka i s jeho knihami z Audioteky.
 */
@Composable
fun SpokenBrowsePage(
    cid: String,
    title: String,
    onBack: () -> Unit,
    onOpenWork: (SourceSearchResult) -> Unit,
    modifier: Modifier = Modifier,
    kids: Boolean = false,
    onOpenAudioteka: ((AtBook) -> Unit)? = null,
    viewModel: SpokenBrowseViewModel = hiltViewModel(key = "browse-page-$cid"),
) {
    LaunchedEffect(cid, kids) { viewModel.kids = kids; viewModel.open(cid, title) }
    val state by viewModel.category.collectAsStateWithLifecycle()
    Column(modifier.statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(end = Spacing.l), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Zpět") }
            Text(
                state.title.ifBlank { title },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            placeholder = { Text("Hledat v: " + state.title.ifBlank { title }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.l, vertical = Spacing.xs),
        )
        SpokenCategoryContent(
            state = state,
            onGenre = viewModel::setGenre,
            onTopic = viewModel::setTopic,
            onDecade = viewModel::setDecade,
            onYears = viewModel::setYears,
            onActor = viewModel::setActor,
            onKind = viewModel::setKind,
            onSort = viewModel::setSort,
            onOpenWork = onOpenWork,
            onRetry = viewModel::retry,
            onOpenAudioteka = if (kids) null else onOpenAudioteka,
            onForKids = if (kids) null else viewModel::setForKids,
        )
    }
}
