# 参与贡献 (Contributing to VortexVPN)

欢迎向 **VortexVPN** 提交 Issue、功能建议或 Pull Request！

## 开发流程

1. Fork 本仓库并从 `main` 分支创建特性或修复分支：
   ```bash
   git checkout -b feat/your-feature-name
   ```
2. 遵循 Kotlin 官方代码风格与 Jetpack Compose Material 3 设计规范。
3. 为新增的协议解析、配置生成或数据逻辑补充对应的单元测试（位于 `app/src/test/`）。
4. 提交前确保本地构建与单元测试全部通过：
   ```bash
   ./gradlew :app:testDebugUnitTest :app:assembleDebug
   ```

## 提交规范

推荐使用 Conventional Commits 风格：

- `feat:` 新增功能（如新协议解析、UI 特性）
- `fix:` Bug 修复（如 DNS/TLS 兼容性修复）
- `docs:` 文档与 README 更新
- `refactor:` 代码重构
- `test:` 单元测试补充
- `chore:` 构建脚本或 CI 配置维护

## 安全与隐私注意事项

- **切勿在代码、测试用例、Issue 或 PR 中提交任何个人真实订阅链接、Token、UUID 或服务器凭据**。
- **切勿向仓库提交大型二进制文件（如 `app/libs/*.aar`）或生产签名密钥（`.jks` / `.keystore`）**；`libv2ray.aar` 已通过 Gradle 依赖自动解析管理。
