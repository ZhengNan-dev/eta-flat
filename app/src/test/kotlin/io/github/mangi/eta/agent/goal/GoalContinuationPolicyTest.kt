package io.github.mangi.eta.agent.goal

import io.github.mangi.eta.agent.tasklist.TaskListItemSnapshot
import io.github.mangi.eta.agent.tasklist.TaskListItemStatus
import io.github.mangi.eta.agent.tasklist.TaskListSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 目标模式续跑策略契约：何时续、何时停、记账如何变化。 */
class GoalContinuationPolicyTest {

    private fun activeGoal(
        rounds: Int = 0,
        streak: Int = 0,
        signature: String? = null,
    ) = GoalSnapshot(
        objective = "把功能做完",
        status = GoalStatus.ACTIVE,
        continuationRounds = rounds,
        noProgressStreak = streak,
        lastTaskSignature = signature,
    )

    private fun decide(
        goal: GoalSnapshot?,
        enabled: Boolean = true,
        ok: Boolean = true,
        stopped: Boolean = false,
        substantive: Int = 1,
        signature: String? = "step_1:IN_PROGRESS",
    ) = GoalContinuationPolicy.decide(
        goal = goal,
        goalModeEnabled = enabled,
        runSucceeded = ok,
        stoppedByUser = stopped,
        substantiveToolCalls = substantive,
        taskSignature = signature,
        now = 1000L,
    )

    @Test
    fun disabledOrMissingOrInactiveGoalNeverContinues() {
        assertTrue(decide(activeGoal(), enabled = false) is GoalContinuationPolicy.Decision.None)
        assertTrue(decide(null) is GoalContinuationPolicy.Decision.None)
        for (status in listOf(GoalStatus.COMPLETE, GoalStatus.BLOCKED, GoalStatus.PAUSED)) {
            assertTrue(
                decide(activeGoal().copy(status = status))
                    is GoalContinuationPolicy.Decision.None,
            )
        }
    }

    @Test
    fun activeGoalWithProgressContinuesAndAccountsRound() {
        val decision = decide(activeGoal(rounds = 2, streak = 1, signature = "step_1:PENDING"))
        assertTrue(decision is GoalContinuationPolicy.Decision.Continue)
        decision as GoalContinuationPolicy.Decision.Continue
        assertEquals(3, decision.round)
        assertEquals(3, decision.goal.continuationRounds)
        assertEquals(0, decision.goal.noProgressStreak)
        assertEquals("step_1:IN_PROGRESS", decision.goal.lastTaskSignature)
        assertEquals(GoalStatus.ACTIVE, decision.goal.status)
    }

    @Test
    fun noTaskListFallsBackToSubstantiveToolCalls() {
        val withTools = decide(activeGoal(), substantive = 2, signature = null)
        assertTrue(withTools is GoalContinuationPolicy.Decision.Continue)

        val withoutTools = decide(activeGoal(streak = 2), substantive = 0, signature = null)
        assertTrue(withoutTools is GoalContinuationPolicy.Decision.Stop)
        withoutTools as GoalContinuationPolicy.Decision.Stop
        assertEquals(GoalStatus.PAUSED, withoutTools.goal.status)
    }

    @Test
    fun unchangedTaskSignatureCountsAsNoProgressEvenWithToolCalls() {
        val decision = decide(
            activeGoal(streak = 2, signature = "step_1:IN_PROGRESS"),
            substantive = 5,
            signature = "step_1:IN_PROGRESS",
        )
        assertTrue(decision is GoalContinuationPolicy.Decision.Stop)
        decision as GoalContinuationPolicy.Decision.Stop
        assertEquals(GoalStatus.PAUSED, decision.goal.status)
        assertEquals(3, decision.goal.noProgressStreak)
    }

    @Test
    fun stopsAtContinuationRoundCap() {
        val decision = decide(
            activeGoal(
                rounds = GoalContinuationPolicy.MAX_CONTINUATION_ROUNDS,
                signature = "step_1:PENDING",
            ),
        )
        assertTrue(decision is GoalContinuationPolicy.Decision.Stop)
        decision as GoalContinuationPolicy.Decision.Stop
        assertEquals(GoalStatus.PAUSED, decision.goal.status)
    }

    @Test
    fun userStopAndFailurePauseGoal() {
        val stopped = decide(activeGoal(), stopped = true)
        assertTrue(stopped is GoalContinuationPolicy.Decision.Stop)
        assertEquals(
            GoalStatus.PAUSED,
            (stopped as GoalContinuationPolicy.Decision.Stop).goal.status,
        )

        val failed = decide(activeGoal(), ok = false)
        assertTrue(failed is GoalContinuationPolicy.Decision.Stop)
        assertEquals(
            GoalStatus.PAUSED,
            (failed as GoalContinuationPolicy.Decision.Stop).goal.status,
        )
    }

    @Test
    fun snapshotEncodeDecodeRoundTrips() {
        val goal = activeGoal(rounds = 7, streak = 1, signature = "a:COMPLETED")
            .copy(detail = "进展", createdAt = 10L, updatedAt = 20L)
        assertEquals(goal, GoalSnapshot.decode(goal.encode()))
        assertNull(GoalSnapshot.decode(null))
        assertNull(GoalSnapshot.decode(""))
        assertNull(GoalSnapshot.decode("not json"))
    }

    @Test
    fun taskSignatureIgnoresTitlesAndDetails() {
        fun snapshot(title: String, detail: String?) = TaskListSnapshot(
            items = listOf(
                TaskListItemSnapshot("a", title, TaskListItemStatus.COMPLETED, detail),
                TaskListItemSnapshot("b", "第二步", TaskListItemStatus.IN_PROGRESS),
            ),
        )
        assertEquals(
            GoalSnapshot.taskSignature(snapshot("第一步", null)),
            GoalSnapshot.taskSignature(snapshot("改了标题", "补充说明")),
        )
        assertNull(GoalSnapshot.taskSignature(null))
        assertNull(GoalSnapshot.taskSignature(TaskListSnapshot()))
    }

    @Test
    fun taskListCapsAtTwentySteps() {
        val items = (1..25).joinToString(",") { index ->
            """{"id":"step_$index","title":"步骤$index","status":"pending"}"""
        }
        val snapshot = TaskListSnapshot.fromArgumentsJson("""{"items":[$items]}""")
        assertEquals(20, snapshot!!.totalCount)
        assertEquals(20, TaskListSnapshot.MAX_ITEMS)
    }

    @Test
    fun continuationPromptCarriesObjectiveAndRound() {
        val prompt = GoalContinuationPolicy.continuationPrompt(activeGoal(), round = 3)
        assertTrue(prompt.contains("3/${GoalContinuationPolicy.MAX_CONTINUATION_ROUNDS}"))
        assertTrue(prompt.contains("把功能做完"))
        assertTrue(prompt.contains("update_goal"))
    }
}
