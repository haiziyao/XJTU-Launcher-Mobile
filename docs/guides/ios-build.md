# iOS 与 iPadOS 构建与测试

支持 iOS 和 iPadOS 16 以上的 ARM64 设备。查看[自签安装说明](https://xjtu-launcher.cn/ios/)、[下载与使用](../../README.md#下载与使用)和[历次实测](../archive/ios/preview-history.md)。

## 本地运行

在 Apple 芯片 Mac 上启动一台 iPhone 模拟器，从仓库根目录运行 `./ios/run-simulator.sh`。也可以运行 `DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer xcrun simctl list devices available` 查找设备，使用 `SIMULATOR_UDID=<设备标识> ./ios/run-simulator.sh` 启动指定设备。默认进入校园登录，附加 `-demo -showWeek` 可直接进入离线周课表。

脚本先生成绑定、运行离线检查，再构建并启动“交大 Launcher”。首次在 Xcode 里打开 ios/Launcher.xcodeproj 之前先运行 `python3 ios/prepare-map.py` 和 `./ios/check-targets.sh`，修改 Rust 或清除构建目录后也要重新生成。工程依赖同仓库 Android 四季背景资源，预览使用调试静态库和临时包名 cn.xjtu.launcher.ios.preview。图标沿用 Android 方案，尚未配置发布签名。

- 首页左右滑动切月，点日期看日程，右上角图片按钮进入外观与壁纸。微课表跟随选中日期所在周。待办和考试支持本机添加、完成和左滑删除。搜索按课程名或教室匹配。
- 课表左右滑动切周，也可点周次打开四列五行的选周面板或回到本周。默认显示工作日，可以展开周末。页面按上海时区显示设备当前日期。样例学期以外的周没有课程，可切到示例学期第 16 周查看课程。
- 离线体验使用合成课表。校园登录通过 UniFFI 调用共享 Rust 服务，支持验证码、身份选择、课表同步和加密缓存。界面基于第 40 和 41 稿，首批反馈修复和横屏分别采用第 42、43 稿。
- 校园提供成绩、考试、作业、校园卡、空闲教室、公告和图书馆地图与列表预约。社区提供聊天室与 OpenLife 浏览、Markdown 编辑与预览、本机草稿与 Markdown 导出，真实投稿待验证。我的支持外观、字体、头像、账号管理及检查更新。

## 离线验证

在仓库根目录运行 `./ios/check.sh`。需要 macOS、Swift 6 和 Rust。Apple 端通过仓库内的共享 Rust 模块接入 Login Core 和两个 Charon 库，依赖来源见 [ios/rust/Cargo.lock](../../ios/rust/Cargo.lock)。首次构建由 Cargo 下载锁定的依赖，之后可用 `CARGO_NET_OFFLINE=true ./ios/check.sh`。生成的 Swift、头文件和测试程序放在 ios/build，Rust 单独使用 ios/target，避免覆盖 Android 宿主测试的 JNI 动态库。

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

- 通过[开发者工具](../../dev-tools/README.md)递增 `CURRENT_PROJECT_VERSION`，更新说明来自 `dev-tools/release.json`。应用源只列当前构建；`version` 和 `buildVersion` 分别取包内短版本和构建号，`marketingVersion` 为预览版展示名。日期取 IPA 修改时间（UTC）。新增扩展或签名权限前需同步核对 `appPermissions`，现有脚本只从主应用提取隐私用途说明。
- 获得发布授权后，先部署 IPA 到 `/mobile/ios/preview/`、图标到 `/mobile/ios/icon.png`；核对下载内容和摘要，再分别部署 `/mobile/ios/preview/latest.json` 和 `/mobile/ios/source.json`。前者供客户端检查更新，后者供自签工具订阅。不要上传 Payload 或整份构建目录。
- 真机验收：用兼容工具添加 `https://xjtu-launcher.cn/mobile/ios/source.json`，从源安装旧构建，用合成数据设置待办和壁纸，刷新签名后确认仍是旧版本。发布新构建后检查能否发现更新、覆盖安装及保留数据，另验钥匙串访问。后台续签由工具处理，不保证成功，也不代表自动安装新版。

## 地图与交互测试

优先按[开发者手册](../../dev-tools/README.md)使用团队资源 ZIP，包含同源图书馆输入和教室地图。兼容旧的本机方式，准备脚本核对本地 `Launcher-0.1.0-preview.24-arm64.apk`。准备脚本优先使用本地 Android 发布包，也可通过 `LAUNCHER_MAP_APK` 指定文件。没有本地副本时不下载地图，模拟器使用空资源目录，正式预览打包需要提供本地副本。先校验固定 SHA-256，再将 seat-plugin 和两份许可证提取到忽略的构建目录。升级地图需要同时核对包摘要和桥接协议。打包时会比对资源目录。

- 登录页选择离线体验，点击首页图书馆，在 2D 与 3D 间切换。快速查找使用示例空座，点预约只展示测试提示。离线数据不可用来判断真实空座。
- 已登录时通过当前会话的 libraryBooking snapshot 获取学校返回的空座。网页只能请求查询和预约预览。原生端负责操作校验和确认，验证码、密码和预约令牌不进入地图。
- 扫码请求系统相机权限，只接受学校座位格式的二维码。无法使用相机时回地图输入座号。智能选座仅保存人数、偏好及自动签到开关。开启开关后仍需在本次预约弹窗勾选已到馆。预约回读成功后才检查签到入口和座位，签到结果单独显示。换座不先取消，确认请求不会自动重放。
- 在已启动的 iPhone 17 模拟器上运行 `SIMULATOR_UDID=<UUID> ./ios/check-ui.sh`。测试构建使用 cn.xjtu.launcher.ios.localqa，首次运行使用干净的测试容器。默认只跑离线体验。测试用固定示例周和隔离的本机修改。没有地图时跳过地图浏览、跨楼层搜索及横屏地图三项。显式加 `VERIFY_PREVIEW=1` 才同时检查官网公开清单。截图保存在 ios/build/QAData/Logs/Test 的 xcresult 中。
- 该测试使用模拟器架构和独立标识。发布包的真机安装、登录、实时空座、预约、取消和发帖必须单独验证，不能从离线测试结果推断。
