package me.rerere.rikkahub.data.ai.tools

import org.junit.Assert.assertEquals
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

    @Test fun `scheduled execution without permission can only query tasks`() {
        val targets = emptySet<String>()
        assertEquals(automationReadActions, automationActionsFor(targets))
        automationReadActions.forEach { requireAutomationAction(it, targets) }
        automationWriteActions.forEach {
            assertTrue(runCatching { requireAutomationAction(it, targets) }.isFailure)
            requireAutomationAction(it, null)
        }
        assertTrue(runCatching { requireAutomationAction("unknown", null) }.isFailure)
    }

    @Test fun `reading named prompts requires a scheduled run with named prompts`() {
        assertFalse(AUTOMATION_READ_PROMPT in automationActionsFor(null, hasExecutionPrompts = true))
        assertFalse(AUTOMATION_READ_PROMPT in automationActionsFor(emptySet()))
        assertTrue(AUTOMATION_READ_PROMPT in automationActionsFor(emptySet(), hasExecutionPrompts = true))
        assertFalse(automationNeedsApproval(AUTOMATION_READ_PROMPT, emptySet()))
    }

    @Test fun runPromptIsOnlyAvailableForRecordedChoicesInScheduledRuns() {
        assertFalse(AUTOMATION_RUN_PROMPT in automationActionsFor(null, true, true))
        assertFalse(AUTOMATION_RUN_PROMPT in automationActionsFor(emptySet(), true))
        assertTrue(AUTOMATION_RUN_PROMPT in automationActionsFor(emptySet(), true, true))
    }

    @Test fun `scheduled execution can only trigger individual selected tasks`() {
        val targets = setOf("fallback-b", "fallback-c", "fallback-d")
        assertEquals(automationReadActions + "run", automationActionsFor(targets))
        targets.forEach { requireAutomationAction("run", targets, targetId = it) }
        assertTrue(runCatching { requireAutomationAction("run", targets, targetId = "unselected") }.isFailure)
        assertTrue(runCatching { requireAutomationAction("run", targets) }.isFailure)
        (automationWriteActions - "run" + "save").forEach {
            assertTrue(runCatching { requireAutomationAction(it, targets) }.isFailure)
        }
    }

    @Test fun `AI trigger node only offers the preselected node action`() {
        assertEquals(
            automationReadActions + AUTOMATION_TRIGGER_NODE,
            automationActionsFor(setOf("legacy-target"), canTriggerCurrentNode = true),
        )
        assertFalse(AUTOMATION_TRIGGER_NODE in automationActionsFor(emptySet()))
        assertFalse(AUTOMATION_TRIGGER_NODE in automationActionsFor(null))
        assertFalse(automationNeedsApproval(AUTOMATION_TRIGGER_NODE, emptySet()))
    }
}
