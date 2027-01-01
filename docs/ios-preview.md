# iPhone 与 iPad SwiftUI 预览版

[下载 Preview 10 未签名 IPA](https://xjtu-launcher.cn/download/ios-preview/Launcher-0.1.0-preview.10-unsigned.ipa) · [自签应用源](https://xjtu-launcher.cn/mobile/ios/source.json) · [安装说明](https://xjtu-launcher.cn/ios/) · [应用内清单](https://xjtu-launcher.cn/mobile/ios/preview/latest.json)。

构建号 10，适用于 iOS 和 iPadOS 16 及以上 ARM64 设备，10,305,094 字节，SHA-256 为 `85c660a642c175b7f842a192d2cb566571de6eed59aa1144c90cd5f02f04b6bc`。官网和 OSS 已回下载核对。用户需要自行签名，模拟器验证未覆盖实体设备上的自签安装、续签或钥匙串迁移。

## Preview 10 · 2026 年 12 月 30 日

按开课状态浏览「我的课程」，选课后查看作业和资料。选课支持分类浏览，教材可以从课表选课名，场馆可以按校区和运动项目查找。改进小屏、横屏和部分数据加载失败时的提示。

真机目标构建和未签名 IPA 校验通过。官网应用源及更新清单已回读。iPhone 17 模拟器验证构建号 9 能发现 10，10 显示已是最新版本。

## Preview 9 · 2026 年 12 月 30 日

[下载历史版本](https://xjtu-launcher.cn/download/ios-preview/Launcher-0.1.0-preview.9-unsigned.ipa)，9,924,138 字节，SHA-256 为 `3d7c3e826e73b13887fa0d35776e16f7c8a0cd37b8c3b3cf6ed74bfec7519742`。

切换多周或离线重启后保留最新校历。修复重复编辑本地课程后删除又出现的问题。校园卡按北京时间和交易时刻排列流水。选课支持手动刷新学期，改进拼音首字母搜索和节次冲突筛选。

已验证真机目标构建、未签名 IPA 和自签应用源。iPhone 17 模拟器测试目标中，构建号 8 能发现 9，9 不重复提示。

## Preview 8 · 2026 年 12 月 29 日

[下载历史版本](https://xjtu-launcher.cn/download/ios-preview/Launcher-0.1.0-preview.8-unsigned.ipa)，9,824,255 字节，SHA-256 为 `9b58ecd02851c1cb3f62c80f87fcc1e8b129e0201c89d58f7985c44ec745aaeb`。

空闲教室补查中楼，按当前时间和连续空闲时长[推荐自习室](../README.md#找自习室)。若已同步今天的课程，只向页面提供下一节课的开始分钟。设定时长后可以在本楼和本校区中切换。

iPhone 17 模拟器用合成数据验证横屏手动选择第 3–4 节、全天筛选、搜索定位、2D 与 3D 切换和跨校区列表。核对官网安装包、镜像、清单与自签应用源，模拟器的构建号 7 可发现更新，8 不重复提醒。

## Preview 7 · 2026 年 12 月 28 日

本科生可在「校园 → 教务 → 选课」或首页快捷方式中打开[选课与预排](course-selection.md)。清单先显示，可见班次人数单独更新。支持拼音搜索、学业缺口筛选、历年开课、收藏、志愿排序和按周检查冲突。预排只保存在本机。

修正 WebKit 弹层正文高度，在 iPhone 17、iPhone SE 第三代及 iPad A16 模拟器复测选课。Swift 离线检查、3 项清单生成测试通过。发布后在 iPhone 17 模拟器重跑全部 19 项，零失败、零跳过。用独立模拟器测试目标核对线上更新，构建号 6 提示发现 7，构建号 7 显示「已是最新版本」。

## Preview 6 · 2026 年 12 月 28 日

[下载历史版本](https://xjtu-launcher.cn/download/ios-preview/Launcher-0.1.0-preview.6-unsigned.ipa)，9,534,230 字节，SHA-256 为 `247dcdbfc8099c4673420becca99b64a3b33b09ae24508c0d423525a798a2525`。

「校园 → 教务 → 空闲教室」支持兴庆校区主楼 A 至 E、教一楼和教二楼的 3D 与 2D 视图。可以按日期、节次、容量和教室类型筛选，或搜索房号。楼层按房号推断，室内布局为示意。未定位的教室保留在列表，空闲按排课判断，不提供实时人数。

Swift 离线校验和应用源生成测试通过。iPhone 17 模拟器核对校园入口、切换楼层、房号详情、2D 和 3D 切换、横竖屏与跨校区列表。发布后用构建号 5 的模拟器测试目标验证可发现 6，构建号 6 显示已是最新版本。

## Preview 5 · 2026 年 12 月 28 日

课表手动刷新失败时保留上次内容，再次查看该周会重新同步。校园卡查询若跨过上海时间零点且返回旧日期，自动重新读取一次，仍过期时提示刷新。手机横屏下「我的」左栏改为头像在上、账号和操作在下，小屏也能读全账号状态。

Swift 离线检查与 3 项清单生成测试通过。iPhone 17 模拟器通过 16 项离线流程和 1 项线上更新检查，iPhone SE 第三代与 iPad A16 模拟器各通过 7 项横屏流程。一次 iPad 复测中 XCTest 等待键盘动画结束通知超时。新建的 iPad 模拟器分两组跑完 7 项，登录重试、通道切换、验证码旋转和退出确认均通过。另用上版 Swift 源码重建构建号 4 的模拟器测试版，确认其提示更新到 5，构建号 5 显示「已是最新版本」。官网、应用源、应用内清单和下载镜像都已核对。

## 本地运行

在 Apple 芯片 Mac 上启动一台 iPhone 模拟器，从仓库根目录运行 `./ios/run-simulator.sh`。也可以运行 `DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer xcrun simctl list devices available` 查找设备，使用 `SIMULATOR_UDID=<设备标识> ./ios/run-simulator.sh` 启动指定设备。默认进入校园登录，附加 `-demo -showWeek` 可直接进入离线周课表。

脚本先生成绑定、运行离线检查，再构建并启动“交大 Launcher”。首次在 Xcode 里打开 ios/Launcher.xcodeproj 之前先运行 `python3 ios/prepare-map.py` 和 `./ios/check-targets.sh`，修改 Rust 或清除构建目录后也要重新生成。工程依赖同仓库 Android 四季背景资源，预览使用调试静态库和临时包名 cn.xjtu.launcher.ios.preview。图标沿用 Android 方案，尚未配置发布签名。

- 首页左右滑动切月，点日期看日程，右上角图片按钮进入外观与壁纸。微课表跟随选中日期所在周。待办和考试支持本机添加、完成和左滑删除。搜索按课程名或教室匹配。
- 课表左右滑动切周，也可点周次打开四列五行的选周面板或回到本周。默认显示工作日，可以展开周末。页面按上海时区显示设备当前日期。样例学期以外的周没有课程，可切到示例学期第 16 周查看课程。
- 离线体验使用合成课表。校园登录通过 UniFFI 调用共享 Rust 服务，支持验证码、身份选择、课表同步和加密缓存。界面基于第 40 和 41 稿，首批反馈修复和横屏分别采用第 42、43 稿。
- 校园提供成绩、考试、作业、校园卡、空闲教室、公告和图书馆地图与列表预约。社区提供聊天室与 OpenLife 浏览、Markdown 编辑与预览、本机草稿与 Markdown 导出，真实投稿待验证。我的支持外观、字体、头像、账号管理及检查更新。

## Preview 4 的横竖屏与离线回归

客户端支持 iOS 16 及以上，iPhone 开放左右横屏，iPad 支持四个方向。一级页面在横屏下使用侧栏。首页按日期、课表按课程、校园按分类、教室按筛选条件分栏。登录输入随键盘收起无关控件。键盘隐藏后恢复通道和身份选择。课表、教室和日程的时间判断以北京时间为准。

`Tests/qa-project.py` 生成的独立目标设置 `LAUNCHER_UI_TESTS`，使用 `Tests/UITestSession.swift` 提供内存会话、合成日程、账单和校区，手动反馈请求不会发往官网。`DeviceQA` 覆盖切屏后继续验证、手动反馈预览、切周失败及空课表、地图偏好和校园服务。正式包不链接测试会话。`package-preview.sh` 在生成未签名 IPA 前校验地图、许可、编辑器以及测试标识。

已在 iOS 26.5 模拟器上通过 iPhone 17 的 15 个离线场景，以及 iPhone SE 第三代、iPad A16 各 7 个专项场景。另在发布后通过 iPhone 的检查更新流程。设备之间有重复场景。详见[首批反馈处理结果](preview-29-feedback-plan.md)。

## 对齐 Android Preview 24 的本地开发版及 Preview 25 日历修复

在[双端体验对照](ios-android-parity.md)中查看开发版、归档包和测试范围的区别。当前对照稿位于项目外的 `~/Developer/Task_List/XJTU-Launcher-Mobile/review-40-ios/`。该节记录 Preview 4 之前的开发状态，当时分发的是 iOS Preview 3。

- 按第 32 版日历稿区分深色的今天和浅色的查看日。翻月不选同号日期，点日期或「今天」弹出任务卡，切回首页恢复当天并收起卡片。跨上海时间午夜或恢复前台时重新核对当天。
- 微课表点课程显示该节次的安排，点课程详情可进周课表。作业、考试首次失败与空列表分开显示，刷新失败时保留并标明旧记录。首页组件至少选择一项，点「完成」才保存。
- 五栏使用同一套季节配色、图案、主题色与按压反馈。外观支持自选 RGB、壁纸和头像裁剪。系统「减弱动态效果」会减少缩放、滑入和弹簧动效。离线社区里的频道与文章标有「离线示例」，打开站点仍需登录。
- 校园目录经 Rust 桥接读取，离线测试检查 71 项查询和 16 项操作的解析、分组和标识。点击办理前需预览再确认。服务是否开放以学校和当前账号为准。
- 首次技术问题仅在内存中保留一条。用户允许后才会提交错误码和版本，可在「我的」关闭。业务拒绝不触发技术反馈。测试使用内存发送器。

## 已归档的 preview.3 与 Android preview.16

- 配套 Olympus 分支为 `codex/mobile-preview-16`。登录核心在图书馆记录页识别“暂无入馆申请”，遇到登录表单或含糊的页面仍不允许直接提交。重试只针对空座读取，每个请求按自身编号返回。无效状态不能代替空集合。
- 地图默认显示二层，可输入完整座号跨层定位。示例空座不会发起预约。手动重查与自动恢复由随包地图处理。
- 首页季节图仅使用卡片与快捷入口之间的空白。考试时间支持日期重复、斜杠和括号备注，无法解析的日期不会写入日历。
- OpenLife 通过校验会话的本机回环服务提供 `/write` 和 `/_reader/writer.js`。编辑器脚本和文档来自 Android 包内相同文件，签名前校验它们已链接进主程序。页面不允许自行发送网络请求。草稿按账号保存在设备上，公开投稿须经过原生确认，失败后保留草稿。

## 离线验证

在仓库根目录运行 `./ios/check.sh`。需要 macOS、Swift 6、Rust 及相邻 Olympus 的 charon/core、charon/transport 和 proto（`df7fbef`）；Login Core 固定为 0.3.0，两个 Cargo 清单都通过 `[patch.crates-io]` 引用同级 Olympus 工作区。全新检出后先按 [README](../README.md) 核对 L06 和校园卡补丁。首次构建由 Cargo 下载锁定的依赖，之后可用 `CARGO_NET_OFFLINE=true ./ios/check.sh`。生成的 Swift、头文件和测试程序放在 ios/build，Rust 单独使用 ios/target，避免覆盖 Android 宿主测试的 JNI 动态库。

- Apple 的独立 Cargo 清单关闭默认 android-bridge，启用 offline-demo 和 live-services。JNI 和 Swift 读取 rust/src/demo.rs，按 Unix 纪元以来的天数传入周一。第 1 周从 2026-09-07 开始，共 20 周。合成课程经过共享 normalize 过滤和排序。Android 正式登录查询保持原路径。
- UniFFI 0.33 生成 Swift 接口，宿主测试静态链接。每次查询独立持有 WeekRequest。Swift 取消时通知 Rust，测试在 5 秒模拟延迟期间取消，要求 2 秒内退出、活动计数归零并能重新查询。真实网络取消和账号隔离仍需另验。
- 本机 Apple Silicon、Swift 6.3.3 的一次离线运行中，首次查询约 1.44 ms。计时从发起调用到 Swift 拿到课程，未计进程启动。未测 App 冷启动。首个真机未签名 IPA 为 6,873,466 字节。

## 设备和模拟器构建

本机使用 Xcode 26.6（17F113），iPhoneOS 与 iPhoneSimulator SDK 均为 26.5。Rust 需要 aarch64-apple-ios 和 aarch64-apple-ios-sim。系统默认仍为 Command Line Tools，脚本通过 DEVELOPER_DIR 使用 /Applications/Xcode.app/Contents/Developer，可按需覆盖。

在项目根目录运行 `./ios/check-targets.sh`。脚本先生成绑定并执行 macOS 离线测试，再编译 Rust 静态库，使用 Swift 6 链接两个 ARM64 测试程序并显示目标平台。两种目标已经编译链接通过。测试工具使用 ContinuousClock，测试最低版本设为 iOS 16，iPhone 预览版最低为 iOS 16。

要在已经启动的 iPhone 模拟器上运行测试，设置 `SIMULATOR_UDID` 为对应设备标识后运行同一脚本。仅有一台已启动的模拟器时可用 `SIMULATOR_UDID=booted ./ios/check-targets.sh`。脚本不会自动创建设备或下载运行时。真机签名和真实查询待验证。完整 App 已通过模拟器和未签名真机目标的 Release 构建。

## 真机测试包

在仓库根目录运行 `./ios/package-preview.sh`。脚本重新生成 Swift 绑定、运行宿主测试并构建 arm64 真机 Release，在 `ios/build/preview.*/` 下生成未签名 IPA 和 latest.json。该命令不执行发布。签名时须使用匹配的证书、应用标识和描述文件，首次运行需检查钥匙串读写。模拟器测试不能代替真机验收。

官网版本清单使用 `/mobile/ios/preview/latest.json`，与 Android 的 `/mobile/preview/` 隔离。先核对版本包字节和 SHA-256，再更新清单。不可将测试包写入 Android APK 目录或覆盖桌面端 latest.json。新版本须递增构建号。

## AltStore Classic / SideStore 应用源

`./ios/package-preview.sh` 同时在该次打包目录生成 `source.json` 和 `icon.png`，不自动发布。仅使用已有未签名包时，可运行 `python3 -I ios/preview-manifests.py <IPA路径> --output <新目录> --notes '更新说明'`，无需重新编译。离线测试：`python3 -I ios/Tests/test_preview_manifests.py`。

- 通过[开发者工具](../dev-tools/README.md)递增 `CURRENT_PROJECT_VERSION`，更新说明来自 `dev-tools/release.json`。应用源只列当前构建；`version` 和 `buildVersion` 分别取包内短版本和构建号，`marketingVersion` 为预览版展示名。日期取 IPA 修改时间（UTC）。新增扩展或签名权限前需同步核对 `appPermissions`，现有脚本只从主应用提取隐私用途说明。
- 获得发布授权后，先部署 IPA 到 `/mobile/ios/preview/`、图标到 `/mobile/ios/icon.png`；核对下载内容和摘要，再分别部署 `/mobile/ios/preview/latest.json` 和 `/mobile/ios/source.json`。前者供客户端检查更新，后者供自签工具订阅。不要上传 Payload 或整份构建目录。
- 真机验收：用兼容工具添加 `https://xjtu-launcher.cn/mobile/ios/source.json`，从源安装旧构建，用合成数据设置待办和壁纸，刷新签名后确认仍是旧版本。发布新构建后检查能否发现更新、覆盖安装及保留数据，另验钥匙串访问。后台续签由工具处理，不保证成功，也不代表自动安装新版。

## 地图与交互测试

优先按[开发者手册](../dev-tools/README.md)使用团队资源 ZIP，包含同源图书馆输入和教室地图。兼容旧的本机方式，准备脚本核对本地 `Launcher-0.1.0-preview.24-arm64.apk`。准备脚本优先使用本地 Android 发布包，也可通过 `LAUNCHER_MAP_APK` 指定文件。没有本地副本时不下载地图，模拟器使用空资源目录，正式预览打包需要提供本地副本。先校验固定 SHA-256，再将 seat-plugin 和两份许可证提取到忽略的构建目录。升级地图需要同时核对包摘要和桥接协议。打包时会比对资源目录。

- 登录页选择离线体验，点击首页图书馆，在 2D 与 3D 间切换。快速查找使用示例空座，点预约只展示测试提示。离线数据不可用来判断真实空座。
- 已登录时通过当前会话的 libraryBooking snapshot 获取学校返回的空座。网页只能请求查询和预约预览。原生端负责操作校验和确认，验证码、密码和预约令牌不进入地图。
- 扫码请求系统相机权限，只接受学校座位格式的二维码。无法使用相机时回地图输入座号。智能选座仅保存人数、偏好及自动签到开关。开启开关后仍需在本次预约弹窗勾选已到馆。预约回读成功后才检查签到入口和座位，签到结果单独显示。换座不先取消，确认请求不会自动重放。
- 在已启动的 iPhone 17 模拟器上运行 `SIMULATOR_UDID=<UUID> ./ios/check-ui.sh`。测试构建使用 cn.xjtu.launcher.ios.localqa，首次运行使用干净的测试容器。默认只跑离线体验。测试用固定示例周和隔离的本机修改。没有地图时跳过地图浏览、跨楼层搜索及横屏地图三项。显式加 `VERIFY_PREVIEW=1` 才同时检查官网公开清单。截图保存在 ios/build/QAData/Logs/Test 的 xcresult 中。
- 该测试使用模拟器架构和独立标识。发布包的真机安装、登录、实时空座、预约、取消和发帖必须单独验证，不能从离线测试结果推断。
