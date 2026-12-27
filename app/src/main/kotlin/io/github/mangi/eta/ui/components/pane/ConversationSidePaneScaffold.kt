package io.github.mangi.eta.ui.components.pane

import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastRoundToInt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.app.LocalChatContentBackdrop
import io.github.mangi.eta.ui.app.LocalChatWallpaperBackdrop
import io.github.mangi.eta.ui.app.LocalTopLayer
import io.github.mangi.eta.ui.components.chat.shell.ChatBackgroundLayer
import io.github.mangi.eta.ui.model.ConversationPaneUiState
import io.github.mangi.eta.ui.model.ConversationSummaryUi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import io.github.mangi.eta.ui.components.captureGlassBackdrop
import io.github.mangi.eta.ui.components.rememberCompositeBackdrop
import io.github.mangi.eta.ui.components.rememberGlassBackdrop
import io.github.mangi.eta.ui.components.TopLayerHost
import io.github.mangi.eta.ui.components.TopLayerState
import androidx.compose.runtime.getValue

private object ConversationPaneMetrics {
    val PaneMaxWidth = 300.dp
    val PaneWidthFraction = 0.72f
    const val SettleDampingRatio = 0.9f
    const val SettleStiffness = 120f
    const val SettleVisibilityThresholdPx = 0.5f
    const val SettlePositionThresholdFraction = 0.5f
}

@Composable
fun ConversationSidePaneScaffold(
    state: ConversationPaneUiState,
    visible: Boolean,
    backHandlerEnabled: Boolean,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    onSearchChange: (String) -> Unit,
    onNewConversation: () -> Unit = {},
    onConversationSelected: (String) -> Unit,
    onConversationTogglePin: (ConversationSummaryUi) -> Unit,
    onConversationRename: (ConversationSummaryUi) -> Unit,
    onConversationExport: (ConversationSummaryUi) -> Unit,
    onConversationCopyId: (ConversationSummaryUi) -> Unit = {},
    onConversationDelete: (ConversationSummaryUi) -> Unit,
    onConversationsBatchDelete: (List<String>) -> Unit = {},
    onCreateProject: () -> Unit = {},
    onProjectNewConversation: (String) -> Unit = {},
    onProjectEdit: (String) -> Unit = {},
    onProjectDelete: (String) -> Unit = {},
    onConversationMoveToProject: (ConversationSummaryUi) -> Unit = {},
    onConversationRemoveFromProject: (ConversationSummaryUi) -> Unit = {},
    onConversationsMoveToProject: (List<ConversationSummaryUi>, () -> Unit) -> Unit = { _, _ -> },
    onOpenSettings: () -> Unit,
    onOpenModelProviders: () -> Unit,
    onOpenTools: () -> Unit,
    onOpenSkills: () -> Unit,
    onOpenScheduledTasks: () -> Unit = {},
    onOpenCharacters: () -> Unit,
    onOpenPermissions: () -> Unit,
    modifier: Modifier = Modifier,
    activeModelLabel: String? = null,
    hasPermissionAttention: Boolean = false,
    hasUpdateAttention: Boolean = false,
    content: @Composable () -> Unit,
) {
    // 直接观察当前场景生命周期状态本身，需在进入 CREATED/STOPPED 时仍能收到变更，故不使用 collectAsStateWithLifecycle。
    val sceneLifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val navigationEventState = rememberNavigationEventState(NavigationEventInfo.None)
    val existingTopLayer = LocalTopLayer.current
    val fallbackTopLayer = if (existingTopLayer == null) remember { TopLayerState() } else null
    val activeTopLayer = existingTopLayer ?: fallbackTopLayer!!

    val wallpaperBackdrop = rememberGlassBackdrop(Color.Transparent)
    // 消息层 capture 由聊天页挂载（只录消息列表）；侧栏组合采样壁纸+消息，
    // 不再录制整个场景——嵌套 layerBackdrop 时外层录制拿不到内层文字。
    val chatContentBackdrop = rememberGlassBackdrop(Color.Transparent)
    CompositionLocalProvider(
        LocalTopLayer provides activeTopLayer,
        LocalChatWallpaperBackdrop provides wallpaperBackdrop,
        LocalChatContentBackdrop provides chatContentBackdrop,
    ) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val paneWidth = minOf(maxWidth * ConversationPaneMetrics.PaneWidthFraction, ConversationPaneMetrics.PaneMaxWidth)
        val paneWidthPx = with(density) { paneWidth.toPx() }
        // 壁纸视差最大位移为 paneWidth * 0.08（≤24dp），两侧各预留
        // 32dp 过扫描盖住位移露出的边缘，不再靠放大壁纸补边。
        val wallpaperOverscan = 32.dp
        val wallpaperOverscanPx = with(density) { wallpaperOverscan.roundToPx() }
        // 嵌套 Box 内 maxWidth 的隐式接收者被布局作用域标记挡住，先捕获成普通变量。
        val sceneWidth = maxWidth
        val anchors = remember(paneWidthPx) {
            DraggableAnchors {
                ConversationPaneAnchor.Closed at 0f
                ConversationPaneAnchor.Open at paneWidthPx
            }
        }
        val paneDragState = remember {
            AnchoredDraggableState(
                initialValue = if (visible) ConversationPaneAnchor.Open else ConversationPaneAnchor.Closed,
                anchors = anchors,
            )
        }
        val settleAnimation = remember {
            spring<Float>(
                dampingRatio = ConversationPaneMetrics.SettleDampingRatio,
                stiffness = ConversationPaneMetrics.SettleStiffness,
                visibilityThreshold = ConversationPaneMetrics.SettleVisibilityThresholdPx,
            )
        }
        val flingBehavior = AnchoredDraggableDefaults.flingBehavior(
            state = paneDragState,
            positionalThreshold = { distance ->
                distance * ConversationPaneMetrics.SettlePositionThresholdFraction
            },
            animationSpec = settleAnimation,
        )
        val currentVisible by rememberUpdatedState(visible)
        val currentOnOpen by rememberUpdatedState(onOpen)
        val currentOnDismiss by rememberUpdatedState(onDismiss)
        val dragInteractions = remember { MutableInteractionSource() }
        val isDragging by dragInteractions.collectIsDraggedAsState()
        val isRevealed by remember(paneDragState) {
            derivedStateOf {
                val offset = paneDragState.offset
                !offset.isNaN() && offset > 0.5f
            }
        }
        val panelListState = rememberLazyListState()
        // 侧栏毛玻璃组合采样壁纸层 + 消息层：下方聊天文字模糊透出，
        // 而不是只透到背景。背景轻微视差、控件位移更多（见下方两层）。
        val paneGlassBackdrop = rememberCompositeBackdrop(wallpaperBackdrop, chatContentBackdrop)
        val appearance = LocalAppearanceSettings.current
        val scope = rememberCoroutineScope()
        val focusManager = LocalFocusManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val closePane: () -> Unit = {
            focusManager.clearFocus()
            keyboard?.hide()
            if (currentVisible) {
                currentOnDismiss()
            } else {
                scope.launch { paneDragState.animateTo(ConversationPaneAnchor.Closed, settleAnimation) }
            }
        }
        LaunchedEffect(isRevealed) {
            if (isRevealed) {
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }

        SideEffect {
            paneDragState.updateAnchors(anchors)
        }

        LaunchedEffect(visible, paneWidthPx) {
            if (!visible && isRevealed) {
                focusManager.clearFocus()
                keyboard?.hide()
            }
            val target = if (visible) ConversationPaneAnchor.Open else ConversationPaneAnchor.Closed
            if (paneDragState.targetValue != target || paneDragState.settledValue != target) {
                paneDragState.animateTo(target, settleAnimation)
            }
        }

        LaunchedEffect(paneDragState) {
            conversationPaneSettledValues(paneDragState) { isDragging }.collectLatest { settledValue ->
                val settledOpen = settledValue == ConversationPaneAnchor.Open
                if (settledOpen != currentVisible) {
                    if (settledOpen) {
                        currentOnOpen()
                    } else {
                        focusManager.clearFocus()
                        keyboard?.hide()
                        currentOnDismiss()
                    }
                }
            }
        }

        // NavDisplay 的退出条目在转场期间仍会保留组合；仅允许已稳定显示的首页
        // 处理侧栏返回，避免它抢先消费二级页面的第一次返回事件。
        NavigationBackHandler(
            state = navigationEventState,
            isBackEnabled = isRevealed &&
                backHandlerEnabled &&
                sceneLifecycleState == Lifecycle.State.RESUMED,
            onBackCompleted = closePane,
        )

        Box(
            modifier = Modifier.fillMaxSize()
                .clipToBounds()
                .background(conversationPaneContainerColor())
                // 手势由共同容器拥有，侧栏和聊天舞台均可拖动；子级先处理滚动与选择。
                .anchoredDraggable(
                    state = paneDragState,
                    reverseDirection = false,
                    orientation = Orientation.Horizontal,
                    enabled = backHandlerEnabled && sceneLifecycleState == Lifecycle.State.RESUMED,
                    flingBehavior = flingBehavior,
                    interactionSource = dragInteractions,
                ),
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            // 场景层：背景轻微视差，控件层位移更多。
            // 两层都只做布局 offset、禁止 graphicsLayer 缩放：缩放不进
            // layout 坐标，侧栏/气泡采样 backdrop 时按未缩放坐标取纹理，
            // 采样到的背景与屏幕上实际壁纸位置偏开（侧栏边缘背景对不齐）；
            // 控件层纵向缩放还会让顶边下沉，聊天页上方露一条透明条
            // （锚定底边修黑条时引入），锚定中心则上下各露一条。
            // 不在此录制整屏（嵌套 capture 会丢内层文字），侧栏组合采样已有 layer。
            Box(modifier = Modifier.fillMaxSize()) {
                ChatBackgroundLayer(
                    settings = appearance.chatBackground,
                    modifier = Modifier
                        // 壁纸比屏幕宽一圈并左移过扫描量：视差右移时左右
                        // 边缘都不露底色，无需放大补边。capture 放在 offset
                        // 内层，录制层 layout 坐标随视差一起移动，侧栏、气泡
                        // 与顶栏渐进模糊采样到的纹理与可见壁纸逐像素对齐。
                        .requiredWidth(sceneWidth + wallpaperOverscan * 2)
                        .fillMaxHeight()
                        .offset {
                            val motion = conversationPaneMotion(paneDragState.offset, paneWidthPx)
                            IntOffset(
                                motion.backgroundOffset.fastRoundToInt() - wallpaperOverscanPx,
                                0,
                            )
                        }
                        .captureGlassBackdrop(wallpaperBackdrop),
                )
                // 控件层：气泡/输入框/顶栏等随展开明显右移，背景只轻微跟随。
                // 只位移不缩放：图层始终满高贴顶贴底，上方不露透明条、
                // 输入胶囊阴影不被图层底边横切成黑条；圆角随进度收口。
                // 不给控件层加 shadowElevation，也不叠任何压暗层，
                // 背景保持清晰，层次由侧栏自身阴影提供。
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .offset {
                            val motion = conversationPaneMotion(paneDragState.offset, paneWidthPx)
                            IntOffset(motion.foregroundOffset.fastRoundToInt(), 0)
                        }
                        .graphicsLayer {
                            val motion = conversationPaneMotion(paneDragState.offset, paneWidthPx)
                            clip = true
                            shape = RoundedCornerShape((36f * motion.progress).dp)
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .focusProperties {
                                onEnter = { if (isRevealed) cancelFocusChange() }
                            }
                            .focusGroup()
                            .then(if (isRevealed) Modifier.clearAndSetSemantics {} else Modifier),
                    ) {
                        content()
                    }
                    if (isRevealed) {
                        Box(
                            modifier = Modifier.fillMaxSize().clickable(
                                interactionSource = null,
                                indication = null,
                                onClickLabel = stringResource(R.string.action_close),
                                onClick = closePane,
                            ),
                        )
                    }
                }
            }
            // 侧栏在场景层上层滑入覆盖；保留组合，避免每次起手重新创建列表和搜索框。
            ConversationPanePanel(
                state = state,
                width = paneWidth,
                listState = panelListState,
                isRevealed = isRevealed,
                activeModelLabel = activeModelLabel,
                hasPermissionAttention = hasPermissionAttention,
                hasUpdateAttention = hasUpdateAttention,
                onSearchChange = onSearchChange,
                onNewConversation = onNewConversation,
                onConversationSelected = onConversationSelected,
                onConversationTogglePin = onConversationTogglePin,
                onConversationRename = onConversationRename,
                onConversationExport = onConversationExport,
                onConversationCopyId = onConversationCopyId,
                onConversationDelete = onConversationDelete,
                onConversationsBatchDelete = onConversationsBatchDelete,
                onCreateProject = onCreateProject,
                onProjectNewConversation = onProjectNewConversation,
                onProjectEdit = onProjectEdit,
                onProjectDelete = onProjectDelete,
                onConversationMoveToProject = onConversationMoveToProject,
                onConversationRemoveFromProject = onConversationRemoveFromProject,
                onConversationsMoveToProject = onConversationsMoveToProject,
                onOpenSettings = onOpenSettings,
                onOpenModelProviders = onOpenModelProviders,
                onOpenTools = onOpenTools,
                onOpenSkills = onOpenSkills,
                onOpenScheduledTasks = onOpenScheduledTasks,
                onOpenCharacters = onOpenCharacters,
                onOpenPermissions = onOpenPermissions,
                onRequestCloseDrawer = closePane,
                backdrop = paneGlassBackdrop,
                modifier = Modifier
                    .offset {
                        val motion = conversationPaneMotion(paneDragState.offset, paneWidthPx)
                        IntOffset(motion.panelOffset.fastRoundToInt(), 0)
                    }
                    .graphicsLayer {
                        val motion = conversationPaneMotion(paneDragState.offset, paneWidthPx)
                        shadowElevation = 24f * motion.progress
                        clip = true
                        shape = RoundedCornerShape(
                            topEnd = (28f * motion.progress).dp,
                            bottomEnd = (28f * motion.progress).dp,
                        )
                    }
                    .focusProperties { onEnter = { if (!isRevealed) cancelFocusChange() } }
                    .focusGroup()
                    .then(if (!isRevealed) Modifier.clearAndSetSemantics {} else Modifier),
            )
        }
        if (fallbackTopLayer != null) {
            TopLayerHost(fallbackTopLayer)
        }
    }
    }
}
