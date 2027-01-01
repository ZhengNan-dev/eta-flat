package io.github.mangi.eta.ui.components.chat

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.agent.model.AgentFileReference
import io.github.mangi.eta.agent.model.AgentFileReferenceKind
import io.github.mangi.eta.agent.model.AgentToolProfile
import io.github.mangi.eta.ui.components.chat.shell.ChatShellMode
import io.github.mangi.eta.ui.components.chat.shell.FlatAttachmentMenuItem
import io.github.mangi.eta.ui.components.chat.shell.FlatAttachmentPopup
import io.github.mangi.eta.ui.components.chat.shell.FlatChatPalette
import io.github.mangi.eta.ui.components.chat.shell.LocalChatShellMode
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import io.github.mangi.eta.ui.model.PendingFileReferenceUi
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.glassPress
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import io.github.mangi.eta.ui.components.Glass
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.TopLayer
import io.github.mangi.eta.ui.components.color
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.label
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlin.math.roundToInt
import java.io.File
import java.util.UUID

private const val CAMERA_CAPTURE_DIR = "camera_captures"
private const val CAMERA_CAPTURE_PREFIX = "capture-"
private const val CAMERA_CAPTURE_STALE_MS = 60L * 60L * 1000L

private fun prepareCameraCaptureFile(context: Context): File? {
    val dir = File(context.cacheDir, CAMERA_CAPTURE_DIR)
    if (!dir.isDirectory && !dir.mkdirs()) return null
    val cutoff = System.currentTimeMillis() - CAMERA_CAPTURE_STALE_MS
    dir.listFiles()?.forEach { candidate ->
        if (candidate.isFile && candidate.name.startsWith(CAMERA_CAPTURE_PREFIX) && candidate.lastModified() < cutoff) {
            candidate.delete()
        }
    }
    val file = File(dir, "$CAMERA_CAPTURE_PREFIX${UUID.randomUUID()}.jpg")
    return if (runCatching { file.createNewFile() }.getOrDefault(false)) file else null
}

private fun cameraCaptureUri(context: Context, file: File) =
    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

internal val ChatInputPopupMargin = 8.dp
internal val ChatInputActionSize = 40.dp
internal val ChatInputActionIconSize = 24.dp

internal data class InputBarPopupLayout(
    val gap: Dp,
    val maxHeight: Dp,
)

/**
 * 底部输入区弹窗需悬浮在整块输入容器上方，避免回退向上展开时压住按钮与输入栏本身。
 *
 * 与 `TopLayerHost` 注入给 `GlassPopupSurface` 的安全区（`systemBars ∪ displayCutout ∪ ime`）
 * 保持一致：先以相同边界判定实际对齐方向，当轻量菜单高度小于输入栏下方剩余空间而触发向下对齐时，
 * 反推 `gap` 使菜单底边始终停在输入栏上方 [ChatInputPopupMargin]。
 */
internal fun calculateInputBarPopupLayout(
    inputContainerTopPx: Float,
    anchorTopPx: Float,
    anchorBottomPx: Float,
    measuredHeightPx: Float,
    statusBarTopPx: Float,
    windowBottomPx: Float,
    safeMarginPx: Float,
    marginPx: Float,
    density: Float,
    defaultMaxHeightDp: Dp = GlassPopupDefaults.MaxHeight,
): InputBarPopupLayout {
    val maxHeightDp = if (inputContainerTopPx > statusBarTopPx) {
        ((inputContainerTopPx - statusBarTopPx - marginPx - safeMarginPx) / density).dp
    } else {
        defaultMaxHeightDp
    }.coerceIn(96.dp, defaultMaxHeightDp)

    if (inputContainerTopPx <= 0f || anchorBottomPx <= 0f) {
        return InputBarPopupLayout(gap = 0.dp, maxHeight = maxHeightDp)
    }

    val targetBottomPx = inputContainerTopPx - marginPx
    val baseGapPx = (targetBottomPx - anchorBottomPx).coerceAtMost(0f)
    // 实测/预估高度必须先钳制到当前 maxHeight 再反推 gap：统计卡在键盘收起时
    // 实测可达 560dp 以上，键盘弹起后输入框上方只剩约 440dp，若仍按旧高度反推，
    // 面板顶边会被推到屏幕外，表现为点圆环有时唤不出统计卡。面板实际高度同样
    // 受 maxHeight 钳制，按钳制后的高度反推才能让底边停在输入框上方。
    val effectiveHeightPx = measuredHeightPx.coerceAtMost(maxHeightDp.value * density)
    val gapPx = if (effectiveHeightPx > 0f && anchorTopPx > 0f) {
        val minTopPx = statusBarTopPx + safeMarginPx
        val shiftedTop = anchorTopPx + baseGapPx
        val below = windowBottomPx - safeMarginPx - shiftedTop
        val above = targetBottomPx - minTopPx
        val willAlignTop = effectiveHeightPx <= below || below >= above
        if (willAlignTop) {
            ((targetBottomPx - effectiveHeightPx) - anchorTopPx).coerceAtMost(0f)
        } else {
            baseGapPx
        }
    } else {
        baseGapPx
    }
    return InputBarPopupLayout(gap = (gapPx / density).dp, maxHeight = maxHeightDp)
}

@Composable
internal fun rememberInputBarPopupLayout(
    inputContainerTopPx: Float,
    anchorTopPx: Float,
    anchorBottomPx: Float,
    measuredHeightPx: Float,
    defaultMaxHeightDp: Dp = GlassPopupDefaults.MaxHeight,
): InputBarPopupLayout {
    val density = LocalDensity.current
    // miuix-glass 0.9.5-rc01 的 GlassPopupSurface 内部仅读取 systemBars 与 displayCutout，
    // 不读取 ime 与 LocalWindowComponentFrame；此处保持相同边界，才能准确预判其展开方向并反推补偿 gap。
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val statusBarTopPx = safeInsets.getTop(density).toFloat()
    val windowBottomPx = LocalWindowInfo.current.containerSize.height - safeInsets.getBottom(density).toFloat()
    return with(density) {
        calculateInputBarPopupLayout(
            inputContainerTopPx = inputContainerTopPx,
            anchorTopPx = anchorTopPx,
            anchorBottomPx = anchorBottomPx,
            measuredHeightPx = measuredHeightPx,
            statusBarTopPx = statusBarTopPx,
            windowBottomPx = windowBottomPx,
            safeMarginPx = GlassPopupDefaults.SafeMargin.toPx(),
            marginPx = ChatInputPopupMargin.toPx(),
            density = this.density,
            defaultMaxHeightDp = defaultMaxHeightDp,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AgentAttachmentPickerButton(
    glassBackdrop: Backdrop?,
    inputContainerTopPx: Float,
    toolProfile: AgentToolProfile = AgentToolProfile.ALL,
    onToolProfileSelected: (AgentToolProfile) -> Unit = {},
    ultraEnabled: Boolean = false,
    onUltraChange: (Boolean) -> Unit = {},
    onAttachImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    onTriggerCommand: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var showPopup by remember { mutableStateOf(false) }
    var showPathDialog by remember { mutableStateOf(false) }
    var showPhotoPickerFallbackDialog by remember { mutableStateOf(false) }
    val pathInputState = remember { TextFieldState() }
    var buttonTopPx by remember { mutableFloatStateOf(0f) }
    var buttonBottomPx by remember { mutableFloatStateOf(0f) }
    var measuredPopupHeightPx by remember { mutableFloatStateOf(0f) }
    val popupAnchor = rememberGlassPopupAnchor()
    val documentImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        uris.forEach { uri ->
            onAttachImage(uri.toString())
        }
    }
    LaunchedEffect(Unit) {
        io.github.mangi.eta.ui.state.AgentAttachmentController.photoPickerFallbackEvents.collect {
            showPhotoPickerFallbackDialog = true
        }
    }
    var pendingCameraPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
    val cameraUnavailableMessage = stringResource(R.string.attachment_camera_unavailable)
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val path = pendingCameraPhotoPath
        pendingCameraPhotoPath = null
        if (path != null) {
            val file = File(path)
            if (success && file.isFile && file.length() > 0L) {
                runCatching { cameraCaptureUri(context, file) }
                    .onSuccess { uri -> onAttachImage(uri.toString()) }
                    .onFailure { file.delete() }
            } else {
                file.delete()
            }
        }
    }
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        uris.forEach { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            onAttachImage(uri.toString())
        }
    }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onAttachFiles(uris.map { it.toString() })
    }
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) onAttachFolder(uri.toString())
    }

    val options = listOf(
        stringResource(R.string.attachment_camera),
        stringResource(R.string.attachment_image),
        stringResource(R.string.attachment_file),
        stringResource(R.string.attachment_folder),
        stringResource(R.string.attachment_enter_path),
    )
    val onSelectOption: (Int) -> Unit = { index ->
        when (index) {
            0 -> {
                val photoFile = prepareCameraCaptureFile(context)
                val photoUri = photoFile?.let { file ->
                    runCatching { cameraCaptureUri(context, file) }.getOrNull()
                }
                if (photoFile == null || photoUri == null) {
                    photoFile?.delete()
                    Toast.makeText(context, cameraUnavailableMessage, Toast.LENGTH_SHORT).show()
                } else {
                    pendingCameraPhotoPath = photoFile.absolutePath
                    runCatching { cameraLauncher.launch(photoUri) }.onFailure {
                        pendingCameraPhotoPath = null
                        photoFile.delete()
                        Toast.makeText(context, cameraUnavailableMessage, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            1 -> {
                val launched = runCatching {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                }.isSuccess
                if (!launched) {
                    runCatching { documentImagePicker.launch(arrayOf("image/*")) }
                }
            }
            2 -> filePicker.launch(arrayOf("*/*"))
            3 -> folderPicker.launch(null)
            4 -> {
                pathInputState.clearText()
                showPathDialog = true
            }
        }
    }

    val isFlatShell = LocalChatShellMode.current == ChatShellMode.FlatMinimal
    val popupLayout = rememberInputBarPopupLayout(
        inputContainerTopPx = inputContainerTopPx,
        anchorTopPx = buttonTopPx,
        anchorBottomPx = buttonBottomPx,
        measuredHeightPx = measuredPopupHeightPx,
    )
    val optionIcons = remember {
        listOf(
            MiuixIcons.Glass.Camera,
            MiuixIcons.Glass.ImageOutline,
            MiuixIcons.Glass.File,
            MiuixIcons.Glass.FolderOutline,
            MiuixIcons.Glass.Edit,
        )
    }
    val addRotation by animateFloatAsState(
        targetValue = if (showPopup) 45f else 0f,
        label = "addRotation",
    )
    val buttonInteractionSource = remember { MutableInteractionSource() }
    val commandIcon = MiuixIcons.Glass.Widget
    val commandLabel = stringResource(R.string.attachment_quick_command)
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .then(
                    if (isFlatShell && glassBackdrop == null) {
                        Modifier
                    } else {
                        Modifier.glassPopupAnchor(
                            anchor = popupAnchor,
                            cornerRadius = 17.dp,
                        )
                    },
                )
                .onGloballyPositioned {
                    val bounds = it.boundsInWindow()
                    buttonTopPx = bounds.top
                    buttonBottomPx = bounds.bottom
                }
                .clip(CircleShape)
                .glassPress(buttonInteractionSource)
                .combinedClickable(
                    interactionSource = buttonInteractionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = { showPopup = true },
                    onLongClick = if (onTriggerCommand != null) {
                        {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onTriggerCommand()
                        }
                    } else {
                        null
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = MiuixIcons.Glass.Add,
                contentDescription = stringResource(R.string.ui_add_attachment_dba9e8),
                modifier = (if (isFlatShell && glassBackdrop == null) {
                    Modifier.size(23.dp)
                } else {
                    Modifier
                        .size(23.dp)
                        .glassPopupAnchorContent(popupAnchor)
                }).graphicsLayer { rotationZ = addRotation },
                tint = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.72f),
            )
        }
        if (isFlatShell && glassBackdrop == null) {
            val menuItems = remember(
                options,
                optionIcons,
                commandIcon,
                commandLabel,
                onTriggerCommand,
            ) {
                options.mapIndexed { index, label ->
                    FlatAttachmentMenuItem(
                        icon = optionIcons[index],
                        label = label,
                        onClick = { onSelectOption(index) },
                    )
                } + listOfNotNull(
                    onTriggerCommand?.let { trigger ->
                        FlatAttachmentMenuItem(
                            icon = commandIcon,
                            label = commandLabel,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                trigger()
                            },
                        )
                    },
                )
            }
            FlatAttachmentPopup(
                visible = showPopup,
                items = menuItems,
                onDismiss = { showPopup = false },
                headerContent = { palette ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ToolProfileSegmentedSection(
                            selected = toolProfile,
                            palette = palette,
                            onSelect = { profile ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onToolProfileSelected(profile)
                            },
                        )
                        UltraModeSection(
                            ultraEnabled = ultraEnabled,
                            enabled = toolProfile != AgentToolProfile.PURE_CHAT,
                            palette = palette,
                            onUltraChange = { next ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onUltraChange(next)
                            },
                        )
                    }
                },
            )
        } else {
            val overlayBackdrop = currentGlassOverlayBackdrop() ?: glassBackdrop
            TopLayer {
                GlassTransformPopup(
                    show = showPopup,
                    onDismissRequest = { showPopup = false },
                    anchor = popupAnchor,
                    backdrop = overlayBackdrop,
                    gap = popupLayout.gap,
                    sizing = GlassPopupSizing(maxHeight = popupLayout.maxHeight),
                    onMeasured = { measuredPopupHeightPx = it.height },
                    anchorContent = {
                        Icon(
                            imageVector = MiuixIcons.Glass.Add,
                            contentDescription = null,
                            modifier = Modifier.size(23.dp),
                            tint = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                        )
                    },
                ) {
                    if (isFlatShell) {
                        // 真毛玻璃：backdrop 采样模糊背景，头部保留工作模式分段与 Ultra 开关。
                        val palette = rememberFlatChatPalette()
                        Column(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ToolProfileSegmentedSection(
                                selected = toolProfile,
                                palette = palette,
                                onSelect = { profile ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToolProfileSelected(profile)
                                },
                            )
                            UltraModeSection(
                                ultraEnabled = ultraEnabled,
                                enabled = toolProfile != AgentToolProfile.PURE_CHAT,
                                palette = palette,
                                onUltraChange = { next ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUltraChange(next)
                                },
                            )
                        }
                    }
                    if (!isFlatShell) {
                        val palette = rememberFlatChatPalette()
                        Column(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ToolProfileSegmentedSection(
                                selected = toolProfile,
                                palette = palette,
                                onSelect = { profile ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToolProfileSelected(profile)
                                },
                            )
                            UltraModeSection(
                                ultraEnabled = ultraEnabled,
                                enabled = toolProfile != AgentToolProfile.PURE_CHAT,
                                palette = palette,
                                onUltraChange = { next ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUltraChange(next)
                                },
                            )
                        }
                    }
                    options.forEachIndexed { index, option ->
                        GlassPopupItem(
                            text = option,
                            icon = optionIcons[index],
                            onClick = {
                                showPopup = false
                                onSelectOption(index)
                            },
                        )
                    }
                    if (onTriggerCommand != null) {
                        HorizontalDivider(
                            modifier = Modifier.padding(
                                horizontal = GlassPopupDefaults.DividerPaddingHorizontal,
                                vertical = GlassPopupDefaults.DividerPaddingVertical,
                            ),
                            thickness = GlassPopupDefaults.DividerThickness,
                            color = MiuixTheme.colorScheme.dividerLine,
                        )
                        GlassPopupItem(
                            text = commandLabel,
                            icon = commandIcon,
                            onClick = {
                                showPopup = false
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onTriggerCommand()
                            },
                        )
                    }
                }
            }
        }
    }

    GlassDialog(
        show = showPathDialog,
        backdrop = currentGlassOverlayBackdrop() ?: glassBackdrop,
        title = stringResource(R.string.ui_input_file_path_36d474),
        summary = stringResource(R.string.ui_supports_files_and_folders_under_internal_storage_or_520786),
        onDismissRequest = { showPathDialog = false },
    ) {
        Column {
            GlassTextField(
                state = pathInputState,
                lineLimits = TextFieldLineLimits.SingleLine,
                label = stringResource(R.string.ui_absolute_path_9ac6fc),
                useLabelAsPlaceholder = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            DialogActions(
                confirmText = stringResource(R.string.attachment_add),
                confirmEnabled = pathInputState.text.toString().trim().startsWith('/'),
                onCancel = { showPathDialog = false },
                onConfirm = {
                    val path = pathInputState.text.toString().trim()
                    showPathDialog = false
                    onAttachFilePath(path)
                },
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }

    GlassDialog(
        show = showPhotoPickerFallbackDialog,
        backdrop = currentGlassOverlayBackdrop() ?: glassBackdrop,
        title = stringResource(R.string.photo_picker_fallback_title),
        summary = stringResource(R.string.photo_picker_fallback_summary),
        onDismissRequest = { showPhotoPickerFallbackDialog = false },
    ) {
        DialogActions(
            confirmText = stringResource(R.string.photo_picker_fallback_action),
            onCancel = { showPhotoPickerFallbackDialog = false },
            onConfirm = {
                showPhotoPickerFallbackDialog = false
                runCatching { documentImagePicker.launch(arrayOf("image/*")) }
            },
        )
    }
}

/**
 * 三档进度条：与思考强度同款 Miuix Slider，拖动按档位吸附、跨档即时生效，
 * 下方刻度标签高亮当前档且可点选。enabled=false 时忽略拖动与点选。
 */
@Composable
private fun ThreeStopModeSlider(
    labels: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    palette: FlatChatPalette,
    onSelectIndex: (Int) -> Unit,
) {
    var sliderValue by remember(selectedIndex) { mutableFloatStateOf(selectedIndex.toFloat()) }
    val contentAlpha = if (enabled) 1f else 0.45f
    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = sliderValue,
            onValueChange = { raw ->
                if (enabled) {
                    val snapped = raw.roundToInt().coerceIn(0, labels.lastIndex)
                    if (snapped.toFloat() != sliderValue) {
                        sliderValue = snapped.toFloat()
                        if (snapped != selectedIndex) onSelectIndex(snapped)
                    }
                }
            },
            valueRange = 0f..labels.lastIndex.toFloat(),
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = contentAlpha },
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            labels.forEachIndexed { index, label ->
                val isSelected = index == sliderValue.roundToInt()
                Text(
                    text = label,
                    style = MiuixTheme.textStyles.footnote1.copy(
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                    color = (if (isSelected) MiuixTheme.colorScheme.primary else palette.textSecondary)
                        .copy(alpha = contentAlpha),
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = enabled, role = Role.RadioButton) {
                            if (index != selectedIndex) onSelectIndex(index)
                        }
                        .padding(vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun ToolProfileSegmentedSection(
    selected: AgentToolProfile,
    palette: FlatChatPalette,
    onSelect: (AgentToolProfile) -> Unit,
) {
    val activeDesc = when (selected) {
        AgentToolProfile.ALL -> stringResource(R.string.tool_profile_all_desc)
        AgentToolProfile.FOCUS_DEV -> stringResource(R.string.tool_profile_focus_dev_desc)
        AgentToolProfile.PURE_CHAT -> stringResource(R.string.tool_profile_pure_chat_desc)
    }
    val segments = listOf(
        AgentToolProfile.ALL to stringResource(R.string.tool_profile_all_short),
        AgentToolProfile.FOCUS_DEV to stringResource(R.string.tool_profile_focus_dev_short),
        AgentToolProfile.PURE_CHAT to stringResource(R.string.tool_profile_pure_chat_short),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.tool_profile_section_title),
                style = MiuixTheme.textStyles.footnote1.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.textSecondary,
                maxLines = 1,
            )
            Text(
                text = activeDesc,
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp),
                color = palette.textSecondary.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        ThreeStopModeSlider(
            labels = segments.map { it.second },
            selectedIndex = segments.indexOfFirst { it.first == selected }.coerceAtLeast(0),
            enabled = true,
            palette = palette,
            onSelectIndex = { index -> onSelect(segments[index].first) },
        )
    }
}

@Composable
private fun UltraModeSection(
    ultraEnabled: Boolean,
    enabled: Boolean,
    palette: FlatChatPalette,
    onUltraChange: (Boolean) -> Unit,
) {
    val active = ultraEnabled && enabled
    val primary = MiuixTheme.colorScheme.primary
    val contentAlpha = if (enabled) 1f else 0.45f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.AccountTree,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = (if (active) primary else palette.textSecondary).copy(alpha = contentAlpha),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = stringResource(R.string.ultra_mode_label),
                style = MiuixTheme.textStyles.footnote1.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = palette.textPrimary.copy(alpha = contentAlpha),
                maxLines = 1,
            )
            Text(
                text = stringResource(R.string.ultra_mode_desc),
                style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.sp),
                color = palette.textSecondary.copy(alpha = if (enabled) 0.78f else 0.55f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(
            checked = ultraEnabled,
            enabled = enabled,
            onCheckedChange = onUltraChange,
        )
    }
}

@Composable
internal fun PendingFileReferenceStrip(
    references: List<PendingFileReferenceUi>,
    onRemoveReference: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var previousCount by remember { mutableIntStateOf(references.size) }
    LaunchedEffect(references.size) {
        if (references.size > previousCount && references.isNotEmpty()) {
            listState.animateScrollToItem(references.lastIndex)
        }
        previousCount = references.size
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(
            items = references,
            key = { it.id },
            contentType = { "pending-file-reference" },
        ) { pending ->
            val reference = pending.reference
            Row(
                modifier = Modifier
                    .animateItem(
                        fadeInSpec = null,
                        placementSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                        fadeOutSpec = tween(durationMillis = 120),
                    )
                    .attachmentItemEntrance()
                    .height(42.dp)
                    .widthIn(max = 250.dp)
                    .squircleSurface(
                        color = MiuixTheme.colorScheme.surfaceContainerHigh,
                        cornerRadius = 12.dp,
                    )
                    .squircleBorder(
                        width = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.5f),
                        cornerRadius = 12.dp,
                    )
                    .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (reference.kind == AgentFileReferenceKind.Directory) {
                        Icons.Rounded.FolderOpen
                    } else {
                        Icons.Rounded.Description
                    },
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MiuixTheme.colorScheme.primary,
                )
                Text(
                    text = reference.displayName +
                        if (reference.kind == AgentFileReferenceKind.Directory) "/" else "",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable { onRemoveReference(pending.id) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.ui_remove_file_reference_04bbfc),
                        modifier = Modifier.size(15.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
            }
        }
    }
}

/**
 * 附件胶囊与缩略图的入场动效：在 graphicsLayer 阶段驱动缩放、纵向微移与透明度，避免引发组合期重组。
 */
internal fun Modifier.attachmentItemEntrance(): Modifier = composed {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            targetValue = 1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = 420f,
            ),
        )
    }
    graphicsLayer {
        val p = progress.value
        alpha = p
        val scale = 0.9f + 0.1f * p
        scaleX = scale
        scaleY = scale
        translationY = (1f - p) * 6.dp.toPx()
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun SentFileReferenceFlow(
    references: List<AgentFileReference>,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        references.forEach { reference ->
            Row(
                modifier = Modifier
                    .height(38.dp)
                    .widthIn(max = 280.dp)
                    .squircleSurface(
                        color = MiuixTheme.colorScheme.surface,
                        cornerRadius = 12.dp,
                    )
                    .squircleBorder(
                        width = 0.5.dp,
                        color = MiuixTheme.colorScheme.outline.copy(alpha = 0.45f),
                        cornerRadius = 12.dp,
                    )
                    .padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (reference.kind == AgentFileReferenceKind.Directory) {
                        Icons.Rounded.FolderOpen
                    } else {
                        Icons.Rounded.Description
                    },
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = MiuixTheme.colorScheme.primary,
                )
                Text(
                    text = reference.displayName +
                        if (reference.kind == AgentFileReferenceKind.Directory) "/" else "",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

internal class InputPopupPositionProvider(
    private val inputContainerTopPx: Int,
    private val windowHorizontalInsetPx: Int? = null,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowBounds: IntRect,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
        popupMargin: IntRect,
        alignment: PopupPositionProvider.Align,
    ): IntOffset {
        val alignToEnd = when (alignment) {
            PopupPositionProvider.Align.End,
            PopupPositionProvider.Align.TopEnd,
            PopupPositionProvider.Align.BottomEnd,
            -> true

            else -> false
        }
        val physicalEnd = if (layoutDirection == LayoutDirection.Ltr) alignToEnd else !alignToEnd
        val requestedX = when {
            windowHorizontalInsetPx != null && physicalEnd ->
                windowBounds.right - popupContentSize.width - popupMargin.right - windowHorizontalInsetPx

            windowHorizontalInsetPx != null ->
                windowBounds.left + popupMargin.left + windowHorizontalInsetPx

            physicalEnd -> anchorBounds.right - popupContentSize.width - popupMargin.right
            else -> anchorBounds.left + popupMargin.left
        }
        val maxX = (windowBounds.right - popupContentSize.width - popupMargin.right)
            .coerceAtLeast(windowBounds.left)
        val requestedY = inputContainerTopPx - popupContentSize.height - popupMargin.bottom
        val maxY = windowBounds.bottom - popupContentSize.height - popupMargin.bottom
        val minY = (windowBounds.top + popupMargin.top).coerceAtMost(maxY)
        return IntOffset(
            x = requestedX.coerceIn(windowBounds.left, maxX),
            y = requestedY.coerceIn(minY, maxY),
        )
    }

    override fun getMargins(): PaddingValues = PaddingValues(vertical = ChatInputPopupMargin)
}
