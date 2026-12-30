package io.github.mangi.eta.ui.components

import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.ui.app.LocalGlassPageBackdrop
import io.github.mangi.eta.ui.app.LocalGlassSceneBackdrop

import top.yukonga.miuix.kmp.basic.TextFieldColors
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassTextFieldDefaults
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 页面整体平移期间暂停玻璃按位置重画的闸门。
 *
 * Eta Flat 的扁平界面没有侧栏整页平移转场，不存在“玻璃与取样内容一起移动”的场景，
 * 因此这里恒为未激活：读取 [isActive] 的调用方（如 Maple 横幅扫光）会走逐帧重画的常规路径。
 */
internal object GlassRigidMotion {
    val isActive: Boolean get() = false

    fun begin() = Unit

    fun end() = Unit

    fun observeSettle(): Int = 0
}

// RuntimeShader 支持性是设备常量，缓存后避免每个气泡/控件重组时重复查询。
internal val runtimeShaderSupported: Boolean by lazy { isRuntimeShaderSupported() }

// 玻璃 style/material/stroke 只随深浅色变化：缓存单例，避免每个气泡、
// 输入框、弹窗在每次重组时重新构造配置对象（效果参数完全不变）。
// 所有玻璃表面（气泡/输入框/顶栏胶囊/侧栏/搜索框）统一走这套
// 深/浅色材质，颜色层（tint/saturation）随主题切换，禁止单处改色
// 或用裸 blur 代替。模糊半径只比原版 20dp 微降到 18dp：降太多
// 壁纸颜色会整块透出、观感像被改了颜色；采样率随半径自适应降低。
private val glassStyleDark by lazy { GlassDefaults.style(true) }
private val glassStyleLight by lazy { GlassDefaults.style(false) }
private val glassMaterialDark by lazy { GlassMaterials.puredThinGlass(true).copy(blurRadius = 18.dp) }
private val glassMaterialLight by lazy { GlassMaterials.puredThinGlass(false).copy(blurRadius = 18.dp) }
private val glassStrokeDark by lazy {
    GlassEdgeStrokes.forTheme(
        isDark = true,
        light = GlassEdgeStrokes.SmallLight,
        dark = GlassEdgeStrokes.SmallDark,
    )
}
private val glassStrokeLight by lazy {
    GlassEdgeStrokes.forTheme(
        isDark = false,
        light = GlassEdgeStrokes.SmallLight,
        dark = GlassEdgeStrokes.SmallDark,
    )
}

internal fun cachedGlassStyle(isDark: Boolean) = if (isDark) glassStyleDark else glassStyleLight

internal fun cachedGlassMaterial(isDark: Boolean) =
    if (isDark) glassMaterialDark else glassMaterialLight

internal fun cachedGlassStroke(isDark: Boolean) = if (isDark) glassStrokeDark else glassStrokeLight

// 只在组合期（主线程）调用，不加锁：每个气泡重组都走这里，
// synchronized 的竞争与内存屏障纯属浪费。
private val glassShapeCache = HashMap<Dp, GlassShape>()

internal fun cachedGlassShape(cornerRadius: Dp): GlassShape =
    glassShapeCache.getOrPut(cornerRadius) { GlassShape(cornerRadius) }

internal class BackdropRecordingGuard {
    @Volatile
    var isRecording: Boolean = false
}

// rc07 的 rememberLayerBackdrop 移除了 onDraw/drawContent，内容由库自动录制、
// 底色走 backgroundColor。录制守卫改在 capture 侧用 drawWithContent 包裹整段录制，
// 语义与旧版一致：录制期间 DemandSceneBackdrop 不自采样。
private val backdropGuards = java.util.Collections.synchronizedMap(
    java.util.WeakHashMap<LayerBackdrop, BackdropRecordingGuard>(),
)

@Composable
internal fun rememberGlassBackdrop(
    containerColor: Color = MiuixTheme.colorScheme.surface,
    recordingGuard: BackdropRecordingGuard? = null,
): LayerBackdrop? {
    if (!runtimeShaderSupported) return null
    val backdrop = rememberLayerBackdrop(backgroundColor = containerColor)
    if (recordingGuard != null) {
        backdropGuards[backdrop] = recordingGuard
    }
    return backdrop
}

internal fun Modifier.captureGlassBackdrop(backdrop: LayerBackdrop?): Modifier {
    if (backdrop == null) return this
    val guard = backdropGuards[backdrop] ?: return layerBackdrop(backdrop)
    return drawWithContent {
        guard.isRecording = true
        try {
            drawContent()
        } finally {
            guard.isRecording = false
        }
    }.layerBackdrop(backdrop)
}

/**
 * 聊天气泡毛玻璃：只采样壁纸层（与消息列表是兄弟层，不会自采样反馈），
 * 气泡内部模糊、框外背景保持清晰；再叠一层随深浅色走的半透底色保证字迹可读。
 * [backdrop] 为 null（非液态玻璃 / 无自定义背景 / 不支持 RuntimeShader）时
 * 回退为原来的半透明底板。调用方须先 clip 到气泡实际形状；
 * 拼接边（与相邻卡片合并的一侧）传 [cornerRadius] 0dp，靠外层 clip 收圆，
 * 避免玻璃圆角在接缝处露出缺口。
 */
internal fun Modifier.chatBubbleGlass(
    backdrop: Backdrop?,
    cornerRadius: Dp,
    isDark: Boolean,
    tintColor: Color,
    shape: Shape,
    tintOverlayFraction: Float = 0.45f,
): Modifier {
    if (backdrop == null || !runtimeShaderSupported) {
        return background(tintColor, shape)
    }
    // 底板必须画在玻璃层之外：气泡高于一屏时 glassPanel 的采样层会被
    // backdrop/屏幕边界裁掉，玻璃底边会出现在正文中间，底部一段文字
    // 脱离气泡裸露在壁纸上。外层底板按整卡实际高度铺满，玻璃正常
    // 覆盖的区域仍显示毛玻璃，被裁掉的区域由底板兜底不脱节。
    // 颜色必须走 glassPanel 的材质颜色层（tint/saturation 随深浅色），
    // 不能用裸 drawBackdrop+blur 代替——裸模糊丢掉材质层，气泡颜色会变。
    // 采样率由框架按 blur 半径自适应降档（blur() 内部设置
    // downscaleFactor），半径已由 20dp 微降到 18dp，采样随之降低；
    // 外部包装放大 factor 会让录制尺寸与 shader 几何不一致导致花屏。
    return background(tintColor.copy(alpha = tintColor.alpha * 0.8f), shape)
        .glassPanel(
            backdrop = backdrop,
            shape = cachedGlassShape(cornerRadius),
            style = cachedGlassStyle(isDark),
            material = cachedGlassMaterial(isDark),
            stroke = cachedGlassStroke(isDark),
            shadow = GlassShadows.Regular,
            shading = false,
            fallback = Modifier.background(tintColor, shape),
        )
        .background(tintColor.copy(alpha = tintColor.alpha * tintOverlayFraction), shape)
}

/**
 * 组合多个已录制 layer 的 Backdrop：依次绘制各 delegate，不再新建录制层。
 * miuix 会跳过祖先 capture / 正在录制的 layer，嵌套 layerBackdrop 时外层录制
 * 拿不到内层 capture 里的内容（只剩背景、文字消失）；组合采样已有 layer
 * （如壁纸层 + 消息层）可避开嵌套录制，让下方文字真正透进玻璃。
 */
@Stable
internal class CompositeBackdrop(
    private val delegates: List<Backdrop>,
) : Backdrop {
    // 是否依赖坐标只取决于 delegate 构成，构造时算好；
    // offsetResidual 是录制期写入的亚像素残差，必须每次现读，
    // 缓存会让采样纹理与可见背景错位。
    override val isCoordinatesDependent: Boolean =
        delegates.any { it.isCoordinatesDependent }
    override val offsetResidualX: Float
        get() = delegates.maxOfOrNull { it.offsetResidualX } ?: 0f
    override val offsetResidualY: Float
        get() = delegates.maxOfOrNull { it.offsetResidualY } ?: 0f

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Float,
    ) {
        for (index in delegates.indices) {
            with(delegates[index]) {
                drawBackdrop(density, coordinates, layerBlock, downscaleFactor)
            }
        }
    }
}

@Composable
internal fun rememberCompositeBackdrop(vararg delegates: Backdrop?): Backdrop? {
    // 直接以 delegates 本身为 remember key：每次重组不再新建 List
    // 并逐项 equals 比较，delegate 实例不变时零分配。
    return remember(*delegates) {
        val present: List<Backdrop> = delegates.filterNotNull()
        when {
            present.isEmpty() -> null
            present.size == 1 -> present.single()
            else -> CompositeBackdrop(present)
        }
    }
}

/**
 * 按需录制根场景的 Backdrop 代理：仅当弹窗、底部抽屉或气泡菜单实际采样时才将根容器
 * 挂载到 `layerBackdrop`，避免常态列表滚动与页面转场每帧额外重绘整屏离屏纹理。
 */
@Stable
internal class DemandSceneBackdrop(
    private val delegate: LayerBackdrop,
    private val fallbackColor: Color = Color.Transparent,
    private val recordingGuard: BackdropRecordingGuard? = null,
) : Backdrop {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastSampledNanos: Long = 0L

    @Volatile
    private var delegateAttached: Boolean = false

    // 绘制期只读 volatile 镜像，避免订阅 snapshot 状态导致每帧重绘；
    // isActive 仍供组合期决定是否挂载录制层。
    @Volatile
    private var activeVolatile: Boolean = false

    // inactive -> active 的投递只允许一次：连续绘制时 CAS 失败直接跳过，
    // 不再每帧 Handler.post 入队；投递执行后复位，idle 后可再次激活。
    private val activationPosted = AtomicBoolean(false)

    var isActive by mutableStateOf(false)
        private set

    override val isCoordinatesDependent: Boolean
        get() = delegate.isCoordinatesDependent

    override val offsetResidualX: Float
        get() = delegate.offsetResidualX

    override val offsetResidualY: Float
        get() = delegate.offsetResidualY

    fun setDelegateAttached(attached: Boolean) {
        delegateAttached = attached
    }

    fun refreshIdleState(nowNanos: Long = System.nanoTime()) {
        if (activeVolatile && nowNanos - lastSampledNanos > IDLE_TIMEOUT_NANOS) {
            activeVolatile = false
            isActive = false
        }
    }

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?,
        downscaleFactor: Float,
    ) {
        if (recordingGuard?.isRecording == true) {
            if (fallbackColor.alpha > 0f) {
                drawRect(fallbackColor)
            }
            return
        }
        // 空闲超时是 350ms，采样时间戳最多每 50ms 更新一次即可，
        // 不必每次采样都写 volatile 字段。
        val nowNanos = System.nanoTime()
        if (nowNanos - lastSampledNanos > SAMPLE_STAMP_INTERVAL_NANOS) {
            lastSampledNanos = nowNanos
        }
        if (!activeVolatile && activationPosted.compareAndSet(false, true)) {
            mainHandler.post {
                activationPosted.set(false)
                if (!activeVolatile) {
                    activeVolatile = true
                    isActive = true
                }
            }
        }
        if (!delegateAttached) {
            if (fallbackColor.alpha > 0f) {
                drawRect(fallbackColor)
            }
            return
        }
        with(delegate) {
            drawBackdrop(density, coordinates, layerBlock, downscaleFactor)
        }
    }

    private companion object {
        const val IDLE_TIMEOUT_NANOS = 350_000_000L
        const val SAMPLE_STAMP_INTERVAL_NANOS = 50_000_000L
    }
}

@Composable
internal fun currentGlassOverlayBackdrop(): Backdrop? =
    LocalGlassSceneBackdrop.current ?: LocalGlassPageBackdrop.current

/**
 * 玻璃弹窗 / 底部抽屉内输入框与嵌套容器的通透底色：直接复用 `GlassTextFieldDefaults`
 * 的背景色，自动对齐浅/深色与动态取色下的对比度。
 */
@Composable
internal fun glassOverlayFieldBackgroundColor(): Color =
    GlassTextFieldDefaults.textFieldColors().backgroundColor

@Composable
internal fun glassOverlayTextFieldColors(): TextFieldColors =
    GlassTextFieldDefaults.textFieldColors()

/**
 * 呼吸脉冲（60FPS 现有动画，不走上游 30fps 步进时钟）：只在 [active] 时持有
 * 无限动画，返回 [State] 供调用方在 graphicsLayer 中读取，帧间不触发重组。
 * [periodMs] 为完整往返周期，与上游 Browser Use 2.0 调用方语义一致。
 */
@Composable
internal fun rememberDrawPhasePulse(
    active: Boolean,
    minAlpha: Float = 0.55f,
    maxAlpha: Float = 1f,
    periodMs: Int = 1_640,
): State<Float>? {
    if (!active) return null
    val transition = rememberInfiniteTransition(label = "draw_phase_pulse")
    return transition.animateFloat(
        initialValue = minAlpha,
        targetValue = maxAlpha,
        animationSpec = infiniteRepeatable(
            animation = tween(periodMs / 2, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "draw_phase_pulse_alpha",
    )
}
