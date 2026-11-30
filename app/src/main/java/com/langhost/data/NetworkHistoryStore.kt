package com.langhost.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.langhost.data.model.HistoryScan
import com.langhost.data.model.HistoryStatus
import com.langhost.data.model.NetworkHistory

/** Private app-local database; no exports or user notes are stored here. */
internal class NetworkHistoryStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "network_history.db", null, 1) {
    private val appContext = context.applicationContext

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
        db.rawQuery("PRAGMA secure_delete=ON", null).use { it.moveToFirst() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        val schema = appContext.assets.open("network_history_v1.sql").bufferedReader().use { it.readText() }
        schema.split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { db.execSQL(it) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Never destroy history on an unknown upgrade.
        error("Missing history migration $oldVersion -> $newVersion")
    }

    @Synchronized
    fun append(batch: HistoryBatch) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val ipv4 = batch.endpoints.filter { it.family == 4 }
            val ipv6 = batch.endpoints.filter { it.family == 6 }
            val scanId = db.insertOrThrow("scan_session", null, ContentValues().apply {
                put("scope", batch.scope)
                put("started_at", batch.startedAt)
                put("finished_at", batch.finishedAt)
                put("checked_ipv4", batch.coverage.checkedAddresses)
                put("planned_ipv4", batch.coverage.plannedAddresses)
                put("total_ipv4", batch.coverage.totalUsableAddresses)
                put("observed_ipv4", ipv4.size)
                put("confirmed_ipv4", ipv4.count { it.confirmed })
                put("observed_ipv6", ipv6.size)
                put("confirmed_ipv6", ipv6.count { it.confirmed })
                put("partial", if (batch.coverage.truncated) 1 else 0)
                put("truncated_observations", if (batch.truncated) 1 else 0)
            })
            batch.endpoints.forEach { endpoint ->
                endpoint.identityId?.let { identity ->
                    db.insertWithOnConflict("device_identity", null, ContentValues().apply {
                        put("id", identity); put("scope", batch.scope)
                        put("first_seen", endpoint.observedAt); put("last_seen", endpoint.observedAt)
                    }, SQLiteDatabase.CONFLICT_IGNORE)
                    db.execSQL("UPDATE device_identity SET first_seen = MIN(first_seen, ?), last_seen = MAX(last_seen, ?) WHERE id = ? AND scope = ?",
                        arrayOf(endpoint.observedAt, endpoint.observedAt, identity, batch.scope))
                }
                db.insertOrThrow("endpoint_observation", null, ContentValues().apply {
                    put("scan_id", scanId); put("family", endpoint.family); put("address", endpoint.address)
                    if (endpoint.identityId == null) putNull("identity_id") else put("identity_id", endpoint.identityId)
                    put("observed_at", endpoint.observedAt); put("evidence", endpoint.evidence)
                    put("confirmed", if (endpoint.confirmed) 1 else 0); put("type_hint", endpoint.typeHint)
                })
            }
            prune(db, batch.finishedAt)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun prune(db: SQLiteDatabase, now: Long) {
        db.delete("scan_session", "finished_at < ? OR finished_at > ?", arrayOf((now - HISTORY_RETENTION_MS).toString(), now.toString()))
        db.execSQL("DELETE FROM scan_session WHERE id NOT IN (SELECT id FROM scan_session ORDER BY finished_at DESC, id DESC LIMIT $MAX_HISTORY_SCANS)")
        db.execSQL("DELETE FROM device_identity WHERE NOT EXISTS (SELECT 1 FROM endpoint_observation WHERE identity_id = device_identity.id)")
    }

    @Synchronized
    fun read(scope: String, now: Long): NetworkHistory {
        val db = writableDatabase
        db.beginTransaction()
        try {
            prune(db, now)
            val scans = db.rawQuery(
                "SELECT finished_at, checked_ipv4, planned_ipv4, observed_ipv4, confirmed_ipv4, observed_ipv6, confirmed_ipv6, partial, truncated_observations FROM scan_session WHERE scope = ? ORDER BY finished_at DESC, id DESC LIMIT 8",
                arrayOf(scope)).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(HistoryScan(cursor.getLong(0), cursor.getInt(1), cursor.getInt(2),
                        cursor.getInt(3), cursor.getInt(4), cursor.getInt(5), cursor.getInt(6), cursor.getInt(7) != 0 || cursor.getInt(8) != 0))
                }
            }
            fun count(sql: String): Int = db.rawQuery(sql, arrayOf(scope)).use { if (it.moveToFirst()) it.getInt(0) else 0 }
            val result = NetworkHistory(HistoryStatus.READY, scans,
                count("SELECT COUNT(*) FROM device_identity WHERE scope = ?"),
                count("SELECT COUNT(*) FROM scan_session WHERE scope = ?"))
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun clear() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("scan_session", null, null)
            db.delete("device_identity", null, null)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
