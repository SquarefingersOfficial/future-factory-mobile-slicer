import SwiftUI

/// Where toasts are centred (tablet-layout AC31): the editor's split view reports the width its sidebar takes on the left, so toasts sit
/// in the middle of the canvas beside it, also those of hosts outside the editor (Print). 0 = the whole window.
/// Mirror: composeApp/.../ui/common/ToastArea.kt
final class ToastArea: ObservableObject {
    static let shared = ToastArea()
    @Published var leading: CGFloat = 0
}

/// The editor's side of it.
struct ToastAreaReport: ViewModifier {
    let leading: CGFloat

    func body(content: Content) -> some View {
        content
            .onChange(of: leading, initial: true) { _, leading in ToastArea.shared.leading = leading }
            .onDisappear { ToastArea.shared.leading = 0 }
    }
}

private struct BesideSidebar: ViewModifier {
    @ObservedObject private var area = ToastArea.shared

    func body(content: Content) -> some View { content.padding(.leading, area.leading) }
}

extension View {
    /// On every toast that can show over the editor.
    func besideSidebar() -> some View { modifier(BesideSidebar()) }
}
