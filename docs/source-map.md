# 源码导读

移动端通过 [Rust 清单](../rust/Cargo.toml) 引用 crates.io 上的 Login Core 和 Charon。下方桌面端、Olympus 路径仅用于查阅上游源码，公开构建无需克隆这些仓库。

以下路径相对各自仓库根目录。核对时桌面端 HEAD 为 adf8e76，Olympus HEAD 为 61164b1。两边均有本地改动，尤其是 Charon 移动端目录尚未被 Git 跟踪。仅检出这两个提交无法还原本机全部参考代码。

## 移动端

Android 源码位于 [launcher](../android/app/src/main/java/cn/xjtu/launcher/)。新增页面按功能就近放置，现有目录分工如下。

| 目录 | 入口与职责 |
| --- | --- |
| app | MainActivity 启动、LauncherApp 装配页面、Navigation 定义五栏顺序 |
| design | Theme、Colors、Shapes、Motion 与 PressFeedback。components 下的 Controls 给 Material 控件连接同一个交互源，BottomBar、LauncherCard、LauncherSheet 负责复用的外观 |
| feature/home | HomeScreen、MonthCalendar、Agenda 分别负责首页、月历、当日日程 |
| feature/schedule | ScheduleScreen 切周和弹层状态，ScheduleGrid 布局与空格手势，CourseDetail 和 CourseEditor 查看和编辑 |
| feature/campus | 成绩、考试、作业沿用同一列表与详情，查询及缓存见 data/CampusData |
| feature/account、feature/profile、feature/settings | 登录与身份验证、个人中心、应用更新页面 |
| feature/community | CommunityScreen 选择站点，CommunityWebView 管理 WebView 和临时网关 |
| data | SchoolModel 管理登录和会话状态，Session 与 Timetable 解析数据，LocalProfile 和 CourseEdits 负责本机存储 |
| platform | wallpaper 处理壁纸，update 负责更新清单、下载、签名检查、安装与系统回调 |
| bridge | NativeBridge.kt 保留 LiveBridge 的 JNI 类名。MainActivity 和 UpdateReceiver 也保留原有 Android 组件名 |

自定义点击区使用主题提供的 PressFeedback，控件有圆角时在 clickable 外裁剪，或指定实际形状。图标小于热区时可单独设置渐变范围。Material 控件通过 Controls 共享 interactionSource，避免两次点击和双重水波纹。社区网页内部的点击由站点自己处理。

Rust 入口见 [jni/mod.rs](../rust/src/jni/mod.rs)，iOS 入口见 [UniFFI](../ios/rust/src/lib.rs)，共享操作路由见 [dispatch.rs](../rust/src/dispatch.rs)，登录和会话见 [session.rs](../rust/src/session.rs)。[campus](../rust/src/campus/) 按校园服务分文件，[charon](../rust/src/charon/) 管理社区访问，课表仍在 timetable.rs。模拟 Bridge.kt 仅供单元测试，jni/demo.rs 不编入 Android。

## ../XJTU-Launcher

| 文件 | 阅读重点 |
| --- | --- |
| src-tauri/Cargo.toml、src-tauri/Cargo.lock | 桌面端声明 xjtu-login-core 0.1.1 并启用 service，锁文件指向 crates.io 0.1.1 |
| src-tauri/src/identity/core_session.rs | CoreSession 持有 AccountContext、访问策略及身份信息。观察 Challenge 如何处理 |
| src-tauri/src/commands/timetable.rs | run_timetable 读登录快照、续期、校验代次、缓存原始值并合并本地编辑。依赖 AppHandle，不能整体搬入移动端 |
| src-tauri/src/campus/mod.rs | Timetable、Course、timetable、normalize_courses。先取学期列表首项，再按 semesterId 取 weekly |
| src-tauri/src/campus/timetable_custom.rs | apply 在原始数据副本上应用用户修改。第一轮只读验证可跳过 |
| src-tauri/src/school/lms/、src-tauri/src/features/community/ | 思源学堂和社区的后续调查入口，尚未评估移植成本 |

## ../xjtu-olympus

| 文件 | 阅读重点 |
| --- | --- |
| xjtu-login-core/src/service/mod.rs、service/campus.rs | Services::timetable() 返回 Attendance，classes(DateRange) 筛选重叠学期，按日期展开课程。后一个文件也在 src/ 下 |
| charon/core/、charon/transport/ | 服务目录、选路与网页转发，注意区分目录响应和实际业务响应 |
| charon/mobile/src/lib.rs | login、refresh、start_site、stop_site、reset 的调用与释放顺序 |
| charon/android/src/、charon/android/Credentials.java | Rust JNI 与 Android 凭据存储参考。现有 Java 实现不等同于 Compose 工程 |
| charon/ios/src/、charon/ios/App/、charon/ios/project.yml | Rust 与 Apple 应用的绑定和工程配置参考，仍需在完整 Xcode 环境验证 |

不要混用同名旧仓库、login-try 实验或桌面 vendor 副本。相同版本号不保证工作区与注册表源码相同，开发前核对实际依赖。先用已发布库能提供的能力，只有出现可复现的缺口才考虑调整上游。

## 课表接口的关键差异

桌面端保存学期、起止日期和每门课的周次集合。Login Core 的日期查询返回具体上课日与节次，可能跨学期。两者读取相似的学校接口，但输出用途不同。今天和本周视图可以先使用日期结果。要支持完整学期编辑、隐藏与恢复课程时，应保留原始周次和稳定课程标识，不能从某一周缺课推断整学期都没有该课。
