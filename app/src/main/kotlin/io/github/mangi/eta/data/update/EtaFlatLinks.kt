package io.github.mangi.eta.data.update

/**
 * Eta X 仓库与反馈链接集中配置。
 */
internal object EtaFlatLinks {
    const val REPO_URL = "https://github.com/soilllak/eta-flat"
    const val ISSUES_URL = "https://github.com/soilllak/eta-flat/issues"
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/soilllak/eta-flat/releases/latest"
    const val LATEST_RELEASE_WEB_URL = "https://github.com/soilllak/eta-flat/releases/latest"
    const val LICENSE_URL = "https://github.com/soilllak/eta-flat/blob/sync/miuix-v4.7.2/LICENSE"

    const val DEFAULT_QUARK_URL = ""
    const val DEFAULT_QUARK_PASSCODE = ""

    const val DEFAULT_BAIDU_URL = ""
    const val DEFAULT_BAIDU_PASSCODE = ""

    const val UPDATE_MANIFEST_BRANCH = "sync/miuix-v4.7.2"
    const val UPDATE_MANIFEST_RAW_URL =
        "https://raw.githubusercontent.com/soilllak/eta-flat/$UPDATE_MANIFEST_BRANCH/update.json"
    const val CHANGELOG_WEB_URL =
        "https://github.com/soilllak/eta-flat/blob/$UPDATE_MANIFEST_BRANCH/CHANGELOG.md"
    const val KNOWN_ISSUES_RAW_URL =
        "https://raw.githubusercontent.com/soilllak/eta-flat/$UPDATE_MANIFEST_BRANCH/docs/known-issues.md"

    /** 无缓存实时反代优先，避开 cdn.jsdelivr.net 的 12h 缓存与 301 回源问题，末位直连 raw 兜底。 */
    val UPDATE_MANIFEST_URLS: List<String> = listOf(
        "https://gh-proxy.com/$UPDATE_MANIFEST_RAW_URL",
        "https://ghfast.top/$UPDATE_MANIFEST_RAW_URL",
        "https://ghproxy.net/$UPDATE_MANIFEST_RAW_URL",
        UPDATE_MANIFEST_RAW_URL,
    )

    val KNOWN_ISSUES_URLS: List<String> = listOf(
        "https://gh-proxy.com/$KNOWN_ISSUES_RAW_URL",
        "https://ghfast.top/$KNOWN_ISSUES_RAW_URL",
        "https://ghproxy.net/$KNOWN_ISSUES_RAW_URL",
        KNOWN_ISSUES_RAW_URL,
    )
}
