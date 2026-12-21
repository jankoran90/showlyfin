package com.github.jankoran90.showlyfin.data.abs

import java.nio.charset.Charset

/**
 * Slovo 2026-12-21 (user, snímek Pláň Tortilla: kapitola „Pláò Tortilla 01“): ID3 tagy starých MP3 z fóra
 * mají český text v kódování Windows-1250, ABS je přečte jako Latin-1 / Windows-1252 → ň = ò, č = è, ř = ø …
 * Jen zobrazení (data v ABS se nemění): text převedeme zpět na bajty a přečteme jako Windows-1250, když
 * obsahuje znak, který v češtině nedává smysl a vzniká právě touto záměnou. Text s typicky francouzskými /
 * italskými znaky nebo se skutečnými českými háčky se nechá být.
 */
private val PRIZNAKY = setOf('ò', 'è', 'ø', 'ì', 'ù', 'ï', 'Ò', 'È', 'Ø', 'Ì', 'Ù', 'Ï', '\u009D', '\u008D', '\u009A', '\u009E', '\u008A', '\u008E')
private val CIZI = setOf('à', 'â', 'ê', 'ç', 'ô', 'û', 'ë', 'œ', 'À', 'Â', 'Ê', 'Ç', 'Ô', 'Û')
private val CP1250: Charset? = runCatching { Charset.forName("windows-1250") }.getOrNull()
private val CP1252: Charset? = runCatching { Charset.forName("windows-1252") }.getOrNull()

internal fun String.opravKodovani(): String {
    val cil = CP1250 ?: return this
    if (none { it in PRIZNAKY } || any { it in CIZI }) return this
    val bajty = when {
        all { it.code <= 0xFF } -> ByteArray(length) { this[it].code.toByte() }
        CP1252?.newEncoder()?.canEncode(this) == true -> toByteArray(CP1252)
        else -> return this
    }
    return String(bajty, cil)
}
