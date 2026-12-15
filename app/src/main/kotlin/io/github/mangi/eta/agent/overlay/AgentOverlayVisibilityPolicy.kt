package io.github.mangi.eta.agent.overlay

import io.github.mangi.eta.agent.runtime.ipc.AgentEvent
import io.github.mangi.eta.agent.runtime.ipc.AgentRuntimeWire
import io.github.mangi.eta.agent.runtime.GuiControlStatus
import io.github.mangi.eta.agent.tool.AgentConsolidatedTools
import io.github.mangi.eta.agent.tool.AgentToolRequirements

/** 浮窗只跟随实际手机操作权；模型正在生成工具参数不表示已经可以操作前台。 */
internal object AgentOverlayVisibilityPolicy {
    fun shouldRevealFor(event: AgentEvent): Boolean = when (event) {
        is AgentEvent.GuiControlChanged -> event.status == GuiControlStatus.Acquired
        is AgentEvent.ToolFinished -> isForegroundOperationTool(event.name)
        is AgentEvent.ToolImagesAttached -> isForegroundOperationTool(event.toolName)
        else -> false
    }

    fun shouldDismissEntrySurfaceFor(event: AgentEvent): Boolean =
        event is AgentEvent.GuiControlChanged && event.status == GuiControlStatus.Acquired

    internal fun isForegroundOperationTool(name: String?): Boolean =
        AgentToolRequirements.requiresGuiControl(name)

    internal fun requiresEntrySurfaceDismissal(name: String?): Boolean =
        AgentToolRequirements.requiresGuiControl(name) || AgentToolRequirements.hasForegroundIntentFallback(name)

    internal fun shouldRecordForegroundExecution(
        event: AgentEvent,
        entrySurfaceReady: Boolean,
        usedGuiOverlay: Boolean = false,
    ): Boolean = entrySurfaceReady && event is AgentEvent.ToolFinished &&
        event.success != false &&
        (requiresEntrySurfaceDismissal(event.name) || (usedGuiOverlay && event.name == AgentConsolidatedTools.ALARM.name))

    /**
     * App 自身聊天页发起的任务，当用户仍停留在 Eta 前台且未启用后台虚拟屏时不再叠加系统浮窗，
     * 避免遮挡已经在展示实时过程的对话流；若后台虚拟屏已激活，则保留顶部微缩镜胶囊供用户随时展开查看或接管。
     */
    internal fun shouldSuppressOverlayInEtaUi(
        handoffSource: String?,
        etaUiInForeground: Boolean,
        virtualDisplayActive: Boolean = false,
    ): Boolean = !virtualDisplayActive &&
        etaUiInForeground &&
        handoffSource == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE

    internal fun shouldShowResultCard(
        hasExecutedForegroundTool: Boolean,
        handoffSource: String?,
        etaUiInForeground: Boolean,
    ): Boolean = hasExecutedForegroundTool && !shouldSuppressOverlayInEtaUi(handoffSource, etaUiInForeground, virtualDisplayActive = false)

    /**
     * 决定是否撤销执行通知的 Live Update（HyperOS 超级岛 / 灵动岛 / 流体云）提升，仅保留普通前台通知：
     * - 屏幕顶部胶囊已取消，虚拟屏与前台 GUI 操作期间的进度、输出内容与控制同样由超级岛承载；
     * - 只有结果弹框在场、仅有静默定时任务在跑，或目标 run 正在收尾提交时让出提升位。
     */
    internal fun shouldSuppressLiveUpdate(
        resultCardVisible: Boolean,
        allActiveRunsSilent: Boolean,
        targetRunFinalizing: Boolean,
    ): Boolean = resultCardVisible ||
        allActiveRunsSilent ||
        targetRunFinalizing
}
