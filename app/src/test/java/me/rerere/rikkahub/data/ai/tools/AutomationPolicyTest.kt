package me.rerere.rikkahub.data.ai.tools

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationPolicyTest {
    @Test fun `each management action requires approval by default and has an independent exemption`() {
        val actions = setOf("create", "update", "run", "delete")
        for (action in actions) {
            assertTrue(automationNeedsApproval(action, emptySet()))
            assertFalse(automationNeedsApproval(action, setOf(action)))
            (actions - action).forEach { assertTrue(automationNeedsApproval(it, setOf(action))) }
        }
        automationReadActions.forEach { assertFalse(automationNeedsApproval(it, emptySet())) }
        assertTrue(automationNeedsApproval("cancel", setOf("cancel")))
        assertTrue(automationNeedsApproval("save", setOf("save")))
    }

    @Test fun `scheduled execution cannot mutate or trigger schedules`() {
        automationReadActions.forEach { requireAutomationAction(it, scheduled = true) }
        automationWriteActions.forEach {
            assertTrue(runCatching { requireAutomationAction(it, scheduled = true) }.isFailure)
            requireAutomationAction(it, scheduled = false)
        }
        assertTrue(runCatching { requireAutomationAction("unknown", false) }.isFailure)
    }
}
