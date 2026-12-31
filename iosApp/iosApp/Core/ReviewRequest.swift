import SwiftUI
import StoreKit

/// Store review (AC7, AC8): asks the system for the review sheet once while `requested` is true (Apple decides whether it shows), then tells Kotlin.
struct ReviewRequest: ViewModifier {
    let requested: Bool
    let handled: () -> Void
    @Environment(\.requestReview) private var requestReview

    func body(content: Content) -> some View {
        content.onChange(of: requested, initial: true) { _, request in
            guard request else { return }
            requestReview()
            handled()
        }
    }
}

extension View {
    func reviewRequest(_ requested: Bool, handled: @escaping () -> Void) -> some View {
        modifier(ReviewRequest(requested: requested, handled: handled))
    }
}
