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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.draw.drawWithContent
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
    const val ChatScrimAlpha = 0.05f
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
            // 场景层：背景轻微视差，控件层位移更多并轻微缩放。
            // 不在此录制整屏（嵌套 capture 会丢内层文字），侧栏组合采样已有 layer。
            Box(modifier = Modifier.fillMaxSize()) {
                ChatBackgroundLayer(
                    settings = appearance.chatBackground,
                    modifier = Modifier
                        .fillMaxSize()
                        // 录制必须在视差 offset/缩放外层：渐进模糊、气泡与侧栏
                        // 采样到的纹理须与屏幕上实际显示的壁纸逐像素对齐。
                        // 若在 graphicsLayer 内层录制，纹理是未缩放原图，采样
                        // 坐标却按窗口位置映射，顶栏渐进模糊带底边会出现
                        // 背景错位断层。
                        .captureGlassBackdrop(wallpaperBackdrop)
                        .offset {
                            val motion = conversationPaneMotion(paneDragState.offset, paneWidthPx)
                            IntOffset(motion.backgroundOffset.fastRoundToInt(), 0)
                        }
                        .graphicsLayer {
                            // 仅随展开进度放大盖住视差边缘；静止时保持 1 倍，
                            // 避免常驻缩放让采样纹理与可见壁纸错位。
                            val motion = conversationPaneMotion(paneDragState.offset, paneWidthPx)
                            val scale = 1f + 0.08f * motion.progress
                            scaleX = scale
                            scaleY = scale
                        },
                )
                // 控件层：气泡/输入框/顶栏等随展开明显右移缩放，背景只轻微跟随。
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .offset {
                            val motion = conversationPaneMotion(paneDragState.offset, paneWidthPx)
                            IntOffset(motion.foregroundOffset.fastRoundToInt(), 0)
                        }
                        .graphicsLayer {
                            val motion = conversationPaneMotion(paneDragState.offset, paneWidthPx)
                            val scale = 1f - 0.08f * motion.progress
                            scaleX = scale
                            scaleY = scale
                            clip = true
                            shape = RoundedCornerShape((36f * motion.progress).dp)
                            // 不给控件层加 shadowElevation：缩放后图层底边的
                            // 投影会在输入框下方形成一条横贯全宽的黑条。
                            // 层次感由上层侧栏自身的阴影提供。
                        }
                        .drawWithContent {
                            drawContent()
                            val progress = conversationPaneMotion(paneDragState.offset, paneWidthPx).progress
                            drawRect(Color.Black, alpha = ConversationPaneMetrics.ChatScrimAlpha * progress)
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
