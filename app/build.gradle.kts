import java.io.StringReader
import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val localKeystoreFile = rootProject.file("keystore.properties")
val localKeystoreProps = Properties().apply {
    if (localKeystoreFile.isFile) {
        localKeystoreFile.inputStream().use { load(it) }
    }
}

// 固定签名配置来源（仅配置结构，密钥文件本身不入仓）：环境变量 > local.properties 的 ETA_RELEASE_*
// > 既有 keystore.properties。逐项回退，CI 与本地 Debug/coexist 包可复用同一发布签名覆盖升级。
val localProperties = Properties().apply {
    providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
        .asText
        .orNull
        ?.let { load(StringReader(it)) }
}

fun signingOption(name: String, legacyKey: String): String? =
    providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }
        ?: localProperties.getProperty(name)?.takeIf { it.isNotBlank() }
        ?: localKeystoreProps.getProperty(legacyKey)?.trim()?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingOption("ETA_RELEASE_STORE_FILE", "storeFile")
val releaseStorePassword = signingOption("ETA_RELEASE_STORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingOption("ETA_RELEASE_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingOption("ETA_RELEASE_KEY_PASSWORD", "keyPassword")

// storeFile 相对路径先按 app/ 解析、不存在再按工程根目录解析，兼容 CI 与本地两种放法。
val resolvedReleaseStoreFile = releaseStoreFile?.let { rawStorePath ->
    file(rawStorePath).takeIf { it.exists() } ?: rootProject.file(rawStorePath)
}
val hasReleaseSigning = resolvedReleaseStoreFile?.isFile == true &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

// CI 对非发版构建传入提交号，按 SemVer 构建元数据追加为 +<sha>，不影响版本先后；本地与发版构建不传
val buildMetadata = providers.gradleProperty("eta.buildMetadata").orNull?.takeIf { it.isNotBlank() }
require(buildMetadata == null || buildMetadata.matches(Regex("[0-9A-Za-z.-]+"))) {
    "eta.buildMetadata 只能包含字母、数字、点和连字符"
}
val buildMetadataSuffix = buildMetadata?.let { "+$it" }.orEmpty()

android {
    namespace = "io.github.mangi.eta"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "io.github.mangi.eta"
        minSdk = 33
        targetSdk = 37
        // versionCode 规则：yyyyMMdd + 两位当日序号（01 起），发版时随 versionName 一起手动递增。
        versionCode = 2026122802
        versionName = "4.8.1"

        ndk {
            // 同时过滤本地与依赖 AAR 的原生库，确保 APK 仅包含 ARM64。
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = requireNotNull(resolvedReleaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // Debug 叠加在 coexist 的 .X 之上（io.github.mangi.eta.X.debug / Eta X Debug），
            // 与原版、Eta X 正式包三者共存；release/coexist 包名与 Miuix Sync Build 不受影响。
            applicationIdSuffix = ".X.debug"
            // 版本名带构建类型标记，设置页与 APK 文件名据此区分 Debug 包
            versionNameSuffix = "-debug" + buildMetadataSuffix
            // 提供发布证书时复用固定签名，确保 Debug 包可连续覆盖安装；未提供时回退默认 debug 签名。
            signingConfigs.findByName("release")?.let { signingConfig = it }
            isMinifyEnabled = false
            isPseudoLocalesEnabled = true
        }
        release {
            versionNameSuffix = buildMetadataSuffix
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("coexist") {
            initWith(getByName("release"))
            applicationIdSuffix = ".X"
            versionNameSuffix = "-X" + buildMetadataSuffix
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_25
        targetCompatibility = JavaVersion.VERSION_25
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    androidResources {
        localeFilters += listOf("en", "b+zh+Hans", "b+zh+Hant")
    }

    packaging {
        dex {
            useLegacyPackaging = true
        }
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += setOf(
                "**/libproot_exec.so",
                "**/libproot_loader.so",
                "**/libeta_pty.so",
                "**/libeta_inspect.so",
                "**/libeta_ghostty_vt.so",
            )
        }
        resources {
            // 合并 Xposed 模块声明，避免 release 裁剪后模块入口失效
            merges += "META-INF/xposed/*"
            // 仅排除会引发打包冲突或纯调试用途的元数据，避免误伤 Compose 资源与 Xposed 入口
            excludes += "DebugProbesKt.bin"
            // 运行期不读取的库内资源：commons-codec 的人名语音规则、仅完整 kotlin-reflect 使用的内建元数据
            excludes += "org/apache/commons/codec/language/**"
            excludes += "kotlin/**.kotlin_builtins"
            excludes += "META-INF/*.kotlin_module"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/io.netty.versions.properties"
            excludes += "META-INF/LICENSE*"
            excludes += "META-INF/NOTICE*"
            excludes += "META-INF/AL2.0"
            excludes += "META-INF/LGPL2.1"
            // 运行期不读取的库内资源：commons-codec 的人名语音规则、仅完整 kotlin-reflect 使用的内建元数据（DebugProbesKt.bin 上方已排除）
            excludes += "org/apache/commons/codec/language/**"
            excludes += "kotlin/**.kotlin_builtins"
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
        // versionCode 采用日期编码，已发布值只能递增；上限 2100000000 足够覆盖到 2099 年。
        disable += "HighAppVersionCode"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric 在高版本 JDK 下需要访问内部 API，参数只作用于测试 JVM。
        unitTests.all {
            it.jvmArgs(
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.base/java.io=ALL-UNNAMED",
                "--add-opens=java.base/java.net=ALL-UNNAMED",
                "--add-opens=java.base/java.security=ALL-UNNAMED",
                "--add-opens=java.base/java.text=ALL-UNNAMED",
                "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                "--add-opens=java.desktop/java.awt.font=ALL-UNNAMED",
                "--add-opens=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
                "--enable-native-access=ALL-UNNAMED",
            )
        }
    }
}

// v4.0.7 同步的原生二进制（libghostty-vt 引擎、PTY、原生源码包）与原版上游
// 596ac1f 提交中的文件逐字节一致，但推送通道只支持 UTF-8 文本，无法直接提交二进制。
// 构建时按固定提交从原版仓库拉取并校验 SHA-256，校验不过直接失败；本地已有
// 正确文件时跳过下载。更新这三个文件时须同步更新提交号与哈希。
val pinnedNativeBinaries = listOf(
    Triple(
        "https://raw.githubusercontent.com/Mangi-11/Eta/596ac1f29ce6769d47717903fa95215dadd94333/app/src/main/jniLibs/arm64-v8a/libeta_ghostty_vt.so",
        "src/main/jniLibs/arm64-v8a/libeta_ghostty_vt.so",
        "10a251dab190e7770fe582567da1ac1a5250f97a17e72b5066317edf0e6b1ae9",
    ),
    Triple(
        "https://raw.githubusercontent.com/Mangi-11/Eta/596ac1f29ce6769d47717903fa95215dadd94333/app/src/main/jniLibs/arm64-v8a/libeta_pty.so",
        "src/main/jniLibs/arm64-v8a/libeta_pty.so",
        "3d243060deabfb87a981782a37f8075461803673252cf9628f47c8608a8ffda0",
    ),
    Triple(
        "https://raw.githubusercontent.com/Mangi-11/Eta/596ac1f29ce6769d47717903fa95215dadd94333/app/src/main/assets/native-sources/eta-native-build.tgz",
        "src/main/assets/native-sources/eta-native-build.tgz",
        "313bb66f69e120e021d1430671fc2ce572b1c59224bb84a6743d3c575307379b",
    ),
)

val fetchPinnedNativeBinaries by tasks.registering {
    description = "拉取并校验 v4.0.7 同步的原生二进制（固定上游提交 + SHA-256）"
    doLast {
        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
        pinnedNativeBinaries.forEach { (url, relativePath, expectedSha256) ->
            val destination = layout.projectDirectory.file(relativePath).asFile
            if (destination.isFile && sha256(destination.readBytes()) == expectedSha256) {
                return@forEach
            }
            val bytes = java.net.URI(url).toURL().openStream().use { it.readBytes() }
            check(sha256(bytes) == expectedSha256) {
                "原生二进制校验失败：$relativePath（来源 $url）"
            }
            destination.parentFile.mkdirs()
            destination.writeBytes(bytes)
            if (destination.name.endsWith(".so")) destination.setExecutable(true)
        }
    }
}

tasks.named("preBuild") { dependsOn(fetchPinnedNativeBinaries) }
tasks.configureEach {
    if (name.startsWith("merge") && (name.endsWith("JniLibFolders") || name.endsWith("Assets"))) {
        dependsOn(fetchPinnedNativeBinaries)
    }
}

androidComponents {
    onVariants { variant ->
        // 文件名只取 versionName：构建类型标记与 CI 构建元数据都由 versionNameSuffix 带出
        variant.outputs.forEach { output ->
            output.outputFileName.set(output.versionName.map { "Eta-v$it.apk" })
        }
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs.nio)
    implementation(libs.jsoup)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    compileOnly(libs.libxposed.api)
    // UI 侧 RemotePreferences 写入桥：通过 XposedService 将配置提交到 LSPosed 数据库；
    // Hook 侧用 XposedInterface.getRemotePreferences 读取当前进程持有的配置缓存。
    implementation(libs.libxposed.service)
    implementation(libs.dexkit)
    constraints {
        // 锁定窗口尺寸与 AndroidX 核心组件版本，避免依赖传递版本漂移。
        implementation(libs.androidx.compose.window.size)
        implementation(libs.androidx.core.ktx)
    }
    implementation(libs.miuix.ui)
    implementation(libs.miuix.blur)
    implementation(libs.miuix.glass)
    implementation(libs.miuix.icons.symbol)
    implementation(libs.miuix.material)
    implementation(libs.miuix.nav)
    implementation(libs.miuix.preference)
    implementation(libs.material.icons.extended)
    implementation(libs.androidx.navigationevent)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.activity.compose)
    // 只使用 GFM 解析器；聊天渲染层由 ui/markdown 自建，按块冻结并接入逐字显现。
    implementation(libs.intellij.markdown)
    implementation(libs.ratex.android)
    implementation(libs.hidden.api.bypass)

    // DataStore：Provider / Model 结构化 JSON 与当前选中 ID 等键值
    implementation(libs.datastore.preferences)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // OkHttp：替代 HttpURLConnection，支持 SSE
    implementation(libs.okhttp)
    implementation(libs.nimbus.jose.jwt)

    // Kotlinx Serialization：Provider 设置与运行时配置 JSON
    implementation(libs.kotlinx.serialization.json)

    // Coroutines：显式引入，避免依赖传递版本不确定
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.robolectric)
}
