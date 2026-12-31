import Foundation
import StoreKit
import UIKit
import Shared

/// StoreKit 2 adapter for the Kotlin `PurchaseStore`. Only maps StoreKit to the Kotlin types and
/// forwards; every rule (which plan unlocks what, trial length, caching) lives in Kotlin `Entitlements`.
/// Answers go to the Kotlin listener from whatever thread the Task runs on (the listener contract allows any thread).
/// Never logs transaction ids, receipts or account data.
final class StoreKitPurchaseStore: NSObject, PurchaseStore {
    private static let tag = "StoreKitPurchaseStore"

    private let lock = NSLock()
    private var listener: PurchaseStoreListener?
    private var products: [String: Product] = [:]
    private var updatesTask: Task<Void, Never>?

    override init() {
        super.init()
        // Purchases finished while the app was closed, renewals, refunds and Family Sharing changes arrive here; listen from the start.
        updatesTask = Task.detached { [weak self] in
            for await update in Transaction.updates {
                guard let self else { return }
                await self.handleUpdate(update)
            }
        }
    }

    deinit {
        updatesTask?.cancel()
    }

    // MARK: PurchaseStore

    func setListener(listener: PurchaseStoreListener) {
        lock.withLock { self.listener = listener }
    }

    func loadProducts(productIds: [String]) {
        NapierProxy.shared.i(tag: Self.tag, message: "loadProducts(\(productIds.count))")
        Task {
            do {
                let found = try await Product.products(for: productIds)
                lock.withLock { for product in found { products[product.id] = product } }
                currentListener()?.onProducts(products: found.map {
                    StoreProduct(productId: $0.id, price: $0.displayPrice, priceMicros: NSDecimalNumber(decimal: $0.price * 1_000_000).int64Value)
                })
            } catch {
                NapierProxy.shared.w(tag: Self.tag, message: "Product.products failed: \(error.localizedDescription)")
                currentListener()?.onProductsFailed()
            }
        }
    }

    func purchase(productId: String) {
        NapierProxy.shared.i(tag: Self.tag, message: "purchase")
        Task {
            let result = await runPurchase(productId: productId)
            NapierProxy.shared.i(tag: Self.tag, message: "purchase result \(result)")
            currentListener()?.onPurchaseResult(productId: productId, result: result.kotlin)
            if case .success = result { await sendEntitlements() }
        }
    }

    func restore() {
        NapierProxy.shared.i(tag: Self.tag, message: "restore")
        Task {
            do {
                try await AppStore.sync()
            } catch {
                NapierProxy.shared.w(tag: Self.tag, message: "AppStore.sync failed: \(error.localizedDescription)")
                currentListener()?.onRestoreResult(result: .failed)
                return
            }
            // Entitlements first: Kotlin counts the restore as found only when they give Pro or a running trial.
            let owned = await currentEntitlements()
            currentListener()?.onEntitlements(entitlements: owned)
            currentListener()?.onRestoreResult(result: owned.isEmpty ? .nothingfound : .found)
        }
    }

    func refreshEntitlements() {
        Task { await sendEntitlements() }
    }

    // MARK: StoreKit

    fileprivate enum Outcome { case success, cancelled, pending, failed }

    private func runPurchase(productId: String) async -> Outcome {
        guard let product = await product(for: productId) else { return .failed }
        do {
            let scene = await Self.foregroundScene()
            let result: Product.PurchaseResult
            if let scene {
                result = try await product.purchase(confirmIn: scene)
            } else {
                result = try await product.purchase()
            }
            switch result {
            case .success(let verification):
                switch verification {
                case .verified(let transaction):
                    await transaction.finish()
                    return .success
                case .unverified:
                    // Never unlock on a transaction StoreKit could not verify; it stays unfinished and StoreKit retries.
                    NapierProxy.shared.w(tag: Self.tag, message: "purchase came back unverified")
                    return .failed
                }
            case .userCancelled:
                return .cancelled
            case .pending:
                return .pending
            @unknown default:
                return .failed
            }
        } catch {
            NapierProxy.shared.w(tag: Self.tag, message: "product.purchase failed: \(error.localizedDescription) \(type(of: error)) \((error as NSError).domain) \((error as NSError).code)")
            return .failed
        }
    }

    /// The scene the system purchase sheet confirms in (needed for non-SwiftUI hosts and from iOS 18.2 on); nil = let StoreKit pick.
    @MainActor
    private static func foregroundScene() -> UIScene? {
        UIApplication.shared.connectedScenes.first { $0.activationState == .foregroundActive } ?? UIApplication.shared.connectedScenes.first
    }

    private func product(for id: String) async -> Product? {
        if let cached = lock.withLock({ products[id] }) { return cached }
        guard let loaded = try? await Product.products(for: [id]).first else { return nil }
        lock.withLock { products[id] = loaded }
        return loaded
    }

    private func handleUpdate(_ update: VerificationResult<Transaction>) async {
        guard case .verified(let transaction) = update else {
            NapierProxy.shared.w(tag: Self.tag, message: "ignored an unverified transaction update")
            return
        }
        await transaction.finish()
        NapierProxy.shared.i(tag: Self.tag, message: "transaction update")
        await sendEntitlements()
    }

    private func sendEntitlements() async {
        currentListener()?.onEntitlements(entitlements: await currentEntitlements())
    }

    /// The valid, verified entitlements: subscriptions (with their end), lifetime and the trial item (purchase date = trial start).
    /// StoreKit lists a subscription here only while it is entitled, billing grace period included (its `expirationDate` can already be past),
    /// so there is no date filter: only revoked (refunded) transactions are dropped.
    private func currentEntitlements() async -> [StoreEntitlement] {
        var owned: [StoreEntitlement] = []
        for await result in Transaction.currentEntitlements {
            guard case .verified(let transaction) = result, transaction.revocationDate == nil else { continue }
            owned.append(StoreEntitlement(
                productId: transaction.productID,
                purchasedAt: Self.millis(transaction.purchaseDate),
                expiresAt: transaction.expirationDate.map { KotlinLong(value: Self.millis($0)) },
                renews: await Self.willRenew(transaction)
            ))
        }
        return owned
    }

    /// AC26: an auto-renewable subscription that will charge again. Unknown (no status, unverified renewal info) counts as renewing, so a
    /// lifetime buyer is reminded once too often rather than charged twice.
    private static func willRenew(_ transaction: Transaction) async -> Bool {
        guard transaction.productType == .autoRenewable else { return false }
        guard let status = await transaction.subscriptionStatus else { return true }
        if case .verified(let renewal) = status.renewalInfo { return renewal.willAutoRenew }
        return true
    }

    private func currentListener() -> PurchaseStoreListener? {
        lock.withLock { listener }
    }

    private static func millis(_ date: Date) -> Int64 {
        Int64((date.timeIntervalSince1970 * 1000).rounded())
    }
}

private extension StoreKitPurchaseStore.Outcome {
    var kotlin: PurchaseResult {
        switch self {
        case .success: return .success
        case .cancelled: return .cancelled
        case .pending: return .pending
        case .failed: return .failed
        }
    }
}
