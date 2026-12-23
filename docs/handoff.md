# 移动端开发交接

新增功能请遵循[错误提示、错误码与授权上报约定](error-reporting.md)。

## 已确认的方向

独立仓库，Android 优先，iPhone 与 iPad 共用这份仓库。沿用 Launcher 品牌与官网。移动端承担日常校园使用和社区入口，OpenLife 能否在手机上顺利打开是早期验证目标。桌面端继续正常迭代，现有 Charon 独立保留。移动端不依赖其他客户端的插件市场。

技术方向为 Kotlin + Jetpack Compose、SwiftUI、共享 Rust 业务逻辑。按功能逐步提取桌面端可复用逻辑。UniFFI 是候选方案。共享核心的最终仓库、包名、最低系统版本、签名、授权协议与发布渠道都未定。当前没有创建独立 Core 仓库。

## 当前进度

产品范围保留原生高频功能、按需启用的内置插件、内嵌 Charon 的生态服务与平台系统扩展。按需开发，先验证现有 Login Core 和 Charon 的复用，不预建 Launcher Core。参见[岱宗盒子源码研究](dzhz-architecture.md)和[移动端视觉与动效评审要点](mobile-design-review.md)。Android 首轮按已确认的第七版原型实施。

已建立 rust/ 移动端 crate，接入相邻 xjtu-olympus 工作区的 xjtu-login-core（版本号仍为 0.1.1，含未发布的图书馆服务），完成周课表离线验证。已建立 [Android 预览工程](android-preview.md)，以 JNI 接入 Login Core 的账号、交互验证和按周课表，保留第三版月历和 A 格子。旧 Charon 的 APK、版本号、签名、设计稿及测试结果均不属于本项目。

首版 Android 测试包必须支持应用内检查更新，按[手机升级验收](android-updates.md)验证同签名覆盖安装和数据保留。不要等到第二版才加入更新入口。

项目外 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-05/` 的 Launcher.html 是全功能交互评审稿，Gallery.html 汇总 56 张页面与状态预览。以第三版月历和 A 课程格子为基础，新增页面、五栏导航及模拟更新供评审。全部使用合成数据，尚未接入学校服务或真实 APK 安装。

社区以 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-07/Launcher.html` 为准。底栏中央的社区入口略放大，默认打开 Welcome，聊天室由 Chat 提供，文章由 OpenLife 提供。首版计划通过内嵌的 xjtu-charon-core 访问三站，用 WebView 展示现有网页，站点继续维护页面和交互。暂缓原生重写和移动端专项适配。评审稿从 Olympus 网页源码生成离线快照，使用合成数据，未验证真机访问、登录态或消息收发。

新会话从本仓库打开。相邻目录按以下方式只读核对，远端代码可能不含本地改动。

~~~sh
git status --short --branch
git -C ../XJTU-Launcher status --short --branch
git -C ../xjtu-olympus status --short --branch
~~~

[源码导读](source-map.md) 记录了交接时的版本和路径。若找不到相邻仓库，先用合成数据验证业务边界。Android 和 Apple 工具链状态需重新检查，不沿用 Charon 的构建假设。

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

[Swift 与共享 Rust 课表](ios-preview.md)已在 macOS 和 iOS 26.5 的 iPhone 17 模拟器跑通。Xcode 26.6 已安装，使用 ios/check-targets.sh 指定开发目录。真机目标已编译链接，尚未签名或在实体设备运行。视觉沿用 Android，优先处理安全区。仓库外 ~/Developer/Task_List/XJTU-Launcher-Mobile/review-25-iphone/ 基于 review-22-unified 生成首页与课表对照，用户已确认该版首页和课表并同意开始 SwiftUI 实现。ios/App 已接入离线 Rust 课表，入口见 ios/run-simulator.sh。已接入登录、社区、校园、我的及本地课程编辑，Android JNI 与 iOS UniFFI 共用 Rust 操作路由。真机签名、真实账号和线上预约仍未验证。发布边界见 [iOS 说明](ios-preview.md)。

## Android Preview 17 校园网选路修复（已发布）

LauncherApplication 监听默认网络切换、断开和系统联网验证状态变化，合并事件后从后台通过 JNI 通知当前会话。清除 Login Core 的 60 秒探测缓存，重置 Charon 各节点的直连失败冷却。登录预热或换网后，Android 首次匿名探测未确认直连时，等待 3 秒再探测一次。换网或退出时取消旧的预热等待。仅重试匿名探测，不重放业务请求。

真机待验收：自动模式下分别测试校园 Wi-Fi 冷启动、蜂窝切到校园 Wi-Fi、完成门户认证、切回蜂窝。使用受限校园服务和社区新请求观察通道，避免缓存命中干扰。Login Core 仍要求本研两个考勤入口在各自 1.5 秒内返回匹配的 CAS 跳转，持续单点故障仍可能走 WebVPN。手动通道设置保持原行为，社区由 Charon 独立自动选路。

2026-12-22 已发布 0.1.0-preview.17（ARM64）。与 Preview 16 的签名和图书馆资源一致。官网 Android 下载入口和更新清单已核对，OSS 全量下载及 PublishedUpdateTest 通过。APK 共 23395195 字节，SHA-256 为 `4540610d486d572d6fc972e71a7445bf44beaa6593af334629e48c7c57122b97`。实体设备覆盖安装和校园网实测仍待验证。

## Android Preview 18（已发布）

2026-12-22 发布 0.1.0-preview.18（ARM64）。保留 Preview 17 的校园网补丁。首页四季背景延伸到月历和快捷栏背后，按可用宽度移动周数标签，月历随内容增高，快捷栏为搜索键预留独立空间。独立「外观与壁纸」页在壁纸选择后增加桌面六色、RGB 自定义及跟随主题。过亮颜色在界面上加深，保留原色值。自选壁纸隐藏季节印花，未保存过面板不透明度时默认 80%。

56 项本地测试通过，另有 PublishedUpdateTest 在发布后通过。签名、原生库和非编译配置的 assets 与 Preview 17 一致。官网 Android 页面、更新清单及 OSS 全量下载已核验。APK 共 23411583 字节，SHA-256 为 `0c5de4d9f0e297f5100e45f40ea2d365b3e1116d60aac0f3822d2e1764c5c63d`。待用户反馈机型复测壁纸与大字效果、真机覆盖安装及实际校园网切换。

## Preview 18 后的本地排查（未发布）

- Android 反馈在点「预约此座位」后、确认框出现前返回 LibraryUnknown。此路径的 prepare 会检查分区、空座、我的预约，尚未向学校写入。CampusTools 对 prepare 和 current 的 LibraryUnknown 延迟 600 ms 复查一次，同一时间只接受一次座位操作。confirm 不重试。未识别的页面继续阻止预约，不能推断为无预约。离线测试覆盖复查成功、已有预约、座位被占用、持续无法核实、确认请求不重放。未做真实预约或取消。待核实持续报错时学校的空记录提示和页面结构。
- 项目外 review-32-calendar/日历.html 为交互评审稿。翻月只改变浏览月份，返回首页回到今天，参照 review-22-unified 的 position() 处理尖角、贴边、上下翻转。正式 UI 尚未实现，待确认。原型在 320 至 430 宽度的五种浏览器视口测试了六个月份。

### 图书馆纯历史页排查（隔离验证）

桌面端 src-tauri/src/school/library_booking.rs 的 no_active_card_means_no_reservation 和 XJTUToolBox/test/library/test_booking_parse.py 的 test_history_page_without_well_returns_none 均覆盖仅有 div.notwell 历史卡的页面。Login Core 原 parse_current 在无 div.well 且没有明确空状态文字时返回 LibraryUnknown。使用合成的「超时未入馆」历史卡在 prepare 阶段复现，未向学校写入。相同页面重复查询不能解决。两条网络通道共用解析器，线上具体页面与通道尚不确定。

隔离补丁和测试日志位于 ~/Developer/Task_List/XJTU-Launcher-Mobile/library-preflight/，history.patch 相对 xjtu-olympus 根目录。检查完整历史卡、终态、冲突记录和操作入口，保留确认前复核与单次提交。隔离测试通过核心 54 项、移动端 Rust 29 项，跳过公网计时 1 项。尚未更改相邻仓库或发布。

## Android Preview 19（已发布）

2026-12-22 经用户授权将纯历史预约解析补丁写入相邻 xjtu-olympus 的 Login Core，并按 review-32-calendar 实现首页交互及尺寸调整。上文的隔离验证和未发布状态为历史记录。详见 [Preview 19 验收记录](preview-19.md)。本次只发布移动端测试包，未推送源码或发布依赖库。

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
