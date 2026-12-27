package io.github.mangi.eta.agent.goal

/**
 * 目标模式自动续跑策略（纯逻辑，不碰 Android 状态，便于单测）。
 *
 * 一轮聊天自然结束后由 AgentAppState 调用 [decide]：
 * - 目标 active 且本轮成功结束 → 续跑下一轮（复用现有发送链路派发续跑消息）；
 * - 目标 complete/blocked/paused、开关关闭 → 不续跑；
 * - 用户手动停止或本轮失败 → 把目标置为 paused 并停，避免错误循环或违背用户意图；
 * - 连续 [MAX_NO_PROGRESS_ROUNDS] 轮无实质进展 → 自动暂停；
 * - 单次推进链最多续跑 [MAX_CONTINUATION_ROUNDS] 轮 → 自动暂停。
 *
 * 「实质进展」的判定：已有任务清单时看任务状态签名是否变化（标题/说明措辞变化不算）；
 * 还没有任务清单时看本轮有没有实质工具调用（目标/任务清单等元工具不算）。
 */
internal object GoalContinuationPolicy {
    const val MAX_CONTINUATION_ROUNDS = 40
    const val MAX_NO_PROGRESS_ROUNDS = 3

    /** 不算「实质工具调用」的元工具：只登记目标/清单本身不等于推进了目标。 */
    val META_TOOL_NAMES: Set<String> = AgentGoalToolCatalog.names + "update_task_list"

    sealed interface Decision {
        /** 不续跑，也不需要改目标状态。 */
        data object None : Decision

        /** 续跑下一轮；[goal] 是已记账（轮数+1）的新快照，调用方负责落盘后派发。 */
        data class Continue(val goal: GoalSnapshot, val round: Int) : Decision

        /** 停止续跑并把目标置为 [goal]（paused + 原因）；[reason] 供 UI 提示。 */
        data class Stop(val goal: GoalSnapshot, val reason: String) : Decision
    }

    fun decide(
        goal: GoalSnapshot?,
        goalModeEnabled: Boolean,
        runSucceeded: Boolean,
        stoppedByUser: Boolean,
        substantiveToolCalls: Int,
        taskSignature: String?,
        now: Long = System.currentTimeMillis(),
    ): Decision {
        if (!goalModeEnabled || goal == null || !goal.isActive) return Decision.None

        if (stoppedByUser) {
            return Decision.Stop(
                goal = goal.copy(
                    status = GoalStatus.PAUSED,
                    detail = "用户手动停止了本轮，目标已暂停。点目标条的继续可恢复推进。",
                    updatedAt = now,
                ),
                reason = "用户已停止，目标暂停",
            )
        }
        if (!runSucceeded) {
            return Decision.Stop(
                goal = goal.copy(
                    status = GoalStatus.PAUSED,
                    detail = "本轮运行失败，目标已暂停，避免自动重试循环。处理后点目标条的继续可恢复推进。",
                    updatedAt = now,
                ),
                reason = "本轮失败，目标暂停",
            )
        }

        val hasProgress = if (taskSignature != null) {
            taskSignature != goal.lastTaskSignature
        } else {
            substantiveToolCalls > 0
        }
        val streak = if (hasProgress) 0 else goal.noProgressStreak + 1
        val accounted = goal.copy(
            noProgressStreak = streak,
            lastTaskSignature = taskSignature ?: goal.lastTaskSignature,
            updatedAt = now,
        )

        if (streak >= MAX_NO_PROGRESS_ROUNDS) {
            return Decision.Stop(
                goal = accounted.copy(
                    status = GoalStatus.PAUSED,
                    detail = "连续 $MAX_NO_PROGRESS_ROUNDS 轮无实质进展（无工具调用或任务状态无变化），目标已自动暂停。",
                ),
                reason = "连续 $MAX_NO_PROGRESS_ROUNDS 轮无实质进展，目标自动暂停",
            )
        }
        if (goal.continuationRounds >= MAX_CONTINUATION_ROUNDS) {
            return Decision.Stop(
                goal = accounted.copy(
                    status = GoalStatus.PAUSED,
                    detail = "单次自动续跑已达 $MAX_CONTINUATION_ROUNDS 轮上限，目标已自动暂停。点目标条的继续可再推进一轮链。",
                ),
                reason = "自动续跑已达 $MAX_CONTINUATION_ROUNDS 轮上限，目标自动暂停",
            )
        }

        val round = goal.continuationRounds + 1
        return Decision.Continue(
            goal = accounted.copy(continuationRounds = round),
            round = round,
        )
    }

    /** 续跑时经现有发送链路派发的消息：对模型是明确的推进指令，对用户可见不冒充用户发言。 */
    fun continuationPrompt(goal: GoalSnapshot, round: Int): String = buildString {
        appendLine("【目标模式自动续跑 $round/$MAX_CONTINUATION_ROUNDS】")
        appendLine("当前目标仍处于 active：${goal.objective}")
        goal.detail?.takeIf { it.isNotBlank() }?.let { appendLine("目标补充：$it") }
        appendLine(
            "请直接继续推进，不要复述计划、不要等用户确认。先用 get_goal / 任务清单确认当前进度，" +
                "本轮用工具取得实质进展并用 update_task_list 更新步骤状态（清单不超过 20 步）。" +
                "目标已达成并复核后调用 update_goal(status=\"complete\")；" +
                "确实被外部条件卡住时调用 update_goal(status=\"blocked\", detail=\"卡在哪、需要用户做什么\")。" +
                "连续 $MAX_NO_PROGRESS_ROUNDS 轮无实质进展系统会自动暂停目标。",
        )
    }
}
