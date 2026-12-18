package com.github.jankoran90.showlyfin.core.db.sync

import com.github.jankoran90.showlyfin.core.db.dao.FavoriteDao
import com.github.jankoran90.showlyfin.core.db.entity.FavoriteEntity
import com.github.jankoran90.showlyfin.data.uploader.FavoriteItem
import com.github.jankoran90.showlyfin.data.uploader.FavoriteKind
import com.github.jankoran90.showlyfin.data.uploader.model.DeltaRow
import androidx.room.withTransaction
import com.github.jankoran90.showlyfin.core.db.SubstrateDatabase
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SUBSTRATE (SHW-99) F2b — adaptér domény OBLÍBENÉ pro [SyncEngine] nad [FavoriteDao].
 *
 * Identita řádku (`rowId`) = **`kind:id`** — konzistentní se serverovým `derive_row_id`
 * (`_ID_SPECS["favorites"] = [("kind","id")]`). `payload` = JSON [FavoriteItem].
 */
@Singleton
class FavoriteSyncableDao @Inject constructor(
    private val db: SubstrateDatabase,
    private val dao: FavoriteDao,
    private val gson: Gson,
) : SyncableDao {

    // ── PUSH: dirty Room řádky → DeltaRow ────────────────────────────────────────
    override suspend fun dirtyRows(profileKey: String): List<DeltaRow> =
        dao.getDirty(profileKey).map { e ->
            DeltaRow(
                rowId = rowId(e.kind, e.refId),
                payload = e.toPayload(),
                updatedAt = e.updatedAt,
                version = e.syncVersion,
                deleted = e.deleted,
            )
        }

    // ── PULL: serverové řádky → Room (union-safe, LWW, tombstone-aware) ───────────
    /**
     * Celé sloučení v jedné transakci Room: lokální zápis (nová pozice, srdíčko, fajfka) mezi `get` a `upsertAll`
     * by jinak přepsal serverový řádek i s `dirty` a změna by se ztratila (prohlídka Slova 19. 12.).
     */
    override suspend fun applyServerRows(profileKey: String, rows: List<DeltaRow>) {
        db.withTransaction {
            val toUpsert = mutableListOf<FavoriteEntity>()
            for (row in rows) {
                val id = identity(row) ?: continue
                val (kind, refId) = id
                val local = dao.get(profileKey, kind, refId)
                // Neztratit rozdělanou lokální změnu: dirty lokál vyhrává, není-li server prokazatelně novější.
                if (local != null && local.dirty == 1 && local.updatedAt >= row.updatedAt) continue

                if (row.deleted == 1) {
                    if (local == null) continue  // nikdy jsme neměli → nic k tombstonování
                    toUpsert += local.copy(
                        deleted = 1, dirty = 0, updatedAt = row.updatedAt, syncVersion = row.version,
                    )
                } else {
                    val item = payloadItem(row) ?: continue  // live řádek bez payloadu nedokážeme materializovat
                    toUpsert += item.toEntity(profileKey, kind, dirty = 0, updatedAt = row.updatedAt, version = row.version)
                }
            }
            if (toUpsert.isNotEmpty()) dao.upsertAll(toUpsert)
        }
    }

    // ── po ACK pushe: shodit dirty + uložit serverovou verzi ─────────────────────
    override suspend fun clearDirty(profileKey: String, versions: Map<String, Long>) {
        versions.forEach { (rid, version) ->
            val kind = rid.substringBefore(':')
            val refId = rid.substringAfter(':').toLongOrNull() ?: return@forEach
            dao.clearDirtyRow(profileKey, kind, refId, version)
        }
    }

    /** Srdíčko lze během odesílání zase zrušit → `dirty` shodit jen u řádku, který se od odeslání nezměnil. */
    override suspend fun clearDirtyPushed(profileKey: String, versions: Map<String, Long>, pushed: List<DeltaRow>) {
        val sentAt = pushed.associate { it.rowId to it.updatedAt }
        versions.forEach { (rid, version) ->
            val kind = rid.substringBefore(':')
            val refId = rid.substringAfter(':').toLongOrNull() ?: return@forEach
            val at = sentAt[rid]
            if (at == null) dao.clearDirtyRow(profileKey, kind, refId, version)
            else dao.clearDirtyRowIfUnchanged(profileKey, kind, refId, version, at)
        }
    }

    // ── helpers ──────────────────────────────────────────────────────────────────
    private fun rowId(kind: String, refId: Long): String = "$kind:$refId"

    /** Identita řádku = (kind.name, refId). Přednostně z payloadu, fallback z rowId `kind:id`. */
    private fun identity(row: DeltaRow): Pair<String, Long>? {
        // Druh, který tahle verze nezná (novější Filmy, web), Gson převede na null → identita z rowId, ne pád
        // celého pullu (prohlídka Slova 19. 12.: NPE zastavil sync oblíbených, fronty i „Chci vidět“ natrvalo).
        payloadItem(row)?.let { val k: FavoriteKind? = it.kind; if (it.id > 0L && k != null) return k.name to it.id }
        val rid = row.rowId
        val idx = rid.indexOf(':')
        if (idx <= 0) return null
        val kind = rid.substring(0, idx)
        val refId = rid.substring(idx + 1).toLongOrNull() ?: return null
        return kind to refId
    }

    private fun payloadItem(row: DeltaRow): FavoriteItem? {
        val p = row.payload ?: return null
        if (p.isJsonNull) return null
        return runCatching { gson.fromJson(p, FavoriteItem::class.java) }
            .onFailure { Timber.w(it, "[SUBSTRATE] parse favorite delta payload") }.getOrNull()
    }

    /** Payload nese původní druh i když ho tahle verze nezná (rowId a payload se nesmí rozejít na MOVIE). */
    private fun FavoriteEntity.toPayload(): JsonElement = gson.toJsonTree(
        FavoriteItem(
            kind = runCatching { FavoriteKind.valueOf(kind) }.getOrDefault(FavoriteKind.MOVIE),
            id = refId,
            name = name,
            imageUrl = imageUrl,
            year = year,
            addedAtMs = addedAt,
        ),
    ).also { if (it is JsonObject) it.addProperty("kind", kind) }

    private fun FavoriteItem.toEntity(key: String, kindName: String, dirty: Int, updatedAt: Long, version: Long): FavoriteEntity =
        FavoriteEntity(
            profileKey = key,
            kind = kindName,
            refId = id,
            name = name,
            imageUrl = imageUrl,
            year = year,
            addedAt = addedAtMs,
            updatedAt = updatedAt,
            syncVersion = version,
            dirty = dirty,
            deleted = 0,
        )
}
