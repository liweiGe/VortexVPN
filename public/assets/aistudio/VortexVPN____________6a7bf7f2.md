# VortexVPN 纯外网浏览改造实施方案

> 适用仓库：`https://github.com/liweiGe/VortexVPN`（基线 commit `0777306`）  
> 改造目标：聚焦「**Android 端稳定、省心地访问外网浏览内容**」这一单一核心场景，解决当前原型的 4 大痛点，不做过度设计（不造全量 Clash 规则引擎与策略组工作台）。

---

## 一、目标边界与优先级总览

### 核心问题与解决思路

| 优先级 | 当前痛点 | 根因定位 | 改造方向 |
| :--- | :--- | :--- | :--- |
| **P0** | 仓库缺 `libv2ray.aar`，无法直接编译 | `app/build.gradle.kts:88` 硬依赖缺失的本地 `.aar` | 接入 `2dust/AndroidLibXrayLite`（`v26.12.22+`）自动拉取脚本 + 构建对齐 |
| | | | |
| **P0** | 开 VPN 后国内 App 全部绕路变慢、耗流量 | `RULE` 模式无 Geo 分流且无分应用代理 | **双轨解决**：① 落地分应用代理（只代理浏览器/外网 App，0 误判）；② 补齐 `geosite:cn`/`geoip:cn` 真实国内外分流 |
| | | | |
| **P1** | 切网/息屏易假死，改设置不生效 | 无 `ConnectivityManager` 监听、无热重连、`intent == null` 空转 | 注册默认网络回调更新底层网络与防抖重连；设置修改自动热重建隧道 |
| | | | |
| **P1** | 复杂 Clash 订阅解析丢字段 | `ProxyUriParser.kt` 手写行扫描与正则解析 | 替换为 `SnakeYAML`（`SafeConstructor`）+ Android 原生 `JSONObject` |
| | | | |
| **P2** | 安全默认值隐患与交互打磨 | `allowBackup="true"` 备份明文凭证、缓存指纹不过期、缺少快捷开关 | 关闭备份、补齐证书缓存失效策略、增加下拉栏快捷磁贴（TileService） |

### 明确不做（控制复杂度）

- 不实现 Clash `proxy-groups`（url-test / fallback / load-balance）与 JS Script 覆写。
- 第一阶段暂不拆分独立 `:vpn` 进程（避免跨进程 AIDL/Messenger 改造成本抢跑；优先解决切网假死与分流，后续实测存在 LMK 杀后台再按预留方案拆进程）。

---

## 二、P0：打通 `libv2ray.aar` 可复现构建链

### 1. 获取匹配的 Xray-core v26 二进制

`VortexVPN` 调用了 Xray-core v26 专属 API（`CoreController.startLoop(configJson, fd)`、`Libv2ray.fetchTlsCertSha256`、`Libv2ray.fetchQuicCertSha256`、`Libv2ray.measureOutboundDelay`），与官方 **`2dust/AndroidLibXrayLite`**（`v26.12.22` 及以上）的 `libv2ray.aar` 签名匹配。

**推荐做法：用脚本自动下载并校验，不把大二进制塞进 Git**

1. 在 `.gitignore` 追加：
   ```gitignore
   app/libs/*.aar
   app/src/main/assets/geoip.dat
   app/src/main/assets/geosite.dat
   ```
2. 新增脚本 `scripts/fetch-assets.ps1`（Windows）与 `scripts/fetch-assets.sh`（macOS/Linux），统一拉取核心与分流数据：
   - `libv2ray.aar`：`https://github.com/2dust/AndroidLibXrayLite/releases/download/v26.12.22/libv2ray.aar` → `app/libs/libv2ray.aar`
   - `geoip.dat`：`https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geoip.dat` → `app/src/main/assets/geoip.dat`
   - `geosite.dat`：`https://github.com/Loyalsoldier/v2ray-rules-dat/releases/latest/download/geosite.dat` → `app/src/main/assets/geosite.dat`
   - 脚本落地后强制校验文件非空及 SHA-256（或从 release 的 `.sha256sum` 核对）。
3. 在 `app/build.gradle.kts` 增加预检查任务：编译前若 `app/libs/libv2ray.aar` 不存在，直接抛出明确中文提示指引运行脚本，而不是报晦涩的 `Unresolved reference: libv2ray`。

### 2. 本地 Android Studio 构建环境对齐

原仓库来自 AI Studio 模板，有两处本地编译常见坑需顺手修正：

- **签名文件缺失**：`app/build.gradle.kts:31` 指向 `${rootDir}/debug.keystore`（且该文件被 `.gitignore` 忽略）。改为仅当文件存在时使用，否则回退 Android 默认 debug 签名。
- **SDK/AGP 版本**：原配置为 `compileSdk 37` / `agp 9.1.1` / `kotlin 2.4.21`。如果本机 Android Studio 尚未升级到对应预览/新版本，可将 `gradle/libs.versions.toml` 与 `app/build.gradle.kts` 统一对齐到本机稳定版（例如 `compileSdk = 35` / `targetSdk = 35` + 稳定版 AGP/Kotlin）。

---

## 三、P0：解决“开着 VPN 国内 App 绕路变慢”

针对“单纯访问外网浏览内容”，推荐**同时落地以下两轨**，日常按需二选一：

### 轨道 A（最推荐用于纯外网浏览）：分应用代理白名单（Per-App Proxy）

**第一性原理优势**：让 Android 系统在内核层决定“只有指定的浏览器/外网 App（如 Chrome、Edge、Firefox、YouTube、X、GitHub）进入 TUN”，其余所有国内 App（微信、高德、支付宝、国产系统后台）物理上完全不经过 VPN——**零规则维护成本、零误判、零国内延迟损耗、零额外流量消耗**。

#### 改造清单

1. **数据模型与持久化（`VpnModels.kt`、`VpnPreferences.kt`）**：
   - 新增枚举 `PerAppMode { ALL, ALLOW_ONLY, BYPASS_SELECTED }`，默认值建议设为 `ALL`（向后兼容）或引导用户一键启用 `ALLOW_ONLY`（仅代理选定应用）。
   - `VpnSettings` 增加字段：
     ```kotlin
     val perAppMode: PerAppMode = PerAppMode.ALL,
     val selectedAppPackages: Set<String> = emptySet()
     ```
   - `VpnPreferences` 使用 `stringSetPreferencesKey("selected_app_packages")` 持久化。

2. **应用列表获取（无需敏感权限）**：
   - 在 `AndroidManifest.xml` 中使用 `<queries>` 声明仅查询带桌面入口的应用，**避免申请 Google Play 严审的 `QUERY_ALL_PACKAGES`**：
     ```xml
     <queries>
         <intent>
             <action android:name="android.intent.action.MAIN" />
             <category android:name="android.intent.category.LAUNCHER" />
         </intent>
     </queries>
     ```
   - 新增 `InstalledAppsProvider.kt`，通过 `PackageManager.queryIntentActivities` 拉取用户可启动的应用名称、包名、图标，并内置常见外网/浏览器应用快捷推荐置顶（Chrome、Firefox、Edge、Brave、YouTube、X、Telegram、Reddit 等）。

3. **TUN 生效逻辑（`VortexVpnService.kt`）**：
   - 将 `perAppMode` 和 `selectedAppPackages` 传入 `ACTION_CONNECT` Intent（或服务启动时直接从 `VpnPreferences` 读取，更简洁且避免 Intent 过长）。
   - 替换 `VortexVpnService.kt:192` 的单一排除逻辑：
     ```kotlin
     when (settings.perAppMode) {
         PerAppMode.ALL -> {
             runCatching { builder.addDisallowedApplication(packageName) }
         }
         PerAppMode.ALLOW_ONLY -> {
             // 仅放行选中的外网应用进 TUN；自动排除自身防回环
             val targets = settings.selectedAppPackages.filter { it != packageName }
             if (targets.isEmpty()) {
                 // 防呆：白名单为空时退回排除自身，避免全机断流
                 runCatching { builder.addDisallowedApplication(packageName) }
             } else {
                 targets.forEach { pkg -> runCatching { builder.addAllowedApplication(pkg) } }
             }
         }
         PerAppMode.BYPASS_SELECTED -> {
             runCatching { builder.addDisallowedApplication(packageName) }
             settings.selectedAppPackages.forEach { pkg ->
                 runCatching { builder.addDisallowedApplication(pkg) }
             }
         }
     }
     ```

4. **UI 入口（`SettingsScreen.kt`）**：
   - 在设置页新增「分应用代理」卡片：三选一模式切换 + 「选择应用」弹窗/子页（带搜索框与已选数量显示）。

---

### 轨道 B：把空壳 `RoutingMode.RULE` 真正做实（GeoSite + GeoIP 国内外分流）

当用户选择全局整机代理（`PerAppMode.ALL`）又不想国内 App 绕路时，必须让 `RULE` 模式真正生效。

#### 改造清单

1. **释放规则文件到 Xray 资产目录（新增 `GeoAssetManager.kt`）**：
   - `VortexVpnService.kt:381` 已将 `Libv2ray.initCoreEnv(assetPath, xudpKey)` 的 `assetPath` 指向 `appCtx.filesDir.absolutePath`。
   - 在 `ensureCoreEnvInitialized()` 之前调用 `GeoAssetManager.ensureExtracted(appCtx)`：检查 `filesDir/geoip.dat` 与 `filesDir/geosite.dat` 是否存在（配合 `BuildConfig.VERSION_CODE` 标记避免重复拷贝），不存在则从 `assets/` 流式复制到 `filesDir`。

2. **修正 Xray 路由与分流 DNS（`XrayConfigBuilder.kt`）**：
   - **路由策略**：`routing.domainStrategy` 从 `"AsIs"` 改为 `"IPIfNonMatch"`，确保域名未命中时用解析后的 IP 匹配 `geoip:cn`。
   - **DNS 分流**（仅 `RoutingMode.RULE` 模式启用，避免国内域名被海外 DNS 解析到海外 CDN）：
     ```json
     "dns": {
       "servers": [
         "1.1.1.1",
         {
           "address": "223.5.5.5",
           "port": 53,
           "domains": ["geosite:cn", "geosite:private"],
           "expectIPs": ["geoip:cn"]
         }
       ],
       "queryStrategy": "UseIPv4"
     }
     ```
   - **路由规则顺序**（`RoutingMode.RULE` 时生效）：
     1. 屏蔽广告/局域网与私有地址直连：`domain: ["geosite:private"]`、`ip: ["geoip:private"]` → `direct`
     2. 国内 DNS 服务器直连：`ip: ["223.5.5.5", "119.29.29.29"]`、`port: "53"` → `direct`（避免国内 DNS 查询死循环走代理）
     3. 国内域名与 IP 直连：`domain: ["geosite:cn"]` → `direct`；`ip: ["geoip:cn"]` → `direct`
     4. 其余端口 53 DNS 请求走代理：`port: "53"` → `proxy`
     5. 默认兜底出站（列表首位）：`proxy`
   - **兜底保护**：在 `GeoAssetManager.hasGeoFiles(context)` 为 `false` 时，降级回 `BYPASS_LAN` 并在日志中记录 `WARN`，防止 Xray 因找不到 `.dat` 直接启动失败。

3. **补全私网路由排除（`VortexVpnService.kt:308`）**：
   - 在 `addPublicNonLanRoutes()` 中补充排除运营商 CGNAT 网段 `100.64.0.0/10`（将原 `64.0.0.0/2` 拆分为避开 `100.64.0.0/10` 的 CIDR 段，或改用 Android 13+ `builder.excludeRoute(IpPrefix(...))` 并对旧版本保留完整非私网表）。

---

## 四、P1：解决“切网/息屏假死”与“改配置不生效”

### 1. 监听底层网络切换并刷新路由（`VortexVpnService.kt`）

当前服务在 Wi-Fi ↔ 4G/5G 切换时毫无感知，导致底层 socket 失效后长时间假死。

#### 实施要点

1. 在 `VortexVpnService` 中持有 `ConnectivityManager` 与 `NetworkCallback`：
   ```kotlin
   private var currentUnderlyingNetwork: Network? = null
   private var networkCallback: ConnectivityManager.NetworkCallback? = null
   private var reconnectDebounceJob: Job? = null
   ```
2. 在隧道启动成功后注册默认网络回调（项目 `minSdk = 24`，可直接调用 `registerDefaultNetworkCallback`）：
   - **`onAvailable(network: Network)`**：
     - 立即调用 `setUnderlyingNetworks(arrayOf(network))` 告知系统当前 VPN 绑定的物理网卡。
     - 若 `currentUnderlyingNetwork != null && currentUnderlyingNetwork != network`（发生了真实的 Wi-Fi ↔ 蜂窝切网）：
       - 清除 `ServerAddressResolver` 缓存（新网络下解析出的节点最优 IP 可能变化）。
       - 启动 800ms 防抖协程：验证当前隧道仍处于 `CONNECTED`，若连续切网结束则调用内部 `restartCurrentTunnel()` 平滑重建 Xray 核心（防止旧物理接口上的长连接一直挂到超时）。
     - 更新 `currentUnderlyingNetwork = network`。
   - **`onLost(network: Network)`**：
     - 若丢失的是当前底层网络，记录 `WARN` 日志（不立刻断开 TUN，避免 Wi-Fi 瞬断导致外网页面直接报无网）。
3. 在 `teardownCoreAndTun()` 和 `onDestroy()` 中安全反注册 `unregisterNetworkCallback`，并取消 `reconnectDebounceJob`。

### 2. 配置变更自动热重连（`VortexViewModel.kt` + `VortexVpnService.kt`）

消除“设置页切了模式/DNS/MTU/分应用，但隧道仍在跑旧配置”的割裂。

#### 实施要点

1. **统一配置读取源**：将 `VortexVpnService.startTunnel` 改为直接从 `VpnPreferences(applicationContext).settingsFlow.first()` 读取最新 `VpnSettings`（而不是通过 Intent 零散传 5 个 extra，减少字段同步遗漏）。
2. **ViewModel 触发热重连**：在 `VortexViewModel.kt` 增加：
   ```kotlin
   private fun reconnectIfRunning(context: Context, toastOnApplied: String) {
       val status = uiState.value.runtime.status
       if (status == VpnStatus.CONNECTED || status == VpnStatus.CONNECTING) {
           startVpnConnection(context)
           emitMessage("$toastOnApplied（隧道已自动重连）")
       } else {
           emitMessage(toastOnApplied)
       }
   }
   ```
3. 在 `setRoutingMode`、`setDnsServer`、`setMtu`、`setIpv6Enabled`、`setPerAppConfig` 写入 DataStore 完成后，统一调用 `reconnectIfRunning`。

### 3. 处理系统杀进程重建（`intent == null`）

`VortexVpnService.kt:71` 在系统重启服务（`START_STICKY`）传入 `intent == null` 时目前什么也不做，导致服务空转。

- 在 `VpnPreferences` 增加 `wasConnected: Boolean`（启动成功写 `true`，用户主动断开或 `onRevoke` 写 `false`）。
- 当 `onStartCommand` 收到 `intent == null` 时：读取 `wasConnected` 与 `selectedNodeId`；若为 `true` 且 `VpnService.prepare(this) == null`（仍有系统授权），自动恢复 `startTunnel`；否则 `stopSelf()`。

---

## 五、P1：替换脆弱的手写 YAML / JSON 解析器

当前 `ProxyUriParser.kt` 全靠正则和行扫描解析 Clash YAML 与 VMess JSON，容易在真实机场订阅上丢字段。

### 实施要点

1. **依赖引入（`gradle/libs.versions.toml` + `app/build.gradle.kts`）**：
   - 新增 `snakeyaml = "2.2"`（`org.yaml:snakeyaml:2.2`，体积小、纯 Java、兼容 Android minSdk 24）。
   - VMess JSON 直接使用 Android SDK 内置 `org.json.JSONObject`，不增加任何三方体积。
2. **安全重写 `parseClashYaml`（`ProxyUriParser.kt`）**：
   - 使用 `SafeConstructor(LoaderOptions().apply { codePointLimit = 5 * 1024 * 1024; maxAliasesForCollections = 50 })`，防御恶意构造的 YAML 炸弹与反序列化攻击。
   - 解析为 `Map<*, *>` 后读取 `proxies` 列表（`List<*>`），对每个节点 `Map` 精确提取嵌套结构：
     - `ws-opts` → `path`、`headers.Host`
     - `grpc-opts` → `grpc-service-name`
     - `reality-opts` → `public-key`、`short-id`
     - `h2-opts` / `http-opts` → `host`、`path`
     - `alpn`（兼容 `List<*>` 与逗号字符串）
     - 过滤掉 Xray-core 不支持或缺失关键字段的代理类型（如 `ssr` / `snell` / `tuic`），并在日志中明确汇总“跳过 N 个不支持协议节点”，避免导入后静默连不上。
3. **重写 `parseVmess` 中的 JSON 解析**：
   - 用 `JSONObject(decodedJson)` 替代 `parseSimpleJsonObject` 正则，彻底消除转义引号、嵌套字段、数字/字符串混用导致的解析失败。
4. **补充单元测试（`ProxyUriParserTest.kt`）**：
   - 覆盖多行块状 `ws-opts` + `headers: Host`、YAML `&anchor`/`*alias` 锚点、含冒号/Emoji 的节点名、Reality 嵌套 `reality-opts`、畸形/超长 YAML 异常兜底。

---

## 六、P2：安全加固与“纯外网浏览”高频体验优化

1. **禁止备份明文节点凭证（`AndroidManifest.xml`）**：
   - 将 `android:allowBackup="true"` 改为 `android:allowBackup="false"`，防止 Room 数据库中的 `credential`（UUID/密码）随系统云备份外泄。
2. **证书指纹缓存可控失效（`TlsCertPinHelper.kt`）**：
   - 给 `certCache` 增加 TTL（如 24 小时）并提供 `invalidate(server, port)` 方法；在重新同步订阅或节点连续连接失败时主动清除对应缓存，防止服务端更换证书后因旧 SHA-256 缓存一直握手失败。
3. **修正残留错误文案**：
   - `VortexViewModel.kt:283`：`已完成 N 个节点的 TCP 测速` → `已完成 N 个节点的代理延迟测速`
   - `SettingsScreen.kt:197`：`拉取订阅链接后自动并发执行 TCP 握手测速` → `拉取订阅链接后自动执行代理连通性测速`
4. **下拉状态栏快捷开关磁贴（`VortexTileService.kt`，可选高收益）**：
   - 针对纯外网浏览“用时开、用完关”的使用习惯，继承 `android.service.quicksettings.TileService`（minSdk 24 原生支持），点击磁贴直接触发上次选中节点的连接/断开（若未授 VPN 权限则拉起 `MainActivity` 授权），无需每次解锁找 App。

---

## 七、分阶段实施与验收清单

### Phase 1：能编译 + 不拖慢国内 App（预计 0.5–1 天）
- [ ] 完成 `scripts/fetch-assets.ps1` 拉取 `libv2ray.aar`、`geoip.dat`、`geosite.dat`，修正签名与 SDK 对齐
- [ ] 实现轨道 A（分应用白名单代理 `ALLOW_ONLY` + 应用选择 UI）
- [ ] 实现轨道 B（`GeoAssetManager` + `XrayConfigBuilder` 国内外分流与分流 DNS）
- [ ] **验收**：本地成功打出 Debug APK；仅勾选 Chrome 时，微信/高德走本地直连 IP，Chrome 打开外网网站与 YouTube 正常且 `google.com/generate_204` 通过；切至全机 `RULE` 模式后，测 `ip.sb` 显示海外 IP、测国内网站（如 `cip.cc` / `baidu.com`）显示国内 IP

### Phase 2：稳定不假死 + 订阅兼容（预计 0.5–1 天）
- [ ] `VortexVpnService` 接入 `ConnectivityManager.registerDefaultNetworkCallback` 与防抖重连
- [ ] `VortexVpnService` 统一读取 `VpnPreferences`，补齐 `intent == null` 恢复逻辑
- [ ] `VortexViewModel` 接入配置变更自动热重连
- [ ] `ProxyUriParser` 替换为 `SnakeYAML`（`SafeConstructor`）+ `JSONObject` 并补齐单测
- [ ] **验收**：`./gradlew :app:testDebugUnitTest` 全部通过；真机播放 YouTube 或浏览外网过程中关闭 Wi-Fi 切 5G，3 秒内自动恢复加载；运行中切换路由模式/DNS 立即生效

### Phase 3：安全与顺手体验收尾（预计 0.5 天）
- [ ] 关闭 `allowBackup`，补齐 `TlsCertPinHelper` 缓存过期与失败清理
- [ ] 清理测速残留文案，新增下拉栏 `VortexTileService` 快捷磁贴
- [ ] **验收**：锁屏 15 分钟后唤醒仍能正常打开外网，状态栏磁贴可一键启停

---

### 参考来源
- https://github.com/liweiGe/VortexVPN
- https://github.com/2dust/AndroidLibXrayLite
- https://github.com/Loyalsoldier/v2ray-rules-dat
