# Launcher Mobile 开发者工具与发版手册

版本负责人从 dev 建立当期版本分支，成员从该分支拉取代码。自测完成，提第一个 PR 到 `dev`。团队在合并后的提交上复测，负责人同意后才提第二个 PR 到 `main`，将链接发到群里。**Owner 可以直接合并发版 PR。其他协作者必须先获得 Owner 对最新提交的 Approve。**

[版本清单](release.json) · [PR 模板](../.github/pull_request_template.md) · [持续集成](../.github/workflows/mobile-ci.yml) · [发版任务](../.github/workflows/mobile-release.yml) · [交接记录](../docs/handoff.md)

> [!IMPORTANT] 首次接入
> 仓库已完成 Android 43 和 iOS 10 的首次对齐。新成员先按第 2 节准备环境，再按第 1 节加入当期分支。第 6 节供负责人重建发布环境时查阅。

## 1. 分支、权限和版本

### 加入当前版本

以远端 dev 的根 README「参与开发」为准。以下命令在仓库根目录执行，示例为首次加入 Preview 44。已有同名本地分支时直接切换，保留未提交的工作。

```bash
git fetch origin --prune
git switch --track origin/dev-0.1.0-preview.44
sh dev-tools/install-hooks.sh
git switch -c feat/course-filter
```

向当期版本分支提 PR。版本负责人在下一轮开始时从最新 dev 建分支，并同步根 README 的当前分支行、示例和本手册。开发版本取分支名去掉 dev- 前缀后的部分。开发期保留已发布的包号和链接，确定发布范围后再同步版本清单。

```mermaid 一个版本经过两次评审
flowchart TD
    A[从 dev 拉版本分支] --> B[开发、自测和 CI]
    B --> C[版本 PR 合入 dev]
    C --> D[复测集成提交，取得负责人同意]
    D --> E[创建 dev 到 main 的 PR，发到群里]
    E --> F[负责人核对 SHA 并合并]
    F --> G[构建、签名、校验、切换和发布记录]
```

> [!ASIDE] GitHub 的术语
> GitLab 的 MR 在 GitHub 叫 [Pull Request](https://docs.github.com/en/pull-requests/reference/pull-requests)。提 PR 时先看 base，箭头右边是目标分支。

| 分支 | 来源与去向 | 允许的操作 |
| --- | --- | --- |
| `main` | 应用发版仅接收同仓 `dev` | 协作者须通过检查并获 Owner 批准，使用 Create a merge commit。Owner 豁免审批 |
| `dev` | 有写权限可直推或走 PR | 集成和复测。提发版 PR 后冻结，保留长期分支 |
| `dev-0.1.0-preview.44` | 从 `dev` 拉出，合回 `dev` | 只发 Android 44 |
| `dev-ios-0.1.0-preview.11` | 同上 | 只发 iOS 11 |
| `dev-0.1.0-preview.44-ios.11` | 同上 | 同时发 Android 44 和 iOS 11 |

有了 `dev`，Git 无法再创建 `dev/0.1.0-preview.44`，因此版本分支使用短横线。多人可从当期版本分支切出 `feat/名字-功能`、`fix/名字-问题`，通过 PR 合回该版本分支，交给版本负责人统一提集成 PR。有写权限的成员也可直接推送 dev。仅在进入 main 时核对实际发版范围。

Android versionCode 和 iOS CFBundleVersion 分开递增，允许跳过废弃的本地候选号。`release.json` 记录两个平台的最终状态。相对 `main` 哪端增加就发哪端，不能降低另一端。当前仅支持 `0.1.0-preview.N`，更改市场版本前需同步评审客户端、更新清单、服务端和兼容性。

> [!WARN] 合并和上线之间有时间差
> 构建过程中 `main` 指向待上线的合并提交。线上版本以两端清单和最近一次成功的 GitHub 预发布记录为准。发布失败时先冻结下一轮，按第 7 节恢复。

## 2. 新电脑和首次开发

每位成员使用自己的 GitHub 账号、SSH 密钥和仓库级提交身份。只做公开开发无需团队私库、生产签名、服务器或校园账号。公开构建只需克隆移动端仓库。

```bash
git clone git@github.com:haiziyao/XJTU-Launcher-Mobile.git
cd XJTU-Launcher-Mobile
git config --local user.name "你的 GitHub 用户名"
git config --local user.email "你本人验证过的邮箱"
git switch dev
git status -sb
```

移动端通过 crates.io 使用 `xjtu-login-core 0.3.1`、`xjtu-charon-core 0.1.0` 和 `xjtu-charon-transport 0.1.0`。首次构建前可在仓库根目录核对两端依赖。每个依赖树中，移动端和 Transport 应共用同一份 Login Core。三个库的来源应为注册表，不能指向相邻工作区。

```bash
for manifest in rust/Cargo.toml ios/rust/Cargo.toml; do
  cargo tree --locked --manifest-path "$manifest" -i xjtu-login-core
  cargo tree --locked --manifest-path "$manifest" -i xjtu-charon-core
done
```

升级共享库时同时更新两份 Cargo.lock，检查版本、来源和校验和，再分别运行 Rust 与 iOS 测试。原有 Olympus 工作区可保留，移动端不再读取其中的未提交修改。

| 目标 | 所需工具 | 首次验证 |
| --- | --- | --- |
| 公共脚本 | Python 3.9+、Git、GitHub CLI | `python3 -m unittest discover -s dev-tools` |
| 共享 Rust | rustup、支持 2024 edition 的稳定版 Rust | `cargo test --locked --manifest-path rust/Cargo.toml --lib` |
| Android | JDK 23、SDK 35、Build Tools 35.0.0、NDK 27.3.13750724 | `rustup target add aarch64-linux-android`，使用仓库 Gradle Wrapper |
| iOS | Apple Silicon Mac、完整 Xcode、命令行工具 | `rustup target add aarch64-apple-ios aarch64-apple-ios-sim`，运行 `./ios/check.sh` |

Android 设置 `ANDROID_HOME`，让 `ANDROID_NDK_HOME` 指向上表的 NDK 根目录。首次下载依赖需联网。准备完缓存可加 Cargo 和 Gradle 的 `--offline`。公开构建能用原生列表查询教室，缺少私有地图是预期行为。

有打包权限的成员可在同级检出团队仓库。公开仓只保存资源 ZIP 的摘要。需要在本地验证带图版本时，在仓库根目录同一个 shell 内执行以下命令。只使用受信任的私有检出，完成后清理本次临时目录和本地构建缓存中的私有资源。

```bash
work=$(mktemp -d)
export LAUNCHER_MAP_APK="$PWD/../XJTU-Launcher-Private/mobile/$(cat dev-tools/maps.sha256).zip"
python3 dev-tools/maps.py "$LAUNCHER_MAP_APK" "$work/maps"
export LAUNCHER_ROOM_PLUGIN="$work/maps/room-plugin"
(cd android && ./gradlew -PseatPluginAssets="$work/maps/seat-assets" :app:assembleDebug)
python3 ios/prepare-map.py
```

打包前确认上一步均成功。官方签名不会随这些命令提供。签名保管人换机按团队私库 `mobile/README.md` 验证证书、发布账号和 OSS 授权。私人恢复材料由个人单独保管，团队构建不读取任何个人备份。

## 3. 开版本、开发与自测

发版负责人确定发布范围后编辑 dev-tools/release.json 的包号和 notes，运行 `python3 dev-tools/release.py sync` 并提交变更。该命令同步两端下载链接、版本标题、更新段落和 Xcode 构建号。CI 在开发期给出提醒，发版时阻止过期的 README。只有选择自动创建带包号的分支时才需要下面的 start 命令。

> [!ASIDE] 开始条件
> 等上个版本上线完成，`origin/main` 和 `dev` 的文件树一致即可。两边的合并提交 SHA 可以不同。

```bash
git fetch origin --prune
git switch dev
git pull --ff-only origin dev
python3 dev-tools/release.py start --android 44 --ios 11 --notes '修复跨周查询失败后无法重试的问题。'
```

示例版本和说明须换成本次实际内容。只发一端时省略另一端参数。脚本检查干净工作区、本地与远端 `dev` 是否一致、上一版是否已经合入 `main`，再创建本地版本分支，更新清单、下载链接和 Xcode 两套构建号。补齐 README 的用户说明和 [handoff](../docs/handoff.md) 的测试范围。开发中不上传候选包。

先从 [架构](../docs/architecture.md) 定位修改边界。跨端逻辑优先改 `rust/src`，Android 对接 JNI，iOS 使用 UniFFI。界面改动遵循仓库评审约定。新接口按[错误处理规范](../docs/error-reporting.md)提供错误分类、重试条件和合成用例。

```bash
python3 dev-tools/release.py check
python3 -m unittest discover -s dev-tools
python3 -I ios/Tests/test_preview_manifests.py
cargo test --locked --manifest-path rust/Cargo.toml --lib
(cd android && ./gradlew :app:testDebugUnitTest :app:assembleDebug)
./ios/check.sh
git diff --check
git status -sb
```

按改动选择本机可运行的平台，其余在 PR 明确写出待验证项。Android 修改 JNI 时先执行 `cargo build --locked --manifest-path rust/Cargo.toml`，再分开跑 `-PhostJni` 与 `-PcalendarTest` 两组单测。打包时禁止带这些测试开关。iOS UI 回归按 [iOS 指南](../docs/ios-preview.md) 指定隔离的模拟器。不得用真实校园响应充当测试夹具。

## 4. 推送、提 PR 和通知群聊

### 提交与 PR 标题

每条普通提交和 PR 标题都用 `[开发版本] 类型(范围): 具体改动`。版本取根 README 的当前开发分支，直推 dev 也一样。方括号后和英文冒号后各留一个空格。范围可省略，使用小写字母、数字、下划线或短横线，例如 android、ios、rust、timetable。写清动作和对象，避免只写“更新”或“修改”。

```text
[0.1.0-preview.44] feat(android): 支持按课程名筛选
[0.1.0-preview.44] fix(rust): 修复跨周查询失败后无法重试的问题
[0.1.0-preview.44] docs: 补充模拟器自测步骤
```

| 类型 | 适用场景 |
| --- | --- |
| feat | 新功能 |
| fix | 修复缺陷，统一用 fix |
| docs | 文档或说明 |
| refactor | 保持外部行为的重构 |
| perf | 性能优化 |
| test | 测试与合成数据 |
| build | 构建、依赖或打包 |
| ci | 持续集成和发布工作流 |
| chore | 其他仓库维护 |
| style | 只调整代码格式 |
| revert | 回退已有改动，正文注明原提交 |

每个克隆执行一次 `sh dev-tools/install-hooks.sh`。安装器保留已有钩子。若已有同名钩子，将以下检查分别接入 commit-msg 和 pre-push，后者需要读取 Git 提供的标准输入。

```bash
python3 dev-tools/commits.py --message "$1"
python3 dev-tools/commits.py --push
```

提交时检查标题，推送前检查新增普通提交。新建远端分支时以 origin/dev 为基线。手工检查可运行 `python3 dev-tools/commits.py --range origin/dev HEAD`。最近一条未推送的提交可用 `git commit --amend` 修正。不要改写共享历史。

Mobile CI 在版本分支、dev 的推送以及合入版本分支、dev、main 的 PR 中检查新增提交，跳过合并提交。PR 标题由评审人核对。直推后 CI 失败不会撤销远端提交。Owner 可将纯文档或白名单内的仓库维护改动快进直推 main，并同步 dev。其他成员沿用 PR 和审批流程。纯文档包括 README.md、README.html、AGENTS.md、PR 模板和 docs 下的 Markdown、HTML。此类改动跳过双端构建。提交检查脚本和指定工作流等维护文件见 release.py 的 TOOLING，仍跑开发 CI。两类改动都无需涨包号，main 只校验，不签名、上传或发版。混入应用代码、资源摘要或版本清单时，必须走正常发版流程。

1. 按功能拆小提交。逐项选择文件，核对差异和新增文件。禁止提交任何凭据、签名库、抓包、真实用户数据或私有地图源码。
2. 推送当前版本分支，提到 `dev`。按模板填自测 SHA、设备、结果、已知风险和未验证项。Fork 贡献者将目标设为上游 `dev`。也可直接推送 dev。
3. 版本负责人核对 CI 和差异，合并版本 PR。在最新 `dev` 重测，确认依赖、双端共享逻辑、用户说明、覆盖升级和失败恢复。若要修复，回原版本分支追加提交，再提集成 PR。
4. **先取得负责人同意**，再从同仓 `dev` 提发版 PR 到 `main`。把链接和摘要发到群内，请负责人核对。冻结期间不合入其他改动。若 SHA 变化，重新自测、重新确认。
5. 负责人核对目标、实测 SHA、版本号和发布文件。使用 GitHub 的 Create a merge commit，或按下文用 CLI 锁定已审 SHA。不启用自动合并，不删除 `dev`。

```bash
git add -p
git diff --cached --stat
git diff --cached --check
git commit -m "[0.1.0-preview.44] fix(rust): 修复跨周查询重试"
git push -u origin HEAD
gh pr create --base dev --head "$(git branch --show-current)" --web
```

`git add -p` 不包含未跟踪文件。新文件另用 `git add -- 文件路径` 逐项加入。以下第二个 PR 只在第 4 步执行。

```bash
gh pr create --base main --head dev --web
```

群内可直接复制以下格式，填入实测内容后手动发送。现有工作流不会自动发送群消息。

```text
【移动端待发布】Android 旧号 → 新号，iOS 不变
PR 链接 / 已测 dev 完整 SHA
本次变化 / 自测命令与结果 / 设备与覆盖升级
未验证项 / 风险和恢复方案 / 请负责人核对并合并
```

负责人可执行 `./dev-tools/merge.sh PR编号 已审过的40位SHA`。该命令会实际合并并触发生产流程，先确认 PR、分支和身份，再按指定 SHA 合并。若状态未知，先查合并记录与 Actions 运行状态。

## 5. 合并之后的自动发版

| 阶段 | 自动动作 | 停止条件 |
| --- | --- | --- |
| 验证 | 校验 Owner 合并或批准、本仓 dev、两个父提交、关联 PR、当前 main、版本差异 | 直接 push、其他来源、过期提交、降号或未启用 |
| 构建 | 按 Cargo.lock 解析 Rust 依赖，通过站点受限命令读取并校验团队 ZIP，仅构建递增的平台 | 缺少资源、摘要不符或构建失败 |
| 验包 | Android 沿用 Preview 证书，iOS 为未签名 ARM64。按最终文件生成清单，逐文件核对两份地图 | 签名、包名、版本、资源或应用源不一致 |
| 分发 | 先保存按提交归档的候选，再写版本文件和 OSS，完整回读源站与镜像 | 同名异包、错误跳转、字节数或 SHA-256 不符 |
| 切换 | 锁定并复核旧清单，逐文件原子替换下载页、应用源与清单 | 旧版本已变或写入失败。捕获到写入异常时恢复已切换的文件 |
| 收尾 | 复查线上清单、页面、包和 iOS 源。发布 Android 时执行 PublishedUpdateTest，最后创建 GitHub 预发布记录 | 任一步失败都要检查实际线上状态，不能以合并成功推断已交付 |

> [!ASIDE] 归档口径
> 标签示例为 `mobile-0.1.0-preview.44-ios.11`。GitHub 记录绑定合并提交，正文提供官网链接与摘要。APK 和 IPA 沿用独立官网渠道，不上传原始私库资源或调试产物。

[Android 清单](https://xjtu-launcher.cn/mobile/preview/latest.json) · [iOS 清单](https://xjtu-launcher.cn/mobile/ios/preview/latest.json) · [自签应用源](https://xjtu-launcher.cn/mobile/ios/source.json)。分发包中的静态资源可以被提取，严禁在资源里放密钥。桌面端根清单不参与此流程。

## 6. 负责人首次启用

首次只合并一次流程迁移，之后各版按第 3 至 5 节操作。下面各项需在 GitHub 和站点实际完成。未核对前保持仓库变量 `MOBILE_RELEASE_ENABLED` 关闭。

1. 核对远端 `main` 仍为 `5418190`、`dev` 已包含 `6cc5d58` 的 Android 43 和 iOS 10。若已变化，先核实最新线上包和提交，重新评审 `release.py` 的一次性基线。禁止强制重置分支。
2. 团队私库先就绪。将已审资源归到团队私库 `main`，按该库的 `mobile/README.md` 安装受限接收端，配置独立 OSS 权限，先在隔离目录跑失败与重放用例。停掉对相同文件有写权限的旧同步任务或确保它们与新流程互斥。
3. 在 [Environments](https://docs.github.com/en/actions/reference/workflows-and-actions/deployments-and-environments) 新建 `mobile-preview`，只允许分支 `main`，不允许标签。若希望合并即发版，审批放在 PR。若加环境审批，合并后还需批准部署。单人审批时注意禁止自审选项可能阻挡负责人自己的任务。
4. 按下表放入环境 Secrets。核验新签名恢复后，停用旧手动工作流并清理旧仓库级 `ANDROID_*` 四项。新任务只使用新名称。普通 CI 权限为只读，仓库不要向 PR 授予生产凭据。
5. 将 `setup/mobile-release` 提到 `dev`，再由 `dev` 提到 `main`。先在 PR 上跑出检查名称，再启用主分支[规则集](rules/)并确认生效。首次发版任务应显示 `No uploads, tags or release` 且跳过 `ship`。
6. 联调隔离站点，确认签名、入口、OSS、清单和失败恢复，再将仓库变量 `MOBILE_RELEASE_ENABLED` 设为小写 `yes`。验证服务器角色能写入 ios-preview/ 后才将 MOBILE_IOS_ENABLED 设为 yes。关闭时拦截含 iOS 新构建的发版 PR，Android 单端可独立发布。

| 环境 Secret | 范围 |
| --- | --- |
| `PREVIEW_KEYSTORE_B64`、`PREVIEW_KEY_ALIAS` | 原 Preview 签名库与别名 |
| `PREVIEW_STORE_PASSWORD`、`PREVIEW_KEY_PASSWORD` | 对应签名库和条目的口令 |
| `SITE_HOST`、`SITE_KNOWN_HOSTS`、`SITE_KEY` | 站点、核验过的主机公钥和强制命令专用身份。OSS 由服务器角色授权，CI 无需私库令牌 |

规则集 require-ci.json 只保护 main。有写权限的协作者可以创建版本分支和直接更新 dev。应用发版合入 main 必须通过检查并由 CODEOWNERS 中的 haiziyao 批准，新增提交会撤销旧批准。Owner 本人仅需合并，无需等另一个人批准。保留 merge commit，关闭合并后自动删除分支。直接 push main 不会发版。

```bash
repo=haiziyao/XJTU-Launcher-Mobile
gh api "repos/$repo/rulesets" --jq '.[].name'
# 仅在缺少对应规则时创建，已有规则先核对差异
gh api -X POST "repos/$repo/rulesets" --input dev-tools/rules/require-ci.json
gh api "repos/$repo/rules/branches/main" --jq '.[].type'
gh api "repos/$repo/rules/branches/dev" --jq '.[].type'
```

参见 [GitHub 规则集接口](https://docs.github.com/en/rest/repos/rules) 与 [Actions 安全使用说明](https://docs.github.com/en/actions/reference/security/secure-use)。若接口拒绝用户级例外，暂停启用，核实仓库类型和可用的仅限 PR 的所有者角色。不要把绕过检查的权限授予所有写入者。

## 7. 失败、恢复和交接

| 观察到的状态 | 处理 |
| --- | --- |
| 还未写入版本文件 | 修复权限、工具链或临时故障，负责人对当前 main 的原任务执行 Re-run failed jobs |
| 已上传，旧清单仍在 | 核对服务器保存的合并 SHA 和原包。重跑会按 SHA 取回原始归档并重新验包，同名文件只接受完全相同的字节 |
| 切换时进程异常退出 | 暂停其他发布。对照该 SHA 的旧文件备份与新清单，逐一核对两端入口。进程被强杀时可能只改完部分文件，不能假设整站事务回滚 |
| 已切换，最后检查失败 | 先核对页面、源站、OSS 和更新客户端。确认仍是同一提交后再重跑收尾。回退入口只影响后续下载 |
| 已安装的版本有缺陷 | 保留历史包与标签，按正常版本 PR 递增受影响端的构建号发修复版。不要覆盖旧对象、降低版本号或换签名 |

发布记录保留合并 SHA、PR、Actions 链接、两端构建号、字节数、摘要、回读结论以及真机和模拟器的验证范围。Android 依照[升级验收](../docs/android-updates.md)复核数据保留，iOS 依照[自签说明](../docs/ios-preview.md)复核安装与续签。换机时用干净检出复跑构建和恢复检查，验证异机可恢复之后才退役旧电脑。
