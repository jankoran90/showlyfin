package com.github.jankoran90.showlyfin.feature.listen.audioteka

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtBook
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtRelated
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AtSeries
import com.github.jankoran90.showlyfin.data.uploader.audioteka.AudiotekaRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Načítání ze serveru: [Loading] → [Ready] / [Failed] (síť, server) / [Empty] (opravdu nic). */
sealed interface AtLoad<out T> {
    data object Idle : AtLoad<Nothing>
    data object Loading : AtLoad<Nothing>
    data object Failed : AtLoad<Nothing>
    data object Empty : AtLoad<Nothing>
    data class Ready<T>(val data: T) : AtLoad<T>
}

/** Katalog Audioteky — hledání (user 2026-11-03: „samostatné hledání jako v páteři"). */
@HiltViewModel
class AudiotekaSearchViewModel @Inject constructor(
    private val repo: AudiotekaRepository,
    private val owned: AudiotekaOwnedFilter,
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val _result = MutableStateFlow<AtLoad<List<AtBook>>>(AtLoad.Idle)
    val result: StateFlow<AtLoad<List<AtBook>>> = _result.asStateFlow()
    private var job: Job? = null

    fun setQuery(q: String) {
        _query.value = q
        job?.cancel()
        if (q.trim().length < 2) {
            _result.value = AtLoad.Idle
            return
        }
        job = viewModelScope.launch {
            delay(450)
            run(q.trim())
        }
    }

    fun retry() {
        val q = _query.value.trim()
        if (q.length < 2) return
        job?.cancel()
        job = viewModelScope.launch { run(q) }
    }

    private suspend fun run(q: String) {
        _result.value = AtLoad.Loading
        val items = repo.search(q)?.let { owned.apply(it) }
        _result.value = when {
            items == null -> AtLoad.Failed
            items.isEmpty() -> AtLoad.Empty
            else -> AtLoad.Ready(items)
        }
    }
}

/** Detail katalogové knihy + návrhy (série, kolekce, autor, interpret, kategorie). */
@HiltViewModel
class AudiotekaBookViewModel @Inject constructor(
    private val repo: AudiotekaRepository,
    private val owned: AudiotekaOwnedFilter,
) : ViewModel() {
    private val _state = MutableStateFlow<AtLoad<AtRelated>>(AtLoad.Idle)
    val state: StateFlow<AtLoad<AtRelated>> = _state.asStateFlow()
    private var loadedId: String? = null

    fun load(bookId: String, force: Boolean = false) {
        if (!force && loadedId == bookId && _state.value is AtLoad.Ready) return
        loadedId = bookId
        _state.value = AtLoad.Loading
        viewModelScope.launch {
            val r = repo.related(bookId)?.let { owned.apply(it) }
            _state.value = if (r?.detail == null) AtLoad.Failed else AtLoad.Ready(r)
        }
    }
}

/** Série / kolekce Audioteky (výsledek hledání typu série). */
@HiltViewModel
class AudiotekaSeriesViewModel @Inject constructor(
    private val repo: AudiotekaRepository,
    private val owned: AudiotekaOwnedFilter,
) : ViewModel() {
    private val _state = MutableStateFlow<AtLoad<AtSeries>>(AtLoad.Idle)
    val state: StateFlow<AtLoad<AtSeries>> = _state.asStateFlow()
    private var loadedId: String? = null

    fun load(seriesId: String, force: Boolean = false) {
        if (!force && loadedId == seriesId && _state.value is AtLoad.Ready) return
        loadedId = seriesId
        _state.value = AtLoad.Loading
        viewModelScope.launch {
            val s = repo.series(seriesId)?.let { it.copy(items = owned.apply(it.items)) }
            _state.value = when {
                s == null -> AtLoad.Failed
                s.items.isEmpty() -> AtLoad.Empty
                else -> AtLoad.Ready(s)
            }
        }
    }
}

/**
 * Návrhy u knihy z NAŠÍ knihovny (detail audioknihy ABS): kniha → Audioteka (shoda názvu + autora)
 * → související. Nenalezená kniha = žádná sekce (raději nic než cizí kniha).
 */
@HiltViewModel
class AudiotekaSuggestionsViewModel @Inject constructor(
    private val repo: AudiotekaRepository,
    private val owned: AudiotekaOwnedFilter,
) : ViewModel() {
    private val _state = MutableStateFlow<AtLoad<AtRelated>>(AtLoad.Idle)
    val state: StateFlow<AtLoad<AtRelated>> = _state.asStateFlow()
    private var key: String? = null

    fun load(title: String, author: String?) {
        val k = "$title|$author"
        // Hotový výsledek (i „nenalezeno") se nenačítá znovu; po chybě sítě ano (revize 2026-11-03).
        if (key == k && _state.value !is AtLoad.Failed) return
        key = k
        _state.value = AtLoad.Loading
        viewModelScope.launch {
            val res = repo.match(title, author)
            val match = res?.getOrNull()
            val related = match?.let { repo.related(it.id) }?.let { owned.apply(it) }
            _state.update {
                when {
                    res == null -> AtLoad.Failed
                    match == null -> AtLoad.Empty
                    related == null -> AtLoad.Failed
                    related.sections.isEmpty() -> AtLoad.Empty
                    else -> AtLoad.Ready(related)
                }
            }
        }
    }
}

/** Nastavení katalogu (SharedPreferences `slovo_audioteka`). Sekce v menu se skrývá přes Pořadí menu. */
object AudiotekaPrefs {
    private const val PREFS = "slovo_audioteka"
    private const val KEY_SUGGESTIONS = "suggestions_in_book"
    private const val KEY_HIDE_OWNED = "hide_owned_in_suggestions"

    private fun p(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Návrhy z Audioteky v detailu audioknihy (výchozí zapnuto). */
    fun suggestionsInBook(ctx: Context) = p(ctx).getBoolean(KEY_SUGGESTIONS, true)
    fun setSuggestionsInBook(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_SUGGESTIONS, v).apply()

    /** V návrzích „Od autora / Čte / kategorie" skrýt knihy, které už máme (série je ukazuje vždy). */
    fun hideOwned(ctx: Context) = p(ctx).getBoolean(KEY_HIDE_OWNED, false)
    fun setHideOwned(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_HIDE_OWNED, v).apply()

    private const val KEY_BUY_IN_APP = "buy_in_app"
    private const val KEY_IMPORT_DOWNLOADS = "import_downloads"
    private const val KEY_DELETE_AFTER_IMPORT = "delete_after_import"

    /** Koupit otevře stránku Audioteky uvnitř Slova (user 2026-11-18); vypnuto = prohlížeč telefonu. */
    fun buyInApp(ctx: Context) = p(ctx).getBoolean(KEY_BUY_IN_APP, true)
    fun setBuyInApp(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_BUY_IN_APP, v).apply()

    /** Stažení z Poličky uvnitř Slova nabídne dovoz do knihovny (vypnuto = jen uložit do Stažených souborů). */
    fun importDownloads(ctx: Context) = p(ctx).getBoolean(KEY_IMPORT_DOWNLOADS, true)
    fun setImportDownloads(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_IMPORT_DOWNLOADS, v).apply()

    /** Po úspěšném dovozu smazat stažený archiv z telefonu (místo). */
    fun deleteAfterImport(ctx: Context) = p(ctx).getBoolean(KEY_DELETE_AFTER_IMPORT, true)
    fun setDeleteAfterImport(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_DELETE_AFTER_IMPORT, v).apply()

    private const val KEY_AUTO_AFTER_PURCHASE = "auto_after_purchase"
    private const val KEY_AUTO_IMPORT = "auto_import"
    private const val KEY_RECORD_PURCHASE = "record_purchase_pages"
    private const val KEY_PURCHASE_PAGES = "purchase_pages"
    private const val KEY_WEBVIEW_GPAY = "webview_google_pay"

    /**
     * Google Pay přímo ve Slovu (WebView PaymentRequest). Výchozí VYPNUTO: Google platbu z appky, kterou pro Google
     * Pay neschválil, odmítne (OR_BIBED_11, user 2026-11-18 20:32) → platí se v Chrome tlačítkem v košíku.
     */
    fun webViewGooglePay(ctx: Context) = p(ctx).getBoolean(KEY_WEBVIEW_GPAY, false)
    fun setWebViewGooglePay(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_WEBVIEW_GPAY, v).apply()

    /** Po zaplacení samo otevřít Poličku a ťuknout na Stáhnout u koupené knihy (user 2026-11-18 19:52). */
    fun autoAfterPurchase(ctx: Context) = p(ctx).getBoolean(KEY_AUTO_AFTER_PURCHASE, true)
    fun setAutoAfterPurchase(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_AUTO_AFTER_PURCHASE, v).apply()

    /** Dovézt bez ptaní do knihovny navržené podle kategorie (jinak dialog s předvybranou knihovnou). */
    fun autoImport(ctx: Context) = p(ctx).getBoolean(KEY_AUTO_IMPORT, true)
    fun setAutoImport(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_AUTO_IMPORT, v).apply()

    /** Zapisovat adresy stránek nákupu (bez parametrů) a posílat je na server — ladění samočinného dovozu. */
    fun recordPurchasePages(ctx: Context) = p(ctx).getBoolean(KEY_RECORD_PURCHASE, true)
    fun setRecordPurchasePages(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(KEY_RECORD_PURCHASE, v).apply()

    /** Posledních [max] stránek nákupu (čas + adresa bez parametrů), nejnovější na konci. */
    fun purchasePages(ctx: Context): List<String> =
        p(ctx).getString(KEY_PURCHASE_PAGES, null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()

    fun addPurchasePage(ctx: Context, line: String, max: Int = 40) {
        val all = (purchasePages(ctx) + line).takeLast(max)
        p(ctx).edit().putString(KEY_PURCHASE_PAGES, all.joinToString("\n")).apply()
    }

    /** Složka stažených archivů čekajících na dovoz (sdílí [AudiotekaImporter]). */
    fun importDir(ctx: Context) = java.io.File(ctx.filesDir, "audioteka_import")

    /** Velikost nedovezených stažených archivů v bajtech. */
    fun pendingImportBytes(ctx: Context): Long = importDir(ctx).walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /** Podsložka právě stahovaného / čekajícího / nahrávaného dovozu ([AudiotekaImporter]) — mazání ji vynechá. */
    @Volatile var activeImportDir: java.io.File? = null

    /** Prohlídka 19. 12. (P2): smazání v Nastavení nesmí vzít soubor rozběhnutému dovozu. */
    fun clearImportFiles(ctx: Context) {
        val active = activeImportDir
        importDir(ctx).listFiles()?.forEach { if (it != active) it.deleteRecursively() }
    }

    /** Odhlášení z Audioteky ve Slovu: smaže cookies a úložiště jen jejich webu (ostatní přihlášení ve WebView zůstanou). */
    fun logout(ctx: Context) {
        val cm = android.webkit.CookieManager.getInstance()
        for (url in listOf("https://audioteka.com", "https://www.audioteka.com", "https://api-audioteka.audioteka.com")) {
            cm.getCookie(url)?.split(";")?.map { it.substringBefore("=").trim() }?.filter { it.isNotEmpty() }?.forEach { name ->
                cm.setCookie(url, "$name=; Max-Age=0; Path=/")
                cm.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.audioteka.com")
            }
            runCatching { android.webkit.WebStorage.getInstance().deleteOrigin(url) }
        }
        cm.flush()
    }
}
