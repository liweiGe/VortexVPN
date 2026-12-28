# VortexVPN 源码深度分析与 Clash Verge 对比报告

> 分析对象：`https://github.com/liweiGe/VortexVPN`（commit `0777306`）  
> 对比基准：`https://github.com/clash-verge-rev/clash-verge-rev`（v2.6.1，原版 `zzzgydi/clash-verge` 已停更）

---

## 一、核心结论

1. **项目定位**：VortexVPN 是一个基于 Google AI Studio Android 模板生成的**轻量级 Android 原生 Xray-core 客户端原型**（单次提交），并非 UI 空壳，具备真实 TUN 代理链路与端到端测速能力，但**仓库缺失核心 `libv2ray.aar` 二进制依赖无法直接编译**，且“规则分流”尚未真正实现。
2. **与 Clash Verge 对比**：两者不在同一量级。VortexVPN 是极简版单节点连接器雏形（更接近简化版 v2rayNG）；Clash Verge Rev 是跨平台桌面生产级代理工作台（Rust 18 个 Workspace Crates + Tauri 2 + Mihomo 内核）。
3. **能否用于 Google 全家桶**：**补齐 `libv2ray.aar` 并编译通过后，技术上可以连通**（Search / Gmail / YouTube / Play / Gemini 均可通过 Xray 隧道访问）；但**不建议作为主力长期日常使用**，因为缺少国内外分流、分应用代理、切网重连与进程隔离，存在国内 App 污染代理 IP（诱发 Google/Gemini 送中）、切网断流假死、后台易被杀等问题。

---

## 二、VortexVPN 源码深度剖析

### 1. 架构与真实能力

- **技术栈**：Kotlin + Jetpack Compose（Material3，支持平板 `NavigationRail` 自适应）+ Room + DataStore + OkHttp + Android `VpnService`。
- **出身特征**：`app/build.gradle.kts` 中的 `applicationId`（`com.aistudio.vortexvpn.k8mxq`）、AI Studio 签名配置注释及 `metadata.json` 表明其基于 Google AI Studio Android 脚手架生成。
- **真实内核集成**：通过 `libv2ray.aar`（AndroidLibXrayLite / Xray-core v26）接入原生 TUN。在 `VortexVpnService.kt:225` 将 `VpnService.Builder.establish()` 返回的 `pfd.fd` 直接传给 `controller.startLoop(configJson, pfd.fd)`，并通过 `addDisallowedApplication(packageName)` 防止流量回环。
- **两个针对性的 Android 工程适配**：
  - **前置域名解析（`ServerAddressResolver.kt`）**：使用 Android 原生 `InetAddress` 预解析节点域名并缓存 60s，绕过 Go gomobile 在 Android 上因缺少 `/etc/resolv.conf` 导致 `[::1]:53` 解析失败的问题。
  - **适配 Xray-core v26 证书策略（`TlsCertPinHelper.kt`）**：应对 Xray v26 移除 `allowInsecure`，在开启 `skip-cert-verify` 时自动抓取对端叶子证书 SHA-256 填入 `pinnedPeerCertSha256`。
- **真实代理测速（`LatencyTester.kt`）**：调用 `Libv2ray.measureOutboundDelay` 走代理测试 `https://www.google.com/generate_204`，`Semaphore(6)` 控制并发，JVM 单测环境自动降级为 TCP 握手测速。

### 2. 代码暴露的核心缺陷与隐患

1. **缺少核心二进制依赖（编译阻塞）**：`app/build.gradle.kts:88` 声明 `implementation(files("libs/libv2ray.aar"))`，但仓库中不存在 `app/libs` 目录，也无下载脚本或版本来源说明。且其调用了 Xray v26 专属 API（`startLoop(config, fd)`、`fetchTlsCertSha256`、`fetchQuicCertSha256`、`measureOutboundDelay`），普通旧版 AAR 无法直接替换。
2. **“规则分流（RULE）”为空壳**：`VortexVpnService.kt:200` 与 `XrayConfigBuilder.kt:71-88` 中，`RoutingMode.RULE` 和 `RoutingMode.BYPASS_LAN` 执行完全相同的逻辑，仅放行私网 CIDR，未引入 `geosite.dat` / `geoip.dat`，也未解析 Clash 订阅里的 `rules:` 与 `proxy-groups`。
3. **运行中改配置不生效**：`VortexViewModel` 中修改路由模式、DNS、MTU、IPv6 时仅写入 DataStore，未通知 `VortexVpnService` 重建隧道，导致界面状态与底层隧道配置割裂。
4. **手写解析器脆弱**：`ProxyUriParser.kt` 未引入标准 YAML/JSON 库，靠正则与行扫描解析 Clash YAML 和 VMess JSON；遇到多行嵌套 `ws-opts`、YAML 锚点、特殊字符或 SS 插件参数时极易出错或丢字段。
5. **Android 工程与安全隐患**：
   - `VortexVpnService` 与 UI 同进程运行，Go/Xray 内存峰值或 native crash 会直接导致主进程崩溃。
   - `AndroidManifest.xml` 开启了 `allowBackup="true"` 与 `usesCleartextTraffic="true"`，Room 明文存储节点密码与 UUID，存在备份泄露风险。
   - `TlsCertPinHelper` 动态信任并 Pin 首次握手证书（无校验 TOFU），首次握手若遇中间人攻击会钉死恶意证书。
   - 路由排除未覆盖 `100.64.0.0/10`（运营商常见 CGNAT 网段），且不支持分应用代理。
   - `onStartCommand` 在系统重建服务（`intent == null`）时无恢复逻辑，直接返回 `START_STICKY` 成为空转服务。

---

## 三、VortexVPN vs Clash Verge（Rev）对比

| ① VortexVPN（liweiGe） | ② Clash Verge Rev（clash-verge-rev） |
| :--- | :--- |
| **定位**：单端 Android 轻量代理客户端原型（单提交早期版本） | **定位**：跨平台桌面全功能代理工作台（Win / macOS / Linux，生产级） |
| | |
| **技术栈**：Kotlin + Jetpack Compose + Room + DataStore | **技术栈**：Tauri 2 + Rust（18 个 Workspace Crates）+ React / MUI / Monaco |
| | |
| **代理内核**：Xray-core v26（`libv2ray.aar` 进程内 JNI 嵌入） | **代理内核**：Mihomo / Clash.Meta（独立 Sidecar 进程 + 系统服务提权模式） |
| | |
| **流量接管**：Android `VpnService` 原生 TUN fd 直传内核 | **流量接管**：系统代理 + 守护进程 + TUN 虚拟网卡 + 分流策略 |
| | |
| **订阅与配置**：URI / Base64 / 简版 Clash YAML；仅提取节点，丢弃规则与策略组 | **订阅与配置**：完整 Clash YAML 生态；支持 Merge、JS Script 覆写、Schema 校验与源码编辑 |
| | |
| **分流与测速**：仅全局 / 绕过局域网（无国内外分流）；单节点直连 + Google 204 测速 | **分流与测速**：完整规则引擎（GeoIP / GeoSite / 进程名 / Rule-Set）+ 自动测速/故障转移/负载均衡策略组 + 流媒体解锁检测 |
| | |
| **工程规模**：约 25 个 `.kt` 文件，缺 `.aar` 不可直接构建 | **工程规模**：多 Crate 分层、备份归档、限流、日志、自动更新，168k+ Stars |

---

## 四、第一性原理视角：优缺点拆解

从第一性原理出发，一个 **Android 代理 VPN 客户端** 的本质只有三个平面：

1. **数据面（Data Plane）**：通过 `VpnService` 获取 L3 IP 包（TUN fd），确保代理自身出站不回环，并以低开销完成 TCP/UDP/DNS 协议封装与转发。
2. **控制面（Control Plane）**：决定“哪些流量走哪条路”，保证分流规则、策略组、分应用隔离与 DNS 解析出口在地理和网络上严格一致。
3. **生命周期面（Lifecycle Plane）**：在 Android 严苛的移动环境下，对抗切网（Wi-Fi ↔ 蜂窝）、休眠（Doze）、内存回收（LMK）、权限撤销与配置热变更。

以此三平面透视 VortexVPN：

### 优点（做对了数据面的最小闭环）

- **数据路径短、无冗余桥接**：放弃传统 `tun2socks` 转发层，直接把 `VpnService` 的 TUN fd 交给 Xray-core 原生 TUN 处理，架构简洁、延迟与拷贝开销更低。
- **直击底层真实痛点**：没有停留在“调个 API”，而是针对 Android + Go 嵌入式内核的两个真实物理障碍（无 `/etc/resolv.conf`、Xray v26 证书校验机制）做了最小有效闭环。
- **单向数据流清晰**：Room + DataStore + `VpnRuntimeBus` 汇聚到单一 `VortexUiState`，代码结构干净，二次开发或学习成本极低。

### 缺点（控制面与生命周期面严重缺失）

- **控制面缺失（最核心短板）**：把“代理管理”退化成了“单节点拨号器”。没有国内外规则分流、没有分应用代理、没有故障转移策略组，导致用户无法控制流量边界。
- **生命周期面脆弱**：未拆独立 `:vpn` 进程、无 `ConnectivityManager` 网络切换监听与 `setUnderlyingNetworks`、无 `intent == null` 重建恢复、无配置变更热重连。移动端场景下极易出现“图标还在连，实际已断流”的假死体验。
- **构建可复现性与工程边界不足**：核心二进制 `.aar` 未纳入构建链（无 Maven/GitHub Release 自动拉取），手写解析器无法承载真实复杂机场订阅，安全默认值（`allowBackup`、TOFU Pin）不符合生产标准。

---

## 五、能否用 VortexVPN 连接 Google 全家桶？

### 结论

- **临时/测试连通：可以**（前提是自行补齐兼容 Xray-core v26 API 的 `libv2ray.aar` 并编译安装，且拥有干净、未送中的海外节点）。
- **长期主力使用 Google 全家桶：不推荐**。

### 逐项验证（基于源码实证）

| 场景 / 需求 | VortexVPN 现状 | 结论 |
| :--- | :--- | :--- |
| **Google Search / Gmail / YouTube / Play 基础连通** | 支持 VLESS/VMess/Trojan/SS/HY2，原生 TUN 支持 TCP/UDP（含 HTTP/3 QUIC），且强制将 53 端口 DNS 走代理防污染，连上后自动测 `google.com/generate_204` | **可用** |
| | | |
| **Gemini / Google Play 锁区 / YouTube Premium（防送中）** | **高风险**：无国内外分流（`RULE` 等同于 `BYPASS_LAN`）且无分应用代理，国内 App（微信/高德/国产系统服务等）会全部经同一海外节点出站，极易污染节点 IP 或造成账号地区判定漂移（送中） | **高风险** |
| | | |
| **FCM 消息推送与后台保活** | 同进程运行易被 LMK 杀后台；无 `ConnectivityManager` 切网监听与 `setUnderlyingNetworks`，Wi-Fi 与 5G 切换后长连接易静默假死；进程被系统重启时不会自动重连 | **不稳定** |
| | | |
| **开箱即用性** | 仓库缺失 `app/libs/libv2ray.aar` 且依赖特定 v26 JNI 签名，无法直接构建 APK | **当前不可直接编译** |

### 行动建议

- **若目的仅为稳定使用 Google 全家桶**：直接使用成熟开源的 Android 客户端（如 **FlClash**、**ClashMetaForAndroid** 或 **sing-box for Android**），配合国内外分流规则与分应用代理（只让 GMS/Play/Chrome/Gemini/YouTube 等走干净海外节点），才能避免 IP 污染和切网断流。
- **若目的是基于 VortexVPN 二开自用**：最低限度需先补齐 4 件事：① 明确 `libv2ray.aar` 来源并纳入自动化拉取；② 接入 `geosite:cn` / `geoip:cn` 规则分流与分应用代理（`addAllowedApplication` / `addDisallowedApplication`）；③ 将 `VortexVpnService` 拆至独立 `:vpn` 进程并补充切网重连；④ 关闭 `allowBackup`、引入标准 YAML 解析库。
