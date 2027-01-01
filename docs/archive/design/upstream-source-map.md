# 桌面端与 Olympus 早期源码对照

> 历史记录，保留当时的版本和操作方式。当前流程见[文档索引](../../README.md)。

以下路径相对各自仓库根目录。核对时桌面端 HEAD 为 adf8e76，Olympus HEAD 为 61164b1。两边均有本地改动，尤其是 Charon 移动端目录尚未被 Git 跟踪。仅检出这两个提交无法还原本机全部参考代码。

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
