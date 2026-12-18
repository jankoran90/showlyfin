package com.github.jankoran90.showlyfin.data.abs.download

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Blokující OkHttp volání, které zrušení korutiny opravdu přeruší (prohlídka Slova 19. 12., vzor
 * OfflineDownloadManager): bez toho Zrušit / Smazat nechalo stahování doběhnout celé, i přes mobilní data.
 * Hlídač je potomek spuštěný UNDISPATCHED → zaregistruje se hned a při zrušení rodiče zavře volání;
 * blokující `execute()` / `read()` pak skončí výjimkou.
 */
internal suspend fun <T> OkHttpClient.executeCancellable(request: Request, block: (Response) -> T): T =
    coroutineScope {
        val call = newCall(request)
        val watch = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            call.execute().use(block)
        } finally {
            watch.cancel()
        }
    }
