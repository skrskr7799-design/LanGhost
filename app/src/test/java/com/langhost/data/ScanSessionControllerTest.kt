package com.langhost.data

import com.langhost.data.model.ScanStage
import kotlinx.coroutines.Job
import org.junit.Assert.*
import org.junit.Test

class ScanSessionControllerTest {
    @Test fun onlyOneOwnerAndNoLateUpdatesAfterCancellation() {
        val controller = ScanSessionController()
        val first = Job()
        val second = Job()
        assertTrue(controller.begin(first))
        assertFalse(controller.begin(second))
        assertTrue(controller.update(first, ScanStage.TCP_FIRST_PASS, 1, 10))
        assertTrue(controller.cancel())
        assertTrue(first.isCancelled)
        assertFalse(controller.update(first, ScanStage.ENRICHING, 10, 10))
        assertEquals(ScanStage.CANCELLING, controller.progress.value.stage)
        controller.finish(first, ScanStage.CANCELLED)
        assertTrue(controller.begin(second))
        controller.finish(first, ScanStage.FAILED)
        assertEquals(ScanStage.PREPARING, controller.progress.value.stage)
        controller.finish(second, ScanStage.COMPLETED)
        second.complete()
    }

    @Test fun finalizingCannotBeCancelledAndCountsAreBounded() {
        val controller = ScanSessionController()
        val job = Job()
        assertTrue(controller.begin(job))
        assertTrue(controller.update(job, ScanStage.ENRICHING, 99, 4))
        assertEquals(4, controller.progress.value.completed)
        assertTrue(controller.update(job, ScanStage.FINALIZING))
        assertFalse(controller.cancel())
        assertTrue(job.isActive)
        controller.finish(job, ScanStage.COMPLETED)
        assertFalse(controller.progress.value.running)
        job.complete()
    }

    @Test fun cancelledOwnerCannotStartSession() {
        val controller = ScanSessionController()
        val job = Job()
        job.cancel()
        assertFalse(controller.begin(job))
        assertEquals(ScanStage.IDLE, controller.progress.value.stage)
    }
}
