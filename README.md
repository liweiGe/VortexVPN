# VortexVPN

<p align="center">
  <strong>生产级 Android VPN 客户端 · 基于 Jetpack Compose、独立 <code>:vpn</code> 守护进程与 Xray-core 原生 TUN 引擎</strong>
</p>

<p align="center">
  <a href="https://github.com/liweiGe/VortexVPN/actions/workflows/android-ci.yml">
    <img src="https://github.com/liweiGe/VortexVPN/actions/workflows/android-ci.yml/badge.svg" alt="Android CI" />
  </a>
  <img src="https://img.shields.io/badge/Platform-Android%207.0%2B%20(API%2024%2B)-3DDC84?logo=android&logoColor=white" alt="Android API 24+" />
  <img src="https://img.shields.io/badge/Kotlin-2.x%20%2B%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
  <img src="https://img.shields.io/badge/Core-Xray--core%20v26.12.22-0EA5E9" alt="Xray-core v26.12.22" />
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-F59E0B" alt="MIT License" />
  </a>
</p>

**VortexVPN** 是一款基于 **Kotlin + Jetpack Compose + Material 3** 构建的开源 Android 原生代理客户端，底层通过 Gradle 自动集成官方 [AndroidLibXrayLite](https://github.com/2dust/AndroidLibXrayLite)（Xray-core `v26.12.22`）原生 TUN 转发引擎。面向 **Google 全家桶（Search / Gmail / YouTube / Play / Gemini / FCM）长期日常稳定使用** 而设计，完整具备**国内外智能分流、分应用白名单防送中、独立 `:vpn` 进程隔离、Wi-Fi/5G 切网无感恢复、故障自动切换与配置热重载**能力。

---

## 核心特性

### 1. 国内外智能分流 & 防 DNS 污染（告别国内 App 绕路与送中）
- **真·智能分流（`RULE` 模式默认启用）**：
  - 内置高频国内直连域名表与 Google / AI 强制代理规则，开箱即用即可让微信、淘宝、支付宝、高德地图、B站、抖音等国内流量直连，Google / Gemini / YouTube / GitHub 等海外流量强制走代理。
  - 支持在设置中**一键下载/更新官方 Loyalsoldier `geosite.dat` + `geoip.dat` 完整规则库**，自动启用 `geosite:cn`、`geoip:cn`、`geosite:google`、`geosite:geolocation-!cn` 与 `IPIfNonMatch` 全量精准分流。
- **Split-Horizon 分离式 DNS**：通过 Xray `dns-out` 拦截设备 DNS 查询，国内域名走 `223.5.5.5` / `119.29.29.29` 直连解析，海外域名经代理走 `1.1.1.1` / `8.8.8.8` 防污染解析。
- **完整内网与运营商 CGNAT 绕过**：精确排除 RFC1918 私网、回环、链路本地、多播以及运营商常见 **`100.64.0.0/10` CGNAT** 网段。

### 2. 分应用代理 & Google 全家桶专属模式（防账号地区漂移）
- 支持 **全部应用** / **仅代理选中（白名单）** / **绕过选中（黑名单）** 三种分应用策略（基于 Play 合规 `<queries>` 声明，无需申请受限的 `QUERY_ALL_PACKAGES` 权限）。
- 内置 **「一键 Google 全家桶」** 预设（自动勾选设备已安装的 GMS、GSF、Google Play、Chrome、Google/Gemini、YouTube、Gmail、Maps、Drive、Photos、Translate 等核心包），国内 App 完全不进入 VPN TUN 接口，彻底避免海外节点 IP 被国内流量污染。
- 内置 **「绕过常见国内 App」** 预设与可搜索应用列表，支持自定义微调。

### 3. 移动端高可用生命周期架构（抗切网假死、抗息屏断流、抗杀后台）
- **独立 `:vpn` 守护进程隔离**：`VortexVpnService` 运行在独立 `android:process=":vpn"` 进程，与 UI 进程通过包内私有 IPC 桥接同步实时速率、状态与日志；防止 Go/Xray 内存峰值影响主界面，同时避免在 `:vpn` 进程中争抢 Room/DataStore 锁。
- **Wi-Fi ↔ 5G 切网无感恢复**：内置 `ConnectivityManager.NetworkCallback`，实时调用 `setUnderlyingNetworks()` 重新绑定物理网卡、清空旧 DNS 缓存，并在切网后自动探测隧道连通性；若旧连接半开失效则自动重建 Xray 隧道。
- **自动故障转移（Auto-Failover）**：Google 连通性检测失败时，自动按测速排序切换至下一个健康备用节点并同步 UI 状态。
- **配置实时热重载 & LMK 重建恢复**：运行中修改分流模式、DNS、MTU、IPv6 或分应用列表会自动触发隧道热重载；系统回收重建服务（`intent == null`）时在校验系统 VPN 授权后可依据原子快照自动恢复隧道。
- **下拉状态栏快捷开关磁贴（`VortexTileService`）**：支持 Android 原生 Quick Settings 磁贴，无需解锁打开 App 即可一键启停上次选中的代理节点，并实时同步活动节点名。

### 4. 标准 YAML/多协议订阅解析 & Xray v26 深度适配
- **标准 SnakeYAML 解析引擎**：引入 `SnakeYAML SafeConstructor`，完整支持复杂 Clash / Mihomo YAML（多行嵌套 `ws-opts` / `grpc-opts` / `reality-opts` / `h2-opts`、YAML 锚点 `&anchor` 与合并键 `<<:`）、Base64 URI 列表、明文 URI 及 VMess JSON；自动过滤 Xray 不支持的协议（如 `ssr`/`snell`/`tuic`）并在日志中汇总跳过数量。
- **主流代理协议全支持**：`VLESS`（`xtls-rprx-vision` / TLS / REALITY / `ws` / `grpc` / `httpupgrade` / `xhttp`）、`Trojan`、`VMess`、`Shadowsocks`、`Hysteria2`、`SOCKS5`、`HTTP`。
- **Android 底层适配与安全加固**：
  - 前置 Android 系统 DNS 解析（`ServerAddressResolver`），规避 Go 运行时在 Android 无 `/etc/resolv.conf` 导致的域名测速/连接超时问题，同时完整保留 SNI 伪装域名。
  - 自动适配 Xray-core v26 移除 `allowInsecure` 的变更，对 `skip-cert-verify` 节点获取对端证书 SHA-256 指纹注入 `pinnedPeerCertSha256`，支持 24 小时 TTL 自动过期、握手失败/订阅刷新时自动失效重抓以及手动清空缓存。
  - 关闭 `android:allowBackup="false"` 与全局明文流量（`usesCleartextTraffic="false"` + `network_security_config.xml`），防止本地节点凭据泄露。

---

## 项目架构

```text
app/src/main/java/com/example/
├── MainActivity.kt                  # Edge-to-Edge 自适应主壳（BottomBar / NavigationRail）
├── VortexApp.kt                     # 进程感知初始化（UI 进程注册 IPC；:vpn 进程零冗余加载）
├── data/
│   ├── local/                       # Room 数据库（订阅/节点表）与 DataStore 偏好设置
│   ├── model/                       # 协议枚举、分流/分应用模式、Geo 状态与运行模型
│   ├── network/                     # SubscriptionFetcher、SnakeYAML ProxyUriParser、LatencyTester
│   └── repository/                  # VortexRepository 单一数据源聚合
├── vpn/
│   ├── VortexVpnService.kt          # 独立 :vpn 进程 VpnService + Xray TUN + 切网恢复 + 故障转移
│   ├── VortexTileService.kt         # 下拉状态栏快捷开关磁贴（Quick Settings Tile）
│   ├── XrayConfigBuilder.kt         # Xray-core v26 配置生成器（智能分流 / 分离 DNS / CGNAT 绕过）
│   ├── GeoAssetManager.kt           # Loyalsoldier geosite.dat / geoip.dat 在线更新与离线释放管理
│   ├── InstalledAppProvider.kt      # Play 合规分应用查询与 Google 全家桶 / 国内 App 预设
│   ├── VpnServiceSnapshotStore.kt   # 跨进程原子 JSON 配置快照（支持热重载与 LMK 恢复）
│   ├── VpnIpcBridge.kt              # 主进程与 :vpn 进程间的包内私有 IPC 状态/日志桥
│   ├── ServerAddressResolver.kt     # Android 原生 DNS 域名预解析与缓存
│   ├── TlsCertPinHelper.kt          # 对端 TLS/QUIC 证书 SHA-256 指纹抓取与缓存
│   └── VpnRuntimeBus.kt             # UI 侧响应式运行状态与诊断日志总线
└── ui/
    ├── screens/                     # 连接首页、节点列表、订阅管理、高级设置与诊断日志页
    ├── components/                  # ConnectOrbCanvas、SpeedSparklineCanvas、PerAppProxyDialog
    ├── viewmodel/                   # VortexViewModel（StateFlow + 自动热重载调度）
    └── theme/                       # Material 3 主题与内置字体（Space Grotesk / JetBrains Mono）
```

---

## 技术栈

| 模块 | 技术选型 |
| :--- | :--- |
| 开发语言 | Kotlin |
| UI 框架 | Jetpack Compose + Material 3（手机 / 平板自适应布局） |
| 代理核心 | Xray-core `v26.12.22`（Gradle Ivy 自动从官方 Release 拉取缓存 `libv2ray.aar`） |
| 订阅解析 | SnakeYAML 2.2 (`SafeConstructor`) + 多格式 URI / Base64 解析器 |
| 分流规则 | 内置 CN/Google 规则 + 可一键更新 `Loyalsoldier/v2ray-rules-dat` (`geosite.dat` / `geoip.dat`) |
| 本地存储 | Room Database + Jetpack Preferences DataStore + 跨进程原子 JSON 快照 |
| 网络与测试 | OkHttp + Kotlin Coroutines & Flow + JUnit 4 + Robolectric |

---

## 快速开始与本地构建

### 环境要求

- **JDK**: 17+（编译字节码目标 Java 11）
- **Android Studio**: Ladybug 或更新版本（支持 AGP 9.x / Compile SDK 37）
- **目标设备**: Android 7.0+ (`minSdk = 24`)

### 构建步骤

1. **克隆仓库**

   ```bash
   git clone https://github.com/liweiGe/VortexVPN.git
   cd VortexVPN
   ```

2. **准备 Debug 签名密钥**

   ```bash
   if [ ! -f debug.keystore ] && [ -f debug.keystore.base64 ]; then
     base64 -d debug.keystore.base64 > debug.keystore
   fi
   ```

3. **构建 Debug APK**

   > `libv2ray.aar` 已通过 `settings.gradle.kts` 中的 Gradle Scoped Ivy 仓库自动从 [2dust/AndroidLibXrayLite Releases](https://github.com/2dust/AndroidLibXrayLite/releases) 拉取并缓存，**开箱即可直接构建，无需手动下载 `.aar` 或配置 Git LFS**。

   ```bash
   ./gradlew :app:assembleDebug
   ```

4. **运行单元测试**

   ```bash
   ./gradlew :app:testDebugUnitTest
   ```

5. **自动打包并发布 GitHub Release**

   仓库已内置 `.github/workflows/release.yml` 自动发版工作流，支持以下任一方式自动编译签名 `Release APK` 并创建新的 GitHub Release：
   - **方式 A（网页一键触发）**：进入 GitHub 仓库 **Actions → Release APK → Run workflow**，输入版本号（如 `v1.0.0`）点击运行。
   - **方式 B（推送 Tag）**：
     ```bash
     git tag v1.0.0
     git push origin v1.0.0
     ```
   - 如需长期使用固定正式签名覆盖安装，可在 GitHub 仓库 **Settings → Secrets and variables → Actions** 中配置 `KEYSTORE_BASE64`、`STORE_PASSWORD`、`KEY_PASSWORD`（密钥别名 `upload`）；未配置时工作流会自动生成临时签名密钥完成打包。

---

## 推荐配置（Google 全家桶无忧指南）

1. 在 **「订阅」** 页导入你的 HTTPS 订阅链接并同步节点。
2. 在 **「节点」** 页点击 **「一键测速」**，按延迟排序选择延迟低且地区干净的海外节点（如新加坡/日本/美国）。
3. 进入 **「设置」**：
   - 点击 **「一键下载完整 Geo 分流库」**（安装 `geosite.dat` 与 `geoip.dat`）。
   - 点击 **「一键 Google 专属」**（启用白名单分应用代理，仅让 Google 全家桶走海外节点，彻底隔离国内 App），或选择 **「智能分流」+「绕过国内 App」**。
   - 保持 **「切网自动无感恢复」** 与 **「故障自动切换备用节点」** 开启。
4. 回到 **「连接」** 页点击启动，连接成功后自动通过 `google.com/generate_204` 验证代理可用性。

---

## 隐私与免责声明

- **本地优先与安全加固**：应用已禁用系统备份（`allowBackup="false"`）与默认明文 HTTP 流量，所有订阅与节点凭据仅保存在设备私有目录，无任何第三方遥测上报。
- **合规使用声明**：本项目仅用于网络技术学习、软件工程研究及合法合规的隐私加密与网络调试场景。请严格遵守所在国家或地区的相关法律法规。

---

## 致谢与开源协议

- 代理核心由 [XTLS/Xray-core](https://github.com/XTLS/Xray-core) 与 [2dust/AndroidLibXrayLite](https://github.com/2dust/AndroidLibXrayLite) 驱动；Geo 规则库来源 [Loyalsoldier/v2ray-rules-dat](https://github.com/Loyalsoldier/v2ray-rules-dat)。
- 本项目基于 [MIT License](LICENSE) 开源，欢迎提交 Issue 与 Pull Request，详情请见 [CONTRIBUTING.md](CONTRIBUTING.md)。
