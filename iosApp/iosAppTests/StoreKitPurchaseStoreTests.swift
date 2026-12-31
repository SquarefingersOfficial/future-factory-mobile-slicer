import StoreKitTest
import XCTest
import Shared
@testable import iosApp

/// Runs the real StoreKit 2 adapter against the local StoreKit configuration (iosApp/Pro/Products.storekit): products and prices,
/// a lifetime, a subscription and the trial item as entitlements, refund and transaction updates.
final class StoreKitPurchaseStoreTests: XCTestCase {
    private var session: SKTestSession!
    private var store: StoreKitPurchaseStore!
    private var listener: RecordingListener!

    override func setUp() async throws {
        let url = try XCTUnwrap(Bundle(for: StoreKitPurchaseStore.self).url(forResource: "Products", withExtension: "storekit"))
        session = try SKTestSession(contentsOf: url)
        session.disableDialogs = true
        session.resetToDefaultState()
        try await session.setSimulatedError(nil, forAPI: .purchase)
        session.clearTransactions()
        listener = RecordingListener()
        store = StoreKitPurchaseStore()
        store.setListener(listener: listener)
    }

    func testProductsLoadWithPrices() async throws {
        store.loadProducts(productIds: ["pro_monthly", "pro_yearly", "pro_lifetime", "pro_trial_3d", "nope"])
        let products = try await listener.products.next()
        let prices = Dictionary(uniqueKeysWithValues: products.map { ($0.productId, $0.price) })
        print("PK_STORE_PRICES \(prices)")
        XCTAssertEqual(Set(prices.keys), ["pro_monthly", "pro_yearly", "pro_lifetime", "pro_trial_3d"])
        XCTAssertTrue(prices["pro_lifetime"]!.contains("14.99"))
    }

    // The system purchase sheet of `product.purchase()` can not be answered without a tap (it never returns in a headless test), and
    // `AppStore.sync()` waits for the sign-in sheet. So purchases are made through the test session (as if the user bought in the sheet,
    // or on another device) and the adapter must report them like any entitlement.

    func testLifetimePurchaseShowsUpAsEntitlement() async throws {
        try await session.buyProduct(identifier: "pro_lifetime")
        store.refreshEntitlements()
        let owned = try await listener.entitlements.next()
        XCTAssertEqual(owned.map(\.productId), ["pro_lifetime"])
        XCTAssertNil(owned[0].expiresAt)
        XCTAssertEqual(Double(owned[0].purchasedAt) / 1000, Date().timeIntervalSince1970, accuracy: 60)
    }

    func testSubscriptionHasExpiryAndTrialItemHasStartDate() async throws {
        try await session.buyProduct(identifier: "pro_monthly")
        try await session.buyProduct(identifier: "pro_trial_3d")
        store.refreshEntitlements()
        let owned = try await listener.entitlements.next()
        let monthly = try XCTUnwrap(owned.first { $0.productId == "pro_monthly" })
        XCTAssertGreaterThan(monthly.expiresAt!.int64Value, monthly.purchasedAt)
        let trial = try XCTUnwrap(owned.first { $0.productId == "pro_trial_3d" })
        XCTAssertNil(trial.expiresAt)
        XCTAssertEqual(Double(trial.purchasedAt) / 1000, Date().timeIntervalSince1970, accuracy: 60)
    }

    // AC26: a subscription reports whether it renews; one-time products never do.
    func testSubscriptionRenewsAndLifetimeDoesNot() async throws {
        try await session.buyProduct(identifier: "pro_yearly")
        try await session.buyProduct(identifier: "pro_lifetime_from_yearly")
        store.refreshEntitlements()
        let owned = try await listener.entitlements.next()
        XCTAssertTrue(try XCTUnwrap(owned.first { $0.productId == "pro_yearly" }).renews)
        XCTAssertFalse(try XCTUnwrap(owned.first { $0.productId == "pro_lifetime_from_yearly" }).renews)
    }

    func testUnknownProductFails() async throws {
        store.purchase(productId: "nope")
        let result = try await listener.purchaseResults.next()
        XCTAssertEqual(result, .failed)
    }

    func testRefundRemovesEntitlement() async throws {
        let transaction = try await session.buyProduct(identifier: "pro_lifetime")
        store.refreshEntitlements()
        var owned = try await listener.entitlements.next()
        XCTAssertEqual(owned.count, 1)
        try await session.refundTransaction(identifier: UInt(transaction.id))
        // The refund also arrives as a transaction update; earlier answers may still be queued, so read until the set is empty.
        store.refreshEntitlements()
        for _ in 0..<5 where !owned.isEmpty { owned = try await listener.entitlements.next() }
        XCTAssertTrue(owned.isEmpty)
    }

    func testTransactionUpdateReachesListenerWithoutAsking() async throws {
        // A purchase that finishes while the app is closed (or on another device) arrives through Transaction.updates.
        try await session.buyProduct(identifier: "pro_yearly")
        let owned = try await listener.entitlements.next()
        XCTAssertEqual(owned.map(\.productId), ["pro_yearly"])
    }
}

/// FIFO of one kind of answer; `next` waits up to 10 s.
private final class Queue<T> {
    private let lock = NSLock()
    private var items: [T] = []

    func add(_ item: T) { lock.withLock { items.append(item) } }

    func next() async throws -> T {
        for _ in 0..<100 {
            if let item = lock.withLock({ items.isEmpty ? nil : items.removeFirst() }) { return item }
            try await Task.sleep(nanoseconds: 100_000_000)
        }
        throw NSError(domain: "Queue", code: 1, userInfo: [NSLocalizedDescriptionKey: "timed out waiting for an answer"])
    }
}

/// Collects what the adapter reports.
private final class RecordingListener: NSObject, PurchaseStoreListener {
    let products = Queue<[StoreProduct]>()
    let entitlements = Queue<[StoreEntitlement]>()
    let purchaseResults = Queue<PurchaseResult>()
    let restoreResults = Queue<RestoreResult>()

    func onProducts(products: [StoreProduct]) { self.products.add(products) }
    func onProductsFailed() {}
    func onEntitlements(entitlements: [StoreEntitlement]) { self.entitlements.add(entitlements) }
    func onPurchaseResult(productId: String, result: PurchaseResult) { purchaseResults.add(result) }
    func onRestoreResult(result: RestoreResult) { restoreResults.add(result) }
}
