# IGNG iOS 原生应用

用标准 Xcode 26.6 打开 `ios/IGNG.xcodeproj`，选择 BBS、MC 或 Ink 共享 scheme 和 iPhone 或 iPad 模拟器即可运行。最低系统版本为 iOS 17.4。工程直接引用四个本地 Swift Package，无需生成工程或下载第三方依赖。

| Scheme | Bundle ID | OAuth 客户端 | 唯一回调 |
| --- | --- | --- | --- |
| BBS | `net.igng.bbs` | `igng_bbs_ios` | `net.igng.bbs://auth/callback` |
| MC | `net.igng.mcstatus` | `igng_mc_ios` | `net.igng.mcstatus://auth/callback` |
| Ink | `net.igng.ink` | `igng_ink_ios` | `net.igng.ink://auth/callback` |

`Apps/` 只放入口和图标。每个应用只链接 `Packages/Core` 与同名领域包。三款图标来自各自 Android 的 `ic_launcher_foreground_art.png`。每个 target 通过 `Config/Info.plist` 注入自己的客户端 ID 和 URL scheme。重签时应保留原 scheme，回调解析器直接读取注册值。

## 登录与使用

三款应用通过系统认证会话和 PKCE 登录，凭据保存在各应用的钥匙串中。站点网关和 SSO 需同时部署 Client API v1.36.0 的客户端登记。两端共享业务契约，iOS 使用上表中的独立标识和精确回调。三款应用通过系统浏览器会话复用登录状态，授权时由用户确认。

各栏位保留独立的导航栈。窗口宽度按 600、840、1200 点切换底栏、悬浮底栏、侧栏和展开导航，双栏还需满足内容宽度、高度和字体要求。切换账号会重建当前应用的页面，避免显示上一账号的内容。BBS 本机帖子草稿和 MC 工单草稿按账号分开保存，访客草稿仅在未登录时可见。

- BBS 支持浏览社区、查看专栏、编辑帖子和管理草稿。
- MC 提供服务器状态、地图、聊天、百科和玩家中心。
- Ink 提供书架、小说和漫画浏览、离线阅读与创作入口。

## 构建未签名 IPA

从仓库根执行。用 `bbs`、`mc` 或 `ink` 可只打包一款。省略参数默认构建全部。

```bash
export DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer
export BUILD_SCRATCH_ROOT="${BUILD_SCRATCH_ROOT:-$HOME/.build/igng-app/ios-native-p0/run-$(date -u +%Y%m%dT%H%M%SZ)-$$}"
ios/scripts/build-unsigned-ipa.sh all
```

`BUILD_SCRATCH_ROOT` 是每次运行独立的根目录；未设置时脚本会自动创建 `$HOME/.build/igng-app/ios-native-p0/run-<run-id>-<attempt>`。输出目录为该根目录下的 `ipa/`，并会先清空旧输出，防止复用上一次运行的产物。文件名为 `<app>-ios-v<ver>.ipa`，例如 `bbs-ios-v3.26.3.ipa`，统一小写且不加 `unsigned` 后缀。每个文件只包含一份 `Payload/<Scheme>.app`。脚本使用通用 iOS 设备 Release 构建，关闭签名，按 `Config/Version.xcconfig` 的 `MARKETING_VERSION` / `CURRENT_PROJECT_VERSION` 校验 `CFBundleShortVersionString` 与 `CFBundleVersion`，检查 arm64 架构，清除打包副本中的调试符号，并校验压缩包无重复条目、无符号链接、无嵌套 payload、无本地路径及无构建后签名。**安装前需由用户自行重签**。脚本无需团队或描述文件，不上传产物。

版本来自根 `gradle.properties`。例如版本码 32603 对应构建号 326.3.1，末段为同版本构建序号。调整版本或 Android 设计参数后运行 `python3 ios/scripts/sync-design.py` 并审阅生成的配置和 Swift 文件。脚本从 `IgngTheme.kt` 和 `IgngMotion.kt` 导出 Bento 2.0 明暗色、字号、字重、行高、圆角、描边、动效曲线与时长。间距与卡片按 `IgngComponents.kt` 手工映射，默认 1 dp 对应 1 pt。系统字体行高与中文基线仍需真机对照。

## 验证

以下命令使用本机已安装的 iOS 26.5 模拟器。可将设备名换为 `iPad (A16)`。四个包都支持在 macOS 上直接执行单测，运行时须保留仓库中的 Android v1 响应样例。模拟器包测试会渲染共享账号页及各应用管理页。托管测试会从三个实际应用的包内读取并验证最终配置。

```bash
scratch="${BUILD_SCRATCH_ROOT:-$HOME/.build/igng-app/ios-native-p0/verify-$$}"
mkdir -p "$scratch"
df -h "$scratch"
python3 ios/scripts/sync-design.py --check
python3 ios/scripts/check-boundaries.py
for package in Core BBS MC Ink; do
  swift test --package-path "ios/Packages/$package" --scratch-path "$scratch/$package" -j 4 || exit 1
  (cd "ios/Packages/$package" && xcodebuild -scheme "IGNG$package" -derivedDataPath "$scratch/Sim" \
    -destination 'platform=iOS Simulator,name=iPhone 17' -parallel-testing-enabled NO -jobs 4 test) || exit 1
done
for app in BBS MC Ink; do
  xcodebuild -project ios/IGNG.xcodeproj -scheme "$app" -derivedDataPath "$scratch/Sim" \
    -destination 'platform=iOS Simulator,name=iPhone 17' -jobs 4 test || exit 1
done
```

PR 与发布由 `.github/workflows/ios.yml`（只读 `workflow_call`）执行：默认使用 GitHub 托管 `macos-26`，先探测 Xcode、SDK、模拟器运行时和可用目标，再按 scheme 串行运行测试、构建并校验未签名 IPA。自托管回退默认关闭，必须同时满足 `vars.IOS_FALLBACK_ENABLED == 'true'`、受信任来源（绝不包括 PR）以及 `vars.FORCE_SELF_HOSTED_IOS` 条件。
