package com.langhost.data
import com.langhost.data.model.PortAuditStatus
internal data class TcpDrift(val at: Long,val address: String,val port: Int)
internal fun isNewTcpOpen(previous: String?, current: PortAuditStatus): Boolean =
    previous == PortAuditStatus.CLOSED.name && current == PortAuditStatus.OPEN
