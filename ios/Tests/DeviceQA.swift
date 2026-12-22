import XCTest

final class DeviceQA: XCTestCase {
  @MainActor func testMap() {
    continueAfterFailure = false
    let app = XCUIApplication()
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
    tap("快速查找")
    sleep(1)
    shot("preferences")
    tap("保存并查找")
    sleep(6)
    shot("seats")
    tap("预约此座位")
    sleep(1)
    shot("preview")
    XCTAssertTrue(app.alerts["示例座位"].exists)
    app.alerts.firstMatch.buttons.firstMatch.tap()
  }
  @MainActor func testCrossFloor() {
    continueAfterFailure = false
    let app = XCUIApplication()
    app.launchArguments = ["-demo"]
    app.launch()
    let library = app.buttons.matching(NSPredicate(format: "label CONTAINS '图书馆'")).firstMatch
    XCTAssertTrue(library.waitForExistence(timeout: 8))
    library.tap()
    XCTAssertTrue(app.staticTexts["二层分区"].waitForExistence(timeout: 10))
    let input = app.descendants(matching: .any).matching(NSPredicate(format: "label == '输入座号'")).firstMatch
    input.tap()
    app.typeText("X065")
    XCTAssertTrue(app.buttons["查找"].waitForExistence(timeout: 4))
    app.buttons["查找"].tap()
    XCTAssertTrue(app.buttons["预约此座位"].waitForExistence(timeout: 10))
    sleep(2)
    let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    shot.name = "cross"; shot.lifetime = .keepAlways; add(shot)
    app.buttons["预约此座位"].tap()
    XCTAssertTrue(app.alerts.firstMatch.staticTexts.matching(NSPredicate(format: "label CONTAINS 'X065'")).firstMatch.waitForExistence(timeout: 4))
  }

  @MainActor func testFlow() {
    continueAfterFailure = false
    let app = XCUIApplication()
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
      app.coordinate(withNormalizedOffset: CGVector(dx: 0.14 + Double(n) * 0.18, dy: 0.92)).tap()
    }
    app.launch()
    tap("离线体验")
    check("今天")
    for label in ["日历", "微课表", "待办"] {
      tap(label)
      sleep(1)
      let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
      shot.name = label; shot.lifetime = .keepAlways; add(shot)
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
    tab(3)
    tap("成绩")
    check("登录校园账号")
    tab(4)
    tap("外观与壁纸")
    check("玻璃镜面")
    tap("返回")
    tap("字体美化")
    check("正文")
    tap("返回")
    tap("检查更新")
    check("已是最新版本")
    tap("返回")
    tap("返回校园登录")
    check("离线体验")
  }
}
