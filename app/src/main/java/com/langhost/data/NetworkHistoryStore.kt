package com.langhost.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.langhost.data.model.HistoryScan
import com.langhost.data.model.HistoryStatus
import com.langhost.data.model.NetworkHistory
import com.langhost.data.model.DeviceHistory
import com.langhost.data.model.DeviceHistoryObservation
import com.langhost.data.model.DeviceServiceCheck
import com.langhost.data.model.HistoryEvent
import com.langhost.data.model.HistoryEventKind

/** Private app-local database; no exports or user notes are stored here. */
internal class NetworkHistoryStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "network_history.db", null, 2) {
    private val appContext = context.applicationContext

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
        db.rawQuery("PRAGMA secure_delete=ON", null).use { it.moveToFirst() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        executeAsset(db, "network_history_v1.sql")
        executeAsset(db, "network_history_v2.sql")
    }

    private fun executeAsset(db: SQLiteDatabase, name: String) {
        val schema = appContext.assets.open(name).bufferedReader().use { it.readText() }
        schema.split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { db.execSQL(it) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion == 1 && newVersion == 2) executeAsset(db, "network_history_v2.sql")
        else error("Missing history migration $oldVersion -> $newVersion")
    }

    @Synchronized
    fun append(batch: HistoryBatch) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            prune(db, batch.finishedAt)
            val previousId = db.rawQuery("SELECT id FROM scan_session WHERE scope = ? ORDER BY finished_at DESC, id DESC LIMIT 1",
                arrayOf(batch.scope)).use { if (it.moveToFirst()) it.getLong(0) else null }
            val previous = mutableMapOf<String, MutableSet<String>>()
            if (previousId != null) db.rawQuery(
                "SELECT identity_id, address, confirmed FROM endpoint_observation WHERE scan_id = ? AND identity_id IS NOT NULL AND family = 4",
                arrayOf(previousId.toString())).use { cursor ->
                    val unconfirmed = mutableSetOf<String>()
                    while (cursor.moveToNext()) {
                        val id = cursor.getString(0)
                        previous.getOrPut(id) { linkedSetOf() }.add(cursor.getString(1))
                        if (cursor.getInt(2) == 0) unconfirmed.add(id)
                    }
                    unconfirmed.forEach { previous.remove(it) }
                }
            val everConfirmed = db.rawQuery(
                "SELECT DISTINCT e.identity_id FROM endpoint_observation e JOIN scan_session s ON s.id=e.scan_id WHERE s.scope=? AND e.confirmed=1 AND e.identity_id IS NOT NULL",
                arrayOf(batch.scope)).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) } }
            val events = historyEvents(previousId != null, previous, everConfirmed, batch.endpoints)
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
                    put("service_types", endpoint.serviceTypes.joinToString(","))
                })
            }
            events.forEach { event ->
                db.insertOrThrow("network_event", null, ContentValues().apply {
                    put("scan_id", scanId); put("identity_id", event.identityId); put("kind", event.kind.name)
                    if (event.previousAddress == null) putNull("previous_address") else put("previous_address", event.previousAddress)
                    put("address", event.address)
                })
            }
            prune(db, batch.finishedAt)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun prune(db: SQLiteDatabase, now: Long) {
        db.delete("scan_session", "finished_at < ? OR finished_at > ?", arrayOf((now - HISTORY_RETENTION_MS).toString(), now.toString()))
        db.execSQL("DELETE FROM scan_session WHERE id NOT IN (SELECT id FROM scan_session ORDER BY finished_at DESC, id DESC LIMIT $MAX_HISTORY_SCANS)")
        db.delete("service_check", "checked_at < ? OR checked_at > ?", arrayOf((now - HISTORY_RETENTION_MS).toString(), now.toString()))
        db.execSQL("DELETE FROM service_check WHERE id NOT IN (SELECT id FROM service_check ORDER BY checked_at DESC, id DESC LIMIT 256)")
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
                count("SELECT COUNT(*) FROM scan_session WHERE scope = ?"), events = readEvents(db, scope, null))
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    private fun readEvents(db: SQLiteDatabase, scope: String, identity: String?): List<HistoryEvent> {
        val args = if (identity == null) arrayOf(scope) else arrayOf(scope, identity)
        val condition = if (identity == null) "" else " AND e.identity_id=?"
        return db.rawQuery("SELECT e.kind,s.finished_at,e.address,e.previous_address FROM network_event e JOIN scan_session s ON s.id=e.scan_id WHERE s.scope=?$condition ORDER BY s.finished_at DESC,s.id DESC LIMIT 20", args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(HistoryEvent(HistoryEventKind.valueOf(cursor.getString(0)),
                    cursor.getLong(1), cursor.getString(2), if (cursor.isNull(3)) null else cursor.getString(3)))
            }
        }
    }

    @Synchronized
    fun readDevice(scope: String, identity: String, now: Long): DeviceHistory {
        val db = writableDatabase
        db.beginTransaction()
        try {
            prune(db, now)
            val observations = db.rawQuery(
                "SELECT e.observed_at,e.address,e.confirmed,e.service_types FROM endpoint_observation e JOIN scan_session s ON s.id=e.scan_id WHERE s.scope=? AND e.identity_id=? ORDER BY e.observed_at DESC,e.scan_id DESC,e.address LIMIT 30",
                arrayOf(scope,identity)).use { cursor -> buildList {
                    while (cursor.moveToNext()) add(DeviceHistoryObservation(cursor.getLong(0),cursor.getString(1),
                        cursor.getInt(2) != 0,cursor.getString(3).split(',').filter { it.isNotBlank() }))
                } }
            val services = db.rawQuery("SELECT checked_at,address,open_ports FROM service_check WHERE scope=? AND identity_id=? ORDER BY checked_at DESC,id DESC LIMIT 10",
                arrayOf(scope,identity)).use { cursor -> buildList {
                    while (cursor.moveToNext()) add(DeviceServiceCheck(cursor.getLong(0),cursor.getString(1),
                        cursor.getString(2).split(',').mapNotNull { it.toIntOrNull() }))
                } }
            val result = DeviceHistory(HistoryStatus.READY, observations, readEvents(db,scope,identity), services)
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    /** Positive open ports only. An empty result is not proof of closed ports. */
    @Synchronized
    fun appendServiceCheck(scope: String, identity: String, address: String, at: Long, ports: List<Int>): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            prune(db, at)
            val known = db.rawQuery("SELECT 1 FROM device_identity WHERE id=? AND scope=?", arrayOf(identity,scope)).use { it.moveToFirst() }
            if (!known) return false
            db.insertOrThrow("service_check", null, ContentValues().apply {
                put("scope", scope); put("identity_id", identity); put("address", address); put("checked_at", at)
                put("open_ports", ports.filter { it in 1..65535 }.distinct().sorted().take(256).joinToString(","))
            })
            prune(db, at)
            db.setTransactionSuccessful()
            return true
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
