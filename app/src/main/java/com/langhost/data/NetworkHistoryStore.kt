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
import com.langhost.data.model.BaselineAction
import com.langhost.data.model.BaselineComparison

/** Private app-local database; no exports or user notes are stored here. */
internal class NetworkHistoryStore(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "network_history.db", null, 6) {
    private val appContext = context.applicationContext

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
        db.rawQuery("PRAGMA secure_delete=ON", null).use { it.moveToFirst() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        executeAsset(db, "network_history_v1.sql")
        executeAsset(db, "network_history_v2.sql")
        executeAsset(db, "network_history_v3.sql")
        executeAsset(db, "network_history_v4.sql")
        executeAsset(db, "network_history_v5.sql")
        executeAsset(db, "network_history_v6.sql")
    }

    private fun executeAsset(db: SQLiteDatabase, name: String) {
        val schema = appContext.assets.open(name).bufferedReader().use { it.readText() }
        schema.split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach { db.execSQL(it) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        require(oldVersion in 1..5 && newVersion == 6) { "Missing history migration $oldVersion -> $newVersion" }
        if (oldVersion == 1) executeAsset(db, "network_history_v2.sql")
        if (oldVersion <= 2) executeAsset(db, "network_history_v3.sql")
        if (oldVersion <= 3) executeAsset(db, "network_history_v4.sql")
        if (oldVersion <= 4) executeAsset(db, "network_history_v5.sql")
        executeAsset(db, "network_history_v6.sql")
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
                put("dns_sd_status", batch.coverage.dnsSdStatus.name)
            })
            batch.endpoints.forEach { endpoint ->
                endpoint.identityId?.let { identity ->
                    db.insertWithOnConflict("device_identity", null, ContentValues().apply {
                        put("id", identity); put("scope", batch.scope)
                        put("first_seen", endpoint.observedAt); put("last_seen", endpoint.observedAt)
                    }, SQLiteDatabase.CONFLICT_IGNORE)
                    check(db.rawQuery("SELECT 1 FROM device_identity WHERE id=? AND scope=?", arrayOf(identity, batch.scope)).use { it.moveToFirst() }) {
                        "History identity scope mismatch"
                    }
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
        db.delete("tcp_audit", "checked_at < ? OR checked_at > ?", arrayOf((now-HISTORY_RETENTION_MS).toString(),now.toString()))
        db.execSQL("DELETE FROM tcp_audit WHERE id NOT IN (SELECT id FROM tcp_audit ORDER BY checked_at DESC,id DESC LIMIT 64)")
        db.delete("doctor_session", "checked_at < ? OR checked_at > ?", arrayOf((now-HISTORY_RETENTION_MS).toString(),now.toString()))
        db.execSQL("DELETE FROM doctor_session WHERE id NOT IN (SELECT id FROM doctor_session ORDER BY checked_at DESC,id DESC LIMIT 256)")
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
                count("SELECT COUNT(*) FROM scan_session WHERE scope = ?"), events = readEvents(db, scope, null), baseline = readBaseline(db, scope))
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    private data class ScanReference(val id: Long, val finishedAt: Long, val partial: Boolean, val dnsStatus: String)

    private fun latestScan(db: SQLiteDatabase, scope: String): ScanReference? =
        db.rawQuery("SELECT id,finished_at,partial,truncated_observations,dns_sd_status FROM scan_session WHERE scope=? ORDER BY finished_at DESC,id DESC LIMIT 1", arrayOf(scope)).use {
            if (!it.moveToFirst()) null else ScanReference(it.getLong(0),it.getLong(1),it.getInt(2)!=0 || it.getInt(3)!=0,it.getString(4))
        }

    private fun scanEndpoints(db: SQLiteDatabase, scanId: Long): Map<String, BaselineEndpoint> =
        baselineEndpoints(db.rawQuery("SELECT family,address,identity_id,observed_at,evidence,confirmed,type_hint,service_types FROM endpoint_observation WHERE scan_id=? AND family=4 AND identity_id IS NOT NULL", arrayOf(scanId.toString())).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(ArchivedEndpoint(cursor.getInt(0),cursor.getString(1),cursor.getString(2),
                    cursor.getLong(3),cursor.getString(4),cursor.getInt(5)!=0,cursor.getString(6),
                    cursor.getString(7).split(',').filter { it.isNotBlank() }))
            }
        })

    private fun readBaseline(db: SQLiteDatabase, scope: String): BaselineComparison? {
        data class Meta(val capturedAt: Long, val sourceAt: Long, val partial: Boolean, val dnsStatus: String)
        val meta = db.rawQuery("SELECT captured_at,source_finished_at,partial,dns_sd_status FROM network_baseline WHERE scope=?",arrayOf(scope)).use {
            if (!it.moveToFirst()) null else Meta(it.getLong(0),it.getLong(1),it.getInt(2)!=0,it.getString(3))
        } ?: return null
        val baseline = db.rawQuery("SELECT identity_id,address,service_types FROM baseline_endpoint WHERE scope=?",arrayOf(scope)).use { cursor ->
            buildMap { while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                put(id,BaselineEndpoint(id,cursor.getString(1),cursor.getString(2).split(',').filter { it.isNotBlank() }.toSet()))
            } }
        }
        val latest = latestScan(db,scope)?.takeIf { it.finishedAt >= meta.sourceAt }
        if (latest == null) return BaselineComparison(meta.capturedAt,null,meta.partial,true,baseline.size,0,emptyList(),0)
        val current = scanEndpoints(db,latest.id)
        val usableDns = setOf("RESPONDED","NO_RESPONSES")
        val changes = compareBaseline(baseline,current,meta.dnsStatus in usableDns && latest.dnsStatus in usableDns,meta.partial)
        return BaselineComparison(meta.capturedAt,latest.finishedAt,meta.partial,latest.partial,baseline.size,current.size,changes.take(30),changes.size)
    }

    @Synchronized
    fun saveBaseline(scope: String, expectedObservedAt: Long, now: Long): BaselineAction {
        val db = writableDatabase
        db.beginTransaction()
        try {
            prune(db,now)
            val latest = latestScan(db,scope) ?: return BaselineAction.NO_FRESH_SCAN
            if (now - latest.finishedAt !in 0..BASELINE_FRESHNESS_MS) return BaselineAction.NO_FRESH_SCAN
            val observed = db.rawQuery("SELECT 1 FROM endpoint_observation WHERE scan_id=? AND observed_at=? LIMIT 1",
                arrayOf(latest.id.toString(),expectedObservedAt.toString())).use { it.moveToFirst() }
            if (!observed) return BaselineAction.NO_FRESH_SCAN
            val endpoints = scanEndpoints(db,latest.id)
            if (endpoints.isEmpty()) return BaselineAction.NO_FRESH_SCAN
            val exists = db.rawQuery("SELECT 1 FROM network_baseline WHERE scope=?",arrayOf(scope)).use { it.moveToFirst() }
            val count = db.rawQuery("SELECT COUNT(*) FROM network_baseline",null).use { it.moveToFirst(); it.getInt(0) }
            if (!exists && count >= MAX_BASELINE_NETWORKS) return BaselineAction.LIMIT_REACHED
            db.delete("network_baseline","scope=?",arrayOf(scope))
            db.insertOrThrow("network_baseline",null,ContentValues().apply {
                put("scope",scope); put("captured_at",now); put("source_finished_at",latest.finishedAt)
                put("partial",if (latest.partial) 1 else 0); put("dns_sd_status",latest.dnsStatus)
            })
            endpoints.values.forEach { endpoint ->
                db.insertOrThrow("baseline_endpoint",null,ContentValues().apply {
                    put("scope",scope); put("identity_id",endpoint.identity); put("address",endpoint.address)
                    put("service_types",endpoint.services.sorted().joinToString(","))
                })
            }
            db.setTransactionSuccessful()
            return BaselineAction.SAVED
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun removeBaseline(scope: String): BaselineAction {
        writableDatabase.delete("network_baseline","scope=?",arrayOf(scope))
        return BaselineAction.REMOVED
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
    fun appendDoctor(scope: String, report: com.langhost.data.model.DoctorReport) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val stats = doctorStats(report.gateway)
            val sessionId = db.insertOrThrow("doctor_session",null,ContentValues().apply {
                put("scope",scope); put("checked_at",report.checkedAt)
                put("external_enabled",if(report.externalEnabled) 1 else 0)
                put("signal_dbm",report.signalDbm)
                put("gateway_attempted",stats.attempted); put("gateway_responses",stats.responses)
                put("gateway_timeouts",stats.timeouts); put("gateway_unavailable",stats.unavailable)
                put("gateway_median_ms",stats.medianMs); put("gateway_spread_ms",stats.spreadMs)
                put("findings",report.findings.joinToString(","){it.name})
            })
            report.externalSeries.filter { it.target in setOf("Cloudflare IPv4","Google IPv4","Cloudflare IPv6") }.distinctBy { it.target }.forEach { series ->
                val st = doctorStats(series.samples)
                db.insertOrThrow("doctor_target",null,ContentValues().apply {
                    put("session_id",sessionId); put("target",series.target); put("attempted",st.attempted); put("responses",st.responses)
                    put("timeouts",st.timeouts); put("unavailable",st.unavailable); put("median_ms",st.medianMs); put("spread_ms",st.spreadMs)
                    put("opened",series.samples.count { it.status == com.langhost.data.model.DoctorCheck.OPEN })
                })
            }
            prune(db,System.currentTimeMillis())
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun readDoctor(scope: String, now: Long): com.langhost.data.model.DoctorHistory {
        val db = writableDatabase
        db.beginTransaction()
        try {
            prune(db,now)
            val rows = db.rawQuery("SELECT checked_at,external_enabled,signal_dbm,gateway_attempted,gateway_responses,gateway_timeouts,gateway_unavailable,gateway_median_ms,gateway_spread_ms,findings,id FROM doctor_session WHERE scope=? ORDER BY checked_at DESC,id DESC LIMIT 12",arrayOf(scope)).use { c ->
                buildList {
                    while(c.moveToNext()) add(com.langhost.data.model.DoctorHistoryEntry(c.getLong(0),c.getInt(1)!=0,
                        if(c.isNull(2)) null else c.getInt(2),
                        com.langhost.data.model.DoctorStats(c.getInt(3),c.getInt(4),c.getInt(5),c.getInt(6),
                            if(c.isNull(7)) null else c.getLong(7),if(c.isNull(8)) null else c.getLong(8)),
                        c.getString(9).split(',').mapNotNull { runCatching { com.langhost.data.model.DoctorFinding.valueOf(it) }.getOrNull() },
                        readDoctorTargets(db,c.getLong(10))))
                }
            }
            db.setTransactionSuccessful()
            return com.langhost.data.model.DoctorHistory(true,rows)
        } finally { db.endTransaction() }
    }

    private fun readDoctorTargets(db: SQLiteDatabase, id: Long): List<com.langhost.data.model.DoctorTargetHistory> =
        db.rawQuery("SELECT target,attempted,responses,timeouts,unavailable,median_ms,spread_ms,opened FROM doctor_target WHERE session_id=? ORDER BY target",arrayOf(id.toString())).use { c ->
            buildList { while(c.moveToNext()) add(com.langhost.data.model.DoctorTargetHistory(c.getString(0),
                com.langhost.data.model.DoctorStats(c.getInt(1),c.getInt(2),c.getInt(3),c.getInt(4),
                    if(c.isNull(5)) null else c.getLong(5),if(c.isNull(6)) null else c.getLong(6)),c.getInt(7))) }
        }

    @Synchronized
    fun appendTcpAudit(scope: String, at: Long, devices: List<com.langhost.data.model.Device>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            prune(db, at)
            val previous = db.rawQuery("SELECT id FROM tcp_audit WHERE scope=? ORDER BY checked_at DESC,id DESC LIMIT 1",arrayOf(scope)).use { if(it.moveToFirst()) it.getLong(0) else null }
            val id = db.insertOrThrow("tcp_audit",null,ContentValues().apply { put("scope",scope); put("checked_at",at) })
            devices.filter { it.networkScope == scope }.groupBy { archivedIdentity(it) }.entries.sortedBy { it.key.orEmpty() }.take(1024).forEach { (identity, rows) ->
                val device = rows.singleOrNull() ?: return@forEach
                if(identity == null) return@forEach
                device.auditedPortResults.filter { it.port in 1..65535 }.groupBy { it.port }.values.mapNotNull { it.singleOrNull() }.sortedBy { it.port }.take(64).forEach { result ->
                    val prior = previous?.let { old -> db.rawQuery("SELECT status FROM tcp_observation WHERE audit_id=? AND identity=? AND address=? AND port=?",arrayOf(old.toString(),identity,device.ip,result.port.toString())).use { if(it.moveToFirst()) it.getString(0) else null } }
                    db.insertOrThrow("tcp_observation",null,ContentValues().apply {
                        put("audit_id",id); put("identity",identity); put("address",device.ip); put("port",result.port); put("status",result.status.name)
                        put("new_open",if(isNewTcpOpen(prior,result.status)) 1 else 0)
                    })
                }
            }
            db.execSQL("DELETE FROM tcp_audit WHERE id NOT IN (SELECT id FROM tcp_audit ORDER BY checked_at DESC,id DESC LIMIT 64)")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    @Synchronized
    fun readTcpDrift(scope: String, now: Long): List<TcpDrift> =
        readableDatabase.rawQuery("SELECT a.checked_at,o.address,o.port FROM tcp_observation o JOIN tcp_audit a ON a.id=o.audit_id WHERE a.scope=? AND a.checked_at BETWEEN ? AND ? AND o.new_open=1 ORDER BY a.checked_at DESC,a.id DESC,o.address,o.port LIMIT 30",arrayOf(scope,(now-HISTORY_RETENTION_MS).toString(),now.toString())).use { c ->
            buildList { while(c.moveToNext()) add(TcpDrift(c.getLong(0),c.getString(1),c.getInt(2))) }
        }

    @Synchronized
    fun clear() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("tcp_audit", null, null)
            db.delete("doctor_session", null, null)
            db.delete("network_baseline", null, null)
            db.delete("service_check", null, null)
            db.delete("scan_session", null, null)
            db.delete("device_identity", null, null)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}
