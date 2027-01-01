import XCTest

final class DeviceQA: XCTestCase {
  @MainActor private func fixture() -> XCUIApplication {
    let app = XCUIApplication()
    app.launchEnvironment["DEMO_FIXTURE"] = UUID().uuidString
    return app
  }

  @MainActor func testCommunityPermissionRecovery() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-fixtureCampus", "-fixtureFeedFailure", "-season", "1", "-feedback_consent_v1", "NO"]
    app.launch()
    button(app, "launcher.tab.2").tap()
    _ = visible(app, "实验课资料整理好了")
    _ = visible(app, "梧桐道上的四季")
    func absent(_ text: String) {
      let item = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text))
      XCTAssertFalse(item.firstMatch.exists, text)
    }
    button(app, "刷新社区").tap()
    _ = visible(app, "1 个频道未更新")
    // On first use, decline reporting explicitly before inspecting the partial list.
    let consent = app.alerts["允许自动上报技术问题？"]
    if consent.waitForExistence(timeout: 1.5) {
      consent.buttons["不允许"].tap()
      XCTAssertTrue(consent.waitForNonExistence(timeout: 3))
    }
    _ = visible(app, "晚课在哪间教室")
    _ = visible(app, "暂时无法读取")
    absent("实验课资料整理好了")
    absent("不应显示的旧摘要")
    shot("community-partial")
    visible(app, "点此重试").tap()
    _ = visible(app, "访问权限")
    _ = visible(app, "S01")
    _ = visible(app, "梧桐道上的四季")
    absent("晚课在哪间教室")
    absent("周末一起打球吗")
    absent("暂无聊天消息")
    shot("community-access")
    visible(app, "点此重试").tap()
    _ = visible(app, "周六晨跑集合")
    absent("S01")
    absent("晚课在哪间教室")
    shot("community-recovered")
  }

  @MainActor func testCourseSelection() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-fixtureCampus", "-selectionSample", "-home.widgets", "15", "-home.shortcuts", "选课|考试"]
    app.launch()
    let entry = button(app, "home.shortcut.选课")
    entry.tap()
    let web = app.webViews.firstMatch
    XCTAssertTrue(web.waitForExistence(timeout: 8))
    func select(_ prefix: String) {
      let control = web.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch
      if !control.waitForExistence(timeout: 8) {
        shot("selection-missing-" + prefix)
        XCTFail("Missing WebKit control " + prefix)
      }
      control.tap()
    }
    func checkSheetHeight() {
      let close = web.buttons["关闭"].firstMatch
      XCTAssertTrue(close.waitForExistence(timeout: 4))
      Thread.sleep(forTimeInterval: 0.35)
      XCTAssertLessThan(close.frame.midY, web.frame.minY + web.frame.height * 0.6)
    }
    select("计算机网络")
    checkSheetHeight()
    shot("selection-course")
    select("加入预排 01 班")
    shot("selection-detail")
    select("关闭")
    select("预排课表")
    checkSheetHeight()
    _ = visible(app, "仅本机预排")
    shot("selection-plan")
    select("关闭")
    select("返回校园")
    XCTAssertTrue(entry.waitForExistence(timeout: 5))
    entry.tap()
    select("计算机网络")
    select("取消预排 01 班")
    select("关闭")
    select("返回校园")
    button(app, "launcher.tab.3").tap()
    let service = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "选课")).firstMatch
    XCTAssertTrue(service.waitForExistence(timeout: 6))
    service.tap()
    select("还缺的")
    XCTAssertFalse(web.searchFields.firstMatch.exists)
    XCTAssertTrue(web.buttons["筛选课程"].firstMatch.waitForExistence(timeout: 5))
    shot("selection-home")
    select("搜课程或教师")
    let query = web.searchFields.firstMatch
    XCTAssertTrue(query.waitForExistence(timeout: 5))
    query.tap()
    query.typeText("DEMO401")
    _ = visible(app, "计算机网络")
    select("清空并退出搜索")
    XCTAssertTrue(web.buttons["搜课程或教师"].firstMatch.waitForExistence(timeout: 4))
    XCTAssertFalse(query.exists)
    select("返回校园")
    XCTAssertTrue(service.waitForExistence(timeout: 5))
  }

  @MainActor func testCourseSearchFromCampus() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-fixtureCampus", "-season", "1"]
    app.launch()
    button(app, "launcher.tab.3").tap()
    button(app, "搜索服务").tap()
    let search = app.textFields.firstMatch
    XCTAssertTrue(search.waitForExistence(timeout: 5))
    search.tap()
    search.typeText("课程查询")
    XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "选课"))
      .firstMatch.waitForExistence(timeout: 5))
    let courses = button(app, "我的课程")
    shot("course-search")
    courses.tap()
    let physics = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "大学物理")).firstMatch
    XCTAssertTrue(physics.waitForExistence(timeout: 6))
    shot("course-search-open")
    XCTAssertTrue(app.textFields.firstMatch.waitForNonExistence(timeout: 4))
    XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 4))
    app.navigationBars.buttons.firstMatch.tap()
    XCTAssertTrue(search.waitForExistence(timeout: 5))
    XCTAssertEqual(search.value as? String, "课程查询")
  }

  @MainActor func testCourseFiltersAndActivityHistory() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-fixtureCampus", "-season", "1"]
    app.launch()
    button(app, "launcher.tab.3").tap()
    button(app, "学堂").tap()
    button(app, "我的课程").tap()
    func row(_ name: String) -> XCUIElement {
      app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
    }
    func filter(_ label: String, _ choice: String) {
      let menu = row(label + " · ")
      if menu.exists { menu.tap() }
      button(app, choice).tap()
    }
    XCTAssertTrue(row("大学物理").waitForExistence(timeout: 8))
    XCTAssertFalse(app.textFields.firstMatch.exists)
    shot("courses")
    filter("开课状态", "开课中")
    XCTAssertFalse(row("大学英语").exists)
    XCTAssertTrue(row("数据结构").exists)
    row("大学物理").tap()
    XCTAssertTrue(row("第三次实验报告").waitForExistence(timeout: 7))
    XCTAssertTrue(row("实验误差").exists)
    shot("course-activities")
    filter("活动类型", "作业")
    XCTAssertFalse(row("实验误差").exists)
    button(app, "第三次实验报告 · 更多操作").tap()
    shot("course-actions")
    button(app, "提交记录").tap()
    _ = visible(app, "暂未查到提交记录")
    XCTAssertFalse(app.textFields.firstMatch.exists)
    app.navigationBars.buttons.firstMatch.tap()
    button(app, "课程待办").tap()
    XCTAssertTrue(row("第三次实验报告").waitForExistence(timeout: 7))
    XCTAssertFalse(row("第二次实验报告").exists)
    shot("course-upcoming")
    button(app, "换课").tap()
    XCTAssertTrue(row("大学物理").waitForExistence(timeout: 6))
    if !row("开课状态 · 开课中").exists {
      XCTAssertTrue(button(app, "开课中").isSelected)
    }
    XCTAssertFalse(row("大学英语").exists)
    filter("开课状态", "全部")
    XCTAssertTrue(row("大学英语").exists)
  }

  @MainActor private func openService(_ category: String, _ title: String, extra: [String] = []) -> XCUIApplication {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-fixtureCampus", "-season", "1"] + extra
    app.launch()
    button(app, "launcher.tab.3").tap()
    button(app, category).tap()
    let item = button(app, title)
    if !item.isHittable { app.swipeUp() }
    item.tap()
    return app
  }

  @MainActor func testAttendanceToPunches() {
    let app = openService("教务", "课程考勤")
    _ = visible(app, "迟到")
    _ = visible(app, "数据结构")
    XCTAssertFalse(app.textFields.firstMatch.exists)
    shot("attendance")
    button(app, "仅异常 1").tap()
    XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "数据结构")).firstMatch.exists)
    button(app, "查看当天打卡").tap()
    _ = visible(app, "09:58:00")
    XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "07:54:00")).firstMatch.exists)
    shot("punches")
    app.navigationBars.buttons.firstMatch.tap()
    XCTAssertTrue(button(app, "仅异常 1").isSelected)
    button(app, "今天").tap()
    _ = visible(app, "所选日期没有记录")
  }

  @MainActor func testTermToExams() {
    let app = openService("教务", "展开学分与绩点")
    let exams = button(app, "学期考试")
    if !exams.isHittable { app.swipeUp() }
    exams.tap()
    let term = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "2026-2027-1")).firstMatch
    XCTAssertTrue(term.waitForExistence(timeout: 6))
    XCTAssertFalse(app.textFields.firstMatch.exists)
    shot("exam-term")
    term.tap()
    _ = visible(app, "东二 301")
    shot("term-exams")
  }

  @MainActor func testCourseToBooks() {
    let app = openService("学堂", "展开思源网盘")
    let textbooks = button(app, "教材检索")
    if !textbooks.isHittable { app.swipeUp() }
    textbooks.tap()
    let subject = button(app, "用课名找书 · 大学物理")
    XCTAssertFalse(app.textFields.firstMatch.exists)
    shot("book-topics")
    subject.tap()
    _ = visible(app, "大学物理 · 上册")
    button(app, "本页全部出版社").tap()
    button(app, "示例乙社").tap()
    _ = visible(app, "大学物理 · 下册")
    XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "上册")).firstMatch.exists)
    shot("book-filtered")
    button(app, "换一本书或课程").tap()
    button(app, "按书名检索").tap()
    XCTAssertTrue(app.textFields.firstMatch.waitForExistence(timeout: 4))
  }

  @MainActor func testDirectoryAndFaculty() {
    let app = openService("生活", "校园通讯录")
    _ = visible(app, "电话未提供")
    XCTAssertFalse(app.textFields.firstMatch.exists)
    shot("directory")
    button(app, "筛选部门").tap()
    let search = app.textFields.firstMatch
    search.tap()
    search.typeText("0002")
    _ = visible(app, "数学学院")
    XCTAssertFalse(app.staticTexts["物理学院"].exists)
    button(app, "全部部门").tap()
    button(app, "按姓名找老师").tap()
    let faculty = app.textFields.firstMatch
    faculty.tap()
    faculty.typeText("Lin")
    button(app, "搜索").tap()
    button(app, "本页全部院系").tap()
    button(app, "数学学院").tap()
    _ = visible(app, "讲师")
    shot("teachers")
  }

  @MainActor func testLastServiceRevealsBalanceAndCoupons() {
    let app = openService("生活", "展开历史消费流水")
    let balance = button(app, "校园卡余额")
    let coupons = button(app, "加餐券")
    let lowerEdge = button(app, "launcher.tab.3").frame.minY
    shot("wallet-choices")
    XCTAssertLessThanOrEqual(coupons.frame.maxY, lowerEdge)
    XCTAssertTrue(balance.isHittable)
    XCTAssertTrue(coupons.isHittable)
    balance.tap()
    XCTAssertTrue(app.navigationBars["校园卡余额"].waitForExistence(timeout: 5))
    _ = visible(app, "¥62.80")
    app.navigationBars.buttons.firstMatch.tap()
    coupons.tap()
    _ = visible(app, "暂未查到加餐券")
    button(app, "查看校园卡余额").tap()
    _ = visible(app, "¥62.80")
  }

  @MainActor func testWalletDatesAndType() {
    let app = openService("生活", "历史消费流水")
    _ = visible(app, "梧桐苑")
    _ = visible(app, "收支方向待核实")
    button(app, "全部类型").tap()
    button(app, "二维码支付").tap()
    _ = visible(app, "康桥苑")
    shot("wallet-filtered")
    button(app, "今天").tap()
    _ = visible(app, "梧桐苑")
    XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "康桥苑")).firstMatch.exists)
  }

  @MainActor func testBusDirectionAndDate() {
    let app = openService("生活", "校车班次")
    _ = visible(app, "08:05")
    shot("bus")
    button(app, "全部方向").tap()
    button(app, "兴庆校区 → 创新港").tap()
    button(app, "明天").tap()
    _ = visible(app, "09:00")
    XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "12:30")).firstMatch.exists)
    shot("bus-filtered")
  }

  @MainActor func testFolderLinksAndPageRetry() {
    let app = openService("学堂", "思源网盘", extra: ["-fixtureRetryFiles"])
    button(app, "打开文件夹").tap()
    _ = visible(app, "误差分析.pdf")
    app.navigationBars.buttons.firstMatch.tap()
    _ = visible(app, "物理实验")
    shot("drive")
    button(app, "下一页").tap()
    _ = visible(app, "课程安排.pdf")
    button(app, "重试第 2 页").tap()
    _ = visible(app, "教学日历.pdf")
    button(app, "上一页").tap()
    _ = visible(app, "课程安排.pdf")
  }

  @MainActor func testRunningExemptionChecksScopeBeforeConfirmation() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-fixtureCampus", "-season", "1"]
    app.launch()
    button(app, "launcher.tab.3").tap()
    button(app, "搜索服务").tap()
    let search = app.textFields.firstMatch
    XCTAssertTrue(search.waitForExistence(timeout: 5))
    search.tap()
    search.typeText("免跑")
    button(app, "申请校园跑免跑").tap()
    _ = visible(app, "免跑申请不指定学期")
    XCTAssertTrue(app.textFields.firstMatch.waitForNonExistence(timeout: 4))
    XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 4))
    shot("running-scope")
    button(app, "查看校园跑规则").tap()
    _ = visible(app, "校园跑规则示例")
    app.navigationBars.buttons.firstMatch.tap()
    button(app, "核对免跑申请").tap()
    _ = visible(app, "适用范围以学校公布的规则为准")
    XCTAssertTrue(button(app, "确认申请校园跑免跑").isEnabled)
    shot("running-review")
    button(app, "放弃此次操作").tap()
    _ = button(app, "核对免跑申请")
    XCTAssertFalse(app.buttons["确认申请校园跑免跑"].exists)
  }

  @MainActor func testVenueFilterAndSecondConfirmation() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-fixtureCampus"]
    app.launch()
    button(app, "launcher.tab.3").tap()
    button(app, "体育").tap()
    button(app, "场馆项目").tap()
    let place = button(app, "创新港")
    XCTAssertFalse(app.textFields.firstMatch.exists)
    shot("venues")
    place.tap()
    button(app, "加载更多项目 · 已加载 8 项").tap()
    let match = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "西区体育馆")).firstMatch
    XCTAssertTrue(match.waitForExistence(timeout: 7))
    XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "综合体育馆二层")).firstMatch.exists)
    shot("venues-filtered")
    match.tap()
    _ = visible(app, "羽毛球馆 1 号区")
    button(app, "明天").tap()
    _ = visible(app, "锁定记录未能读取")
    shot("venue-partial")
    button(app, "今天").tap()
    button(app, "核对预约").tap()
    XCTAssertFalse(app.textFields.firstMatch.exists)
    button(app, "核对信息").tap()
    button(app, "确认预约场馆").tap()
    XCTAssertTrue(app.textFields["验证码"].waitForExistence(timeout: 6))
    XCTAssertFalse(button(app, "确认预约场馆").isEnabled)
    button(app, "放弃此次操作").tap()
    _ = visible(app, "已放弃本次确认")
    XCTAssertFalse(app.buttons["确认预约场馆"].exists)
  }

  @MainActor func testCampusCategories() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-demo"]
    app.launch()
    let campus = app.buttons["校园"].firstMatch
    XCTAssertTrue(campus.waitForExistence(timeout: 10))
    campus.tap()
    func button(_ name: String) -> XCUIElement {
      app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
    }
    XCTAssertTrue(button("思源网盘").waitForExistence(timeout: 8))
    let home = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    home.name = "常用"
    home.lifetime = .keepAlways
    add(home)
    for (name, target) in [("教务", "学籍信息"), ("学堂", "我的课程"), ("生活", "校车班次"), ("体育", "场馆项目"), ("办事", "门户待办")] {
      let tab = app.buttons[name].firstMatch
      XCTAssertTrue(tab.waitForExistence(timeout: 4))
      tab.tap()
      XCTAssertTrue(button(target).waitForExistence(timeout: 4))
      let image = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
      image.name = name
      image.lifetime = .keepAlways
      add(image)
    }
    button("门户待办").tap()
    XCTAssertTrue(app.staticTexts["请重新登录校园账号"].waitForExistence(timeout: 6))
  }

  @MainActor func testMap() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-demo"]
    app.launch()
    let library = app.buttons.matching(NSPredicate(format: "label CONTAINS '图书馆'")).firstMatch
    XCTAssertTrue(library.waitForExistence(timeout: 6))
    library.tap()
    sleep(4)
    func shot(_ name: String) {
      let a = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
      a.name = name
      a.lifetime = .keepAlways
      add(a)
    }
    func tap(_ name: String) {
      let b = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", name)).firstMatch
      if !b.waitForExistence(timeout: 8) {
        print(app.debugDescription)
        XCTFail(name)
        return
      }
      b.tap()
    }
    shot("map2D")
    XCTAssertTrue(app.staticTexts["二层分区"].waitForExistence(timeout: 4))
    app.switches["3D"].tap()
    sleep(6)
    shot("map3D")
    XCTAssertEqual(app.switches["3D"].value as? String, "1")
    tap("智能选座")
    sleep(1)
    shot("preferences")
    if app.buttons["保存并查找"].waitForExistence(timeout: 3) { tap("保存并查找") }
    sleep(6)
    shot("seats")
    tap("预约此座位")
    sleep(1)
    shot("preview")
    XCTAssertTrue(app.alerts["示例座位"].exists)
    app.alerts.firstMatch.buttons.firstMatch.tap()
    app.terminate()
    app.launch()
    XCTAssertTrue(library.waitForExistence(timeout: 6))
    library.tap()
    tap("智能选座")
    XCTAssertTrue(app.buttons["预约此座位"].waitForExistence(timeout: 14))
    #if targetEnvironment(simulator)
      tap("扫码选座")
      tap("返回地图")
    #endif
  }
  @MainActor func testCrossFloor() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-demo"]
    app.launch()
    let library = app.buttons.matching(NSPredicate(format: "label CONTAINS '图书馆'")).firstMatch
    XCTAssertTrue(library.waitForExistence(timeout: 8))
    library.tap()
    XCTAssertTrue(app.staticTexts["二层分区"].waitForExistence(timeout: 10))
    let input = app.textFields["输入座位号"].firstMatch
    XCTAssertTrue(input.waitForExistence(timeout: 6))
    input.tap()
    if !app.keyboards.firstMatch.waitForExistence(timeout: 3) { input.tap() }
    input.typeText("X065")
    XCTAssertTrue(app.buttons["查找座位"].waitForExistence(timeout: 4))
    app.buttons["查找座位"].tap()
    XCTAssertTrue(app.buttons["预约此座位"].waitForExistence(timeout: 10))
    sleep(2)
    let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    shot.name = "cross"
    shot.lifetime = .keepAlways
    add(shot)
    app.buttons["预约此座位"].tap()
    XCTAssertTrue(
      app.alerts.firstMatch.staticTexts.matching(NSPredicate(format: "label CONTAINS 'X065'")).firstMatch
        .waitForExistence(timeout: 4))
  }

  @MainActor func testWeekPicker() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-demo", "-season", "1"]
    app.launch()
    func tap(_ name: String) {
      let button = app.buttons[name].firstMatch
      XCTAssertTrue(button.waitForExistence(timeout: 8), name)
      button.tap()
    }
    tap("launcher.tab.1")
    tap("schedule.week")
    XCTAssertTrue(app.buttons["week.offset.-9"].waitForExistence(timeout: 5))
    XCTAssertTrue(app.buttons["week.offset.10"].exists)
    XCTAssertTrue(app.buttons["week.offset.0"].isSelected)
    let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    shot.name = "选择周"
    shot.lifetime = .keepAlways
    add(shot)
    for _ in 0..<2 {
      tap("week.date.toggle")
      XCTAssertTrue(app.buttons["week.date.confirm"].waitForExistence(timeout: 5))
      tap("week.date.toggle")
      XCTAssertTrue(app.buttons["week.offset.0"].isSelected)
    }
    tap("week.offset.-5")
    XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label CONTAINS '第 11 周'")).firstMatch.waitForExistence(timeout: 5))
    tap("schedule.week")
    tap("回到本周")
    XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label CONTAINS '第 16 周'")).firstMatch.waitForExistence(timeout: 5))
  }

  @MainActor func testMiniWeekAndWidgets() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-demo", "-home.widgets", "7"]
    app.launch()
    func tap(_ label: String) {
      let button = app.buttons[label].firstMatch
      XCTAssertTrue(button.waitForExistence(timeout: 6), label)
      button.tap()
    }
    tap("选择首页组件")
    XCTAssertTrue(app.buttons["widget.3"].waitForExistence(timeout: 6))
    let picker = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    picker.name = "组件"
    picker.lifetime = .keepAlways
    add(picker)
    tap("widget.3")
    tap("取消")
    XCTAssertFalse(app.buttons["home.widget.3"].firstMatch.waitForExistence(timeout: 1))
    tap("微课表")
    tap("mini.0.1")
    XCTAssertTrue(app.buttons["agenda.course.1"].waitForExistence(timeout: 5))
    let image = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    image.name = "节次"
    image.lifetime = .keepAlways
    add(image)
    tap("agenda.course.1")
    XCTAssertTrue(app.buttons["下一周"].waitForExistence(timeout: 5))
    app.swipeLeft()
    XCTAssertTrue(
      app.buttons.matching(NSPredicate(format: "label CONTAINS '第 17 周'")).firstMatch.waitForExistence(
        timeout: 5))
    app.swipeRight()
    XCTAssertTrue(
      app.buttons.matching(NSPredicate(format: "label CONTAINS '第 16 周'")).firstMatch.waitForExistence(
        timeout: 5))
  }

  @MainActor func testCalendarIdentity() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-demo", "-season", "3", "-home.widgets", "7"]
    app.launch()
    func button(_ label: String) -> XCUIElement {
      let element = app.buttons[label].firstMatch
      XCTAssertTrue(element.waitForExistence(timeout: 6), label)
      return element
    }
    func shot(_ name: String) {
      let image = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
      image.name = name
      image.lifetime = .keepAlways
      add(image)
    }
    func checkHome() {
      let today = button("12月26日")
      XCTAssertTrue(today.isSelected)
      XCTAssertEqual(today.value as? String, "今天")
      XCTAssertFalse(app.buttons["关闭日程"].exists)
    }
    checkHome()
    button("home.today").tap()
    XCTAssertTrue(button("查看当天日程").exists)
    XCTAssertTrue(app.staticTexts["当天暂无安排"].exists)
    shot("今天")
    button("关闭日程").tap()
    button("12月27日").tap()
    XCTAssertTrue(button("英语阅读练习").exists)
    XCTAssertFalse(app.staticTexts["当天暂无安排"].exists)
    shot("当天任务")
    button("关闭日程").tap()
    button("12月26日").tap()
    XCTAssertTrue(app.staticTexts["当天暂无安排"].waitForExistence(timeout: 5))
    XCTAssertFalse(app.buttons["英语阅读练习"].exists)
    button("关闭日程").tap()
    button("12月2日").tap()
    XCTAssertTrue(button("查看当天日程").exists)
    button("关闭日程").tap()
    XCTAssertEqual(button("12月26日").value as? String, "今天")
    XCTAssertEqual(button("12月2日").value as? String, "正在查看")
    XCTAssertTrue(button("12月2日").isSelected)
    shot("另一天")
    button("下个月").tap()
    let next = button("1月26日")
    XCTAssertFalse(next.isSelected)
    XCTAssertEqual(next.value as? String ?? "", "")
    XCTAssertFalse(app.buttons["关闭日程"].exists)
    shot("翻月")
    button("launcher.tab.2").tap()
    button("launcher.tab.0").tap()
    checkHome()
  }

  @MainActor func testCalendarAndAppearance() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-demo", "-season", "0", "-home.widgets", "7"]
    app.launch()
    func tap(_ name: String) {
      let item = app.buttons[name].firstMatch
      XCTAssertTrue(item.waitForExistence(timeout: 8), name)
      item.tap()
    }
    tap("下个月")
    tap("上个月")
    let day = app.buttons.matching(NSPredicate(format: "label ENDSWITH '月15日'")).firstMatch
    XCTAssertTrue(day.waitForExistence(timeout: 5))
    day.tap()
    XCTAssertTrue(app.buttons["查看当天日程"].waitForExistence(timeout: 5))
    let image = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    image.name = "日程"
    image.lifetime = .keepAlways
    add(image)
    tap("关闭日程")
    tap("课表")
    tap("下一周")
    tap("首页")
    XCTAssertTrue(app.buttons["下个月"].waitForExistence(timeout: 4))
    tap("切换壁纸")
    if !app.buttons["自定义主题色"].isHittable { app.swipeUp() }
    tap("自定义主题色")
    for channel in ["红", "绿", "蓝"] { XCTAssertTrue(app.sliders[channel].waitForExistence(timeout: 4)) }
    app.sliders["红"].adjust(toNormalizedSliderPosition: 0.85)
    let rgb = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    rgb.name = "主题色"
    rgb.lifetime = .keepAlways
    add(rgb)
    tap("确定")
    tap("跟随主题")
    tap("返回")
    tap("我的")
    tap("关于与反馈")
    let toggle = app.switches["自动上报技术问题"].firstMatch
    XCTAssertTrue(toggle.waitForExistence(timeout: 5))
    toggle.tap()
    XCTAssertTrue(app.alerts["允许自动上报技术问题？"].waitForExistence(timeout: 5))
    let consent = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    consent.name = "授权"
    consent.lifetime = .keepAlways
    add(consent)
    tap("不允许")
  }

  @MainActor func testFlow() {
    continueAfterFailure = false
    let app = fixture()
    func btn(_ label: String) -> XCUIElement {
      app.buttons.matching(NSPredicate(format: "label CONTAINS %@", label)).firstMatch
    }
    func tap(_ label: String) {
      let b = btn(label)
      if !b.waitForExistence(timeout: 3) {
        print(app.debugDescription)
        XCTFail("missing " + label)
        return
      }
      b.tap()
    }
    func check(_ label: String) {
      let item = app.descendants(matching: .any).matching(
        NSPredicate(format: "label CONTAINS %@", label)
      ).firstMatch
      if !item.waitForExistence(timeout: 6) {
        print(app.debugDescription)
        XCTFail("missing " + label)
      }
      print("VERIFIED " + label)
    }
    func tab(_ n: Int) {
      let label = ["首页", "课表", "社区", "校园", "我的"][n]
      let button = app.buttons.matching(identifier: "launcher.tab.\(n)").firstMatch
      XCTAssertTrue(button.waitForExistence(timeout: 5), label)
      button.tap()
    }
    app.launch()
    XCTAssertTrue(btn("离线体验").waitForExistence(timeout: 6))
    let login = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    login.name = "登录"
    login.lifetime = .keepAlways
    add(login)
    tap("离线体验")
    check("今天")
    tap("搜索与管理快捷入口")
    check("添加聊天室")
    let tray = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    tray.name = "快捷入口"
    tray.lifetime = .keepAlways
    add(tray)
    tap("添加聊天室")
    tap("移除聊天室")
    tap("撤销")
    tap("移除聊天室")
    tap("完成")
    for label in ["日历", "微课表", "待办"] {
      tap(label)
      sleep(1)
      let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
      shot.name = label
      shot.lifetime = .keepAlways
      add(shot)
    }
    tap("添加")
    let field = app.textFields.firstMatch
    field.tap()
    let title = "Task" + String(UUID().uuidString.prefix(5))
    field.typeText(title)
    tap("保存到本机")
    check(title)
    app.terminate()
    app.launch()
    tap("离线体验")
    tap("待办")
    check(title)
    tab(1)
    tap("上一周")
    tap("下一周")
    tap("显示周末")
    check("自动显示周末")
    tap("自动显示周末")
    tap("添加课程")
    XCTAssertEqual(app.textFields.firstMatch.placeholderValue, "课程名称")
    app.textFields.firstMatch.tap()
    let course = "Lab" + String(UUID().uuidString.prefix(4))
    app.textFields.firstMatch.typeText(course)
    tap("保存到本机")
    check(course)
    tab(2)
    check("OpenLife")
    check("离线示例")
    tap("综合大厅")
    check("请先登录校园账号")
    tap("返回")
    tap("我的收藏")
    check("请先登录校园账号")
    tap("返回")
    tab(3)
    tap("成绩")
    check("登录校园账号")
    XCTAssertFalse(app.buttons["launcher.tab.4"].exists)
    app.navigationBars.buttons.firstMatch.tap()
    tab(4)
    tap("外观与壁纸")
    check("玻璃镜面")
    tap("返回")
    tap("字体美化")
    check("正文")
    tap("返回")
    tap("返回校园登录")
    check("离线体验")
  }

  @MainActor func testPublishedUpdate() {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = ["-demo"]
    app.launch()
    let profile = app.buttons["launcher.tab.4"]
    XCTAssertTrue(profile.waitForExistence(timeout: 6))
    profile.tap()
    app.buttons.matching(NSPredicate(format: "label BEGINSWITH '检查更新'")).firstMatch.tap()
    XCTAssertTrue(app.staticTexts["已是最新版本"].firstMatch.waitForExistence(timeout: 12))
  }
}

extension DeviceQA {
  @MainActor private func landscapeApp(_ arguments: [String]) -> XCUIApplication {
    continueAfterFailure = false
    let app = fixture()
    app.launchArguments = arguments + ["-season", "-2", "-home.widgets", "15",
        "-home.shortcuts", "校园卡|考试|思源学堂|空闲教室|图书馆"]
    app.launch()
    XCUIDevice.shared.orientation = .landscapeLeft
    Thread.sleep(forTimeInterval: 0.7)
    return app
  }

  @MainActor private func shot(_ name: String) {
    // Let the full-screen presentation and orientation animation reach the final frame.
    Thread.sleep(forTimeInterval: 0.48)
    let image = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    image.name = "review-" + name
    image.lifetime = .keepAlways
    add(image)
  }

  @MainActor private func button(_ app: XCUIApplication, _ id: String) -> XCUIElement {
    let item = app.buttons[id].firstMatch
    if !item.exists && !item.waitForExistence(timeout: 8) {
      shot("missing-" + id)
      XCTFail("Missing button \(id)")
    }
    return item
  }

  @MainActor private func visible(_ app: XCUIApplication, _ text: String) -> XCUIElement {
    let item = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    if !item.exists && !item.waitForExistence(timeout: 7) {
      shot("missing-" + text)
      XCTFail("Missing \(text)")
    }
    return item
  }

  @MainActor func testLandscapeHome() {
    defer { XCUIDevice.shared.orientation = .portrait }
    let app = landscapeApp(["-demo"])
    let first = button(app, "launcher.tab.0")
    let last = button(app, "launcher.tab.4")
    XCTAssertEqual(first.frame.midX, last.frame.midX, accuracy: 5)
    let month = button(app, "12月24日")
    month.tap()
    let week = button(app, "完整课表 ›")
    XCTAssertLessThan(month.frame.maxX, week.frame.minX)
    shot("home")
    week.tap()
    _ = button(app, "下一周")
    shot("week")
    button(app, "下一周").tap()
    _ = visible(app, "第 17 周")
    button(app, "上一周").tap()
    _ = visible(app, "第 16 周")
    button(app, "launcher.tab.2").tap()
    _ = visible(app, "综合大厅")
    shot("community")
    button(app, "launcher.tab.3").tap()
    _ = button(app, "campus.成绩")
    shot("campus")
    button(app, "campus.成绩").tap()
    XCTAssertTrue(app.staticTexts["请先在「我的」中登录校园账号"].waitForExistence(timeout: 6))
    XCTAssertFalse(app.buttons["launcher.tab.3"].exists)
    let back = app.navigationBars.buttons.firstMatch
    XCTAssertTrue(back.waitForExistence(timeout: 5))
    shot("grade")
    XCTAssertTrue(back.isHittable)
    back.tap()
    button(app, "launcher.tab.4").tap()
    _ = button(app, "关于与反馈")
    let name = app.staticTexts["profile.name"]
    let status = app.staticTexts["profile.status"]
    XCTAssertTrue(name.waitForExistence(timeout: 6))
    XCTAssertTrue(status.waitForExistence(timeout: 6))
    XCTAssertLessThan(name.frame.height, 32)
    XCTAssertLessThan(status.frame.height, 32)
    XCTAssertLessThanOrEqual(button(app, "更换头像").frame.maxY, name.frame.minY)
    XCTAssertTrue(button(app, "返回校园登录").isHittable)
    shot("profile")
    button(app, "关于与反馈").tap()
    _ = button(app, "about.隐私说明")
    XCTAssertFalse(app.buttons["launcher.tab.4"].exists)
    shot("about")
    button(app, "about.开源许可").tap()
    _ = visible(app, "组件清单")
    shot("licenses")
    button(app, "完成").tap()
    button(app, "about.反馈问题").tap()
    XCTAssertFalse(button(app, "预览反馈").isEnabled)
    XCTAssertFalse(app.buttons["确认发送"].exists)
    shot("feedback")
    button(app, "关闭").tap()
    button(app, "返回").tap()
    _ = button(app, "launcher.tab.4")
  }

  @MainActor func testLandscapeAccount() {
    defer { XCUIDevice.shared.orientation = .portrait }
    let app = landscapeApp(["-fixtureCampus"])
    button(app, "launcher.tab.4").tap()
    let name = app.staticTexts["profile.name"]
    XCTAssertTrue(name.waitForExistence(timeout: 6))
    XCTAssertLessThan(name.frame.height, 32)
    XCTAssertLessThan(app.staticTexts["profile.status"].frame.height, 32)
    shot("profile-account")
    button(app, "更换头像").tap()
    _ = visible(app, "头像仅在本机显示")
    button(app, "返回").tap()
    button(app, "管理账号").tap()
    _ = visible(app, "教务身份")
    button(app, "返回").tap()
    XCTAssertTrue(button(app, "管理账号").isHittable)
  }

  @MainActor func testLandscapeCampus() {
    defer { XCUIDevice.shared.orientation = .portrait }
    let app = landscapeApp(["-fixtureCampus"])
    button(app, "home.shortcut.校园卡").tap()
    _ = visible(app, "−¥14.60")
    let left = visible(app, "¥62.80")
    let right = visible(app, "+¥4.00")
    XCTAssertLessThan(left.frame.maxX, right.frame.minX)
    shot("wallet")
    button(app, "刷新").tap()
    _ = visible(app, "暂时无法获取今日支出")
    shot("wallet-partial")
    button(app, "关闭").tap()
    button(app, "home.shortcut.考试").tap()
    XCTAssertTrue(app.navigationBars["考试"].waitForExistence(timeout: 7))
    _ = visible(app, "高等数学")
    _ = visible(app, "18")
    shot("exams")
    // The covered home view may contain a class with the same name, or on iPad
    // an identical exam in upcoming events. Tap only the visible exam list row.
    let matches = app.buttons.matching(NSPredicate(
        format: "label BEGINSWITH '大学物理' AND label CONTAINS '14:30' AND label CONTAINS '06 座'"
    ))
    XCTAssertTrue(matches.firstMatch.waitForExistence(timeout: 6))
    guard let physics = matches.allElementsBoundByIndex.first(where: { $0.isHittable }) else {
      shot("missing-visible-exam")
      return XCTFail("The physics exam must be tappable in the left column")
    }
    XCTAssertLessThan(physics.frame.midX, app.frame.midX)
    physics.tap()
    let seat = app.staticTexts["06"]
    XCTAssertTrue(seat.waitForExistence(timeout: 6))
    XCTAssertGreaterThan(seat.frame.midX, app.frame.midX)
    shot("exam-detail")
    XCUIDevice.shared.orientation = .landscapeRight
    XCTAssertTrue(app.staticTexts["06"].waitForExistence(timeout: 5))
    XCTAssertTrue(button(app, "关闭").isHittable)
    shot("exam-detail-right")
    button(app, "关闭").tap()
    button(app, "home.shortcut.思源学堂").tap()
    XCTAssertTrue(app.navigationBars["作业"].waitForExistence(timeout: 7))
    _ = visible(app, "练习一")
    _ = visible(app, "高等数学")
    shot("tasks")
    XCUIDevice.shared.orientation = .portrait
    _ = visible(app, "即将截止")
    shot("tasks-portrait")
    button(app, "关闭").tap()
    _ = button(app, "home.today")
    button(app, "home.widget.3").tap()
    _ = visible(app, "高等数学")
    shot("home-exam")
    button(app, "home.widget.2").tap()
    _ = visible(app, "练习一")
    shot("home-task")
    button(app, "home.shortcut.校园卡").tap()
    _ = visible(app, "−¥14.60")
    shot("wallet-portrait")
    button(app, "关闭").tap()
    button(app, "home.shortcut.考试").tap()
    XCTAssertTrue(app.navigationBars["考试"].waitForExistence(timeout: 7))
    _ = visible(app, "高等数学")
    shot("exams-portrait")
  }

  @MainActor func testLandscapeRooms() {
    defer { XCUIDevice.shared.orientation = .portrait }
    let app = landscapeApp(["-fixtureCampus"])
    button(app, "home.shortcut.空闲教室").tap()
    #if ROOM_MAP_TEST
    func toggle(_ name: String) {
      let control = app.switches[name].firstMatch
      if !control.waitForExistence(timeout: 5) {
        print(app.debugDescription)
        shot("missing-" + name)
        XCTFail(name)
        return
      }
      control.tap()
    }
    button(app, "筛选教室").tap()
    toggle("3–4 节")
    XCTAssertEqual(app.switches["3–4 节"].firstMatch.value as? String, "1")
    button(app, "查看结果").tap()
    _ = visible(app, "全天空闲")
    // The previous run may have remembered the list-only campus.
    if app.buttons["换校区"].firstMatch.exists {
      button(app, "换校区").tap()
      toggle("兴庆")
      _ = visible(app, "中一楼")
      app.buttons.matching(NSPredicate(format: "label BEGINSWITH '中一楼'")).firstMatch.tap()
      _ = visible(app, "全天空闲")
    }
    _ = visible(app, "10:10 开始")
    XCTAssertEqual(app.switches["3D 视图"].firstMatch.value as? String, "1")
    shot("rooms-stack")
    button(app, "更多推荐").tap()
    toggle("只看全天")
    _ = visible(app, "中一楼")
    button(app, "关闭").tap()
    // The newer room viewer accepts both a building name and a room number.
    let search = app.buttons.matching(NSPredicate(format: "label IN %@", ["搜索楼名或房号", "搜索教室"])).firstMatch
    XCTAssertTrue(search.waitForExistence(timeout: 8))
    search.tap()
    let field = app.searchFields.firstMatch
    XCTAssertTrue(field.waitForExistence(timeout: 5))
    field.typeText("305")
    app.buttons.matching(NSPredicate(format: "label CONTAINS '305'")).firstMatch.tap()
    _ = visible(app, "分级说明")
    shot("rooms-floor")
    toggle("2D 视图")
    XCUIDevice.shared.orientation = .portrait
    _ = visible(app, "排课空闲")
    XCTAssertEqual(app.switches["2D 视图"].firstMatch.value as? String, "1")
    shot("rooms-portrait")
    button(app, "换楼").tap()
    toggle("创新港")
    _ = visible(app, "涵英楼")
    app.buttons.matching(NSPredicate(format: "label BEGINSWITH '涵英楼'")).firstMatch.tap()
    _ = visible(app, "涵英楼 101")
    shot("rooms-list")
    #else
    button(app, "兴庆").tap()
    button(app, "主楼A").tap()
    button(app, "3–4").tap()
    _ = visible(app, "主楼A 101")
    shot("rooms")
    button(app, "创新港").tap()
    _ = visible(app, "请选择楼宇")
    XCTAssertFalse(app.buttons["主楼A"].exists)
    button(app, "涵英楼").tap()
    _ = visible(app, "涵英楼 101")
    XCUIDevice.shared.orientation = .portrait
    _ = visible(app, "涵英楼 101")
    XCTAssertTrue(button(app, "3–4").isSelected)
    shot("rooms-portrait")
    button(app, "关闭").tap()
    button(app, "home.shortcut.空闲教室").tap()
    XCTAssertTrue(button(app, "涵英楼").isSelected)
    #endif
  }

  @MainActor private func rotateVerification(_ app: XCUIApplication, code: XCUIElement) -> XCUIElement {
    XCUIDevice.shared.orientation = .landscapeRight
    let proceed = button(app, "继续验证")
    // Orientation updates before UIKit finishes moving the keyboard and its hit-test regions.
    let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "hittable == YES"), object: proceed)
    XCTAssertEqual(XCTWaiter.wait(for: [ready], timeout: 4), .completed)
    XCTAssertTrue(proceed.isEnabled)
    XCTAssertEqual(code.value as? String, "123")
    return proceed
  }

  @MainActor func testLandscapeLogin() {
    defer { XCUIDevice.shared.orientation = .portrait }
    let app = landscapeApp([])
    let username = app.textFields["account.name"]
    XCTAssertTrue(username.waitForExistence(timeout: 9))
    shot("login")
    username.tap()
    username.typeText("demo")
    shot("login-user")
    username.typeText("\n")
    let password = app.secureTextFields["account.password"]
    XCTAssertTrue(password.waitForExistence(timeout: 5))
    password.typeText("input")
    shot("login-keyboard")
    button(app, "account.submit").tap()
    _ = visible(app, "切换通道")
    XCTAssertTrue(button(app, "account.submit").isEnabled)
    shot("login-retry")
    button(app, "WebVPN").tap()
    _ = visible(app, "已切换通道")
    button(app, "account.submit").tap()
    _ = button(app, "取消验证")
    shot("login-verify")
    let code = app.descendants(matching: .any)["verification.code"].firstMatch
    XCTAssertTrue(code.waitForExistence(timeout: 5))
    code.tap()
    code.typeText("123")
    XCTAssertTrue(button(app, "继续验证").isEnabled)
    shot("login-verify-keyboard")
    _ = rotateVerification(app, code: code)
    shot("login-verify-right")
    XCUIDevice.shared.orientation = .portrait
    _ = button(app, "取消验证")
    XCTAssertTrue(button(app, "继续验证").isEnabled)
    XCTAssertEqual(code.value as? String, "123")
    shot("login-verify-portrait")
    button(app, "取消验证").tap()
    XCTAssertTrue(app.alerts["退出本次验证？"].waitForExistence(timeout: 4))
    shot("login-exit")
    app.alerts.buttons["继续验证"].tap()
    XCTAssertTrue(button(app, "继续验证").isEnabled)
    button(app, "取消验证").tap()
    app.alerts.buttons["退出验证"].tap()
    XCTAssertFalse(button(app, "account.submit").isEnabled)
    shot("login-cleared")
  }

  @MainActor func testLandscapeVerificationRecovery() {
    defer { XCUIDevice.shared.orientation = .portrait }
    let app = landscapeApp(["-fixtureVerificationFailure", "-feedback_consent_v1", "NO"])
    button(app, "直连").tap()
    let username = app.textFields["account.name"]
    username.tap()
    username.typeText("demo\n")
    app.secureTextFields["account.password"].typeText("input")
    button(app, "account.submit").tap()
    _ = visible(app, "校外可试")
    _ = visible(app, "A01")
    shot("login-direct-failure")
    button(app, "WebVPN").tap()
    _ = visible(app, "已切换通道")
    button(app, "account.submit").tap()
    let code = app.descendants(matching: .any)["verification.code"].firstMatch
    XCTAssertTrue(code.waitForExistence(timeout: 5))
    code.tap()
    code.typeText("123")
    rotateVerification(app, code: code).tap()
    _ = visible(app, "新收到")
    _ = visible(app, "A05")
    XCTAssertFalse(code.exists)
    XCTAssertTrue(button(app, "account.submit").isEnabled)
    shot("login-verification-failure")
  }

  @MainActor func testLandscapeWeekStates() {
    defer { XCUIDevice.shared.orientation = .portrait }
    let app = landscapeApp(["-fixtureCampus", "-fixtureWeekFailure", "-feedback_consent_v1", "NO"])
    button(app, "launcher.tab.1").tap()
    _ = visible(app, "大学物理")
    shot("week-classes")
    button(app, "刷新课表").tap()
    _ = visible(app, "仍显示上次同步的课表")
    _ = visible(app, "检查网络")
    _ = visible(app, "大学物理")
    shot("week-stale")
    button(app, "下一周").tap()
    _ = visible(app, "正在同步课表")
    XCTAssertFalse(app.staticTexts["该周没有课程"].exists)
    _ = visible(app, "该周没有课程")
    shot("week-empty")
    button(app, "下一周").tap()
    _ = visible(app, "该周课表未能加载")
    _ = visible(app, "没有本地缓存")
    XCTAssertTrue(button(app, "重试").isEnabled)
    shot("week-failed")
    XCUIDevice.shared.orientation = .portrait
    _ = visible(app, "没有本地缓存")
    button(app, "上一周").tap()
    _ = visible(app, "该周没有课程")
    shot("week-empty-portrait")
  }

  @MainActor func testManualFeedbackPreview() {
    defer { XCUIDevice.shared.orientation = .portrait }
    let app = landscapeApp(["-demo"])
    button(app, "launcher.tab.4").tap()
    button(app, "关于与反馈").tap()
    button(app, "about.反馈问题").tap()
    let issue = app.descendants(matching: .any)["feedback.issue"].firstMatch
    XCTAssertTrue(issue.waitForExistence(timeout: 5))
    issue.tap()
    issue.typeText("Site offline demo")
    XCUIDevice.shared.orientation = .portrait
    let preview = button(app, "预览反馈")
    XCTAssertTrue(preview.isEnabled)
    preview.tap()
    _ = visible(app, "Site offline demo")
    shot("feedback-preview")
    // The test target always uses the offline transport which refuses delivery.
    button(app, "确认发送").tap()
    _ = visible(app, "未能确认发送结果")
    XCTAssertFalse(button(app, "确认发送").isEnabled)
    button(app, "返回修改").tap()
    XCTAssertTrue(button(app, "预览反馈").isEnabled)
    button(app, "关闭").tap()
    _ = button(app, "about.反馈问题")
  }

  @MainActor func testLandscapeMap() {
    defer { XCUIDevice.shared.orientation = .portrait }
    let app = landscapeApp(["-demo"])
    button(app, "launcher.tab.3").tap()
    button(app, "campus.图书馆").tap()
    _ = visible(app, "二层分区")
    XCTAssertFalse(app.buttons["launcher.tab.3"].exists)
    shot("map")
    let preferences = app.buttons.matching(NSPredicate(format: "label BEGINSWITH '偏好'")).firstMatch
    XCTAssertTrue(preferences.waitForExistence(timeout: 5))
    preferences.tap()
    _ = visible(app, "保存偏好")
    shot("map-preferences")
    XCUIDevice.shared.orientation = .portrait
    _ = visible(app, "保存偏好")
    shot("map-preferences-portrait")
  }
}

extension DeviceQA {
  @MainActor func testLibraryReturn() {
    continueAfterFailure = false
    for mode in ["-demo", "-fixtureCampus"] {
      let app = fixture()
      app.launchArguments = [mode, "-home.widgets", "15", "-home.shortcuts", "图书馆|空闲教室"]
      app.launch()
      for (entry, tab, next) in [("home.shortcut.图书馆", 0, 3), ("campus.图书馆", 3, 0)] {
        button(app, entry).tap()
        _ = visible(app, "二层分区")
        if tab == 3 { XCTAssertFalse(app.buttons["launcher.tab.3"].exists) }
        let back = app.webViews.buttons["返回"].firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 5))
        back.tap()
        XCTAssertTrue(back.waitForNonExistence(timeout: 4))
        let current = button(app, "launcher.tab.\(tab)")
        XCTAssertTrue(current.isSelected)
        XCTAssertTrue(button(app, entry).isHittable)
        button(app, "launcher.tab.\(next)").tap()
        XCTAssertTrue(button(app, "launcher.tab.\(next)").isSelected)
      }
      app.terminate()
    }
  }
}
