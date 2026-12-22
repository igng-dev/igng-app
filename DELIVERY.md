# Android 交付手册

在仓库根目录使用 Python 3.10+、Git、Bash 和已登录的 GitHub CLI。Windows 可用 Git Bash。Android 编译默认交给 Actions。

## 日常开发

1. 更新远端引用，在任务分支运行 `python3 scripts/delivery.py plan`。预览包含与本地 `origin/main` 共同基线相比的提交、工作区和未跟踪文件。最终 CI 使用 PR 的实际合并树和标签。
2. 只暂存相关文件，执行 `python3 scripts/delivery.py check`。本地检查暂存隐私、空白、脚本语法、Python 测试、版本与领域隔离。工作区需与暂存内容一致。变基后重验。
3. 提交后用 `python3 scripts/delivery.py pr --summary "目的与改动" --risk "风险与未完成项"` 推送并创建草稿。可传 `--title`。如基线已前进，先集成再运行。更新已有 PR 时只推送当前任务分支。
4. 用 `python3 scripts/delivery.py watch RUN_ID` 后台等待。只在结束时输出一份 JSON，包含提交、耗时、结论和失败任务链接。失败返回非零。仅在需要时查看具体失败步骤。
5. PR 通过并完成人工 review 后 Squash Merge。`python3 scripts/delivery.py finish PR_NUMBER` 核对合并提交已在主线。加 `--cleanup` 可对匹配的干净任务工作区执行 `wt done`。

## CI 执行规则

每次先运行 `bash scripts/check-fast.sh --all`。普通 PR 的计划见 Actions 的 Summary。

| 输入 | Android 验证 |
|---|---|
| Markdown、仅修改两个合法且递增的版本字段 | 无。升版还要超过已发布稳定版 |
| 仅 `ios/**` 或 `.github/workflows/ios.yml` | Android 不运行；`ios.yml` 在托管 `macos-26` 验证受影响 scheme（Core、工程、配置、脚本或未知 iOS 输入为全部三个）。跨平台共享主题/动效（`IgngTheme.kt`、`IgngMotion.kt`）与 `gradle.properties` 同时触发两端 |
| 应用功能与升版一起提交 | 按功能范围，忽略纯版本值差异 |
| 应用或功能模块 | 应用 Debug 编译，同领域所有存在 test/testDebug 源集的模块单测 |
| Core | Core 单测和三个应用的编译与单测 |
| 数据模型、序列化、反射、Manifest、混淆与变体相关变更 | 追加受影响应用的未签名 Release、R8、包名、版本及 DEX 验证 |
| 构建系统、工作流、公共脚本、其他未知路径 | 全量验证 |
| Ink 创作中心或其依赖 | 追加创作中心设备测试 |
| Ink 阅读器或其依赖 | 追加翻页、跨章和双侧系统返回冒烟。手势、章节、导航、设备用例等高风险变更运行完整回归 |

- `full-ci` 标签可扩大至全量，`build-apk` 标签按需生成调试包，保留 3 天。仓库可在首次使用时建立同名标签。Actions 手动运行 CI 可选择 `full` 或 `devices`，全量模式下可勾选 `apk`。每周日北京时间 03:17 执行两套完整设备回归。
- 调度逻辑集中在 `scripts/ci.py`。新增模块需在 settings 中登记，新增设备套件需更新依赖判定、执行脚本与测试。路径和源码规则不能识别所有反射用法，有疑问加 `full-ci`。
- PR 的 `verified` 任务记录基线、合并树和实际测试范围。main 只在单父提交、推送前基线、已合并 PR、PR head、成功 CI 和证明全部匹配时省去 Android 工作。取证失败回退全量。手动 CI 可随时强制重验。
- `ci_gate` 是稳定必需检查，使用 `always()` 核对计划内全部任务结果并拒绝失败、取消与意外跳过。仅修改无关标签不会取消进行中的运行。iOS 另有版本化证明标记（树、scheme、测试、SDK/工具链与检查策略摘要）和独立 `ios_gate`；PR 中仅构建 IPA 从不视为测试证据。
- 跨平台输入和 iOS 变更在 `detect` 先执行 `python3 ios/scripts/sync-design.py --check`（早于仅版本字段剥离），生成文件必须由源 PR 同步。设备测试脚本为 SDK 安装、AVD 创建、启动、安装和各套件记录耗时，并与测试 APK 组装并行预热模拟器。
- 自托管 macOS 回退默认关闭：只有 `IOS_FALLBACK_ENABLED == 'true'` 且来源受信任（main、schedule、从 main 可达的稳定 tag；绝不包括 PR）才可能启用；强制回退需要额外 `FORCE_SELF_HOSTED_IOS == 'true'` 且回退不可用时立即失败。未修改组织 runner 组可见性或标签。
- 首次 CI 出现明确的下载故障时，`watch RUN_ID --retry-infra` 只重跑失败任务及其依赖后续任务，最多一次。断言、崩溃、校验异常、未知失败及 Release 不自动重跑。人工定位后可用 `gh run rerun RUN_ID --failed`。签名中间产物只保留一天，已失效或输入变化时重新验证完整构建。

## 已获授权的发版

- 在最后一个功能 PR 内或独立升版 PR 中使用 `python3 scripts/delivery.py version patch`，也可用 `minor`、`major` 或指定稳定版本。命令只修改根 `gradle.properties`。正式版沿用 `major * 10000 + minor * 100 + patch`，minor 和 patch 小于 100，版本码大于 20302。
- PR 合并不会自动发布。明确获准发布时运行 `python3 scripts/delivery.py release vX.Y.Z`。它从远端 main 读取版本，锁定该提交后手动触发云端工作流。也可在已合并提交推送对应标签，两条路径选一条。不要移动已有标签或覆盖资产。
- 仅在变更签名配置、发布流程或排查签名问题时使用 `--dry-run`。预演会实际签名并暂存产物，跳过创建 Release。需要分支预演时在 Actions 指定已审查的仓库内分支并勾选 `dry_run`。
- 准备阶段检查 BBS、MC、INK 各自的 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD`、`ANDROID_SIGNING_CERT_SHA256` 是否齐备。实际名称使用应用大写前缀和下划线。构建仅注入当前应用配置，不在本地存放正式密钥。
- 三应用始终全量签名构建，单测只复用同一树、同一基线且已验证的范围，缺失范围由一个并行任务补齐。签名任务禁用配置缓存。发布前检查证书指纹、包名、版本、DEX、三个 APK 和元数据的提交与摘要，并交叉核对清单。仅全部通过后创建统一 Release。
- 稳定版默认组合发布（`release_mode=auto`）：3 个签名 APK + 3 个未签名 IPA + `SHA256SUMS.txt`（6 条有序校验）+ 保持原字段的 `update-manifest.json`。预发布保持 Android-only，显式组合预发布会在 `prepare` 被拒绝；可用 `release_mode=android` 临时恢复 Android-only。`dry_run` 仍执行完整下载、汇总、校验和说明生成，仅跳过创建 Release。发布任务使用显式只读 Gradle 缓存（`cache-read-only: true`，签名构建继续 `--no-configuration-cache`），可通过 `gradle_cache=false` 关闭。
- iOS 发布优先复用同一提交、同一合并树、同一检查策略且覆盖三 scheme 双设备家族的成功 PR 证明（`package`）；证明缺失或不完整时自动改为 `regression` 重新运行测试并构建。发布收集任务只下载 Gate 选中的 iOS 产物与三个 Android 产物，在 Linux 上重新计算大小和摘要并拒绝缺失、额外、重复或元数据不一致的二进制。
- 用 `python3 scripts/delivery.py verify vX.Y.Z` 下载发布资产，对照标签核对版本、提交、包名、大小和两份 SHA-256 记录，自动清理临时文件。证书与预期指纹的比对由云端签名任务完成。

## 观察和回退

上线后按两周窗口比较普通 PR、升版 PR 和发布的运行中位数、失败及重跑率、各任务累计秒数和缓存命中。区分等待时长与并行任务总时长。设备测试失败保留三天诊断文件。发现遗漏用 `full-ci` 或手动全量验证，修正规则并补回归用例。需要整体回退时通过 PR 撤销流程改动，保留既有标签及发布资产。
