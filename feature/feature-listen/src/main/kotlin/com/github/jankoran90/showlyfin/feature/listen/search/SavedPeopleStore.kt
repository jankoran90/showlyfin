package com.github.jankoran90.showlyfin.feature.listen.search

import android.content.Context
import androidx.lifecycle.ViewModel
import com.github.jankoran90.showlyfin.core.data.ProfileRepository
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** Autor nebo čtenář / herec uložený do Knihovny; [cid] = kategorie Procházet („autor:…“, „herec:…“). */
data class SavedPerson(val cid: String, val name: String, val photo: String? = null) {
    val isAuthor: Boolean get() = cid.startsWith(SpokenBrowseViewModel.AUTHOR_PREFIX)
}

/**
 * N58 (user 2026-12-20 20:03 a 21:11: „chci mít možnost přidat do knihovny autora nebo vypravěče nebo další“) —
 * autoři a čtenáři v Knihovně, per profil v telefonu (vzor [SavedWorksStore]), nejnovější první.
 */
@Singleton
class SavedPeopleStore @Inject constructor(
    @ApplicationContext context: Context,
    profileRepository: ProfileRepository,
) {
    private val prefs = context.getSharedPreferences("slovo_saved_people", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val type = object : TypeToken<List<SavedPerson>>() {}.type
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var profileKey: String? = null

    private val _people = MutableStateFlow<List<SavedPerson>>(emptyList())
    val people: StateFlow<List<SavedPerson>> = _people.asStateFlow()

    init {
        scope.launch {
            profileRepository.activeProfile
                .map { p -> p?.profileUuid?.takeIf { it.isNotBlank() } }
                .distinctUntilChanged()
                .collect { key ->
                    val loaded = key?.let(::load).orEmpty()
                    // Klíč a seznam naráz pod zámkem toggle (jinak by se uložil seznam předchozího profilu pod nový).
                    synchronized(this@SavedPeopleStore) {
                        profileKey = key
                        _people.value = loaded
                    }
                }
        }
    }

    private fun load(key: String): List<SavedPerson> = runCatching {
        prefs.getString("p:$key", null)?.let { gson.fromJson<List<SavedPerson>>(it, type) }.orEmpty()
    }.onFailure { Timber.w(it, "[LIDE] čtení selhalo") }.getOrDefault(emptyList())

    fun isSaved(cid: String): Boolean = _people.value.any { it.cid == cid }

    /** Přidá / odebere; true = teď je v Knihovně, null = bez profilu. Fotku doplní, když ji karta zná až později. */
    @Synchronized
    fun toggle(person: SavedPerson): Boolean? {
        val key = profileKey ?: return null
        val exists = isSaved(person.cid)
        val list = if (exists) _people.value.filterNot { it.cid == person.cid } else listOf(person) + _people.value
        save(key, list)
        Timber.i("[LIDE] %s %s", if (exists) "odebráno" else "uloženo", person.cid)
        return !exists
    }

    /** Karta autora načetla portrét později než uložení → doplnit ho do Knihovny. */
    @Synchronized
    fun updatePhoto(cid: String, photo: String?) {
        val key = profileKey ?: return
        if (photo.isNullOrBlank()) return
        val cur = _people.value
        if (cur.none { it.cid == cid && it.photo != photo }) return
        save(key, cur.map { if (it.cid == cid) it.copy(photo = photo) else it })
    }

    private fun save(key: String, list: List<SavedPerson>) {
        _people.value = list
        prefs.edit().putString("p:$key", gson.toJson(list)).apply()
    }
}

@HiltViewModel
class SavedPeopleViewModel @Inject constructor(private val store: SavedPeopleStore) : ViewModel() {
    val people: StateFlow<List<SavedPerson>> = store.people
    fun toggle(person: SavedPerson): Boolean? = store.toggle(person)
    fun updatePhoto(cid: String, photo: String?) = store.updatePhoto(cid, photo)
}
