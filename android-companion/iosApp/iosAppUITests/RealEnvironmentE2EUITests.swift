import XCTest

final class RealEnvironmentE2EUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUpWithError() throws {
        continueAfterFailure = false
        app = XCUIApplication()
        app.launch()
        XCTAssertEqual(app.state, .runningForeground, "App must launch into foreground")
    }

    override func tearDownWithError() throws {
        app?.terminate()
    }

    @discardableResult
    private func tapElement(tag: String, labels: [String], timeout: TimeInterval = 12) -> XCUIElement {
        let idPredicate = NSPredicate(format: "identifier == %@", tag)
        let exactLabelPredicate = NSPredicate(format: "label IN %@", labels)
        let containsClauses = labels.map { _ in "label CONTAINS[c] %@" }.joined(separator: " OR ")
        let containsPredicate = labels.isEmpty
            ? NSPredicate(value: false)
            : NSPredicate(format: containsClauses, argumentArray: labels)

        let deadline = Date().addingTimeInterval(timeout)
        var found: XCUIElement?
        while Date() < deadline {
            let byId = app.descendants(matching: .any).matching(idPredicate).firstMatch
            if byId.exists {
                found = byId
                break
            }
            let byExactLabel = app.descendants(matching: .any).matching(exactLabelPredicate).firstMatch
            if byExactLabel.exists {
                found = byExactLabel
                break
            }
            let byContains = app.descendants(matching: .any).matching(containsPredicate).firstMatch
            if byContains.exists {
                found = byContains
                break
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        }

        guard let element = found else {
            XCTFail("Expected element with tag '\(tag)' or labels \(labels) to exist.\nTree:\n\(app.debugDescription)")
            fatalError("Unreachable")
        }

        var scrollAttempts = 0
        while !element.isHittable && scrollAttempts < 4 {
            let appFrame = app.frame
            let elFrame = element.frame
            if elFrame.minY > appFrame.height * 0.75 {
                app.swipeUp()
            } else if elFrame.maxY < appFrame.height * 0.15 {
                app.swipeDown()
            } else {
                break
            }
            scrollAttempts += 1
            Thread.sleep(forTimeInterval: 0.3)
        }

        if element.isHittable {
            element.tap()
        } else {
            element.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        }
        XCTAssertEqual(app.state, .runningForeground, "App must stay runningForeground after tapping \(tag)")
        return element
    }

    private func assertTextExists(_ substrings: [String], timeout: TimeInterval = 10) {
        let clauses = substrings.map { _ in "(label CONTAINS[c] %@ OR value CONTAINS[c] %@)" }
        let format = clauses.joined(separator: " OR ")
        var args: [Any] = []
        for s in substrings {
            args.append(s)
            args.append(s)
        }
        let predicate = NSPredicate(format: format, argumentArray: args)
        let match = app.descendants(matching: .any).matching(predicate).firstMatch
        if !match.waitForExistence(timeout: timeout) {
            XCTFail("Expected text matching any of \(substrings) to appear.\nTree:\n\(app.debugDescription)")
        }
    }

    private func dismissAnySheetOrAlert() {
        let alertBtn = app.alerts.buttons.firstMatch
        if alertBtn.waitForExistence(timeout: 1.5) {
            alertBtn.tap()
            Thread.sleep(forTimeInterval: 0.5)
            return
        }

        let shareContent = app.otherElements["shareSheet.activity.contentView"].firstMatch
        let activityContent = app.otherElements["UIActivityContentView"].firstMatch
        let popoverDismiss = app.otherElements["PopoverDismissRegion"].firstMatch

        for _ in 0..<3 {
            let sheetOpen = shareContent.exists || activityContent.exists || popoverDismiss.exists
            if !sheetOpen {
                return
            }

            let closePredicate = NSPredicate(
                format: "label CONTAINS[c] 'close' OR label CONTAINS[c] 'cancel' OR label CONTAINS[c] '关闭' OR label CONTAINS[c] '取消' OR identifier == 'Close'"
            )
            let closeBtn = app.buttons.matching(closePredicate).firstMatch
            if closeBtn.exists && closeBtn.isHittable {
                closeBtn.tap()
            } else if shareContent.exists {
                shareContent.swipeDown()
            } else if activityContent.exists {
                activityContent.swipeDown()
            } else {
                // Tap top-center backdrop above the bottom sheet (y=0.15)
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)).tap()
            }
            Thread.sleep(forTimeInterval: 0.8)

            if shareContent.exists || activityContent.exists || popoverDismiss.exists {
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)).tap()
                Thread.sleep(forTimeInterval: 0.8)
            }
        }
    }

    private func captureShowcase(_ name: String) {
        Thread.sleep(forTimeInterval: 0.7)
        let shot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
        let dir = URL(fileURLWithPath: "/tmp/ios_showcase", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let fileUrl = dir.appendingPathComponent("\(name).png")
        try? shot.pngRepresentation.write(to: fileUrl)
    }

    private func dismissModalDialog() {
        let closePredicate = NSPredicate(
            format: "identifier == 'split_bill_close' OR label IN %@ OR label CONTAINS[c] 'close' OR label CONTAINS[c] '关闭'",
            ["完成", "关闭", "取消", "Done", "Close", "Cancel", "Selesai", "Tutup", "Batal"]
        )
        let closeBtn = app.descendants(matching: .any).matching(closePredicate).firstMatch
        if closeBtn.waitForExistence(timeout: 3.0) {
            if closeBtn.isHittable {
                closeBtn.tap()
            } else {
                closeBtn.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            }
            Thread.sleep(forTimeInterval: 1.0)
        } else {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.06)).tap()
            Thread.sleep(forTimeInterval: 1.0)
        }
    }

    private func switchToTab(tag: String, labels: [String], expectedTag: String) {
        tapElement(tag: tag, labels: labels)
        let expected = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier == %@", expectedTag))
            .firstMatch
        if !expected.waitForExistence(timeout: 4.0) {
            // Retry tap once in case a prior modal scrim absorbed the first tap
            tapElement(tag: tag, labels: labels)
        }
    }

    func testRealEnvironmentE2EFlows() {
        // Flow 1: Tab 4 (More) -> Language switching (English -> Melayu -> 中文)
        tapElement(tag: "nav_tab_4", labels: ["更多", "More", "Lagi"])

        tapElement(tag: "more_lang_1", labels: ["English"])
        assertTextExists(["Settings"])

        tapElement(tag: "more_lang_2", labels: ["Melayu"])
        assertTextExists(["Tetapan"])

        tapElement(tag: "more_lang_0", labels: ["中文"])
        assertTextExists(["更多设置"])
        captureShowcase("01_more_settings")

        // Flow 2: Backup JSON & Export CSV
        tapElement(tag: "more_btn_backup", labels: ["备份数据", "Backup"])
        Thread.sleep(forTimeInterval: 2.0)
        XCTAssertEqual(app.state, .runningForeground, "App must stay runningForeground after Backup")
        dismissAnySheetOrAlert()

        tapElement(tag: "more_btn_csv", labels: ["导出表格", "Export CSV"])
        Thread.sleep(forTimeInterval: 2.0)
        XCTAssertEqual(app.state, .runningForeground, "App must stay runningForeground after Export CSV")
        dismissAnySheetOrAlert()

        // Flow 2b: Capture Smart Tools & iPhone Auto-Tracking Guide + Feature Modals
        app.swipeUp()
        captureShowcase("02_more_tools_shortcuts")

        tapElement(tag: "more_btn_recurring", labels: ["固定周期账单", "Recurring Bills"])
        captureShowcase("03_recurring_bills")
        dismissModalDialog()

        tapElement(tag: "more_btn_split_bill", labels: ["AA 聚餐分账", "Split Bill"])
        captureShowcase("04_split_bill")
        dismissModalDialog()

        tapElement(tag: "more_btn_categories", labels: ["分类与月度限额", "自定义分类", "Categories"])
        captureShowcase("05_custom_categories")
        tapElement(tag: "category_budget_back", labels: ["Back", "返回"])
        Thread.sleep(forTimeInterval: 0.6)

        // Flow 3: Tab 2 (Add) -> Quick +50 and +10 -> Select Touch 'n Go -> Save -> Verify 60.00 on Overview
        switchToTab(tag: "nav_tab_2", labels: ["记账", "Add", "Catat"], expectedTag: "add_quick_50")
        tapElement(tag: "add_quick_50", labels: ["+50"])
        tapElement(tag: "add_quick_10", labels: ["+10"])
        tapElement(tag: "Touch 'n Go", labels: ["Touch 'n Go"])
        captureShowcase("06_add_smart_paste")
        tapElement(tag: "add_btn_save", labels: ["保存记录", "保存", "Save"])
        assertTextExists(["60.00"])
        XCTAssertEqual(app.state, .runningForeground)
        captureShowcase("07_overview_budget_badge")

        // Flow 4: Tab 1 (Records) filters & Tab 3 (Analytics) Accounts + hide toggle
        tapElement(tag: "nav_tab_1", labels: ["账单", "Records", "Rekod"])
        captureShowcase("08_records_badge")
        tapElement(tag: "records_filter_1", labels: ["支出", "Expense", "Perbelanjaan"])
        tapElement(tag: "records_filter_0", labels: ["全部", "All", "Semua"])

        tapElement(tag: "nav_tab_3", labels: ["分析", "Analytics", "Analisis"])
        captureShowcase("09_analytics_cashflow")
        tapElement(tag: "analytics_subtab_1", labels: ["资产账户", "Accounts", "Akaun"])
        captureShowcase("10_analytics_accounts")
        tapElement(tag: "accounts_toggle_hide", labels: ["隐藏", "显示", "Hide", "Show"])
        XCTAssertEqual(app.state, .runningForeground)

        // Flow 5: Cold restart persistence check
        app.terminate()
        app.launch()
        XCTAssertEqual(app.state, .runningForeground, "App must relaunch cleanly")
        assertTextExists(["60.00"])
    }
}
