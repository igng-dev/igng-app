# IGNG应用（igng-dev/igng-app）· 项目 Agent 规范

只写本仓库的领域边界、模块依赖规则、接口契约与仓库特有规范；通用 Git 纪律、worktree、冲突处理与授权语义见设备级规范 `~/.qoder/coder-rules/global-rules.md`。`CLAUDE.md` 仅作 `@AGENTS.md` 薄指针，改约定只改本文件，不要双写。

Collaboration: collaborative
Baseline: main
Default branch: main
Integration: pull-request
Release: cloud-workflow / unified-tag-only（经 `.github/workflows/release.yml` 在 GitHub Actions 云端使用分应用隔离 Secrets 并行完成全应用签名构建、指纹验签与 DEX 校验，全应用均通过后原子发布统一 GitHub Release；全仓统一版本真源位于根 `gradle.properties`，按 `v*.*.*` tag 或手动 `workflow_dispatch` 触发，不随 PR 合并自动发生）
Validation: 本地 `python3 scripts/delivery.py check`（含隐私、`git diff --cached --check` 与脚本检查），Android 编译、单测、R8 与设备测试按 `scripts/ci.py` 的计划交给 PR CI。详见 [交付手册](DELIVERY.md)。
Worktree: `~/dev/.wt/IGNG应用/<slug>`

## 项目范围与架构边界

- 本仓库是 IGNG 官方原生 Android 应用集合的 **Gradle Monorepo**（Kotlin + Jetpack Compose，根目录直接为 Gradle 工程入口，要求 JDK 21，最低支持 `minSdk = 26`，`compileSdk = targetSdk = 36`）。
- 仓库内包含多个独立可安装应用（各自保有独立 `applicationId` 与独立正式发布签名证书，统一继承根 `gradle.properties` 定义的全仓家族版本号）：
  - `:apps:bbs` — IGNG BBS 官方客户端，包名 `net.igng.bbs`，OAuth 客户端 `igng_bbs_android`，回调 `igngbbs://auth/callback`。
  - `:apps:mc` — IGNG MC 官方客户端，包名 `net.igng.mcstatus`，OAuth 客户端 `igng_mc_android`，回调 `igngmc://auth/callback`。
  - `:apps:ink` — IGNG Ink 官方客户端，包名 `net.igng.ink`，OAuth 客户端 `igng_ink_android`，回调 `igngink://auth/callback`。
- **严格的模块依赖红线（编译期强制）**：
  - `:core:*`（`model` / `designsystem` / `network` / `auth` / `data` / `markdown` / `updater`）**必须保持绝对领域无关**：禁止在 `:core:*` 中引入任何 `bbs`、`mc` 或 `ink` 的专有 DTO、路由、文案或业务枚举。
  - `:apps:bbs` 与 `:features:bbs:*` **严格只覆盖 BBS 社区领域，严禁依赖 `:features:mc:*` 或 `:features:ink:*`**，不得引入任何 `ink_*` 字段、接口或入口。
  - `:apps:mc` 与 `:features:mc:*` **严禁依赖 `:features:bbs:*` 或 `:features:ink:*`**。
  - `:apps:ink` 与 `:features:ink:*` **严格只覆盖 Ink 阅读领域，严禁依赖 `:features:bbs:*` 或 `:features:mc:*`**。
  - `:build-logic`、`gradle/libs.versions.toml` 与根 `gradle.properties` 为全仓唯一构建约定、依赖版本与统一应用版本真源，禁止在各模块重复硬编码 SDK 版本、第三方库版本号或 `versionCode` / `versionName`。
- 默认服务地址写在公开 Gradle 配置中；不得把测试地址、内网地址、本机个人路径、账号或凭据写进源码。

## Client API v1 契约与跨仓联动规则（强制）

- **唯一 API 网关原则**：所有应用统一通过 `IGNG站点`（同级仓库 `~/dev/IGNG/IGNG站点`）的一方 Client API v1（`https://www.igng.net/api/v1/**`）与官方 OAuth 2.1 PKCE 认证中心（`https://sso.igng.net/oauth/authorize`、`POST /api/oauth/token`）通信；禁止直接请求旧站内部 `/api/**` 接口（显式声明的 WebView 地图、浏览器外链跳转，以及 `:core:updater` 访问本公开仓库 GitHub Releases 更新源除外——更新源请求严格无认证、绝不附带 Bearer Token 或 `X-Device-Id`）。
- **认证与请求头契约**：
  - 所有 `/api/v1/**` 请求必须携带 `X-Client-Id`、`X-Client-Version`、`X-Device-Id` 与 `User-Agent`；所有 `/api/v1/**` `POST` 请求自动携带 `Idempotency-Key`；支持乐观锁的 `PATCH` 请求携带 `If-Match`。
  - Bearer 令牌仅注入受信的 IGNG 域名（`www.igng.net` / `sso.igng.net` 及对应配置域名）；`refresh_token` 单次使用且轮换，并发 401 刷新必须经由 `:core:network` 的 `SingleFlightTokenRefresher` 互斥锁，401 自动刷新仅针对 `isSessionAuthFailure`（会话失效），不误伤业务级 401。
  - 覆盖升级兼容性：`:core:auth` 的 `SecureSessionStore` 必须兼容各既有 App 线上已落盘的 `SharedPreferences` 文件名与 `AndroidKeyStore` 密钥别名，确保老用户覆盖升级后不丢登录态与 `device_id`。
- **契约先行与黄金样本同步**：
  - 新增或变更接口时，先在 `IGNG站点` 更新 `docs/internal-api-v1.md`、`contracts/client-api-v1.openapi.json` 及对应 `contracts/fixtures/<app>-v1/*.json`，再同步黄金样本至本仓库 `features/<app>/data/src/test/resources/fixtures/v1/` 并确保 `DtoDeserializationTest` 全绿。
  - 涉及跨仓接口变更的 PR 必须在正文附上对应的 `igng-dev/igng-sites` PR 链接与契约版本号。

## 隐私与安全（永不进入 Git / GitHub）

- `local.properties`、`.env` / `.env.*`（`.env.example` 除外）、本机个人绝对路径（`/Users/<user>/`、`/home/<user>/`、`C:\Users\<user>\`）与内网私网地址/SMB 共享路径
- 任何签名密钥、口令与凭据文件（`keystore.properties`、`release-signing.properties`、`signing/`、`keystore/`、`.jks`、`.keystore`、`.p12`、`.pfx`、`.pem`、`.key`、`.der`）
- 账号密码、会话令牌、API Key、SSH 私钥、Cookie、验证码、真实用户数据
- 构建产物、`artifacts/`、本地 APK / AAB 及含隐私的日志、截图、临时文件

扫描失败先清除敏感内容，不得绕过 hook 或强制添加忽略文件。Windows 原生隐私扫描可用 `scripts/check-privacy.ps1`。

## 交付与发布

- 本地 `python3 scripts/delivery.py plan` 预览验证范围。仅在排查特定问题时本地编译相关模块。CI 监控用 `delivery.py watch RUN_ID` 后台执行，成功只读摘要，失败按任务定位。
- 纯文档、纯升版运行快速检查。功能 PR 按应用编译和自动发现单测，按风险增加 R8、DEX、阅读器与创作中心设备回归。`full-ci` 强制全量，`build-apk` 请求调试 APK。main 仅在合并内容、基线及 PR 验证证明匹配时复用。
- 正式版统一版本码为 `major * 10000 + minor * 100 + patch`，大于 20302 且递增。可随功能 PR 或单独 PR 升版，合并不自动发版。
- 正式签名仅在云端执行。BBS、MC、Ink 三套签名配置必须齐备且隔离。单测覆盖、全量正式构建、独立指纹、包名、版本、DEX、校验和及更新清单均通过后统一发布。禁止覆盖历史标签或资产。
- 命令、失败重试、签名预演及收尾流程见 [交付手册](DELIVERY.md)。

## 权限与安全红线

- **严禁直接向 `main` 推送代码**（全部改动经 PR 合并）。
- **不得跳过测试或隐私检查**；不得将本地签名文件或构建产物入库。
- 涉及版本发布（打 tag / 触发正式 Release）或修改云端 Secrets 属于受控动作，仅在用户明确要求时执行。
