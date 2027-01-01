# 源码导读

移动端通过 [Rust 清单](../../rust/Cargo.toml) 引用 crates.io 上的 Login Core 和 Charon。[早期上游对照](../archive/design/upstream-source-map.md)中的桌面端、Olympus 路径仅用于查阅上游源码，公开构建无需克隆这些仓库。

## 移动端

Android 源码位于 [launcher](../../android/app/src/main/java/cn/xjtu/launcher/)。新增页面按功能就近放置，现有目录分工如下。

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

Rust 入口见 [jni/mod.rs](../../rust/src/jni/mod.rs)，iOS 入口见 [UniFFI](../../ios/rust/src/lib.rs)，共享操作路由见 [dispatch.rs](../../rust/src/dispatch.rs)，登录和会话见 [session.rs](../../rust/src/session.rs)。[campus](../../rust/src/campus/) 按校园服务分文件，[charon](../../rust/src/charon/) 管理社区访问，课表仍在 timetable.rs。模拟 Bridge.kt 仅供单元测试，jni/demo.rs 不编入 Android。
