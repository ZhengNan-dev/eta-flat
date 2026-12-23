package io.github.mangi.eta.agent.voice.asr

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

internal data class SystemAsrAvailability(
    val available: Boolean,
    val onDeviceOnly: Boolean,
    val serviceLabel: String?,
)

internal object SystemSpeechRecognizer {
    fun inspectAvailability(context: Context): SystemAsrAvailability {
        val appContext = context.applicationContext
        val external = runCatching { resolveExternalService(appContext) }.getOrNull()
        if (external != null) {
            val label = runCatching {
                val pm = appContext.packageManager
                val serviceInfo = pm.getServiceInfo(external, PackageManager.ComponentInfoFlags.of(0L))
                serviceInfo.loadLabel(pm).toString().takeIf { it.isNotBlank() }
                    ?: serviceInfo.applicationInfo?.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() }
                    ?: external.packageName
            }.getOrDefault(external.packageName)
            return SystemAsrAvailability(available = true, onDeviceOnly = false, serviceLabel = label)
        }
        val onDevice = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)
        return SystemAsrAvailability(available = onDevice, onDeviceOnly = onDevice, serviceLabel = null)
    }

    fun create(context: Context): SpeechRecognizer? {
        val appContext = context.applicationContext
        resolveExternalService(appContext)?.let { component ->
            return SpeechRecognizer.createSpeechRecognizer(appContext, component)
        }
        return if (SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        } else {
            null
        }
    }

    /** 按优先级列出全部外部识别服务；首选服务报权限错误时可依次回退。 */
    fun candidateComponents(context: Context): List<ComponentName> {
        val appContext = context.applicationContext
        val configured = Settings.Secure.getString(
            appContext.contentResolver,
            VOICE_RECOGNITION_SERVICE,
        )?.let(ComponentName::unflattenFromString)
        val services = appContext.packageManager.queryIntentServices(
            Intent(RecognitionService.SERVICE_INTERFACE),
            PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
        )
        return selectExternalServices(services, appContext.packageName, configured)
    }

    fun isOnDeviceAvailable(context: Context): Boolean =
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context.applicationContext) }
            .getOrDefault(false)

    /** [component] 为 null 时创建端侧识别器。 */
    fun create(context: Context, component: ComponentName?): SpeechRecognizer? {
        val appContext = context.applicationContext
        return if (component != null) {
            SpeechRecognizer.createSpeechRecognizer(appContext, component)
        } else if (SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
        } else {
            null
        }
    }

    internal fun resolveExternalService(context: Context): ComponentName? =
        candidateComponents(context).firstOrNull()

    internal fun selectExternalService(
        services: List<ResolveInfo>,
        ownPackage: String,
        configured: ComponentName?,
    ): ComponentName? = selectExternalServices(services, ownPackage, configured).firstOrNull()

    internal fun selectExternalServices(
        services: List<ResolveInfo>,
        ownPackage: String,
        configured: ComponentName?,
    ): List<ComponentName> = services
            .asSequence()
            .mapNotNull { it.serviceInfo }
            .filter {
                // 排除全部 Eta 变体（.X/.coexist/原版）：只排当前包名会跨包调用
                // 另一版 Eta 的识别服务，其应用未授权时报缺麦克风，且可能互相委托。
                !isEtaFamilyPackage(it.packageName, ownPackage) &&
                    !it.name.endsWith(".EtaRecognitionService") &&
                    it.exported && it.enabled && it.applicationInfo?.enabled != false
            }
            .sortedWith(
                compareByDescending<android.content.pm.ServiceInfo> {
                    ComponentName(it.packageName, it.name) == configured
                }.thenByDescending {
                    it.permission == "android.permission.BIND_SPEECH_RECOGNITION_SERVICE"
                }.thenByDescending {
                    (it.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM != 0
                },
            )
            .map { ComponentName(it.packageName, it.name) }
            .distinct()
            .toList()

    private fun isEtaFamilyPackage(packageName: String, ownPackage: String): Boolean =
        packageName == ownPackage ||
            packageName == "io.github.mangi.eta" ||
            packageName.startsWith("io.github.mangi.eta.")

    private const val VOICE_RECOGNITION_SERVICE = "voice_recognition_service"
}
