import UIKit
import XCTest
@testable import iosApp

/// The paywall must stay on screen when the sheet it was opened from closes at the same time (pro spec AC6).
@MainActor
final class TopSheetPresenterTests: XCTestCase {
    private var window: UIWindow!
    private var root: UIViewController!
    private var presenter: TopSheetPresenter!
    private var made = 0

    override func setUp() async throws {
        let scene = try XCTUnwrap(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let root = UIViewController()
        window = UIWindow(windowScene: scene)
        window.rootViewController = root
        window.makeKeyAndVisible()
        self.root = root
        presenter = TopSheetPresenter(root: { root })
        made = 0
    }

    override func tearDown() async throws {
        presenter.hide()
        window.isHidden = true
        window = nil
    }

    func testOpensOnTheScreenBelowWhenTheSheetItCameFromCloses() async throws {
        await present(UIViewController())
        show()
        root.dismiss(animated: true)
        try await wait("sheet on the root") { self.isUp }
        try await Task.sleep(nanoseconds: 800_000_000)
        XCTAssertTrue(isUp)
        XCTAssertEqual(made, 1, "presented once, not presented and lost")
    }

    func testComesBackWhenTheScreenBelowTakesItAway() async throws {
        await present(UIViewController())
        show()
        try await wait("sheet above the first one") { self.presenter.sheet?.view.window != nil && self.presenter.sheet?.isBeingPresented == false }
        XCTAssertFalse(presenter.sheet?.presentingViewController === root)
        root.dismiss(animated: true)
        try await wait("sheet on the root") { self.isUp }
        XCTAssertEqual(made, 2)
    }

    func testHideClosesForGoodAndShowOpensAgain() async throws {
        show()
        try await wait("sheet up") { self.isUp }
        presenter.hide()
        try await wait("sheet gone") { self.root.presentedViewController == nil }
        try await Task.sleep(nanoseconds: 500_000_000)
        XCTAssertNil(root.presentedViewController)
        show()
        try await wait("sheet up again") { self.isUp }
    }

    func testSwipeDownReportsOnceAndStaysClosed() async throws {
        var swipes = 0
        presenter.show(make: { _ in self.make() }, onSwipedAway: { swipes += 1 })
        try await wait("sheet up") { self.isUp }
        let sheet = try XCTUnwrap(presenter.sheet)
        let controller = try XCTUnwrap(sheet.presentationController)
        // What UIKit does after a swipe: the sheet goes, then the delegate hears about it.
        await withCheckedContinuation { done in sheet.dismiss(animated: true) { done.resume() } }
        controller.delegate?.presentationControllerDidDismiss?(controller)
        try await Task.sleep(nanoseconds: 500_000_000)
        XCTAssertEqual(swipes, 1)
        XCTAssertNil(root.presentedViewController)
    }

    private var isUp: Bool {
        guard let sheet = presenter.sheet else { return false }
        return sheet.presentingViewController === root && !sheet.isBeingPresented && sheet.view.window != nil
    }

    private func make() -> UIViewController {
        made += 1
        return UIViewController()
    }

    private func show() {
        presenter.show(make: { _ in self.make() }, onSwipedAway: {})
    }

    private func present(_ controller: UIViewController) async {
        await withCheckedContinuation { done in root.present(controller, animated: true) { done.resume() } }
    }

    private func wait(_ what: String, until condition: () -> Bool) async throws {
        for _ in 0..<100 {
            if condition() { return }
            try await Task.sleep(nanoseconds: 50_000_000)
        }
        XCTFail("timeout: \(what)")
    }
}
