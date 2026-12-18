package com.github.jankoran90.showlyfin.feature.listen.kit

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import org.json.JSONObject

/**
 * FOLIANT (SHW-125) FL1 — paměť lišty filtrů: každá obrazovka (klíč [screen]) si pamatuje filtry,
 * řazení i hledaný text, podle Nastavení › Vzhled › Lišta filtrů buď i po restartu, nebo jen do
 * zavření appky, nebo vůbec. SharedPreferences (vzor SearchPrefs), JSON na obrazovku.
 */
object FilterMemoryPrefs {
    private const val PREFS = "slovo_filter_memory"
    const val MODE_ALWAYS = 0
    const val MODE_SESSION = 1
    const val MODE_OFF = 2
    val modeLabels = listOf("Ano, i po restartu", "Jen do zavření appky", "Ne")

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun mode(ctx: Context) = p(ctx).getInt("mode", MODE_ALWAYS).coerceIn(MODE_ALWAYS, MODE_OFF)
    fun setMode(ctx: Context, v: Int) {
        val e = p(ctx).edit().putInt("mode", v)
        if (v != MODE_ALWAYS) p(ctx).all.keys.filter { it.startsWith("s:") }.forEach { e.remove(it) }
        e.apply()
        if (v == MODE_OFF) session.clear()
    }

    /** Řádek „Pamatuju si: …“ pod lištou (zrušit vše jedním ✕). */
    fun showMemoryRow(ctx: Context) = p(ctx).getBoolean("memory_row", true)
    fun setShowMemoryRow(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("memory_row", v).apply()

    // „Jen do zavření appky“: drží se v procesu.
    private val session = HashMap<String, String>()

    /** Aktivní profil (`trakt_prefs.active_profile_id`, vzor LibraryPrefs) — filtry Nel a Honzy zvlášť (revize P2). */
    internal fun profileId(ctx: Context): Long =
        ctx.getSharedPreferences("trakt_prefs", Context.MODE_PRIVATE).getLong("active_profile_id", 0L)
    private fun key(ctx: Context, screen: String) = "s:p${profileId(ctx)}:$screen"

    internal fun load(ctx: Context, screen: String): FilterSnapshot = when (mode(ctx)) {
        MODE_ALWAYS -> FilterSnapshot.parse(p(ctx).getString(key(ctx, screen), null))
        MODE_SESSION -> FilterSnapshot.parse(session[key(ctx, screen)])
        else -> FilterSnapshot()
    }

    internal fun save(ctx: Context, screen: String, s: FilterSnapshot) {
        when (mode(ctx)) {
            MODE_ALWAYS -> p(ctx).edit().putString(key(ctx, screen), s.toJson()).apply()
            MODE_SESSION -> session[key(ctx, screen)] = s.toJson()
        }
    }
}

/** Filtry jedné obrazovky: hodnoty čipů (víc hodnot oddělených „|“), řazení, hledaný text. */
data class FilterSnapshot(
    val values: Map<String, String> = emptyMap(),
    val sort: String? = null,
    val query: String = "",
) {
    fun toJson(): String = JSONObject().apply {
        put("v", JSONObject(values))
        sort?.let { put("sort", it) }
        if (query.isNotEmpty()) put("q", query)
    }.toString()

    companion object {
        fun parse(raw: String?): FilterSnapshot {
            if (raw.isNullOrBlank()) return FilterSnapshot()
            return runCatching {
                val o = JSONObject(raw)
                val v = o.optJSONObject("v")
                FilterSnapshot(
                    values = v?.keys()?.asSequence()?.associateWith { v.getString(it) }?.filterValues { it.isNotBlank() }.orEmpty(),
                    sort = o.optString("sort").takeIf { it.isNotBlank() },
                    query = o.optString("q"),
                )
            }.getOrDefault(FilterSnapshot())
        }
    }
}

/**
 * Stav lišty jedné obrazovky; každá změna se hned uloží podle režimu paměti.
 * [defaults] = výchozí hodnoty čipů (např. Knihy: rozsah „Moje“), [defaultSort] = výchozí řazení.
 */
@Stable
class FilterBarState internal constructor(
    private val ctx: Context,
    private val screen: String,
    initial: FilterSnapshot,
    val defaults: Map<String, String>,
    val defaultSort: String?,
    /** false = hledaný text se neukládá ani nenačítá (žije jen na otevřené obrazovce, tester 2.0.3 karta autora). */
    val remembersQuery: Boolean = true,
) {
    var snapshot by mutableStateOf(if (remembersQuery) initial else initial.copy(query = ""))
        private set

    fun value(key: String): String? = snapshot.values[key] ?: defaults[key]
    val sort: String? get() = snapshot.sort ?: defaultSort
    val query: String get() = snapshot.query

    fun set(key: String, value: String?) = update(
        snapshot.copy(values = if (value.isNullOrBlank() || value == defaults[key]) snapshot.values - key else snapshot.values + (key to value)),
    )
    fun setSort(value: String?) = update(snapshot.copy(sort = value?.takeIf { it != defaultSort }))
    fun setQuery(value: String) = update(snapshot.copy(query = value))

    /** Co se liší od výchozího stavu (pro řádek „Pamatuju si“ a ✕). */
    val active: Boolean get() = snapshot.values.isNotEmpty() || snapshot.sort != null || (remembersQuery && snapshot.query.isNotBlank())
    fun clear() = update(FilterSnapshot())

    private fun update(s: FilterSnapshot) {
        snapshot = s
        FilterMemoryPrefs.save(ctx, screen, if (remembersQuery) s else s.copy(query = ""))
    }
}

@Composable
fun rememberFilterBarState(
    screen: String,
    defaults: Map<String, String> = emptyMap(),
    defaultSort: String? = null,
    rememberQuery: Boolean = true,
): FilterBarState {
    val ctx = LocalContext.current.applicationContext
    val profile = FilterMemoryPrefs.profileId(ctx)
    return remember(screen, profile) { FilterBarState(ctx, screen, FilterMemoryPrefs.load(ctx, screen), defaults, defaultSort, rememberQuery) }
}
