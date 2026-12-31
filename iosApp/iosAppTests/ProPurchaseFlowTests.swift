import StoreKitTest
import XCTest
import Shared
@testable import iosApp

/// Purchase flow integration: the real Kotlin `Entitlements` (via `ProTestHarness`) on top of the real `StoreKitPurchaseStore`,
/// with a StoreKit test session as the store. Asserts the Kotlin `ProState` after what the store does (pro spec AC1 to AC4, AC13, AC14, AC17).
/// Purchases are made through the test session (as if bought in the system sheet or on another device); `AppStore.sync()` hangs headlessly,
/// so Restore is covered through the entitlement refresh path.
final class ProPurchaseFlowTests: XCTestCase {
    private var session: SKTestSession!
    private var harnesses: [ProTestHarness] = []

    override func setUp() async throws {
        let url = try XCTUnwrap(Bundle(for: StoreKitPurchaseStore.self).url(forResource: "Products", withExtension: "storekit"))
        session = try SKTestSession(contentsOf: url)
        session.disableDialogs = true
        session.resetToDefaultState()
        session.askToBuyEnabled = false
        try await session.setSimulatedError(nil, forAPI: .purchase)
        session.clearTransactions()
    }

    override func tearDown() async throws {
        harnesses.forEach { $0.close() }
        harnesses = []
        session.askToBuyEnabled = false
        session.clearTransactions()
    }

    // MARK: AC1, AC3: lifetime

    func testLifetimePurchaseUnlocksPro() async throws {
        let harness = makeHarness()
        XCTAssertEqual(harness.state.tier, .free)
        try await session.buyProduct(identifier: "pro_lifetime")
        try await wait("tier Pro") { harness.state.tier == .pro }
        XCTAssertEqual(harness.state.plan, .lifetime)
        XCTAssertFalse(harness.state.showBadges)
        XCTAssertFalse(harness.state.lapsed)
    }

    func testLifetimeSurvivesNewInstanceAndRefresh() async throws {
        let prefs = ProTestHarnessKt.doNewTestProPrefs()
        let first = makeHarness(prefs: prefs)
        try await session.buyProduct(identifier: "pro_lifetime")
        try await wait("tier Pro") { first.state.tier == .pro }
        first.close()

        // A new Entitlements (app restart) is Pro at once from the cache, before the store answered (AC3).
        let second = makeHarness(prefs: prefs)
        XCTAssertEqual(second.state.tier, .pro)
        XCTAssertEqual(second.state.plan, .lifetime)

        // ... and stays Pro when the store confirms.
        second.entitlements.onAppForegrounded()
        try await settle()
        XCTAssertEqual(second.state.tier, .pro)
        XCTAssertEqual(second.state.plan, .lifetime)
    }

    // MARK: AC4, AC17: subscription end

    func testMonthlyThenExpiryLapsesAndAsksWhichPrinterToKeep() async throws {
        let harness = makeHarness(printerModels: ["Alpha", "Beta"])
        XCTAssertEqual(harness.state.tier, .free)
        XCTAssertFalse(harness.state.needsKeepChoice)

        try await session.buyProduct(identifier: "pro_monthly")
        try await wait("tier Pro") { harness.state.tier == .pro }
        XCTAssertEqual(harness.state.plan, .monthly)
        XCTAssertTrue(harness.state.canAddPrinter)
        XCTAssertTrue(harness.state.lockedPrinterIds.isEmpty)

        try session.expireSubscription(productIdentifier: "pro_monthly")
        harness.entitlements.onAppForegrounded()
        try await wait("tier Free") { harness.state.tier == .free }
        XCTAssertTrue(harness.state.lapsed)
        XCTAssertNil(harness.state.plan)
        XCTAssertTrue(harness.state.needsKeepChoice)
        XCTAssertFalse(harness.state.canAddPrinter)
        XCTAssertFalse(harness.state.lockedPrinterIds.isEmpty)
    }

    func testMonthlyExpiryWithOnePrinterModelLapsesWithoutKeepChoice() async throws {
        let harness = makeHarness(printerModels: ["Alpha"])
        try await session.buyProduct(identifier: "pro_monthly")
        try await wait("tier Pro") { harness.state.tier == .pro }
        try session.expireSubscription(productIdentifier: "pro_monthly")
        harness.entitlements.onAppForegrounded()
        try await wait("tier Free") { harness.state.tier == .free }
        XCTAssertTrue(harness.state.lapsed)
        XCTAssertFalse(harness.state.needsKeepChoice)
    }

    // MARK: refund

    func testRefundedLifetimeLapses() async throws {
        let harness = makeHarness()
        let transaction = try await session.buyProduct(identifier: "pro_lifetime")
        try await wait("tier Pro") { harness.state.tier == .pro }
        try await session.refundTransaction(identifier: UInt(transaction.id))
        harness.entitlements.onAppForegrounded()
        try await wait("tier Free") { harness.state.tier == .free }
        XCTAssertTrue(harness.state.lapsed)
        XCTAssertNil(harness.state.plan)
    }

    // MARK: AC2: trial

    func testTrialItemStartsThreeDayTrialAndCanNotBeUsedTwice() async throws {
        let prefs = ProTestHarnessKt.doNewTestProPrefs()
        let harness = makeHarness(prefs: prefs)
        XCTAssertTrue(harness.state.trialAvailable)

        let transaction = try await session.buyProduct(identifier: "pro_trial_3d")
        try await wait("tier Trial") { harness.state.tier == .trial }
        let start = Int64((transaction.purchaseDate.timeIntervalSince1970 * 1000).rounded())
        let ends = try XCTUnwrap(harness.state.trialEndsAt).int64Value
        XCTAssertEqual(ends, start + 72 * 3_600_000, accuracy: 1000)
        XCTAssertFalse(harness.state.trialAvailable)
        XCTAssertTrue(harness.state.showBadges)

        // Another app install on the same Apple Account (fresh prefs): the store item still says the trial was used.
        let other = makeHarness()
        other.entitlements.onAppForegrounded()
        try await wait("trial from store") { other.state.tier == .trial }
        XCTAssertFalse(other.state.trialAvailable)
        XCTAssertEqual(try XCTUnwrap(other.state.trialEndsAt).int64Value, ends, accuracy: 1000)
    }

    // MARK: AC13: Ask to Buy
    // Not testable here: Ask to Buy only applies to `product.purchase()`, which waits for the system sheet and never returns headlessly;
    // `SKTestSession.buyProduct` ignores `askToBuyEnabled` (verified: the purchase completes at once). The Kotlin handling of a Pending
    // answer and the later unlock through a transaction update is covered by the shared unit tests (FakePurchaseStore), the unlock through
    // `Transaction.updates` by `testTransactionUpdateReachesListenerWithoutAsking`. Manual check: sandbox account with Ask to Buy.

    // MARK: AC14: restore

    func testExistingPurchaseIsFoundOnFreshInstall() async throws {
        try await session.buyProduct(identifier: "pro_lifetime")
        // Fresh install: empty prefs, no cache. App start asks the store; the purchase made earlier on this Apple Account shows up.
        let harness = makeHarness()
        XCTAssertEqual(harness.state.tier, .free)
        harness.entitlements.onAppStarted()
        try await wait("tier Pro") { harness.state.tier == .pro }
        XCTAssertEqual(harness.state.plan, .lifetime)
    }

    // MARK: AC12: prices

    func testPricesLoadForAllProducts() async throws {
        let harness = makeHarness()
        XCTAssertFalse(harness.prices.loaded)
        harness.entitlements.loadProducts()
        try await wait("prices") { harness.prices.loaded }
        let prices = harness.prices.prices
        XCTAssertEqual(Set(prices.keys), ["pro_monthly", "pro_yearly", "pro_lifetime", "pro_lifetime_from_yearly", "pro_trial_3d"])
        for (id, price) in prices { XCTAssertFalse(price.isEmpty, id) }
        XCTAssertTrue(prices["pro_lifetime"]!.contains("14.99"))
        XCTAssertTrue(prices["pro_lifetime_from_yearly"]!.contains("9.99"))
        XCTAssertTrue(prices["pro_monthly"]!.contains("0.99"))
    }

    // MARK: helpers

    private func makeHarness(prefs: ProPrefs = ProTestHarnessKt.doNewTestProPrefs(), printerModels: [String] = []) -> ProTestHarness {
        let dir = NSTemporaryDirectory() + "pk-pro-tests-" + UUID().uuidString
        let harness = ProTestHarness(store: StoreKitPurchaseStore(), prefs: prefs, cacheDir: dir, printerModels: printerModels)
        harnesses.append(harness)
        return harness
    }

    /// Polls (the listener answers on any thread) until `condition` holds.
    private func wait(_ what: String, timeout: TimeInterval = 15, _ condition: () -> Bool, file: StaticString = #filePath, line: UInt = #line) async throws {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if condition() { return }
            try await Task.sleep(nanoseconds: 100_000_000)
        }
        XCTFail("timed out waiting for \(what)", file: file, line: line)
        throw NSError(domain: "ProPurchaseFlowTests", code: 1, userInfo: [NSLocalizedDescriptionKey: "timed out: \(what)"])
    }

    /// Gives pending store answers time to arrive before asserting that nothing changed.
    private func settle() async throws {
        try await Task.sleep(nanoseconds: 1_500_000_000)
    }
}
