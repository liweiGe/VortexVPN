package com.example.vpn

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.example.data.model.InstalledAppInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Queries installed user-launchable apps and Google core packages using
 * Play-policy-compliant <queries> declarations (no QUERY_ALL_PACKAGES required).
 */
object InstalledAppProvider {

    val GOOGLE_SUITE_PACKAGES: Set<String> = linkedSetOf(
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.android.chrome",
        "com.google.android.googlequicksearchbox",
        "com.google.android.apps.bard",
        "com.google.android.youtube",
        "com.google.android.apps.youtube.music",
        "com.google.android.gm",
        "com.google.android.apps.maps",
        "com.google.android.apps.docs",
        "com.google.android.apps.photos",
        "com.google.android.apps.translate",
        "com.google.android.apps.meetings",
        "com.google.android.calendar",
        "com.google.android.keep",
        "com.google.android.webview",
        "com.google.android.apps.messaging",
        "com.microsoft.emmx",
        "org.mozilla.firefox",
        "com.brave.browser",
        "com.opera.browser",
        "com.openai.chatgpt",
        "com.anthropic.claude",
        "com.github.android",
        "org.telegram.messenger",
        "com.twitter.android",
        "com.reddit.frontpage",
        "com.discord"
    )

    val GOOGLE_CORE_PRESET_PACKAGES: Set<String> = linkedSetOf(
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.android.chrome",
        "com.google.android.googlequicksearchbox",
        "com.google.android.apps.bard",
        "com.google.android.youtube",
        "com.google.android.apps.youtube.music",
        "com.google.android.gm",
        "com.google.android.apps.maps",
        "com.google.android.apps.docs",
        "com.google.android.apps.photos",
        "com.google.android.apps.translate",
        "com.google.android.apps.meetings",
        "com.google.android.calendar",
        "com.google.android.keep",
        "com.google.android.webview"
    )

    val DOMESTIC_CN_PRESET_PACKAGES: Set<String> = linkedSetOf(
        "com.tencent.mm",
        "com.tencent.mobileqq",
        "com.eg.android.AlipayGphone",
        "com.taobao.taobao",
        "com.autonavi.minimap",
        "com.baidu.BaiduMap",
        "tv.danmaku.bili",
        "com.ss.android.ugc.aweme",
        "com.jingdong.app.mall",
        "com.sankuai.meituan",
        "com.xingin.xhs",
        "com.sina.weibo",
        "com.xunmeng.pinduoduo"
    )

    suspend fun loadSelectableApps(context: Context): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val map = linkedMapOf<String, InstalledAppInfo>()

        // 1. Query launcher-visible apps (covered by <queries><intent> MAIN/LAUNCHER)
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == selfPkg) continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
            map[pkg] = InstalledAppInfo(
                packageName = pkg,
                label = label.ifBlank { pkg },
                isGoogleSuite = pkg in GOOGLE_SUITE_PACKAGES || pkg.startsWith("com.google.android."),
                isDomesticCommon = pkg in DOMESTIC_CN_PRESET_PACKAGES
            )
        }

        // 2. Also probe explicit Google core framework & common packages (GMS/GSF have no launcher icon!)
        val explicitProbes = GOOGLE_SUITE_PACKAGES + DOMESTIC_CN_PRESET_PACKAGES
        for (pkg in explicitProbes) {
            if (pkg == selfPkg || pkg in map) continue
            val appInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
            }.getOrNull() ?: continue

            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }.getOrDefault(pkg)
            map[pkg] = InstalledAppInfo(
                packageName = pkg,
                label = label.ifBlank { pkg },
                isGoogleSuite = pkg in GOOGLE_SUITE_PACKAGES || pkg.startsWith("com.google.android."),
                isDomesticCommon = pkg in DOMESTIC_CN_PRESET_PACKAGES
            )
        }

        map.values.sortedWith(
            compareByDescending<InstalledAppInfo> { it.isGoogleSuite }
                .thenBy { it.label.lowercase() }
        )
    }

    fun getInstalledPackagesMatching(context: Context, candidates: Set<String>): Set<String> {
        val pm = context.packageManager
        val matched = linkedSetOf<String>()
        for (pkg in candidates) {
            if (pkg == context.packageName) continue
            val exists = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
            }.isSuccess
            if (exists) matched.add(pkg)
        }
        return matched
    }
}
