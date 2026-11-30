package com.langhost.data
import com.langhost.data.model.PortAuditStatus
import org.junit.Assert.*
import org.junit.Test
class TcpDriftTest {
    @Test fun onlyExplicitRefusalToOpenIsChange() {
        assertTrue(isNewTcpOpen("CLOSED",PortAuditStatus.OPEN))
        for(prior in listOf(null,"OPEN","FILTERED","UNKNOWN")) assertFalse(isNewTcpOpen(prior,PortAuditStatus.OPEN))
        for(status in PortAuditStatus.values().filter { it != PortAuditStatus.OPEN }) assertFalse(isNewTcpOpen("CLOSED",status))
    }
}
