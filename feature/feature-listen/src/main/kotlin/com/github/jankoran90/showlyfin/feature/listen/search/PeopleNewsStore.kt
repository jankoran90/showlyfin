package com.github.jankoran90.showlyfin.feature.listen.search

import androidx.lifecycle.ViewModel
import com.github.jankoran90.showlyfin.data.uploader.warforum.PersonNews
import com.github.jankoran90.showlyfin.data.uploader.warforum.WarforumRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * P209 / N62 (user 2026-12-20 22:12 Ano „Upozornění na nové nahrávky uložených autorů“) — řada Domů s novinkami
 * autorů a čtenářů z Knihovny. Server vrací, co poprvé viděl po posledním otevření jejich karty
 * ([SavedPerson.seenAt]); otevřená karta novinky hned schová i bez nového dotazu (filtr tady).
 */
@Singleton
class PeopleNewsStore @Inject constructor(
    private val repo: WarforumRepository,
    private val people: SavedPeopleStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val fetched = MutableStateFlow<List<PersonNews>>(emptyList())
    @Volatile private var lastAt = 0L
    @Volatile private var lastQuery: Map<String, Long> = emptyMap()

    /** Novinky jen u lidí, kteří jsou pořád uložení, a novější než jejich poslední návštěva; nejnovější první. */
    val news: StateFlow<List<PersonNews>> = combine(fetched, people.people) { list, saved ->
        val seen = saved.associate { it.cid to it.seenAt }
        list.filter { n -> seen[n.cid]?.let { n.at > it } == true }
            .distinctBy { it.work?.ref ?: it.forum?.id }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        // Jiný dotaz (uložení, odebrání, otevřená karta, přepnutí profilu i se stejnými lidmi, sync z jiného
        // telefonu) → znovu; [refresh] bez force se ptá, kdykoli se dotaz liší od minulého (revize 2.0.16 P2).
        scope.launch {
            people.people.map { list -> list.associate { it.cid to it.seenAt } }.distinctUntilChanged().collect { refresh() }
        }
    }

    /** Dotaz na server; bez [force] nejvýš jednou za [MIN_GAP_MS] (návrat na Domů). */
    fun refresh(force: Boolean = false) {
        scope.launch {
            mutex.withLock {
                val query = people.people.value.associate { it.cid to it.seenAt }
                if (query.isEmpty()) {
                    fetched.value = emptyList()
                    lastQuery = query
                    return@withLock
                }
                val now = System.currentTimeMillis()
                // Jen vyšší „viděno“ (otevřená karta) nový dotaz nepotřebuje — novinky schová filtr [news] (revize kolo 3).
                val same = query.keys == lastQuery.keys && query.all { (cid, s) -> s >= (lastQuery[cid] ?: Long.MAX_VALUE) }
                if (!force && same && now - lastAt < MIN_GAP_MS) return@withLock
                val res = repo.peopleNews(query) ?: return@withLock Timber.w("[LIDE] novinky: dotaz selhal")
                fetched.value = res
                lastAt = now
                lastQuery = query
                Timber.i("[LIDE] novinky: %d u %d lidí", res.size, query.size)
            }
        }
    }

    private companion object {
        const val MIN_GAP_MS = 5 * 60_000L
    }
}

@HiltViewModel
class PeopleNewsViewModel @Inject constructor(private val store: PeopleNewsStore) : ViewModel() {
    val news: StateFlow<List<PersonNews>> = store.news
    fun refresh() = store.refresh()
}
