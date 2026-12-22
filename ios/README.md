# IGNG iOS 原生应用

用标准 Xcode 26.6 打开 `ios/IGNG.xcodeproj`，选择 BBS、MC 或 Ink 共享 scheme 和 iPhone 或 iPad 模拟器即可运行。最低系统版本为 iOS 17.4。工程直接引用四个本地 Swift Package，无需生成工程或下载第三方依赖。

| Scheme | Bundle ID | 拟注册的 OAuth 客户端 | 唯一回调 |
| --- | --- | --- | --- |
| BBS | `net.igng.bbs` | `igng_bbs_ios` | `net.igng.bbs://auth/callback` |
| MC | `net.igng.mcstatus` | `igng_mc_ios` | `net.igng.mcstatus://auth/callback` |
| Ink | `net.igng.ink` | `igng_ink_ios` | `net.igng.ink://auth/callback` |

`Apps/` 只放入口和图标。每个应用只链接 `Packages/Core` 与同名领域包。三款图标来自各自 Android 的 `ic_launcher_foreground_art.png`。每个 target 通过 `Config/Info.plist` 注入自己的客户端 ID 和 URL scheme。重签时应保留原 scheme，回调解析器直接读取注册值。

## P0 体验路径

- 四个栏位分别保留导航栈。「我的」可切换主题、动效和触感。系统减少动态效果优先。
- 「我的 → 模拟登录 → 开始验证 → 模拟返回」在当前窗口检查一次性 state 和五分钟有效期。取消或成功后原请求失效。外部 URL 通过同一个处理器，不能直接建立登录态。
- BBS「创作 → 写帖子」用隔离的本地网页测试中文输入和选图插入。退出即清空。MC「游玩」可拖动查看示例曲线、缩放离线示例地图。Ink「书架 → 开始阅读」用 UIKit 验证两章四页的卷页，减少动效时切换为滑动。
- 当前使用本地示例。P1 需要站点注册三组客户端及精确回调，接入系统认证会话、PKCE、Keychain、设备管理、v1 接口、缓存和真实浏览路径。完整编辑器、实时地图、Metal 卷页与真机验收仍需后续工作。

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

以下命令使用本机已安装的 iOS 26.5 模拟器。可将设备名换为 `iPad (A16)`。Core 也支持在 macOS 上直接执行单测。托管测试会从三个实际应用的包内读取并验证最终配置。

```bash
scratch="${BUILD_SCRATCH_ROOT:-$HOME/.build/igng-app/ios-native-p0/verify-$$}"
mkdir -p "$scratch"
df -h "$scratch"
python3 ios/scripts/sync-design.py --check
python3 ios/scripts/check-boundaries.py
swift test --package-path ios/Packages/Core --scratch-path "$scratch/Core" -j 4
for app in BBS MC Ink; do
  xcodebuild -project ios/IGNG.xcodeproj -scheme "$app" -derivedDataPath "$scratch/Sim" \
    -destination 'platform=iOS Simulator,name=iPhone 17' -jobs 4 test || exit 1
done
```

PR 与发布由 `.github/workflows/ios.yml`（只读 `workflow_call`）执行：默认使用 GitHub 托管 `macos-26`，先探测 Xcode、SDK、模拟器运行时和可用目标，再按 scheme 串行运行测试、构建并校验未签名 IPA。自托管回退默认关闭，必须同时满足 `vars.IOS_FALLBACK_ENABLED == 'true'`、受信任来源（绝不包括 PR）以及 `vars.FORCE_SELF_HOSTED_IOS` 条件。
