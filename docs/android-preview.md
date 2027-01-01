# Android 手机测试

Android 8 及以上的 ARM64 测试构建，暂用包名 `cn.xjtu.launcher.preview`。用于验证第七版交互、JNI 和更新流程。首次启动请登录校园账号。课表按上海时区取当周，自动选路、校内直连、WebVPN 可选。preview.8 起，登录成功后保留一份本机加密快照，重启后恢复已同步的最近六周课表并尝试自动登录。旧版升级后需先成功登录一次。默认纯色背景。壁纸和头像需确认裁剪后才在本机保存。旧版壁纸 URI 仍可读取。

## Preview 43 · 2026 年 12 月 30 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.43-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。版本码 43，27,770,127 字节，SHA-256 为 `e2b4bdd1e9d6a4a971e65022804811a408dbe497f6bde209161e661531c1b51f`。

- 「我的课程」可以按开课状态筛选。查课程作业、资料或回放时先选课，选课从分类进入。教材支持从课表选课名，也保留按书名检索。
- 场馆按校区和运动项目筛选，校车按日期和方向选班次。改进窄屏和大字号下的显示，个人页优先给账号文字留出空间。
- 短暂中断的更新下载可重新获取地址并重试一次。安装器取消或失败后可再次检查，升级结果按启动后的实际版本确认。详见[更新说明](android-updates.md)。

Android 15 ARM64 模拟器完成 42 → 43 覆盖安装，保留了深色模式与玻璃效果。签名、应用 ID、首次安装时间及安装文件摘要均已核对。348 项离线测试通过。上线后确认 41 和 42 能发现 43，43 不重复提示。未验证实体设备安装流程或真实校园登录。

## Preview 42 · 2026 年 12 月 30 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.42-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。版本码 42，27,642,135 字节，SHA-256 为 `6b8c3e729019a8675c45a95ba6304cb95a85a72546aac6bd909b9fac60a2db7e`。

- 登录验证跨过周一时，按实际选择的周次同步课表。校园服务报告会话过期后可以重新登录，保留上次同步的周课表。
- 连续刷新相同周次、成绩、考试或作业时合并重叠请求。预约后丢弃旧空座结果，退出后取消排队中的确认和重试。
- 校园卡按北京时间归类流水，修复同一分钟内的排序。选课刷新时重新读取学期，改进多音字拼音首字母搜索、节次范围识别和单双周冲突筛选。

Android 15 ARM64 模拟器从 41 覆盖安装，签名、应用身份和首次安装时间一致。257 项离线测试通过。官网上线后验证 40 和 41 能发现 42，42 不重复提示。

## Preview 41 · 2026 年 12 月 30 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.41-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。版本码 41，27,623,503 字节，SHA-256 为 `ef0398fd5a1f5e060206e39059f077a5ce11ae95bc28799b74133f0f4b00301a`。

- 首次进入功能时，手绘圈和箭头指向当前可见的操作位置。首页先显示当天日程，读提示期间暂停轮播。课表选择当前能点的空白格。登录验证、键盘与弹层占用窗口时暂缓引导。
- 「下一步」和「知道了」记录当前提示。「跳过」或系统返回只跳过本轮当前页面可见的剩余提示。退出进程或临时切换窗口不会确认未读项。「我的 → 应用 → 使用教程」支持查找、按功能标记已读和安排重看。
- 教程编号与安装版本分开。已读状态仅存在本机，覆盖安装保留。更换设备、清空应用数据或卸载后重新安装会重新开始。
- 兴庆校区二维图增加西二楼、东二楼等教务教学楼，保留中一、中二、中三楼。查到楼名和房间后可查看连续空闲时段，点「校区概览」返回。目录无法确认、查询中或失败时不填虚假的零间数。仅有教务目录、缺少可靠位置的楼仍可从列表查询。图书馆座位预约流程不变。

## Preview 40 · 2026 年 12 月 30 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.40-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。版本码 40，27,570,999 字节，SHA-256 为 `f3da98b3825f2859854e723183872a44a04ce584c982a0aa134db90a5fc3d30f`。

- 兴庆校区恢复原二维图，楼名显示空闲数量。点楼名看房间和可用时段，点房间看详情，点「校区概览」返回。中一、中二、中三楼可从独立目录或合并目录中的明确楼名识别。无楼层号的教室也能查看。
- 课表单点和长按均可安排多周课程，仍可选择「仅本次」。周次选择器标出本周、所选周、日期和学期。首页玻璃模式调整了选中标签和内容底色。
- 校园卡在设备端加密保存已核实的流水，按账号及身份隔离，退出账号清理。先读缓存，补查临近日期和未查过的区间。可看按日和按类型汇总并展开对应流水。
- 校车按日期和线路选择，途经时间来自学校记录。公告正文可在应用内读，图片和附件可点原文。课程考勤可核对当日打卡，作业页按课程核对提交记录。网盘直接浏览目录，通讯录可搜索教师、筛选院系。
- 社区目录请求失败时尝试受限的备用读取。学籍查询慢时可从本人已认证的思源学堂会话显示有限的参考字段，正式数据优先。会话失效会移除旧资料，等待用户主动操作，不自动重复请求。真实校园网络与账号的 S01、C01 恢复情况待验证。

官网从 38 更新到 40。安装了 38 或 39 的用户可以打开「我的 → 检查更新」。已核对官网和 OSS 文件摘要，已在 Android 15 模拟器验证覆盖安装。iOS 保持 Preview 8。

## Preview 38 · 2026 年 12 月 30 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.38-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。版本码 38，27,264,995 字节，SHA-256 为 `0a740cd2f9f3a7bea0233684e5ffbbc6df7e2d6d9a0f8e8b0f46340601cf2ee6`。

首页气泡支持空日，手动点日期可保持展开。外观新增跟随系统、浅色和深色，默认深色背景为纯黑。课表从长按多选进入按周重复，支持连续节次、第 11 节、整组编辑及撤销。周选择器可切换学校已公布的学期。

成绩和考试共用学期，思源学堂从待交作业进入。选课区分教学学期和预选轮次，可按节次搜索。空闲教室优先读取各楼的目标时段，再补持续时间。社区 S01 与学籍 C01 可以查看本次诊断，不向服务器发送诊断详情。

官网上一版为 36，37 为单独交付的测试包。Android 15 ARM64 模拟器按 36、37、38 顺序升级，签名、安装后文件摘要、应用 ID 与首次安装时间已核对。未用真实个人账号或实体手机做测试。

## Preview 36 · 2026 年 12 月 29 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.36-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。版本码 36，27,007,607 字节，SHA-256 为 `93b6e745aef85143e0585cc454f686eaf59ec25dcce30e65ebc17714fdaedb20`。

空闲教室按当前时间给出连续自习时长，补查中楼，可在 3D 楼层、平面图和列表间切换。只有已确认五大节全空的教室才标「全天空闲」。手动节次和实时推荐可以切换。详见[使用说明](../README.md#找自习室)。

35 在跨楼推荐检查中发现楼名可能被省略，未切换更新清单。Android 15 模拟器从 34 覆盖安装 36，签名、首次安装时间和已安装文件摘要均已核对。两组离线测试去重后通过 126 项，线上升级检查另计。官网与 OSS 版本一致。

## Preview 34 · 2026 年 12 月 28 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.34-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。版本码 34，27,001,631 字节，SHA-256 为 `eaf2e27fc3658e52275ba7f20c21da3442482087f275417aa5a931c1979df3ce`。

本科生可在「校园 → 教务 → 选课」按学业缺口、教师、课程号或拼音查课，查看课程资料和历年排课。清单可用后立即展示，可见班次人数单独更新。收藏、志愿调序和按周查冲突只在本机生效。详见[选课说明与数据范围](course-selection.md)。

33 仅用于本机验证。Android 15 模拟器从官网 32 覆盖安装 34，签名与首次安装时间保持一致。两组离线测试合并去重后通过 125 项，加上官网更新检查共 126 项。验证 32、33 均能发现 34，34 不重复提示，更新程序下载的 APK 与清单完全一致。

多台模拟器同时运行时出现过一次 Android 无响应。换用独立设备复测 6 次横竖屏切换、返回、账号隔离、恢复缓存和断网筛选，未复现无响应，事件日志无新增崩溃。尚未覆盖实体设备。

## Preview 32 · 2026 年 12 月 28 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.32-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。版本码 32，26,534,477 字节，SHA-256 为 `1e87ac4e58cc983e7e84bfbdb3c976448754d2495de6dca492a97a63823264cf`。

「校园 → 教务 → 空闲教室」支持兴庆校区主楼 A 至 E、教一楼和教二楼的 3D 与 2D 视图。可以按日期、节次、容量和教室类型筛选，或搜索房号。楼层按房号推断，室内布局为示意。未定位的教室保留在列表，空闲按排课判断，不提供实时人数。

Android 15 模拟器在独立用户下从 31 覆盖升级到 32，签名、首次安装时间和安装包摘要均已核对。离线两组共 119 项通过。发布后校验 30、31 能发现 32，32 不重复提示，下载包与清单一致。

## Preview 31 · 2026 年 12 月 28 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.31-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。版本码 31，26,291,298 字节，SHA-256 为 `850fcb420e119149929b95761931cc147fd15a29dea035399d006feea7980299`。

- **课表与日程。** 停在今天时跨周自动跟到周一，手动查看其他日期时保留当前选择。点周课表的日期直接打开该日日程，普通切回首页仍回到今天。刷新失败可以立即重试，异常回包不再挤掉正在查看的离线周。
- **校园服务。** 校园卡查询跨过上海时间零点时，若返回前一天的汇总，自动重新读取一次。第二次仍过期就提示刷新。空闲教室保留七天查询范围内手选的日期和节次。
- **横屏。** 「我的」左栏把头像和账号信息上下排列。进入头像等设置页后，滚动内容仍能点顶部返回。

Android 15 模拟器从 30 覆盖升级至 31，首次安装时间、春季主题和玻璃镜面样式保留。测试了竖屏、左右横屏及 130% 系统字号。两版签名与权限一致。离线三组测试按用例名去重后通过 117 项。发布后实测 29、30 可发现 31，31 不重复提示，更新下载的大小与 SHA-256 匹配，合计通过 118 项。

## Preview 30 · 2026 年 12 月 27 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.30-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。Preview 28 和 29 可在「我的 → 检查更新」发现 30。版本码 30，26,275,986 字节，SHA-256 为 `5df5a84be321f66a6232fee0308317df3d54554e80b60f6c6349613984de9d2b`。

新增横屏侧栏、分栏课表和登录键盘布局。修正校园卡扫码支出，课表标出正在上课和下一节，切周时区分缓存、同步失败和无课。考试按时间分组，作业显示课程与截止提醒。登录失败后可在当前页面切换通道重试，空闲教室按作息推荐节次。新增隐私说明、开源许可和反馈预览。

在 Android 15 模拟器上通过 ADB 从 29 覆盖到 30。首次安装时间、夏季壁纸和玻璃镜面设置都保留。官网和 OSS 回下载的长度与 SHA-256 均匹配候选包。应用更新测试经过下载网关，校验 APK 并确认同版不重复提示。真机系统安装器、真实校园登录与长期使用仍待核实。详见[本轮修复和测试范围](preview-29-feedback-plan.md)。

## Preview 29 · 2026 年 12 月 27 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.29-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。Preview 28 可通过「我的 → 检查更新」升级。版本码 29，26,116,799 字节，SHA-256 为 `1af18592f1ce69ccdafaa2a6496c366dea2bdbf798ab9b1fa11cade53f69ad41`。

调整校园服务、社区、个人页和表单的间距。优化窄屏及大字号下的图书馆预约弹窗、选座偏好和发布资料界面，修复聊天室消息与频道栏重叠。课表列宽不足时，可横滑查看日期，左侧节次固定，使用顶部箭头切换周次。

## Preview 28 · 2026 年 12 月 26 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.28-arm64.apk) · [应用内更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。Preview 26 或本地候选 27 可通过「我的 → 检查更新」升级。版本码 28，26,116,431 字节，SHA-256 为 `b0866e05a660026fd57ab05393a45d480337ced1c27c138af36e35b7d31f53f9`。

修复 WebVPN 下图书馆「我的预约」出现 L06、无法取消或找不到入馆签到的问题。已到馆且主动勾选自动签到后，如果新预约的操作无法识别，应用会再查询一次签到预览。学校未开放、区域或座号不一致时不会提交。

## Preview 26 · 2026 年 12 月 26 日

[下载 ARM64 测试包](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.26-arm64.apk) · [官网更新清单](https://xjtu-launcher.cn/mobile/preview/latest.json)。已安装 Preview 24 或 25 可从「我的 → 检查更新」升级。包名、签名和 21 个地图文件保持一致，版本码 26，26,102,911 字节。SHA-256 为 `8b7912b857dada47108b7b7d5d77688e48cccdb88aeb11ac7ec6d7fcf9b714d0`。

Preview 25 修复了日期标记，但任务卡首次绘制时会立刻关闭。Preview 26 修复了这个问题。点「今天」或日期可展开当天的课程和任务，点卡片外或按返回键收起。今天使用深色底，正在查看的其他日期使用浅色底。只翻月不触发选日或课表请求。切回首页恢复今天，任务卡默认收起。

## 构建

macOS 或 Linux 上使用 JDK 23、Android SDK 35、Build Tools 35.0.0、NDK r27d、Rust 及 Python 3。设置 ANDROID_HOME 和 ANDROID_NDK_HOME，默认使用 ~/Library/Android/sdk 及其中的 ndk-bundle。Rust 需要 aarch64-linux-android 目标。将 xjtu-olympus 工作区放在本仓库同级，包含 charon/core、charon/transport、proto 和工作区 Cargo.toml。当前本地构建使用 Olympus `1e466541bf452833587a37e8be8381ff109df4ad` 的 Login Core 0.3.0 源码。全新检出时按 [README](../README.md) 按顺序应用 `rust/login-core-l06.patch`、`rust/login-core-wallet.patch`、`rust/login-core-calendar.patch` 和 `rust/charon-transport/openlife-catalog.patch`。Android 和 iOS 工程均通过 Cargo 补丁共用修复后的源码。两项 Charon 依赖尚未独立发布，当前使用同一套源码以共享 AccountContext。

~~~sh
cd rust
cargo test --locked
cargo build --locked
cd ../android
./gradlew assembleDebug testDebugUnitTest -PhostJni
~~~

APK 生成在 android/app/build/outputs/apk/debug/app-debug.apk。Gradle 的 preparePreview 调用 prepare-preview.sh，交叉编译 JNI 动态库，链接 Charon 和 Login Core。-PhostJni 另外用开发机的 rust/target/debug 动态库执行 JNI 测试，省略时跳过该项。首页布局回归可用 ./gradlew -PcalendarTest testDebugUnitTest --tests "*CalendarLayoutTest" 执行，首次运行需要下载 Robolectric 依赖。

要覆盖 JNI 和界面回归，分别执行 `./gradlew -PhostJni :app:testDebugUnitTest` 与 `./gradlew -PcalendarTest :app:testDebugUnitTest`，避免两个类加载器在同一 JVM 重复加载本机动态库。日程卡测试会触发弹窗的实际绘制，再检查任务内容是否仍然可见。

## 当前边界

- 今天按上海时区计算，浏览月份独立于课表选中日期。横滑切月、切周，点课程查看详情，点周表日期返回日程。按选中日期加载该周，月历仅标记已加载周。接口未返回学期起点，按实际日期选周。
- 课表底部可添加课程，点课次可编辑、隐藏或恢复。修改单独保存在本机，按账号、本研身份隔离，用 Android Keystore 加密，不向学校写入。退出账号清除会话和内存课表，本地修改保留。
- 社区通过内嵌 Charon 的 Atlas 目录及传输模块打开 Welcome、Chat 和 OpenLife。仅对 127.0.0.1 放行 HTTP。切站、离开和注销时撤销本地访问，未发送的草稿可能丢失。若访问过程中需额外 WebVPN 交互验证，请在登录页选择 WebVPN 后重试。
- 校园页提供教务、学堂、生活、体育和办事分类。服务可用性受账号和线路影响，已知接口问题见[交接记录](handoff.md)。
- 当前使用测试签名，关闭应用调试。正式版签名方案另定。登录经 Login Core 查询教务学期和课表，因此教务端网络或字段异常也可能影响登录。短信发送必须由用户确认。

## 更新配置

默认版本码取自 [release.json](../dev-tools/release.json)，可用 `-PpreviewCode` 覆盖做本地测试。团队发布遵循[开发者手册](../dev-tools/README.md)。默认清单为 https://xjtu-launcher.cn/mobile/preview/latest.json 。提供非空 -PupdateUrl 可固定到其他测试端点，显式为空时仅在检查成功后记录用户填写的 HTTPS 地址。清单内的 APK 地址必须与清单同源。preview.7 起，官方预览包改由官网签名网关加速，仅接受一次跳转到 dl.xjtu-launcher.cn 同名文件。其他地址仍不跟随跳转。我的 → 检查更新 也支持手动选择更高版本的同签名本地 APK。详见[升级验收](android-updates.md)。

构建后在 android 目录按实际版本生成清单。脚本不会上传或发布。

~~~sh
python3 preview/manifest.py https://xjtu-launcher.cn/mobile/preview/Launcher-0.1.0-preview.29-arm64.apk '优化页面间距、窄屏课表和图书馆操作布局' > app/build/latest.json
~~~

## 验证范围

默认测试不连接学校。用 -PhostJni 检查本机 JNI 参数解析和失效会话。发布后可用 VERIFY_PREVIEW=1 执行 PublishedUpdateTest，传入与线上相同的 previewCode 并加 --rerun-tasks。该测试用 HEAD 向下载网关请求签名链接，避免计入官网用户下载。随后用 GET 从 OSS 完整下载并核验 APK，不执行安装。真实登录、短信、设备课表与覆盖安装需另行验证。

## 2026-12-21 测试包

[Preview 3](https://xjtu-launcher.cn/mobile/preview/Launcher-0.1.0-preview.3-arm64.apk) 用于从应用内测试升级，[Preview 4](https://xjtu-launcher.cn/mobile/preview/Launcher-0.1.0-preview.4-arm64.apk) 增加离线时的上次同步时间及刷新失败提示。两个版本均为 ARM64，包名与测试签名一致，官网 HTTP 200 直出，已回下载比对。Preview 1 和 2 没有真实更新地址，需手动安装本次的 APK。

| 版本号 | SHA-256 |
| --- | --- |
| 3 | `b6e76634220be0150ad71f51f294bc3fe98b3555bd847df614c2ebb342d94857` |
| 4 | `330ffdd3f04ec20109cd726b6d849c55846e3568d95ac9375bc547f1d0b75b71` |

真机验收时先在 3 中切换壁纸，进「我的 → 检查更新」下载 4，按系统提示确认，仅在需要时允许本应用安装更新。回到应用后核对版本、壁纸和再次检查结果。会话随进程结束，需要重新登录。不要上传密码、短信验证码、完整学号或校园响应。

本次通过 11 项 Rust 测试、11 项 Kotlin 本地测试和 1 项公网更新测试。PublishedUpdateTest 用客户端解析及下载代码确认版本 3 可发现 4，版本 4 不重复提示，并核对线上包字节数与 SHA-256。未在手机上提交真实登录或运行系统安装器。

## Preview 5

[官网测试包](https://xjtu-launcher.cn/mobile/preview/Launcher-0.1.0-preview.5-arm64.apk) 使用 A 版清透自适应图标，默认纯色，包内移除校园壁纸和离线社区网页。SHA-256 为 `e18b90088ae7883699fa9bf691c570055073f5582f2d282cbf10156b58c1c433`。

本机通过 15 项 Rust 测试、14 项常规 Kotlin 测试及 3 项 Robolectric Compose 测试。320 dp 宽度下覆盖五行与六行月份、星期栏位置及 1.5 倍字号。另用合成成绩验证列表，使用按钮语义动作进入编辑并修改课名。模拟环境点击坐标未能触发编辑，待真机复核。尚未验证真机密钥存储、学校真实响应、社区登录会话和覆盖安装。

## Preview 6

[官网测试包](https://xjtu-launcher.cn/mobile/preview/Launcher-0.1.0-preview.6-arm64.apk) 的 SHA-256 为 `939e3d277287b1551b8a91c90a21b7392b9695a98d1987e93703cb566ded5fe3`。

OpenLife 的加载器按域名选择资源格式。手机通过回环地址打开，原先会请求普通脚本。本地 Chrome 使用原站模板和合成的空文章列表，模拟 WebVPN 改写入口脚本时复现白屏，使用站点提供的 .bin 资源后正常显示首页和“暂无文章”。移动端在 Charon 鉴权后为已知资源请求 .bin，校验路径中的 SHA-256 后按原类型返回。WebView 等待可见文本，关键资源请求失败或加载超时可重试、返回。

通过 16 项 Rust 测试和 14 项 Android 本地测试。仍需真机分别在校园网和校外网络从社区点击 OpenLife，确认栏目、文章详情及返回，未使用真实账号验证。

## Preview 7

应用名统一为 XJTU Launcher。版本码 7，沿用 preview.6 的包名和签名。[官网 OSS 下载](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.7-arm64.apk)，18,958,193 字节，SHA-256 为 `30359b76fb345ee8e8c9b47f8aa040abd087713bc763758b7b5dece96f4351a5`。

旧版仍从清单原地址下载。新版只把官网 mobile/preview 路径下符合命名规则的 APK 请求转到官网网关。网关或 OSS 返回 404 时才回退原地址。拒绝其他跳转、限流绕过、协议降级、异名文件。保留安装前的包名、版本、长度、SHA-256 和签名检查。19 项本地测试和 1 项公开 HTTPS 下载测试通过，未进行真机覆盖安装。登录会话及同步课表仍只保留在内存里。

## Preview 8

[官网下载](https://xjtu-launcher.cn/download/android-preview/Launcher-0.1.0-preview.8-arm64.apk)，SHA-256 为 `34050c6769d4d0a1925ba09a4eb97e3930dfac224b08464c9eff11a7bc393f86`。延续 preview.7 的包名和测试签名。

登录成功后，LocalProfileStore 用 Android Keystore 管理的独立 AES-GCM 密钥加密最后一个账号的登录名、密码、身份、线路、课表及同步时间，文件存于应用的 noBackupFilesDir。会话句柄、验证码和登录挑战不会写入文件。离线时可以查看已缓存的周，刷新可重试登录。学校要求二次验证时仍需用户操作。账号密码自动认证被拒时清除已保存的密码，保留课表。退出当前账号会删除登录快照及其密钥，保留按账号和身份隔离的手动改课以及壁纸设置。

本地测试使用合成账号、测试密钥和模拟校园响应。真机验收应覆盖首次登录、断网冷启动、切换学周、恢复联网、覆盖安装后自动登录及退出后重启。不能从旧版本恢复从未持久化的密码或仅存在进程内的课表。

## Preview 9

版本码 9，包名和签名与 Preview 8 一致。ARM64，Android 8 起。APK 大小 19,361,504 字节，SHA-256 为 `b9aadd09e1df87188281f9094da2616252bde63526bbd2d2f45f64a9a1c3c4a6`。

「我的」新增壁纸显示、字体美化和个人头像。首页图片按钮同样打开壁纸显示，旧版壁纸 URI 沿用。Android 12 起使用原生模糊，旧系统通过缩小再放大近似。标题与正文可分别选择系统字体或导入 TTF、OTF（单文件最多 32 MB）。日历、课表网格等紧凑区域保留专用字号，网页由站点控制。字体保存在应用私有目录，恢复系统字体仅切换设置。头像按账号及身份分开，未登录时使用独立的本机头像。应用私有目录保存缩小后的头像图片及裁剪参数，退出登录不会删除外观设置或头像。

真机回归重点包括从 8 覆盖安装、保留已有壁纸、换图与恢复纯色、大字号下日历布局、切换身份后头像隔离和重启后恢复。网页及系统字体的中文字形依赖设备。
