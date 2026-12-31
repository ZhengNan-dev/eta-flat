package io.github.mangi.eta.ui.state

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.agent.plugin.connector.BuiltinConnectorTemplate
import io.github.mangi.eta.agent.plugin.connector.BuiltinConnectors
import io.github.mangi.eta.agent.plugin.connector.CustomWebConnectorGenerator
import io.github.mangi.eta.agent.plugin.model.InstalledPluginRecord
import io.github.mangi.eta.agent.plugin.model.PendingPluginInstall
import io.github.mangi.eta.agent.plugin.model.PluginAuthType
import io.github.mangi.eta.agent.plugin.model.PluginManifest
import io.github.mangi.eta.agent.plugin.model.PluginToolDeclaration
import io.github.mangi.eta.agent.plugin.model.PluginSurface
import io.github.mangi.eta.agent.plugin.market.PluginMarketCategory
import io.github.mangi.eta.agent.plugin.market.PluginMarketEntry
import io.github.mangi.eta.agent.plugin.market.PluginMarketRepository
import io.github.mangi.eta.agent.plugin.PluginEntry
import io.github.mangi.eta.agent.plugin.PluginOffer
import io.github.mangi.eta.agent.plugin.PluginPackageRules
import io.github.mangi.eta.agent.plugin.PluginSemver
import io.github.mangi.eta.agent.plugin.PluginStore
import io.github.mangi.eta.agent.plugin.market.PluginMarketSource
import io.github.mangi.eta.agent.plugin.model.PluginViewDocument
import io.github.mangi.eta.agent.plugin.runtime.PluginManager
import io.github.mangi.eta.agent.plugin.runtime.PluginPendingInstallStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
internal data class PluginNoticeUi(
    val title: String,
    val message: String,
    val isError: Boolean = false,
)

@Immutable
internal data class PluginMessageActionEntry(
    val pluginId: String,
    val pluginName: String,
    val actionId: String,
    val title: String,
)

private const val DSH_ID_PREFIX = "dsh:"

@Immutable
internal data class AgentPluginsUiState(
    val plugins: List<InstalledPluginRecord> = emptyList(),
    /** Eta 原生（manifest.json）已安装插件。 */
    val etaPlugins: List<InstalledPluginRecord> = emptyList(),
    /** DSH（Maple 协议）已安装插件，id 前缀 "dsh:"；与 etaPlugins 合并后由 [plugins] 对外暴露。 */
    val dshPlugins: List<InstalledPluginRecord> = emptyList(),
    val pendingInstalls: List<PendingPluginInstall> = emptyList(),
    val builtinConnectors: List<BuiltinConnectorTemplate> = BuiltinConnectors.all,
    val authConnectedMap: Map<String, Boolean> = emptyMap(),
    val searchQuery: String = "",
    val isImporting: Boolean = false,
    val busyPluginId: String? = null,
    val notice: PluginNoticeUi? = null,
    // ---- 插件市场 ----
    val marketEnabled: Boolean = true,
    val marketSources: List<PluginMarketSource> = emptyList(),
    val marketEntries: List<PluginMarketEntry> = emptyList(),
    val marketCategories: List<PluginMarketCategory> = emptyList(),
    val marketSelectedCategory: String? = null,
    val marketLoading: Boolean = false,
    val marketLoaded: Boolean = false,
    val marketSourceErrors: List<String> = emptyList(),
    val marketInstallingKey: String? = null,
    /** 正在安装条目的阶段文案（含已下载大小）与进度 0..1；未知总量时进度为 null。 */
    val marketInstallStage: String? = null,
    val marketInstallProgress: Float? = null,
)

@Immutable
internal data class PluginPanelUiState(
    val pluginId: String = "",
    val panelId: String = "",
    val title: String = "",
    val document: PluginViewDocument? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

internal class AgentPluginsStore(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val manager = PluginManager.get(appContext)
    private val marketRepository = PluginMarketRepository(appContext)

    var uiState by mutableStateOf(
        AgentPluginsUiState(
            etaPlugins = manager.listPlugins(),
            pendingInstalls = PluginPendingInstallStore.pending.value,
            marketEnabled = marketRepository.isEnabled(),
            marketSources = marketRepository.sources(),
        ),
    )
        private set

    var panelState by mutableStateOf(PluginPanelUiState())
        private set

    init {
        PluginStore.initialize(appContext)
        PluginStore.installed
            .onEach { entries ->
                val dsh = entries.map(::dshRecordOf)
                uiState = uiState.copy(dshPlugins = dsh, plugins = uiState.etaPlugins + dsh)
            }
            .launchIn(scope)
        manager.plugins
            .onEach { list ->
                uiState = uiState.copy(etaPlugins = list, plugins = list + uiState.dshPlugins)
                refreshAuthStates(list)
            }
            .launchIn(scope)
        PluginPendingInstallStore.pending
            .onEach { list -> uiState = uiState.copy(pendingInstalls = list) }
            .launchIn(scope)
    }

    fun refresh() {
        scope.launch {
            val list = withContext(Dispatchers.IO) { manager.refresh() }
            val authMap = withContext(Dispatchers.IO) { computeAuthMap(list) }
            uiState = uiState.copy(
                etaPlugins = list,
                plugins = list + uiState.dshPlugins,
                pendingInstalls = PluginPendingInstallStore.pending.value,
                authConnectedMap = authMap,
            )
        }
    }

    fun refreshAuthStates(targetList: List<InstalledPluginRecord>? = null) {
        scope.launch {
            val list = targetList ?: uiState.plugins
            val authMap = withContext(Dispatchers.IO) { computeAuthMap(list) }
            uiState = uiState.copy(authConnectedMap = authMap)
        }
    }

    private fun computeAuthMap(list: List<InstalledPluginRecord>): Map<String, Boolean> {
        val map = LinkedHashMap<String, Boolean>(list.size)
        list.forEach { rec ->
            val auth = rec.manifest.auth
            if (auth != null && auth.type != PluginAuthType.NONE) {
                map[rec.manifest.id] = manager.authStore.isConnected(rec.manifest)
            }
        }
        return map
    }

    fun updateSearchQuery(query: String) {
        uiState = uiState.copy(searchQuery = query)
    }

    fun hasSavedTokenField(pluginId: String, key: String): Boolean =
        manager.authStore.hasTokenField(pluginId, key)

    fun installBuiltinConnector(templateId: String) {
        if (uiState.isImporting || uiState.busyPluginId != null) return
        val template = BuiltinConnectors.findById(templateId) ?: return
        uiState = uiState.copy(busyPluginId = templateId)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { manager.installFromFiles(template.files, "内置连接器") }
            }
            result.fold(
                onSuccess = { rec ->
                    val authMap = withContext(Dispatchers.IO) { computeAuthMap(manager.listPlugins()) }
                    val loginHint = when (rec.manifest.auth?.type) {
                        PluginAuthType.WEB_LOGIN -> "点击该连接器即可打开内置浏览器完成登录。"
                        PluginAuthType.TOKEN -> "点击该连接器填写加密访问凭据即可启用高级能力。"
                        else -> "已启用，可直接让 Eta 调用。"
                    }
                    uiState = uiState.copy(
                        busyPluginId = null,
                        authConnectedMap = authMap,
                        notice = PluginNoticeUi(
                            title = "已启用「${rec.manifest.name}」",
                            message = loginHint,
                        ),
                    )
                },
                onFailure = { err ->
                    uiState = uiState.copy(
                        busyPluginId = null,
                        notice = PluginNoticeUi(
                            title = "启用失败",
                            message = err.message ?: "无法安装内置连接器",
                            isError = true,
                        ),
                    )
                },
            )
        }
    }

    fun createCustomWebConnector(
        name: String,
        loginUrl: String,
        description: String,
        desktopMode: Boolean = false,
        onCreated: (String) -> Unit,
    ) {
        if (uiState.isImporting) return
        uiState = uiState.copy(isImporting = true)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val spec = CustomWebConnectorGenerator.generate(
                        rawName = name,
                        rawLoginUrl = loginUrl,
                        rawDescription = description,
                        desktopMode = desktopMode,
                    )
                    manager.installFromFiles(spec.files, "自定义网站")
                }
            }
            result.fold(
                onSuccess = { rec ->
                    val authMap = withContext(Dispatchers.IO) { computeAuthMap(manager.listPlugins()) }
                    uiState = uiState.copy(
                        isImporting = false,
                        authConnectedMap = authMap,
                    )
                    onCreated(rec.manifest.id)
                },
                onFailure = { err ->
                    uiState = uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "创建失败",
                            message = err.message ?: "无法生成自定义网站连接器",
                            isError = true,
                        ),
                    )
                },
            )
        }
    }

    fun saveTokenAuth(pluginId: String, values: Map<String, String>) {
        uiState = uiState.copy(busyPluginId = pluginId)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    manager.authStore.saveTokenFields(pluginId, values)
                }
            }
            val authMap = withContext(Dispatchers.IO) { computeAuthMap(manager.listPlugins()) }
            uiState = result.fold(
                onSuccess = {
                    uiState.copy(
                        busyPluginId = null,
                        authConnectedMap = authMap,
                        notice = PluginNoticeUi(
                            title = "凭据已保存",
                            message = "访问凭据已使用 Android Keystore 加密保存，仅当前连接器工具可读取。",
                        ),
                    )
                },
                onFailure = { err ->
                    uiState.copy(
                        busyPluginId = null,
                        authConnectedMap = authMap,
                        notice = PluginNoticeUi(
                            title = "保存失败",
                            message = err.message ?: "凭据加密存储失败",
                            isError = true,
                        ),
                    )
                },
            )
        }
    }

    fun disconnectAuth(pluginId: String) {
        val manifest = manager.getPlugin(pluginId)?.manifest ?: return
        uiState = uiState.copy(busyPluginId = pluginId)
        scope.launch {
            withContext(Dispatchers.IO) {
                manager.authStore.disconnect(manifest)
            }
            val authMap = withContext(Dispatchers.IO) { computeAuthMap(manager.listPlugins()) }
            uiState = uiState.copy(
                busyPluginId = null,
                authConnectedMap = authMap,
                notice = PluginNoticeUi(
                    title = "已清除连接状态",
                    message = "仅清理了「${manifest.name}」对应域名 Cookie 或本地凭据，不影响其他网站。",
                ),
            )
        }
    }

    fun pluginDir(pluginId: String): File = manager.pluginDir(pluginId)

    fun storageSizeBytes(pluginId: String): Long = manager.storageSizeBytes(pluginId)

    fun activeMessageActions(): List<PluginMessageActionEntry> =
        uiState.plugins.flatMap { rec ->
            if (!rec.enabled || rec.circuitBroken || PluginSurface.MESSAGE_ACTIONS.key in rec.disabledSurfaces) {
                emptyList()
            } else {
                rec.manifest.contributes.messageActions.map { action ->
                    PluginMessageActionEntry(
                        pluginId = rec.manifest.id,
                        pluginName = rec.manifest.name,
                        actionId = action.id,
                        title = action.label,
                    )
                }
            }
        }

    fun runMessageAction(
        entry: PluginMessageActionEntry,
        messageId: String,
        role: String,
        content: String,
        onPrefillDraft: (String) -> Unit,
        onOpenPanel: (pluginId: String, panelId: String) -> Unit,
        onToast: (String) -> Unit,
    ) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                manager.executeMessageAction(
                    pluginId = entry.pluginId,
                    actionId = entry.actionId,
                    messageId = messageId,
                    role = role,
                    content = content,
                )
            }
            result.fold(
                onSuccess = { out ->
                    out.prefill?.let(onPrefillDraft)
                    out.openPanel?.let { (pId, panelId) -> onOpenPanel(pId, panelId) }
                    out.toast?.let(onToast)
                },
                onFailure = { err ->
                    onToast(err.message ?: "插件执行失败")
                },
            )
        }
    }

    fun importArchive(rawUri: String) {
        if (uiState.isImporting) return
        uiState = uiState.copy(isImporting = true)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(rawUri)
                    val stream = appContext.contentResolver.openInputStream(uri)
                        ?: error("无法读取所选插件压缩包")
                    stream.use { manager.installFromZip(it, "本地导入") }
                }
            }
            uiState = result.fold(
                onSuccess = { rec ->
                    uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "已安装插件",
                            message = "${rec.manifest.name} (${rec.manifest.version}) 已启用，可直接使用。",
                        ),
                    )
                },
                onFailure = { err ->
                    val raw = err.message ?: "插件格式或校验未通过"
                    val hint = if ("manifest.json" in raw) {
                        "\n\n提示：Eta 只支持内含 manifest.json 的 .etaplugin/.zip/.tgz；" +
                            "只有 package.json 的 DSH/Node 插件需先让 AI 用 plugin-builder 技能移植适配。"
                    } else {
                        ""
                    }
                    uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "导入失败",
                            message = raw + hint,
                            isError = true,
                        ),
                    )
                },
            )
        }
    }

    fun confirmPendingInstall(stagingId: String) {
        if (uiState.isImporting) return
        uiState = uiState.copy(isImporting = true)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { manager.confirmPendingInstall(stagingId) }
            }
            uiState = result.fold(
                onSuccess = { rec ->
                    uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "安装完成",
                            message = "「${rec.manifest.name}」已安装并启用。",
                        ),
                    )
                },
                onFailure = { err ->
                    uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "安装失败",
                            message = err.message ?: "无法完成安装",
                            isError = true,
                        ),
                    )
                },
            )
        }
    }

    fun dismissPendingInstall(stagingId: String) {
        PluginPendingInstallStore.dismiss(stagingId)
    }

    fun togglePlugin(pluginId: String, enabled: Boolean) {
        uiState = uiState.copy(busyPluginId = pluginId)
        scope.launch {
            if (pluginId.startsWith(DSH_ID_PREFIX)) {
                PluginStore.setEnabled(pluginId.removePrefix(DSH_ID_PREFIX), enabled)
            } else withContext(Dispatchers.IO) { manager.setEnabled(pluginId, enabled) }
            uiState = uiState.copy(busyPluginId = null)
        }
    }

    fun toggleSurface(pluginId: String, surface: PluginSurface, enabled: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { manager.setSurfaceEnabled(pluginId, surface, enabled) }
        }
    }

    fun uninstallPlugin(pluginId: String) {
        uiState = uiState.copy(busyPluginId = pluginId)
        scope.launch {
            if (pluginId.startsWith(DSH_ID_PREFIX)) {
                PluginStore.remove(pluginId.removePrefix(DSH_ID_PREFIX))
            } else withContext(Dispatchers.IO) { manager.uninstall(pluginId) }
            uiState = uiState.copy(
                busyPluginId = null,
                notice = PluginNoticeUi(title = "已卸载", message = "插件及其私有数据已移除。"),
            )
        }
    }

    // ---- 插件市场 ----

    fun setMarketEnabled(enabled: Boolean) {
        marketRepository.setEnabled(enabled)
        uiState = uiState.copy(marketEnabled = enabled)
        if (enabled) ensureMarketLoaded()
    }

    /** 首次进入市场页时拉取索引；已加载过则不重复请求（手动刷新走 [refreshMarket]）。 */
    fun ensureMarketLoaded() {
        if (!uiState.marketEnabled || uiState.marketLoading || uiState.marketLoaded) return
        refreshMarket()
    }

    fun refreshMarket() {
        if (!uiState.marketEnabled || uiState.marketLoading) return
        uiState = uiState.copy(marketLoading = true)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { marketRepository.fetchAll() }
            }
            uiState = result.fold(
                onSuccess = { fetched ->
                    uiState.copy(
                        marketLoading = false,
                        marketLoaded = true,
                        marketEntries = fetched.entries,
                        marketCategories = fetched.categories,
                        marketSourceErrors = fetched.sourceErrors,
                        marketSelectedCategory = uiState.marketSelectedCategory
                            ?.takeIf { selected -> fetched.categories.any { it.id == selected } },
                    )
                },
                onFailure = { err ->
                    uiState.copy(
                        marketLoading = false,
                        marketLoaded = true,
                        marketSourceErrors = listOf(err.message ?: "市场索引拉取失败"),
                    )
                },
            )
        }
    }

    fun selectMarketCategory(categoryId: String?) {
        uiState = uiState.copy(marketSelectedCategory = categoryId)
    }

    fun addMarketSource(name: String, url: String) {
        val result = runCatching { marketRepository.addSource(name, url) }
        uiState = result.fold(
            onSuccess = { sources ->
                uiState.copy(marketSources = sources, marketLoaded = false)
            },
            onFailure = { err ->
                uiState.copy(
                    notice = PluginNoticeUi(
                        title = "添加来源失败",
                        message = err.message ?: "来源地址不合法",
                        isError = true,
                    ),
                )
            },
        )
        if (result.isSuccess) refreshMarket()
    }

    fun removeMarketSource(sourceId: String) {
        val sources = marketRepository.removeSource(sourceId)
        uiState = uiState.copy(marketSources = sources, marketLoaded = false)
        refreshMarket()
    }

    fun restoreDefaultMarketSources() {
        val sources = marketRepository.restoreDefaultSources()
        uiState = uiState.copy(marketSources = sources, marketLoaded = false)
        refreshMarket()
    }

    /**
     * 下载市场插件并校验，成功后在页面顶部出现权限确认卡，
     * 用户确认后才真正安装；格式不兼容时明确报错。
     */
    fun installMarketEntry(entry: PluginMarketEntry) {
        if (uiState.marketInstallingKey != null || uiState.isImporting) return
        // DSH（npm .tgz）插件包走 Maple 协议的安装链路：registry 元数据 sha512 校验 → 解包 → 起宿主进程。
        // 只有无法表达为 npm 包的条目才回退到 Eta 原生 manifest.json 链路。
        dshOfferFor(entry)?.let { offer ->
            uiState = uiState.copy(marketInstallingKey = entry.key, marketInstallStage = "准备下载…", marketInstallProgress = null)
            scope.launch {
                PluginStore.initialize(appContext)
                // 把任务槽的阶段/进度同步到市场卡片（下载百分比与大小来自 PluginPackages 上报）。
                val progressJob = scope.launch {
                    PluginStore.jobs.collect { jobs ->
                        val job = jobs[offer.name] ?: return@collect
                        if (uiState.marketInstallingKey == entry.key) {
                            uiState = uiState.copy(
                                marketInstallStage = job.stage,
                                marketInstallProgress = job.progress,
                            )
                        }
                    }
                }
                val failure = runCatching {
                    // install() 只负责入队；等待 Maple 的任务槽结束（running=false）再汇报结果。
                    PluginStore.install(offer)
                    PluginStore.jobs.first { job -> job[offer.name]?.running == false }[offer.name]?.error
                }.getOrElse { err -> err.message ?: err.javaClass.simpleName }
                progressJob.cancel()
                uiState = uiState.copy(
                    marketInstallingKey = null,
                    marketInstallStage = null,
                    marketInstallProgress = null,
                    notice = if (failure == null) PluginNoticeUi(
                        title = "安装完成",
                        message = "「${offer.title}」已安装并启动 DSH 宿主。",
                    ) else PluginNoticeUi(
                        title = "安装失败",
                        message = humanizeInstallFailure(failure),
                        isError = true,
                    ),
                )
            }
            return
        }
        uiState = uiState.copy(marketInstallingKey = entry.key)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { marketRepository.stageMarketInstall(entry) }
            }
            uiState = result.fold(
                onSuccess = { pending ->
                    uiState.copy(
                        marketInstallingKey = null,
                        notice = PluginNoticeUi(
                            title = "已下载并校验通过",
                            message = "「${pending.manifest.name}」请在页面顶部的确认卡中核对权限后完成安装。",
                        ),
                    )
                },
                onFailure = { err ->
                    uiState.copy(
                        marketInstallingKey = null,
                        notice = PluginNoticeUi(
                            title = "安装失败",
                            message = err.message ?: "下载或校验未通过",
                            isError = true,
                        ),
                    )
                },
            )
        }
    }

    /** 裸路径多半是目录权限异常（createDirectories 只抛路径），翻成人话。 */
    private fun humanizeInstallFailure(raw: String): String =
        if (raw.startsWith("/") && !raw.contains(' ')) {
            "插件目录无法写入（$raw）。多半是 Linux 环境以 root 身份创建、应用没有写入权限；" +
                "请确认已授予 Root 权限后重试，或在终端设置里重置 Debian 环境。"
        } else raw

    private fun dshRecordOf(entry: PluginEntry): InstalledPluginRecord = InstalledPluginRecord(
        manifest = PluginManifest(
            schemaVersion = 1,
            id = DSH_ID_PREFIX + entry.name,
            name = entry.title,
            description = entry.description,
            version = entry.version,
            author = "",
            category = "dsh",
        ),
        enabled = entry.enabled,
        registeredTools = entry.tools.mapNotNull { tool ->
            val function = tool.optJSONObject("function") ?: return@mapNotNull null
            PluginToolDeclaration(
                name = function.optString("name"),
                description = function.optString("description"),
                parametersJson = function.optJSONObject("parameters")?.toString()
                    ?: "{\"type\":\"object\",\"properties\":{}}",
            )
        },
        source = "dsh",
        lastError = entry.error,
    )

    /** 把 Eta 市场条目映射为 Maple 协议的 DSH 安装报价；非 npm 来源或缺版本时返回 null。 */
    private fun dshOfferFor(entry: PluginMarketEntry): PluginOffer? {
        // Maple 安装链路要求 npm 标准形态（registry 元数据 sha512 校验）：包名与版本必须合法，
        // 下载地址一律由 registry 规则推导，不信任索引里的任意直链。其余条目回退 Eta 原生链路。
        if (!PluginPackageRules.validName(entry.name) || !PluginSemver.valid(entry.version)) return null
        val url = "https://registry.npmjs.org/" + entry.name + "/-/" + entry.name.substringAfterLast('/') + "-" + entry.version + ".tgz"
        val source = when {
            entry.marketSourceId == "dshfind" -> "https://api.dshfind.com/market/"
            entry.marketSourceId == "dsh-market-pro" -> "https://dsh-market-pro.com/"
            else -> ""
        }
        return PluginOffer(
            name = entry.name,
            version = entry.version,
            title = entry.title.ifBlank { entry.name },
            description = entry.description,
            category = entry.category,
            integrity = "",
            url = url,
            homepage = entry.homepage,
            compatible = true,
            marketSource = source,
            icon = entry.icon.takeIf { it.isNotBlank() },
            external = true,
        )
    }

    /** 从直链导入插件包：下载 → 校验 → 权限确认卡，与市场安装同一链路。 */
    fun importFromLink(url: String) {
        if (uiState.isImporting || uiState.marketInstallingKey != null) return
        uiState = uiState.copy(isImporting = true)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { marketRepository.stageLinkImport(url) }
            }
            uiState = result.fold(
                onSuccess = { pending ->
                    uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "已下载并校验通过",
                            message = "「${pending.manifest.name}」请在页面顶部的确认卡中核对权限后完成安装。",
                        ),
                    )
                },
                onFailure = { err ->
                    uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "链接导入失败",
                            message = err.message ?: "下载或校验未通过",
                            isError = true,
                        ),
                    )
                },
            )
        }
    }

    fun dismissNotice() {
        uiState = uiState.copy(notice = null)
    }

    fun openPanel(pluginId: String, panelId: String) {
        val plugin = manager.getPlugin(pluginId)
        val panelTitle = plugin?.manifest?.contributes?.panels
            ?.firstOrNull { it.id == panelId }?.title ?: "插件面板"
        panelState = PluginPanelUiState(
            pluginId = pluginId,
            panelId = panelId,
            title = panelTitle,
            loading = true,
        )
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                manager.loadPanelView(pluginId, panelId)
            }
            panelState = result.fold(
                onSuccess = { doc ->
                    panelState.copy(
                        title = doc.title ?: panelTitle,
                        document = doc,
                        loading = false,
                        error = null,
                    )
                },
                onFailure = { err ->
                    panelState.copy(
                        loading = false,
                        error = err.message ?: "面板加载失败",
                    )
                },
            )
        }
    }

    fun dispatchPanelAction(actionId: String, value: Any? = null) {
        val current = panelState
        if (current.pluginId.isEmpty() || current.panelId.isEmpty()) return
        panelState = current.copy(loading = true, error = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                manager.loadPanelView(current.pluginId, current.panelId, actionId, value)
            }
            panelState = result.fold(
                onSuccess = { doc ->
                    panelState.copy(
                        title = doc.title ?: current.title,
                        document = doc,
                        loading = false,
                        error = null,
                    )
                },
                onFailure = { err ->
                    panelState.copy(
                        loading = false,
                        error = err.message ?: "动作执行失败",
                    )
                },
            )
        }
    }
}
