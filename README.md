# VortexVPN

<p align="center">
  <strong>现代化 Android VPN 客户端 · 基于 Jetpack Compose 与 Xray-core 原生 TUN 引擎</strong>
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

**VortexVPN** 是一款使用 **Kotlin + Jetpack Compose + Material 3** 构建的开源 Android VPN 客户端，底层集成官方 [AndroidLibXrayLite](https://github.com/2dust/AndroidLibXrayLite)（Xray-core `v26.12.22`）原生 TUN 转发引擎。支持通过 URL 链接订阅多协议代理节点、真实端到端代理测速、自动证书指纹固定（`pinnedPeerCertSha256`）与实时流量遥测。

---

## 核心特性

- **多格式订阅解析**：支持 HTTP/HTTPS 订阅链接拉取与一键更新，自动识别并解析 **Base64 订阅**、**明文 URI 列表** 以及 **Clash / Mihomo YAML** 订阅格式。
- **主流代理协议全覆盖**：
  - `VLESS`（支持 `xtls-rprx-vision`、TLS、REALITY、`ws` / `grpc` / `httpupgrade` / `xhttp`）
  - `Trojan`（TLS / SNI / `skip-cert-verify`）
  - `VMess`
  - `Shadowsocks`
  - `Hysteria2`
  - `SOCKS5` / `HTTP`
- **真实 Xray-core 原生 TUN 代理**：通过 Android `VpnService` 创建系统 TUN 虚拟网卡，并将文件描述符（`fd`）直接交由 Xray-core 原生 TUN inbound 处理，自动排除应用自身防环路，确保全设备 TCP/UDP/DNS 流量真实加密转发。
- **Android 原生 DNS 预解析 + Xray v26 证书指纹适配**：
  - 连接与测速前先通过 Android 系统 DNS 预解析节点域名，避免 Go 运行时在 Android 沙盒下缺少 `/etc/resolv.conf` 导致的域名超时问题，同时完整保留节点原始 SNI 伪装域名。
  - 针对 Xray-core v26 移除 `allowInsecure` 的变更，自动握手获取对端证书 SHA-256 指纹并注入 `pinnedPeerCertSha256`。
- **端到端代理延迟测速与连通性验证**：内置基于 Xray-core `measureOutboundDelay` 的并发代理测速（目标 `generate_204`），并支持连接后一键验证外网/Google 真实代理连通性。
- **优雅的深色霓虹 UI 与实时监控**：采用 Material 3 设计体系，内置动态 Canvas 连接状态球、实时上/下行速率折线图、路由分流模式（绕过局域网 / 规则 / 全局）、自定义 DNS 与 MTU 设置，以及实时运行诊断日志面板。

---

## 项目架构

项目遵循 **MVVM + Clean 分层架构**，数据层采用 Room + Preferences DataStore，VPN 核心通过独立前台 `VpnService` 管理：

```text
app/src/main/java/com/example/
├── MainActivity.kt                  # 入口与 Edge-to-Edge 自适应导航（BottomBar / NavigationRail）
├── VortexApp.kt                     # Application 容器与依赖初始化
├── data/
│   ├── local/                       # Room 数据库（订阅/节点表）与 DataStore 偏好设置
│   ├── model/                       # 协议枚举、路由模式、运行状态与日志模型
│   ├── network/                     # SubscriptionFetcher、ProxyUriParser、LatencyTester
│   └── repository/                  # VortexRepository 单一数据源聚合
├── vpn/
│   ├── VortexVpnService.kt          # Android VpnService + Xray-core TUN 生命周期与流量遥测
│   ├── XrayConfigBuilder.kt         # Xray-core v26 扁平化配置生成器
│   ├── ServerAddressResolver.kt     # Android 原生 DNS 域名预解析与缓存
│   ├── TlsCertPinHelper.kt          # 对端 TLS/QUIC 证书 SHA-256 指纹动态获取与缓存
│   └── VpnRuntimeBus.kt             # Service 与 UI 间的实时状态/日志事件总线
└── ui/
    ├── screens/                     # 连接首页、节点列表、订阅管理、高级设置与日志页
    ├── components/                  # ConnectOrbCanvas、SpeedSparklineCanvas 等通用组件
    ├── viewmodel/                   # VortexViewModel（StateFlow 响应式状态管理）
    └── theme/                       # Color / Type / Theme（内置 Space Grotesk & JetBrains Mono）
```

---

## 技术栈

| 模块 | 技术选型 |
| :--- | :--- |
| 开发语言 | Kotlin |
| UI 框架 | Jetpack Compose + Material 3（支持自适应宽屏布局） |
| 代理核心 | Xray-core `v26.12.22`（通过 Gradle Ivy 自动解析官方 `libv2ray.aar`） |
| 本地存储 | Room Database + Jetpack Preferences DataStore |
| 网络与异步 | OkHttp + Kotlin Coroutines & Flow |
| 测试框架 | JUnit 4 + Kotlin Coroutines Test + Robolectric |

---

## 快速开始与本地构建

### 环境要求

- **JDK**: 17+（Gradle 兼容 Java 11 字节码目标）
- **Android Studio**: Ladybug 或更新版本（支持 AGP 9.x / Compile SDK 37）
- **目标设备**: Android 7.0+ (`minSdk = 24`)

### 构建步骤

1. **克隆仓库**

   ```bash
   git clone https://github.com/liweiGe/VortexVPN.git
   cd VortexVPN
   ```

2. **准备 Debug 签名密钥**（仓库不提交二进制 keystore，仅提供模板或使用本地调试密钥）

   ```bash
   if [ ! -f debug.keystore ] && [ -f debug.keystore.base64 ]; then
     base64 -d debug.keystore.base64 > debug.keystore
   fi
   ```

3. **构建 Debug APK**

   > `libv2ray.aar` 已在 `settings.gradle.kts` 中配置为 Gradle 自动从 [2dust/AndroidLibXrayLite Releases](https://github.com/2dust/AndroidLibXrayLite/releases) 拉取并缓存，**无需手动下载或通过 Git LFS 提交大型二进制文件**。

   ```bash
   ./gradlew :app:assembleDebug
   ```

   编译产物位于 `app/build/outputs/apk/debug/`。

4. **运行单元测试**

   ```bash
   ./gradlew :app:testDebugUnitTest
   ```

---

## 使用说明

1. 打开应用进入 **「订阅」** 标签页，点击添加按钮输入你的订阅 URL 并更新节点。
2. 切换到 **「节点」** 标签页，点击 **「一键测速」** 测试所有节点的真实代理延迟，支持按延迟排序或一键筛选最低延迟节点。
3. 返回 **「连接」** 首页，点击核心连接按钮并授予系统 VPN 权限，即可建立全局或分流加密隧道，并可通过内建检测按钮验证代理连通性。
4. 如遇节点握手异常，可在 **「设置」→「实时运行日志」** 查看详细的 DNS 解析、证书指纹、Xray 引擎回调与测速诊断信息。

---

## 隐私与免责声明

- **本地优先与隐私保护**：所有订阅地址、节点凭据及连接设置均仅保存在设备本地数据库与偏好存储中，应用不包含任何第三方数据统计或节点上报逻辑。
- **合规使用声明**：本项目仅用于网络技术学习、软件工程研究及合法合规的隐私加密与网络调试场景。请严格遵守所在国家或地区的相关法律法规，切勿将本软件用于任何违法用途。

---

## 致谢与开源协议

- 代理核心由开源项目 [XTLS/Xray-core](https://github.com/XTLS/Xray-core) 与 [2dust/AndroidLibXrayLite](https://github.com/2dust/AndroidLibXrayLite) 驱动。
- 本项目基于 [MIT License](LICENSE) 开源，欢迎提交 Issue 与 Pull Request，详情请参考 [CONTRIBUTING.md](CONTRIBUTING.md)。
