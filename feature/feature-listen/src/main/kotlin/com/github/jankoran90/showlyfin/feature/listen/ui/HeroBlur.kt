package com.github.jankoran90.showlyfin.feature.listen.ui

import android.graphics.Bitmap
import coil3.size.Size
import coil3.transform.Transformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Rozmazaný obal za hlavičkou spočítaný JEDNOU při načtení obrázku (Coil ho pak drží v paměti hotový).
 *
 * Čapek pod 3 s (tester 2.0.21/2.0.22): `Modifier.blur(32.dp)` se počítal při každém snímku (GPU 1–3,4 s
 * na emulátoru), samotné zmenšení obalu bez rozmazání zase nechalo prosvítat obrys portrétu. Tady se obal
 * zmenší na [WIDTH] px a třikrát se projede krabicovým rozmazáním (dohromady téměř Gaussovo). Síla odpovídá
 * původnímu poloměru 32 dp vůči šířce displeje ~411 dp: sigma ≈ 0,045 šířky ≈ 4,3 px při 96 px šířky.
 */
class HeroBlur : Transformation() {
    override val cacheKey: String = "hero-blur-$WIDTH-$PASS_RADIUS"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap = withContext(Dispatchers.Default) {
        val w = WIDTH
        val h = (input.height.toLong() * w / input.width.coerceAtLeast(1)).toInt().coerceIn(1, MAX_HEIGHT)
        // Vstup je už malý (request size [SOURCE_PX]); kopie kvůli případné hardwarové bitmapě.
        val small = Bitmap.createScaledBitmap(input.copy(Bitmap.Config.ARGB_8888, false), w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        val tmp = IntArray(w * h)
        repeat(PASSES) {
            boxPass(px, tmp, w, h, horizontal = true)
            boxPass(tmp, px, w, h, horizontal = false)
        }
        Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Jeden průchod krabicového rozmazání po řádcích nebo sloupcích, okraje drží krajní pixel (jako Clamp). */
    private fun boxPass(src: IntArray, dst: IntArray, w: Int, h: Int, horizontal: Boolean) {
        val r = PASS_RADIUS
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val win = 2 * r + 1
        for (line in 0 until lines) {
            fun idx(i: Int): Int {
                val c = i.coerceIn(0, len - 1)
                return if (horizontal) line * w + c else c * w + line
            }
            var a = 0; var rr = 0; var g = 0; var b = 0
            for (i in -r..r) {
                val p = src[idx(i)]
                a += p ushr 24; rr += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
            }
            for (i in 0 until len) {
                dst[idx(i)] = ((a / win) shl 24) or ((rr / win) shl 16) or ((g / win) shl 8) or (b / win)
                val out = src[idx(i - r)]
                val inn = src[idx(i + r + 1)]
                a += (inn ushr 24) - (out ushr 24)
                rr += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (inn and 0xFF) - (out and 0xFF)
            }
        }
    }

    override fun equals(other: Any?) = other is HeroBlur
    override fun hashCode() = cacheKey.hashCode()

    companion object {
        /** Velikost, ve které se obal stahuje / dekóduje pro rozmazání. */
        const val SOURCE_PX = 256
        private const val WIDTH = 96
        private const val MAX_HEIGHT = 384
        private const val PASSES = 3
        private const val PASS_RADIUS = 4
    }
}
