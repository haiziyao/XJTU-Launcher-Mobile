# 2026 年 12 月开发交接记录

> 历史记录，保留当时的版本和操作方式。当前流程见[文档索引](../README.md)。

## 2026 年 12 月 30 日移动端评审（Android 43 与 iOS 10 已发布）

参见[移动端逐页评审与交互约定](reviews/course-navigation.md)。从「校园」搜「课程查询」可以进入「我的课程」或「选课」。直达作业、资料、赛事、场馆等服务时优先选择已有记录。共享入口映射在 `rust/src/campus/presentation.rs` 的 `origin`。新增操作时同时检查分类、搜索和详情直达，避免又出现填写内部编号的首屏。

这轮还区分了未同步、部分失败、权限不足和提交结果不明。订单、免测、取消体测中缺可靠来源的凭证只按需展开核对。离线评审使用合成数据，没有在学校系统提交业务。

本机走查资料位于 `~/Developer/Task_List/XJTU-Launcher-Mobile/scan-20261230/`。打开 `移动端评审.html` 看主要改动，`逐页核对.html` 含 32 个分区的核对点和本次实测原图链接。沿用此前 282 个页面及状态的编号，另补 45 项情境。并非每种状态都在设备上复现，线上自动上报汇总仅保留在本机。

## 已确认的方向

独立仓库，Android 优先，iPhone 与 iPad 共用这份仓库。沿用 Launcher 品牌与官网。移动端承担日常校园使用和社区入口，OpenLife 能否在手机上顺利打开是早期验证目标。桌面端继续正常迭代，现有 Charon 独立保留。移动端不依赖其他客户端的插件市场。

技术方向为 Kotlin + Jetpack Compose、SwiftUI、共享 Rust 业务逻辑。按功能逐步提取桌面端可复用逻辑。UniFFI 是候选方案。共享核心的最终仓库、包名、最低系统版本、签名、授权协议与发布渠道都未定。当前没有创建独立 Core 仓库。

## 当前发布

官网提供 Android Preview 43 与 iOS Preview 10。构建和验收记录在文末。安装与自签说明见 [README](../../README.md)，选课入口与数据口径见[移动端选课](../reference/course-selection.md)。首批修复和未完成的验证见 [25 条反馈计划](android/preview-29-feedback.md)。下面按时间保留开发过程。

## 早期进度

产品范围保留原生高频功能、按需启用的内置插件、内嵌 Charon 的生态服务与平台系统扩展。按需开发，先验证现有 Login Core 和 Charon 的复用，不预建 Launcher Core。参见[岱宗盒子源码研究](design/dzhz-comparison.md)和[移动端视觉与动效评审要点](reviews/visual-design.md)。Android 首轮按已确认的第七版原型实施。

已建立 rust/ 移动端 crate，接入相邻 xjtu-olympus 工作区的 xjtu-login-core（版本号仍为 0.1.1，含未发布的图书馆服务），完成周课表离线验证。已建立 [Android 预览工程](../guides/android-build.md)，以 JNI 接入 Login Core 的账号、交互验证和按周课表，保留第三版月历和 A 格子。旧 Charon 的 APK、版本号、签名、设计稿及测试结果均不属于本项目。

首版 Android 测试包必须支持应用内检查更新，按[手机升级验收](../guides/android-updates.md)验证同签名覆盖安装和数据保留。不要等到第二版才加入更新入口。

项目外 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-05/` 的 Launcher.html 是全功能交互评审稿，Gallery.html 汇总 56 张页面与状态预览。以第三版月历和 A 课程格子为基础，新增页面、五栏导航及模拟更新供评审。全部使用合成数据，尚未接入学校服务或真实 APK 安装。

社区以 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-07/Launcher.html` 为准。底栏中央的社区入口略放大，默认打开 Welcome，聊天室由 Chat 提供，文章由 OpenLife 提供。首版计划通过内嵌的 xjtu-charon-core 访问三站，用 WebView 展示现有网页，站点继续维护页面和交互。暂缓原生重写和移动端专项适配。评审稿从 Olympus 网页源码生成离线快照，使用合成数据，未验证真机访问、登录态或消息收发。

新会话从本仓库打开。仅在需要追溯上游改动时按以下方式只读核对相邻目录，远端代码可能不含本地改动。

~~~sh
git status --short --branch
git -C ../XJTU-Launcher status --short --branch
git -C ../xjtu-olympus status --short --branch
~~~

[源码导读](../reference/source-map.md) 记录了交接时的版本和路径。若找不到相邻仓库，先用合成数据验证业务边界。Android 和 Apple 工具链状态需重新检查，不沿用 Charon 的构建假设。

## 建议下一步

先在 Android ARM64 测试机核对首页月历、切周、账号退出、壁纸设置、社区 WebView 及覆盖升级。当前预览包沿用本机测试签名。注意保护签名连续性，不能随意重新生成。更新地址仅使用官网 /mobile/preview/，桌面更新端点保持独立。本次授权限定在该目录上传测试 APK 和更新清单。Preview 5 已用 Charon 实时网页替换离线快照。后续优先核对真实校园认证、跨周查询与 Charon 的 OpenLife 只读访问。不要将本地快照当作校园网络访问的验证结果。

## 本地修复与发布约定

用户要求集中发版。日常修复仅修改本地代码、运行测试并记录变更。等用户明确要求发版后再打包、上传、切换清单。上文的目录授权只限定发布位置。

- Android 端由 SchoolModel 持有会话和预热任务，LiveBridge 处理 JNI 通信和数据转换。CampusData 为单次登录保存成绩、考试、作业的内存缓存，按服务合并请求。进入首页预热考试和作业，进入校园预热成绩。五分钟内复用成功结果，手动刷新可强制查询。后台遇到验证时取消挑战，由用户进入相应服务再验证。
- 首页按上海时区归类作业截止日期，无日期的条目只保留在校园列表。日历沿用第七版评审稿的课程、作业、考试标记。月历课程范围仍取决于已同步的周课表。
- Week 处理切周、弹层和编辑。ScheduleGrid 负责课程布局、冲突和空格点击。点击空格打开原有添加表单，默认带入当天和两节课，下一节有课或超过第 16 节时缩为一节。仅保存本机单次课程。
- 真机复核底栏、校园和个人页的按压范围，快速切页时的验证提示，弱网重试及空格添加课程。

## Preview 9

已按本次用户授权更新官网 mobile/preview 的 APK 和 latest.json。官网现有定时任务会校验文件、同步镜像和官网 Android 下载入口。后续继续按用户要求集中发版，日常修改不发布。上面的“没有真实 APK”仅描述早期 HTML 原型。

外观评审稿在 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-10-appearance/Launcher.html`。Android 的 LauncherTheme 提供 LocalLook，Appearance 管理设备设置，ProfileScreen 与 AppearancePages 管理三个页面，Portrait 按身份隔离头像。新增 AppearanceTest，随 -PcalendarTest 运行。测试和限制见 android-preview.md。

## Preview 9 之后的本地联调（未发布）

- Android 15 ARM64 模拟器用于交互验证。账号由用户本人在模拟器输入。后续只看错误分类、公开站点和加载状态，不把密码、验证码、个人数据、页面转储或真实响应写入仓库。
- 移动端按会话持有 Charon 目录和网络选择器。登录后预热目录与匿名选路。对照 Olympus 的 charon/app/RUNTIME.md，成功后每 3 小时条件刷新，收到 304 续期。Atlas ttl 对应节点心跳，不决定客户端刷新周期。站点缺失或转发层报告连接故障可提前刷新，冷却 30 秒，缺失站点记 60 秒。失败退避 30 秒至 30 分钟，最多沿用 24 小时内成功确认的目录。每次转发重新检查当前路由。写请求不重放。账号切换和退出结束定时任务。
- OpenLife 只在本次会话的内存里缓存通过摘要检查且符合缓存条件的版本化 JS、CSS，限制 12 项、合计 4 MiB。WebView 端口与令牌仍按页面重建。页面正文、聊天内容和用户 Cookie 不进入这个缓存。
- 校园页进入后延迟预热默认公告，不主动触发验证。登录被拒后按所处步骤提示。登录、验证和设置评审稿位于仓库外 review-11-login，未批准正式改版。

## iPhone 预览版

[Swift 与共享 Rust 课表](../guides/ios-build.md)已在 macOS 和 iOS 26.5 的 iPhone 17 模拟器跑通。Xcode 26.6 已安装，使用 ios/check-targets.sh 指定开发目录。真机目标已编译链接，尚未签名或在实体设备运行。视觉沿用 Android，优先处理安全区。仓库外 ~/Developer/Task_List/XJTU-Launcher-Mobile/review-25-iphone/ 基于 review-22-unified 生成首页与课表对照，用户已确认该版首页和课表并同意开始 SwiftUI 实现。ios/App 已接入离线 Rust 课表，入口见 ios/run-simulator.sh。已接入登录、社区、校园、我的及本地课程编辑，Android JNI 与 iOS UniFFI 共用 Rust 操作路由。真机签名、真实账号和线上预约仍未验证。发布边界见 [iOS 说明](../guides/ios-build.md)。

## Android Preview 17 校园网选路修复（已发布）

LauncherApplication 监听默认网络切换、断开和系统联网验证状态变化，合并事件后从后台通过 JNI 通知当前会话。清除 Login Core 的 60 秒探测缓存，重置 Charon 各节点的直连失败冷却。登录预热或换网后，Android 首次匿名探测未确认直连时，等待 3 秒再探测一次。换网或退出时取消旧的预热等待。仅重试匿名探测，不重放业务请求。

真机待验收：自动模式下分别测试校园 Wi-Fi 冷启动、蜂窝切到校园 Wi-Fi、完成门户认证、切回蜂窝。使用受限校园服务和社区新请求观察通道，避免缓存命中干扰。Login Core 仍要求本研两个考勤入口在各自 1.5 秒内返回匹配的 CAS 跳转，持续单点故障仍可能走 WebVPN。手动通道设置保持原行为，社区由 Charon 独立自动选路。

2026-12-22 已发布 0.1.0-preview.17（ARM64）。与 Preview 16 的签名和图书馆资源一致。官网 Android 下载入口和更新清单已核对，OSS 全量下载及 PublishedUpdateTest 通过。APK 共 23395195 字节，SHA-256 为 `4540610d486d572d6fc972e71a7445bf44beaa6593af334629e48c7c57122b97`。实体设备覆盖安装和校园网实测仍待验证。

## Android Preview 18（已发布）

2026-12-22 发布 0.1.0-preview.18（ARM64）。保留 Preview 17 的校园网补丁。首页四季背景延伸到月历和快捷栏背后，按可用宽度移动周数标签，月历随内容增高，快捷栏为搜索键预留独立空间。独立「外观与壁纸」页在壁纸选择后增加桌面六色、RGB 自定义及跟随主题。过亮颜色在界面上加深，保留原色值。自选壁纸隐藏季节印花，未保存过面板不透明度时默认 80%。

56 项本地测试通过，另有 PublishedUpdateTest 在发布后通过。签名、原生库和非编译配置的 assets 与 Preview 17 一致。官网 Android 页面、更新清单及 OSS 全量下载已核验。APK 共 23411583 字节，SHA-256 为 `0c5de4d9f0e297f5100e45f40ea2d365b3e1116d60aac0f3822d2e1764c5c63d`。待用户反馈机型复测壁纸与大字效果、真机覆盖安装及实际校园网切换。

## Preview 18 后的本地排查（未发布）

- Android 反馈在点「预约此座位」后、确认框出现前返回 LibraryUnknown。此路径的 prepare 会检查分区、空座、我的预约，尚未向学校写入。CampusTools 对 prepare 和 current 的 LibraryUnknown 延迟 600 ms 复查一次，同一时间只接受一次座位操作。confirm 不重试。未识别的页面继续阻止预约，不能推断为无预约。离线测试覆盖复查成功、已有预约、座位被占用、持续无法核实、确认请求不重放。未做真实预约或取消。待核实持续报错时学校的空记录提示和页面结构。
- 项目外 review-32-calendar/日历.html 为交互评审稿。翻月只改变浏览月份，返回首页回到今天，参照 review-22-unified 的 position() 处理尖角、贴边、上下翻转。这是当时的评审记录。后续实现见 Preview 19，双端标记修复见 Preview 25，安卓日程卡修复见 Preview 26。原型在 320 至 430 宽度的五种浏览器视口测试了六个月份。

### 图书馆纯历史页排查（隔离验证）

桌面端 src-tauri/src/school/library_booking.rs 的 no_active_card_means_no_reservation 和 XJTUToolBox/test/library/test_booking_parse.py 的 test_history_page_without_well_returns_none 均覆盖仅有 div.notwell 历史卡的页面。Login Core 原 parse_current 在无 div.well 且没有明确空状态文字时返回 LibraryUnknown。使用合成的「超时未入馆」历史卡在 prepare 阶段复现，未向学校写入。相同页面重复查询不能解决。两条网络通道共用解析器，线上具体页面与通道尚不确定。

隔离补丁和测试日志位于 ~/Developer/Task_List/XJTU-Launcher-Mobile/library-preflight/，history.patch 相对 xjtu-olympus 根目录。检查完整历史卡、终态、冲突记录和操作入口，保留确认前复核与单次提交。隔离测试通过核心 54 项、移动端 Rust 29 项，跳过公网计时 1 项。尚未更改相邻仓库或发布。

## Android Preview 19（已发布）

2026-12-22 经用户授权将纯历史预约解析补丁写入相邻 xjtu-olympus 的 Login Core，并按 review-32-calendar 实现首页交互及尺寸调整。上文的隔离验证和未发布状态为历史记录。详见 [Preview 19 验收记录](android/preview-19.md)。本次只发布移动端测试包，未推送源码或发布依赖库。

Android ARM64 0.1.0-preview.19 与 Preview 18 签名一致，包内已核实新版原生库和原有图书馆资源。官网 Android 入口、OSS 全量校验、更新清单及 PublishedUpdateTest 均通过。APK 共 23418267 字节，SHA-256 为 `74dd939a1bbb11f370d46d61385d4d07f589366e17216f2d6f119b9e7bbd974f`。

## M1 · Login Core 0.2.0（2026-12-23，本地适配，未发布）

- 消费端：Mobile 工作区，基线 `cf03235`，尚未提交。Android 与 Apple 锁文件使用同一 crates.io `xjtu-login-core =0.2.0`（包内 VCS `70d55fc000f1690b3919be3ecacacb577e683463`）。`cargo tree -i xjtu-login-core` 确认移动端和 charon-transport 共用同一实例来源。C1 取 Olympus `df7fbefd5f0089349499529504d7b498310eb864` 的工作区清单、charon/core、charon/transport 和 proto，在不含本地 Core 源码的独立目录编译。
- 取代 Preview 17 全局探测：换网同步清理 Core 目标偏好并更换 Charon 端点选择器，不清登录会话。首次登录由真实课表请求选路。Android Auto 换网稳定 3 秒后只匿名预热本人考勤入口；再次换网或退出会取消等待。显式线路不预热，目录刷新仍按会话运行，不重放图书馆写操作。
- 正式包只提供 `classes`。有效空周仍成功；只有明确的无学期错误映射为 NoSemester。新响应不含学期起止日，保留同身份同周缓存的边界；无边界时周次可能不显示，待 Core 提供正式接口。首次课表查询仍为登录条件。
- 验证：锁定依赖离线 cargo check/test（31 通过，公网计时 1 跳过）；隔离目录 Android `-PpreviewCode=20 -PhostJni -PcalendarTest testDebugUnitTest assembleDebug` 成功（60 通过，线上 APK 检查 1 跳过），含模拟默认网络切换、门户认证与 JNI。仅验证 ARM64 构建，非发版包。`CARGO_NET_OFFLINE=true ./ios/check.sh` 通过。
- 剩余 Q1：未接入校园真机、真实账号或执行真实预约。无 WebVPN 本科/研究生分别验证直连和自动登录、Wi-Fi 与移动网络双向切换、慢网与门户认证；有权限账号校外验证图书馆只读和评教。登录任务失败响应的 `stage` 为 route / authentication / siteAuthorization / timetable / unknown；无法区分的网络或 JSON 错误不猜阶段。仅记录脱敏阶段、实际通道（若可确认）、状态分类和计时，不能以预计通道或网关跳转代替成功。尚无现场首次失败记录。

## 2026-12-23 · Android 图书馆，评审中

接手先读项目外的 `~/Developer/Task_List/XJTU-Launcher-Mobile/图书馆待办.md`。截至本轮未发布新包。Preview 19 之后的 M1 与本轮改动均在本地，保留未提交工作。正式 Rust 依赖仍为 crates.io 0.2.0，不能把相邻 Olympus 的改动当作已集成。

- Android 只读排队与有限复查、外部扫码返回协议及座位链接解析已写入本地。图书馆扫码优先外部应用回传原文，缺少兼容应用时拟手动粘贴；不打开链接。正式界面及扫码流程衔接待评审。私有资源保持隔离。
- Login Core 工作区新增预约操作识别、直接换座及读回复核。只对只读请求恢复登录，确认不可重放。后续 Android 对新草稿要按 operation 识别，不能继续把非取消操作统一当成预约。
- 离线验证 Android 66 通过、1 跳过，Core 74 通过、5 跳过，移动 Rust 通过隔离清单指向本地 Core 后 31 通过、1 跳过。地图桥接 2 通过。未使用真实账号写入，未做扫码器真机联调，未发布依赖。

### 2026-12-23 · 图书馆第 35 稿，Preview 21 已发布

用户确认发版后已更新官网与 OSS。地图输入框尾依次为查座号、外部扫码、智能选座。首次偏好为周围人少，保留已有选择。没有兼容扫码器时可手动查座号，不提供粘贴链接。扫码只准备预约或换座，提交需确认。

本次构建在仓库外 preview-21/rust 用 Cargo [patch.crates-io] 指向 Olympus 工作区的 xjtu-login-core，共用同一份本地核心。常规依赖仍为 0.2.0，直接重建会丢失新协议。复现需先在隔离目录执行 android/prepare-preview.sh，复制产物至 android/app/build/native/arm64-v8a，再传 -PpreviewCode=21、-PseatPluginAssets 指向私有打包输出，使用 -x preparePreview 避免覆盖。核对 APK 内 so 和私有资源后再验收。尚未做真机扫码和 WebVPN 在线操作验证。

### 手机尺寸回归

在 android 目录运行 `./gradlew --offline -PhostJni -PcalendarTest :app:testDebugUnitTest -x preparePreview --tests '*PhoneLayoutTest'`。使用 Robolectric API 34 和 Compose 实测布局边界，模拟 320×568、347×754、360×720、375×812、393×873、412×915、432×960 dp，首页按 1.0、1.2、1.5 倍字号切换。347×754 按用户截图比例估算，系统栏预留 40/24 dp。另有六行日历、周末课表、社区、校园、我的大字号入口检查。测试使用合成数据。真机还需核实厂商字体、手势区、键盘及 WebView。

### 2026-12-23 · Preview 21 发布记录

已按用户指令发布 [Android arm64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.21-arm64.apk)，官网清单已从 20 切换至 21。签名与 20 一致。官网直连及 OSS 均已回下载，23,735,759 字节，SHA-256 为 `f44b8cdb4f4e6d886f6b93e1265eef7fe223fabeea42aa08a07d6c7a393c00a2`。发布前 72 项本地测试通过，发布后单独运行 PublishedUpdateTest 通过。仍待真机扫码和 WebVPN 在线验收。

### Preview 22 候选阶段（历史记录）

预约初始读取与提交后核验分别提示。新增 LibraryRecordPage / LibraryRecordFormat 只读诊断。沿用隔离构建，需使用本地 Olympus 的 Login Core 和最新版私有地图资源。已验证模拟的跨楼层推荐及预约解析，未确认真实账号的 /my/ 页面变体。勿将合成测试记为线上预约成功。

### 2026-12-24 · 仓库同步

[官网更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json) 显示 Android 已发布 Preview 23。此次仅同步仓库，未发布安装包。前文所述本地补丁与私有资源不随仓库分发，不能据此认定源码与线上包完全一致。

GitHub Actions 默认使用 Olympus `df7fbefd5f0089349499529504d7b498310eb864`，可通过仓库变量 `OLYMPUS_REV` 指定其他已发布的完整提交号。推送到 main 触发的 Android 构建只生成临时调试包。手动签名时先核对线上版本号，确保新版本严格递增。

## 2026-12-26 · Login Core 0.3.0（本地适配，未发布）

对应 [Mobile #1](https://github.com/haiziyao/XJTU-Launcher-Mobile/issues/1)。Android 和 Apple 使用 crates.io 的 `xjtu-login-core =0.3.0`，包内 VCS 为 `1e466541bf452833587a37e8be8381ff109df4ad`。本次构建无需 Preview 21 的 Core 补丁，私有地图仍单独提供。

- [Olympus #1](https://github.com/haiziyao/xjtu-olympus/issues/1) 尚待合入。CI 固定的 `df7fbef` 和本地 `1e46654` 使用相同的 Charon 源码，但工作区仍依赖 0.2.0。当时临时使用 `rust/charon-transport/Cargo.toml` 编译相邻仓库原始源码。Olympus 升级后同步更新 CI 版本，将 rust/Cargo.toml 的路径改回 `../../xjtu-olympus/charon/transport`，删除临时清单。在 rust 和 ios/rust 分别运行 `cargo tree --locked -d` 及 `cargo tree --locked -i xjtu-login-core`，确认只有同一份注册表依赖。
- 课表保留学校返回的学期边界，包括空周。研究生成绩走 GMIS，显式 WebVPN 返回 UnsupportedRoute，研究生考试返回 Unsupported。校园卡使用 finance，空教室使用 academic，保留校区和教学楼选项查询。公告使用 PublicServices 匿名读取。
- 每个登录会话保留一个预约台。预约、换座等操作先预览再明确确认，由 Core 单次提交并回读。结果未知时先查「我的预约」，禁止自动重放确认。
- 离线回归覆盖模拟换网、会话隔离、匿名请求头与预约确认。实际校园网切换、研究生账号和真实写入尚未验证。
- 本地验证通过。Mobile Rust 32 项通过，跳过公网计时 1 项。Charon transport 12 项、注册表 Core 的 public 和 library 模块 39 项通过。Android ARM64 Debug 构建成功，83 项通过，跳过线上更新校验 1 项。Swift 宿主测试、iOS ARM64 真机和模拟器的测试程序及完整 App 未签名构建通过。未发布安装包。

## 2026-12-26 · 校园分类与预约验收（本地 Debug）

校园保留成绩、考试、作业、课表快捷入口，增加常用、教务、学堂、生活、体育、办事和搜索。两端从 Rust 的 `campus/catalog` 获取同一份目录，共 71 项查询（含原有公告）与 16 项需确认的操作，含列表下钻的详情。图书馆继续使用原来的私有地图和独立预约流程，Android 保留扫码，无地图资源时回退列表。

- 从我的课程进入活动、作业和提交记录，从场馆项目查看分时余量，从体测计划查日期和场次。部分页面仍需手填业务编号。附件上限 6 MiB，网盘只支持查询。课堂回放提供信息查询。
- [目录与查询](../../rust/src/campus/catalog.rs)、[表单与卡片](../../rust/src/campus/presentation.rs)、[确认流程](../../rust/src/campus/actions.rs) 分开维护。每个会话只保留一个校园办理草稿，60 秒失效。预览令牌单次使用，附件上传和提交作业分开确认，场馆验证码需要再次核对场次。结果未知时禁止重放。切网后 Charon 清除失败退避，旧网络的延迟重试不能覆盖新网络。
- 实测通过 macOS 上的移动 Rust 入口执行，按接口取最后一次结果。目录查询 53 项成功，另有图书馆分区、空座和当前预约 3 项成功。已生成真实预约预览，未提交。账号和响应未写入仓库。
- 10 项仍有异常。评教任务、我的服务、体育课成绩、体育赛事、我的报名返回 HTTP 错误。学籍信息响应异常。请假开放时间、请假条件和请假记录返回业务错误。场馆订单触发身份冲突，禁止绕过校验。
- 另有 8 项缺少可验证的样本，分别为提交记录、下载课程附件、课堂回放信息、场次详情、体测预约信息、体育课作业、赛事详情和体育订单详情。未向学校提交写操作。尚未验证真机换网和研究生账号。
- 回归结果为 Rust 40 项通过，公网计时 1 项跳过，Charon transport 12 项通过，Core service 126 项通过。Android 带地图 Debug 测试 85 项通过，线上更新校验 1 项跳过。无地图配置单独验证列表。Robolectric 验证地图挂载，不执行地图 JS。Swift 宿主检查和 iOS ARM64 双目标未签名编译通过，iPhone 17 模拟器通过校园导航、地图 3D 切换与示例选座、跨楼层查找。Android 调试包仅供本地验收，未更新公开版本。

## Android Preview 24（已发布）

已发布 [0.1.0-preview.24 ARM64](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.24-arm64.apk)。以 Preview 23 的私有资源构建，未启用 calendarTest，沿用原签名、包名与全部 21 个地图文件。26,102,911 字节，SHA-256 为 `bd195e3f16ab76aaff4cd03b6de363c474eaaad4f56910575953a90117cd016b`。已先校验 OSS 全量下载，再更新官网 Android 入口与更新清单。发布后 PublishedUpdateTest 通过，覆盖从版本码 23 发现更新、24 不重复提示、下载链路和摘要。真机安装由用户验收。

### 发布后只读复测

| 接口 | 自动 | 强制 WebVPN |
|---|---|---|
| 当前学期、个人信息 | 成功 | 成功 |
| 评教任务 | HTTP 403 | HTTP 403 |
| 学籍 | 认证跳转异常 | 认证跳转异常 |
| 体育课信息 | 成功 | UnsupportedRoute |
| 体育课成绩 | HTTP 500 | UnsupportedRoute |
| 体育赛事、我的报名 | HTTP 404 | UnsupportedRoute |

本机强制直连登录入口不可达，未执行后续业务。Core 0.3.0 的 sports/session.rs 明确拒绝强制 WebVPN 访问上述体育接口。场馆个人订单有独立的 WebVPN 和身份核对要求，前次冲突后未再读取真实订单。独立运行 service::public::orders::tests，5 项通过。办事与请假按本轮范围暂缓。

## 2026-12-26 · iOS 对齐 Android Preview 24（本地开发，未发布）

用户已确认以 Android Preview 24 实际界面和项目外 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-40-ios/` 的第 40 版对照稿为准，覆盖五个主入口和子页面。安全区、权限、签名和安装沿用 iOS 行为。参见[双端体验对照](reviews/platform-parity.md)与[构建及测试说明](../guides/ios-build.md)。

- 首页翻月与周课表选中日分开，作业和考试报告首次失败与旧记录。月历、微课表共用定位气泡。课表支持横滑和四列五行选周。五栏共享季节、主题色、玻璃、按压与转场。头像和壁纸可先裁剪再保存。
- 校园分类和办理继续使用共享 Rust 目录。图书馆地图来自本地经校验的 Android 24 安装包，资源不入库。地图支持列表、我的预约、扫码识别和智能选座偏好。确认时不自动重试写操作。仅在用户选择已到馆后，凭已核实的预约和新的签到预览执行后续签到。
- 合成数据仅用于离线演示和测试。反馈首次询问授权，未同意前不发请求，测试使用内存发送器。模拟器通过独立测试标识运行，选用固定示例周，避免随测试日期改变影响结果。
- 验收范围包括 Swift 离线测试、两种 ARM64 目标、模拟器交互和未签名 iPhone Release 的资源校验。未连接真实账号，未办理业务，未签名或发布 IPA。前述学校接口异常仍需单独跟进。发版前按 iOS 预览说明递增构建号、更新说明并验证真机。

## 2026-12-26 · Android Preview 25 已发布，iOS 同步本地修复

此版本的 Android 任务卡仍会在绘制时关闭，后续修复见 Preview 26。用户确认第 32 版日历稿，并授权发布 Android 预览包和切换更新清单。iOS 只改本地，没有推送源码、更新 iOS 分发清单或发布 IPA。

- 按上海日期固定深色的今天，其他日期仅在点选后显示浅色和当天任务。12 月 26 日翻到次年 1 月，26 日不带标记。点「今天」回到当天并显示任务，切回首页只恢复日期。跨午夜或回前台重新核对日期。
- [官网下载 Preview 25](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.25-arm64.apk) 版本码 25，26,102,911 字节，SHA-256 为 `b07644de29e4b31c579f0990b1b88ce4fabbe499615f72e9cf3e74a67db09844`。与 Preview 24 同签名、同包名，21 个地图文件及原生库逐字节相同。发布包未启用 calendarTest。
- Android 87 项离线测试通过。官网直连与 OSS 两份 APK 全量校验成功后原子切换清单。公网下载页、清单和 PublishedUpdateTest 均已核对，24 可发现 25，25 不重复提示。尚未做真机覆盖安装。
- iOS 通过宿主日期测试和 iPhone 17 模拟器日历操作，未签名 ARM64 Release 构建通过。实测截图、录屏在 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-40-ios/verified/index.html`。

## 2026-12-26 · Android Preview 26 任务卡修复

- Android 15 模拟器使用独立包名和合成数据复现 Preview 25 的问题。日期点击已到达，`AgendaBubble` 首次绘制尖角时，未限定的 `close()` 调用了同名关闭回调。将回调改名为 `dismiss`，绘图明确使用 `this.close()` 闭合路径。微课表共用这一组件。
- 原测试只确认节点存在，未触发首帧绘制。新增的触摸测试在旧代码上复现了绘制后不可见。修复后分别点击「今天」和日期，绘制弹窗并等待 600 毫秒，确认任务仍可见。Android 15 模拟器另验空白日、返回键、点外部收起、课程跳转、跨年翻月与切回首页。
- [官网下载 Preview 26](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.26-arm64.apk) 版本码 26，26,102,911 字节，SHA-256 为 `8b7912b857dada47108b7b7d5d77688e48cccdb88aeb11ac7ec6d7fcf9b714d0`。包名和签名与 25 一致，原生库和 21 个地图文件未变。测试包不带模拟数据。
- JNI 桥接与 Robolectric 在同一进程可能重复加载本机动态库，分两次运行共 88 项离线测试通过。官网直连与 OSS 已全量校验，切换清单后 PublishedUpdateTest 通过，确认版本码 25 能发现 26、26 不重复提示，应用下载的大小和摘要匹配。未在真机验证覆盖安装。iOS 本地版使用 SwiftUI 独立绘制，已通过当天任务和空白日期切换的模拟器验证。

## 2026-12-26 · Android Preview 28 已发布

- [官网下载](https://xjtu-launcher.cn/android/)和[应用内清单](https://xjtu-launcher.cn/mobile/preview/latest.json)已从 26 更新到 28。27 是本地候选，未公开发布。28 为 26,116,431 字节，SHA-256 为 `b0866e05a660026fd57ab05393a45d480337ced1c27c138af36e35b7d31f53f9`。官网直连、OSS 完整下载和签名核对通过。PublishedUpdateTest 已验证 26 和 27 能发现 28，28 不重复提示。
- 真实 WebVPN 的预约管理按钮带返回值包装，换座入口为网关根相对链接。此前解析失败触发 L06。修复使用同级 Olympus 的 Login Core 0.3.0 和 `rust/login-core-l06.patch`，构建见 README。当前卡、同源链接、有效操作和单次确认检查保留。
- 线上已复现异常、识别签到与取消入口、完成原预约取消并回查为空。修复后的 Android 模拟器读到取消后 30 分钟限制，未新增预约或执行签到。预约后签到和取消的完整流程使用合成页面回归。实体设备及线上签到未验收。

## 2026-12-27 · 第 41 版全页间距评审与实现

- 项目外评审目录为 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-41-spacing/`。打开 `index.html` 可对照原图、布局框、可见字形和滚动续屏，`proposals.html` 有 14 组独立参考稿，`间距评审.md` 与 `间距评审.html` 为方案及依据。用户已确认 14 组参考稿并同意实现。已发布的 Preview 28 不含本轮间距调整。
- 共 15 组、282 项页面及状态。237 项原生样本覆盖 214 项双端和 23 项单端状态，45 项网页另在 Android WebView、iOS WKWebView 和独立浏览器核对。覆盖常规、Android 320 dp、Android 360 dp 配合 130% 字号和 iOS XXXL，留存 1,394 张首屏、159 张续屏。87 个服务入口在 5 种原生配置下均有可见记录。
- 建议按 4、8、12、16、20、24、32 选择间距，核对控件本身占位和安全区。重点看 Android 320 dp 预约弹窗左右为 0、聊天室首条昵称与频道栏重叠、iOS 校园列表滚入状态栏、短信验证面板下方余 231.7 pt，以及外置标签与前后输入框几乎等距。
- 所有新测量使用离线测试副本及合成内容。真实预约、签到和公开发布未参与间距核验。实体设备、键盘切换和更长的线上文案仍需验证。

- 双端通过 `Spacing` 定义 4、8、12、16、20、24、32 七档。调整预约与验证弹窗、请假与核对、校园分组及安全区、今日、课表、社区和我的。宽度不足时课表固定节次列，横滑查看日期，使用顶部按钮切周。保留原主题、玻璃面板及业务操作。
- 聊天室隔离消息视口，发布资料分开滚动字段和操作区。选座偏好通过 `android/preview/seat_layout.py` 与同名 CSS 处理构建暂存副本，原始插件不变。带插件的 Android 构建需要 Python 3，iOS 在校验并解压后复用该转换。
- 实现对照见项目外 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-41-implemented/index.html`。复测覆盖 14 组参考场景及相关状态，未全量重跑首轮 282 项。Android 320 dp 弹窗左右各 16 dp，短信验证的标题、输入、继续、取消在 iOS 默认字号下依次相距约 16、16、8 pt。Android WebView 与 iOS WKWebView 五种配置的保存偏好按钮均高 46 CSS px。
- 对照页含 60 组设备与场景组合，按钮边界和文字框数据另见同目录 `间距复测.csv`。预约操作组间可见间距在 Android 默认字号下为 16 dp，360 dp 配 130% 字号时为 13 dp，按钮随字号增高，操作转为单列。未固定按钮高度。

## 2026-12-27 · Android Preview 29 已发布

- [官网](https://xjtu-launcher.cn/android/)与[应用内清单](https://xjtu-launcher.cn/mobile/preview/latest.json)已从 28 更新至 29。安装包 26,116,799 字节，SHA-256 为 `1af18592f1ce69ccdafaa2a6496c366dea2bdbf798ab9b1fa11cade53f69ad41`，沿用原测试签名。21 个选座资源均在包内。OSS 完整下载核验后才切换清单。PublishedUpdateTest 实际回下载通过，27、28 可发现 29，29 不重复提示。
- Android 自动化分开执行 hostJni、calendarTest 及线上清单测试，合计去重后通过 91 项。PhoneLayoutTest 在 150% 字号下逐列滚到周日并滚回周一，同时确认左侧节次固定。Rust 通过 40 项，未运行公网目录测速。
- 使用只读 Android 15 模拟器的独立离线用户，通过 ADB 从官网同哈希的 28 覆盖安装 29，首次安装时间未变，冷启动成功，安装后的 APK 与候选一致。未用真实账号，未进行新预约、签到或实体手机系统安装器验收。构建及验收记录位于 `~/Developer/Task_List/XJTU-Launcher-Mobile/preview-29/`。

## 2026-12-27 · Preview 29 后的第一轮核查与共享逻辑修复（历史记录）

- [25 条核查与计划](android/preview-29-feedback.md)第 9 节记录两端最新结果。第 42 稿在 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-42-p0-p1/index.html`。以下记录第 42 稿和第 43 稿评审前的工作，后续实现见下一节。
- #01 的修复在同级 Olympus 的 `xjtu-login-core/src/service/{campus,composite}.rs`。全新检出按本仓库 README 应用 L06 和校园卡两个补丁。扫码支付按扣款计算，月支出和日支出从同一批完整流水派生。扫码退款、已有负数、缺失汇总和分页异常有离线回归。
- #02、#11 新增纯本地 `teachingDay` 请求。向移动桥传入 `{"op":"teachingDay","date":"2026-12-24","courses":[[1,2],[7,8]]}`。只传该日期经过本地增删后的课程节次，数组顺序保留。返回 `periods` 为北京时间当天各节的起止分钟数，左闭右开。`active` 和 `next` 为从 0 开始的输入下标，可有并列项，仅在今天有实时状态。`roomStart` 为建议的两节组起点，过期日期和当日末节后为 null。第 11–16 节没有核准的钟点，只保留节次。接入后在跨节、前后台切换以及课程变化时重算，手动选择的教室节次优先。
- #03、#04 对默认查询和按学期或课程查询分别统一排序。普通作业记录增加 `dueSoonAtMs` 和 `endAtMs` 两个 Unix 毫秒时间戳，临期区间左闭右开，只有日期时两值为空。原始时间、标题、课程及 ID 均保留。原有首页仍有单独过滤和排序，折叠、课程名、临期标记与课表高亮尚待接入。
- #05、#07、#10 新增登录重试、取消后的迟到响应与快速切周测试，未修改登录输入框或导航。#25 在 Android 15 原版 Preview 29 加离线数据下完成地图 12 轮往返，含 4 轮最近任务恢复。拒绝上报后还能查看课表。有效会话的社区 WebView 与实体机长测尚未覆盖。测试记录与截图见第 42 稿的 `checks/`。

## 2026-12-27 · Android Preview 30 与 iOS Preview 4 已发布

- 第 42 稿和第 43 稿均已确认并实现。项目外 `~/Developer/Task_List/XJTU-Launcher-Mobile/` 下的 `review-42-p0-p1/`、`review-43-landscape/` 分别保存竖屏与横屏稿。`review-42-implemented/index.html` 提供原生实测画面、设计图链接和地图往返记录。
- 首批包含 #01、#02 和 #03、#04、#05、#10、#07、#11、#25。共享 `teachingDay` 按北京时间计算当前节次、连堂和下一节。考试与作业在两个入口按同样的规则排序，48 小时内才标记临期。课表切周分开显示同步中、保留缓存、确认无课和无缓存加载失败。校区与楼宇组合按账号校验。登录输入只保留在当次流程。关于页提供隐私、许可和手动反馈预览。
- 左右横屏使用侧栏，二级服务隐藏主导航。首页、课表、校园、个人页及主要服务按屏幕宽高分栏，平板显示更多课程或近期安排。横屏键盘弹起后保留当前输入与提交操作，旋转时保留验证进度。地图偏好样式在打包时附加至两端的选座资源。
- 构建使用同级 Olympus 的 `xjtu-login-core`，版本 0.3.0。全新检出按 README 应用两个补丁，已有旧版校园卡补丁时要核对 `Transaction::is_income`。Android 使用 `-PpreviewCode=30` 和本地 `-PseatPluginAssets`，不带 `-PcalendarTest` 打包。iOS 使用 `package-preview.sh`，独立 UI 测试目标不会链接进 IPA。
- [Android](https://xjtu-launcher.cn/android/) 版本码 30，26,275,986 字节，SHA-256 `5df5a84be321f66a6232fee0308317df3d54554e80b60f6c6349613984de9d2b`。与 29 同签名。Android 15 模拟器覆盖安装前后首次安装时间一致，夏季壁纸和玻璃镜面保留。合计 110 项不同测试通过，含官网更新程序回下载测试。
- [iOS](https://xjtu-launcher.cn/ios/) 构建号 4，9,265,183 字节，SHA-256 `560ab59c36b757b25d6df630e703ccf82bbdb5d4668af579460c61379cc711fe`。提供 ARM64 未签名 IPA 和[自签应用源](https://xjtu-launcher.cn/mobile/ios/source.json)。iPhone 17 模拟器 15 个离线场景、1 个线上更新检查通过。iPhone SE 第三代和 iPad A16 各通过 7 个专项场景。设备与模拟器目标均已编译。未做实体机自签安装及续签。
- 官网服务器的 Android 上传通道只能写入 Android 目录。iOS 复用了上版的[单次镜像任务](https://github.com/haiziyao/XJTU-Launcher/actions/runs/52090593371)，由独立发布分支核对源站 IPA 并写入 iOS 镜像目录，不涉及桌面端主分支更新。两端先回下载官网与 OSS 的版本文件，再更新各自清单、iOS 应用源和官网展示。线上页面、清单和包内容都已核验。验收记录在项目外 `preview-30/`、`ios-preview-build-04/`。Login Core 服务测试 133 项通过，共享 Rust 51 项通过，未跑公网目录测速。
- 仍需用脱敏结论核对真实校园账单、特殊调课、有效会话的社区和设备上的长期稳定性。Android 地图 12 轮进出与 4 轮恢复未复现持续白屏。系统将含预热的 13 次渲染进程退出均标记为不再需要隔离进程，状态为 0。未使用真实校园账户，未发送测试反馈，未发起实际预约或签到。

## 2026-12-28 · Android Preview 31 与 iOS Preview 5 已发布

- 沿用第 42、43 稿。两端防止校园卡把前一日的金额当成当日支出，跨午夜只额外读取一次。课表保留失败前的可用快照，失败后不会再按刚成功同步处理。横屏「我的」左栏改为上下排列。Android 还修复跨周跟随今天、点课表日期进入日程、离线第七周替换、教室查询保留手选条件和设置页返回入口。
- [Android 31](../guides/android-build.md) 的本地目录为 `~/Developer/Task_List/XJTU-Launcher-Mobile/preview-31/`，大小 26,291,298 字节，SHA-256 为 `850fcb420e119149929b95761931cc147fd15a29dea035399d006feea7980299`。Android 15 模拟器从 30 覆盖升级到 31，签名与权限相同，偏好保留。三组离线测试去重后 117 项通过。发布后实测 29、30 能发现 31，31 不重复提示，更新包回下载校验通过。
- [iOS 5](../guides/ios-build.md) 的本地目录为 `~/Developer/Task_List/XJTU-Launcher-Mobile/ios-preview-build-05/`，应用源按 IPA 生成时的 UTC 日期记为 12 月 27 日，本文按北京时间记为 12 月 28 日。未签名 ARM64 IPA 为 9,270,283 字节，SHA-256 为 `89ba3b5c88517233f5a0fd172c536e994c6be106753775d212068fd238b75fa3`。iPhone 17 模拟器通过 16 项离线流程及 1 项线上更新检查，iPhone SE 第三代和 iPad A16 各通过 7 项横屏流程。Swift 离线检查和 3 项应用源、清单生成测试通过。额外用上版 Swift 源码重建构建号 4 的模拟器测试版，确认可发现 5。
- 共享 Rust 通过 53 项，跳过公网测速，Clippy 通过。两端包内的 21 个地图文件逐字节一致。使用独立分支的 [iOS 单次镜像任务](https://github.com/haiziyao/XJTU-Launcher/actions/runs/52138540963) 同步 IPA，未改动桌面端主分支。两端的官网版本文件和下载镜像均已回下载，大小与 SHA-256 一致。已核对两个下载页、更新清单和自签应用源。
- 仍需在实体设备验证自签升级、长时间待机与内存变化，使用脱敏结果核对真实账单和调课。本次离线数据均为合成数据，未进行实际预约、签到或提交测试反馈。

## 2026-12-28 · 第 44 版空闲教室地图（第一轮离线验收）

- Android 的 `RoomMap.kt` 和 iOS 的 `RoomMapView.swift` 复用 `roomOptions`、`rooms` 和原有教务会话。原生端校验校区、楼宇、未来七天内的日期和连续两节课的起始节次，优先查询当前楼宇，随后逐栋查询地图上的其他楼宇。两端复用原有 60 秒缓存，可手动刷新。登录凭据、会话标识与验证码留在原生端。
- 兴庆校区的主楼 A 至 E、教一楼和教二楼可在目录唯一匹配后进入 3D 或 2D 视图。其他楼宇和无法确定楼层的房号按列表展示。楼层从房号推断，楼高、室内位置、桌椅均为示意。灰色表示未确认。空闲表示该时段教务排课空闲，无法据此判断现场人数。
- 在私有空间仓库运行 `node campus/classrooms/pack.cjs` 后按 [README](../../README.md) 构建。安卓工程只打包单个自包含文件，iOS 需在编译前重新运行 `python3 ios/prepare-map.py`。没有资源时两端保留原生查询，设备无 WebGL 2 时可切换到平面图。
- 在独立测试应用中用合成响应核对了 Android 和 iPhone 模拟器的楼层、房间、筛选和视图切换。未使用个人账号，实际楼宇命名、房号和实时返回结果仍需在登录后核对。

## 2026-12-28 · Android Preview 32 与 iOS Preview 6 已发布

- 两端空闲教室识别教一楼、教二楼的方向前缀和主楼负一层，保留同层不同方向的房号。教室类型筛选来自当前查询结果。1400 教室没有可靠楼层信息，保留原名供列表和搜索使用。
- 校园账号通过本机移动 Rust 入口只读查询。隔离的 Android 15 和 iPhone 17 模拟器通过临时本地通道读取同一批教务数据。两个时段的七栋楼全部匹配，两端列表的楼宇、房号、类型和容量均与查询结果一致。未保存原始响应，未在实体手机上独立登录或测量室内位置。
- [Android 32](../guides/android-build.md) 和 [iOS 6](../guides/ios-build.md) 的版本文件、清单、页面与应用源已核对。官网与 OSS 回读大小、摘要一致。仅使用[独立镜像任务](https://github.com/haiziyao/XJTU-Launcher/actions/runs/52236963485)同步未签名 IPA，桌面主分支未变动。两端教室地图和图书馆资源逐字节一致。发布包与校验记录分别位于项目外 `preview-32/` 和 `ios-preview-build-06/`。

## 2026-12-28 · 选课预览版 Android 34 与 iOS 7

- 第 45 版设计确认后接入两端。入口为「校园 → 教务 → 选课」与首页快捷方式。仅支持本科生在已登录会话内查询，支持目录、历年课表、第一轮预选和学业进度。收藏和志愿只在本机生效，没有向学校提交选退课或确认须知的操作。详见[选课技术说明](../reference/course-selection.md)及[渲染版](../reference/course-selection.html)。
- Rust 在 `rust/src/campus/selection/` 按登录会话管理查询。先读学期建立教务会话，再并行读取学业进度和选课批次。清单、推荐与可见班次人数分别排队。清单每页最多 999 个教学班，首批可搜索。Android 与 iOS 复用 `android/app/src/main/assets/selection/`，由各自的受限原生接口提供数据。按账号和身份隔离的加密存储分别保留压缩清单及预排，进度和推荐只在会话中使用。
- 本科账号只读检查覆盖目录 46,496 个课程号、73 个学期入口、115,217 个教学班和 168,286 段排课。本轮 2,082 个课程号、4,654 个教学班，回读时两端排课无差异。完整归档在项目外 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-45-courses/snapshots/20261228-current/archive/`。不要将个人归档、校园响应或本机凭据放进代码库和安装包。
- [Android 34](../guides/android-build.md) 沿用签名，覆盖安装官网 32 成功。33 仅为本地候选。Android 去重后 126 项测试通过，包含线上更新检查。多模拟器并行时一次无响应，单设备重测横竖屏 6 次以及切账号、断网和恢复均通过。Rust 64 项通过，另有 1 项计时探针默认忽略。共享页面可用 `android/tools/test-selection.cjs` 回归慢请求、学业标签及旧响应隔离。
- [iOS 7](../guides/ios-build.md) 是未签名 IPA。修复 WebKit 弹层正文高度后，iPhone 17、SE 第三代及 iPad A16 模拟器复测入口、学业筛选、详情与预排。发布后在 iPhone 17 模拟器运行的 19 项回归全部通过。独立测试目标用构建号 6 确认能发现 7，构建号 7 不重复提醒。未做实体设备自签、续签、钥匙串迁移或通过 WebVPN 登录的端到端验证。
- 版本文件、官网和 OSS 安装包、更新清单、应用源与两端共用的 8 个选课资源均已核对。通过[单次 IPA 镜像任务](https://github.com/haiziyao/XJTU-Launcher/actions/runs/52246105163)同步下载，不涉及桌面主分支。项目外的 `preview-34/`、`ios-preview-build-07/` 保存安装包，`selection-qa-20261228/发布验收.html` 保存合成截图与测试范围。

## 2026-12-29 · 自习推荐 Android 36 与 iOS 8

- 两端发布第 48 稿空闲教室。教务目录和地图匹配分开处理，只有可确认的楼宇和房号进模型。独立的中楼和缺少位置的记录保留在列表，不把中楼强行归到中一楼。首批优先常用楼宇与中楼，其他楼可从列表继续查询。未随本次发布改动成绩或场地选择页。
- 按当天作息和当前时间计算连续可用时长，跨课间需前后均空闲。教务未列空闲、返回失败或房号有歧义都会截断推荐。原生端仅向页面传下一课开始分钟，用户课表、账号和凭据不进入页面。课表不可用时隐藏对应选项。
- 本地构建准备方式见[README](../../README.md)。私有资源、合成测试和授权边界保持独立。Rust 64 项通过，1 项计时探针默认忽略。分级穷举 699,840 种组合，七种尺寸共 21 个布局场景通过。仅用合成数据验证选楼和房间状态，未实测校园在线返回、中楼房号、实体设备安装或室内位置。
- [Android 36](../guides/android-build.md) 和 [iOS 8](../guides/ios-build.md) 的版本包、官网及 OSS 回读、清单、应用源与包内共用资源已核对。[单次 IPA 镜像任务](https://github.com/haiziyao/XJTU-Launcher/actions/runs/52478142642)只承载该包的校验和同步。发布记录在项目外 `preview-36/`、`ios-preview-build-08/`、`study-qa-20261229/`。


## 2026-12-30 · Android Preview 38

- 只发布 Android Preview。37 直接交付，官网从 36 升至 38。记录位于项目外的 `~/Developer/Task_List/XJTU-Launcher-Mobile/preview-38/`。准确信息见 [Android 预览工程](../guides/android-build.md) 和该目录的 latest.json、SHA256SUMS、Preview38-任务对照.csv。
- 后续在 Android 实际应用中做增量调整和评审。课表保留日常网格，长按后才出现多选。原来的 HTML 参考稿只保留为历史资料。
- 构建时使用 JDK 23、NDK r27d 和本机打包的图书馆和空闲教室资源。首次准备 Olympus 时依次应用 README 所列四个补丁。已改过的工作区先查差异。校历只增加返回的日期范围，不额外读取其他学期课程。OpenLife 的 3 秒直连超时只作用于带类型标记的公开目录，不改变写入行为。
- Android 两组离线测试合并去重后通过 190 项。线上 PublishedUpdateTest 另行通过，36 和 37 都能发现 38，同版不再提示。官网、镜像与 APK 的 SHA-256 一致。移动 Rust 70 项通过，另行执行公共目录计时用例；校历所在模块 6 项、传输层 2 项通过。教室地图离线覆盖 699,840 组时间组合和 21 个布局。正式包没有合成登录或课表，不收录真实校园响应。
- S01 和 C01 的本次耗时在设备内显示。公共目录冷查约 515 毫秒，不代表登录后社区首屏。尚无真实账号的网络切换、学籍首开和故障恢复数据。不要按同一个错误码推断原因。

## 2026-12-30 · Android Preview 40 已发布

- 官网从 38 更新至 40，测试包和验收清单位于 `~/Developer/Task_List/XJTU-Launcher-Mobile/preview-40/`。39 在会话过期后可能重复请求学籍，请勿分发。40 保留页面级协程作用域，身份失效时清空展示状态并忽略旧请求的结果。回归覆盖其他服务撤销身份、刷新失败后重试、参考字段过期。实际账号的 S01 和 C01 根因仍待联调。
- 以原兴庆校区二维图为入口，点楼看房号和可用时间，点房间看详情。安卓入口不提供推测的楼层或建筑剖面。独立与合并楼栋目录均按明确的校方字段匹配中一、中二、中三楼。资料不足时不推断。打包需使用更新的私有教室插件。与第 38 版比对签名和座位插件，评审包与交付包的教室资源逐字节一致。
- 首页、课表、校园卡、校车、公告、场馆、学堂、考勤、网盘、通讯录等变更见 [Android 预览工程](../guides/android-build.md)。选课暂缓。安卓两套离线测试合并去重通过 230 项。线上 PublishedUpdateTest 另行通过，确认 38 和 39 能发现 40，40 不重复提示。官网按钮、更新清单、源站和 OSS 镜像均已核对。移动 Rust 85 项通过，另外单独运行公共目录计时。Android 15 模拟器完成 38 → 39 → 40 覆盖升级及启动验证。截图用隔离的合成数据，正式测试包不含评审登录或样例。

## 2026-12-30 · Android Preview 41 已发布

- 保留原兴庆校区二维图。以前只有带室内模型的建筑能在图上显示房间数据。现按校区和教务楼名映射原有建筑，地图楼宇优先查询，西二楼、东二楼与中一至中三楼不再受室内模型或首批列表数量限制。无匹配、待查、失败和确认无空闲分开处理。使用最新私有教室插件打包，图书馆选座资源与 40 逐文件相同。
- 教程位于 `android/app/src/main/java/cn/xjtu/launcher/guides/`。首次提供 128 条操作提示，按功能分为 99 组。每条提示单独编号，文案、主题或布局变动时保留原编号。增加新操作时追加未用过的编号，在实际可操作控件挂 `guideTarget`，并同步核对 `GuideCatalogTest`。避免用安装版本、显示次序、账号或页面标题作为记录键。敏感操作仍需要用户主动触发。
- `GuideHistory` 只在设备私有偏好中逐条记录已读。关闭应用或失去焦点不确认当前步骤。下一步只记当前条，跳过只记本轮同组中已挂载的剩余条目。教程中心的操作作用于选中的整组。弹层可用 `PauseGuides` 暂停引导，首页用 `LocalGuideActive` 暂停轮播。
- 安卓离线测试合并去重 242 项通过，其中 12 项涉及教程。隔离模拟器上核对了首页、课表、教程中心、空闲教室和跨安装记录。签名包从 40 覆盖安装并启动，应用 ID 和首次安装时间不变。离线评审包和签名包使用相同教室资源。交付包中不含测试数据，未连真实教务账号。官网已从 40 更新至 41，下载页、更新清单、源站及 OSS 均已核对。线上 PublishedUpdateTest 通过，39 和 40 可发现 41，41 不重复提示。iOS 清单未变。产物见 `~/Developer/Task_List/XJTU-Launcher-Mobile/preview-41/`。

## 2026-12-30 · Android Preview 42 与 iOS Preview 9 已发布

- [Android 42](../guides/android-build.md) 修复登录过期和跨周验证，合并重叠刷新请求，阻止旧会话的查询与预约重试继续执行。[iOS 9](../guides/ios-build.md) 保留更正后的校历并修复重复课程编辑。两端更新校园卡流水解析、选课拼音检索和冲突筛选。
- Android 模拟器通过 41 → 42 覆盖安装。Android 线上更新测试和 iOS 新旧构建号的更新检查均通过。官网入口、源站、OSS、清单和自签应用源均已回读。[iOS 镜像任务](https://github.com/haiziyao/XJTU-Launcher/actions/runs/52673647526)仅同步该版本。未使用真实校园账号，未做实体设备升级和自签验证。
- 产物和记录在仓库外的 `preview-42/`、`ios-preview-build-09/`、`publish-42-09/`，离线截图与基准记录在 `OfflineQA-20261230-ymPGU2/`。

## 2026-12-30 · Android Preview 43 与 iOS Preview 10 已发布

- [Android 43](../guides/android-build.md) 和 [iOS 10](../guides/ios-build.md) 包含本轮[移动端评审](reviews/course-navigation.md)的改动。查课、场馆、校车、教材和体育服务优先从现有记录和分类进入，保留课表网格、原有手势和玻璃材质。Android 另修正了窄屏账号换行和安装失败后的恢复操作。
- Android 离线回归去重 348 项通过，Android 15 模拟器完成 42 → 43 覆盖安装。公开清单与安装包检查通过，41、42 能发现 43，43 不重复提示。iPhone 17 模拟器验证 9 能发现 10，10 不重复提示。已从官网源站和 OSS 完整回下载，核对安装包、页面、两端更新清单及自签源。[iOS 镜像任务](https://github.com/haiziyao/XJTU-Launcher/actions/runs/52773317693)只同步 Preview 10。
- 产物和验证记录保存在仓库外的 `preview-43/`、`ios-preview-build-10/`、`publish-43-10/`。本轮未验证实体设备签名、续签或校园登录。A05 暂缓排查，未确认故障来源或恢复情况。

## 2026-12-31 · 接手 Antigravity 校园改造收尾（未发布）

- 按当天 12:46 用户的 8 项反馈，接续 Antigravity 额度中断的本地改动。另建第三个独立包 `cn.xjtu.launcher.campus`（Launcher(校园版)，previewCode 43）安装到 MuMu `127.0.0.1:16384`；测试过程中 `cn.xjtu.launcher.mydev` 也更新过，官方 `cn.xjtu.launcher.preview` 未动。只做本地构建与模拟器验证，没有发布或推送，没有改动桌面端仓库。
- 校园卡：`其他支出`并入`餐饮及其他`，保留超市水吧、洗浴饮水、电费网费三个独立分类；付款码/充值始终在应用内一卡通 WebView 打开（CookieManager 持久化，登录一次后复用），不再有支付宝深链或“优先支付宝”设置；内嵌网页支持按 H5 请求授予定位权限。修复总览“付款码/充值”快捷弹层关闭后无反应：`CardQuickActionSheet` 内部状态随弹层销毁，现将 `cardWebAction` 提升到 Campus 父级，关闭弹层后由父级打开 WebView；实测快捷弹层与校园卡页面两条路径均可打开一卡通登录页。
- 学籍 C01：根因是 Hello OAuth 的 `redirectUri` 被改成 `http://`，CAS 返回 Application Not Authorized，登录页没有 `fm1` 密码表单，核心报“未识别 CAS 密码登录表单”。恢复 `https://hello.xjtu.edu.cn/...`，保留 http/https 回调兼容；实测学籍可读（学院、校区、班级、院系、年级、专业）。学籍诊断折叠区增加错误分类和静态原因白名单，不记录票据、账号或响应正文。
- 总览校园卡卡片：按用户要求拆成两个同色按钮“付款码”和“充值”，分别直接打开应用内一卡通 WebView，不再走单按钮快捷弹层；两个按钮均实测可打开登录页。“校园卡”和“学习与计划”图标徽章最终放大到 64dp（图标 34dp，徽章本身可点击），学习计划“+”按钮放大到 40dp；两张卡片高度按用户红框要求增至 300dp（竖屏窄布局用 heightIn 保证内容可增长），内边距、标题（20sp）、余额（32sp）、按钮（15sp）和计划文字同步放大。
- 总览校园卡卡片“今日支出”下方空白改为内嵌数据条，显示“本月支出”和“本月日均”（复用钱包缓存，不新增网络请求；数据未到位时显示“—”）；卡片保持可点击进入校园卡详情。
- 校园跑：新增原生看板并接入校园入口；规则页不再显示 Vue 模板源码，公开规则摘要按体育中心 2018 细则/2025 通知整理，本科生满分参考改为 A20+B20（不再写 24 次）；步道乐跑 App 使用包名 `com.lptiyu.tanke`，不猜测 deep link scheme。新增 `sportsH5` 会话操作：用当前已登录核心执行 Sports SSO，把一次性回调 URL 交给 WebView，应用内可直接进入已登录的“校园智慧体育平台”；H5 会按需请求定位权限。
- 跑步记录：旧 `Run/getTermDetail` 原始字段为 `original_distance`、`used_time`、`record_status`、`start_time` 等；已在 `display_fields` 白名单和 Kotlin 解析中兼容，列表实测显示 `2.86 km · 0:17:22`、`2.23 km · 0:10:32`。
- 学年校历：改为 9 月至次年 8 月共 12 个月的学年网格，按教学周推导教学周、考试周、寒假、小学期、暑假并高亮今天；官方入口改为 `https://due.xjtu.edu.cn/xxfw/xl.htm` 并在应用内打开。旧 `https://dean.xjtu.edu.cn/jxxx/xl.htm` 已 404。
- 校园公告：新增“加载更早通知”，公告行显示日期与分类；修复 Kotlin 以字符串传入 `page` 被 Rust 误判为 `Input`，最终误显示成“认证未通过”的问题。
- 考勤：默认范围改为当前学期（termStart 至今天），学期视图自动拉取全部页并统计总记录/正常/异常，异常置顶且支持只看异常；`NORMAL`、`ABSENT`、`LATE`、`EARLY_LEAVE` 等英文状态归一为中文。
- 校园分栏：总览/学业/生活支持在右侧内容区左右滑动，分段胶囊使用弹簧位移动画，内容使用滑动+淡入切换；横屏和竖屏均可用。竖屏 `AnimatedContent` 的多个内容必须包在 Column 中，否则会叠放；已修复并由 `AdaptiveServiceTest` 覆盖。
- 验证：移动端 Rust 100 通过、1 忽略；charon transport 14 通过；Login Core 165 通过、5 忽略（跳过 HEAD 同样复现的 `cached_attendance_read_rebuilds_request_for_new_route`）；Android 考勤、公告、钱包、操作恢复、校园重设计、AdaptiveService 等相关单测通过。模拟器实测学籍、考勤（本学期 149 条）、公告加载更早、钱包分类合并与应用内一卡通登录页、学年校历及官方页面、乐跑看板与真实学期数据、分栏滑动、跑步记录距离/时长。
- 乐跑实测：应用内 `sportsH5` 单点后 WebView 直接进入已登录的智慧体育平台（显示“校园乐跑/体质测试”等）；授予定位后进入校园乐跑页，显示 A 类 40 次、B 类 0 次、跑区“西安交通大学（兴庆校区）”。点击“开始乐跑”时学校平台提示“当前不在跑步日期内，你可以自由跑，自由跑不会关联成绩”。为避免在账号里生成无效记录，未继续自由跑；计分跑步需等到学校规定的跑步日期再复测。
- 2026-12-31 23:12 体育平台故障排查：主机与模拟器访问 `https://tyxylp.xjtu.edu.cn/`、SSO 登录入口和旧规则页均返回 502 Bad Gateway；原生 `runningTerms` 返回 `Http/认证跳转/502`，因此全部体育入口显示 C01（包括校园跑、体育课、体测等依赖该站的页面）。这不是客户端代码错误；H5 中仍能显示的页面是之前加载的缓存。已做的应用侧处理：`sportsH5` 交接后清理原生 Sports 令牌缓存，避免 H5 单点与原生 API 抢会话；从“运动与场馆”分组或搜索进入校园跑统一走原生乐跑页；无数据且出错时改为单一错误卡并明确提示“学校体育平台暂时不可用（HTTP 502）”，不再显示 C01+全 0 仪表盘。待学校平台恢复后再复测原生数据与 H5 单点。
- 已知限制：内嵌跑步页首次仍可退回 CAS 登录（单点失败时）；本轮没有完成真实计分 GPS 跑步或真实支付；一卡通网页的首次登录后免登持久性仍需实际登录一次确认。
- 2027-01-01 提 PR 前以 Login Core 0.3.1 为基线复测：仅保留 0.3.1 时学籍仍报“业务回调重复跳转”，补回 Hello 的 WebVPN 路由和回调修正后恢复可读；公告“加载更早通知”可正常读取更早记录。Android 按 CI 方式运行 203 项单测（含新增校园改造用例）与 `assembleDebug` 通过，移动端 Rust 100 通过、1 忽略。
