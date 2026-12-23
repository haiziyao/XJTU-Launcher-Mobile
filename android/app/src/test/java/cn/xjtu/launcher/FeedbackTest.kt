package cn.xjtu.launcher

import cn.xjtu.launcher.diagnostics.*
import org.junit.Assert.*
import org.junit.Test

class FeedbackTest {
    private val sample = Incident(Fault.Redirect, RouteMode.Auto, 401)

    @Test fun waitForDecisionAndRespectRevocation() {
        val queued = mutableListOf<Incident>()
        var stored: Boolean? = null
        val gate = FeedbackGate(null, { stored = it }, { queued += it })
        gate.record(sample)
        gate.record(sample)
        assertTrue(gate.prompt.value)
        assertTrue(queued.isEmpty())
        gate.decide(true)
        assertEquals(listOf(sample), queued)
        assertEquals(true, stored)
        gate.decide(false)
        gate.record(sample)
        assertFalse(gate.prompt.value)
        assertEquals(1, queued.size)
        val restart = FeedbackGate(stored, {}, { fail() })
        restart.record(sample)
        assertFalse(restart.prompt.value)
    }

    @Test fun rejectionDiscardsPreviousError() {
        val gate = FeedbackGate(null, {}, { fail() })
        gate.record(sample)
        gate.decide(false)
        gate.record(sample)
        assertFalse(gate.prompt.value)
        gate.requestEnable()
        gate.decide(true)
        assertFalse(gate.prompt.value)
    }

    @Test fun fixedFeedbackFieldsAndNoFreeText() {
        val payload = sample.feedback()
        assertEquals("安卓端自动上报", payload.getString("title"))
        assertEquals("bug", payload.getString("kind"))
        assertEquals("", payload.getString("contact"))
        assertTrue(payload.getBoolean("consent"))
        assertTrue(payload.getString("body").contains("A03"))
        assertNull(RouteMode.from("not-a-route"))
        assertEquals(Fault.entries.size, Fault.entries.map { it.id }.toSet().size)
    }

    @Test fun retryStormAndFeedbackErrorsAreBounded() {
        var sent = 0
        val queue = FeedbackQueue { sent++; if (it.fault == Fault.Network) error("offline"); true }
        repeat(100) { queue.deliver(sample, 0L) }
        assertEquals(1, sent)
        repeat(100) { queue.deliver(sample.copy(fault = Fault.Network), 0L) }
        assertEquals(2, sent)
        for (item in Fault.entries) queue.deliver(sample.copy(fault = item), 10L)
        assertEquals(3, sent)
        queue.deliver(sample, 86_400_000L)
        assertEquals(4, sent)
    }
}
