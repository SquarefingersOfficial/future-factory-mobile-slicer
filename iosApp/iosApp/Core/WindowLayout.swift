import SwiftUI
import UIKit
import Shared

/// Window layout: the window's current width in points mapped through the shared
/// `WindowLayout.of(widthDp:)`, never `horizontalSizeClass`. Mirror: `currentWindowLayout()` in composeApp/.../ui/theme/WindowLayout.kt.
private struct WindowLayoutKey: EnvironmentKey {
    static let defaultValue = WindowLayout.compact
}

private struct WindowSizeKey: EnvironmentKey {
    static let defaultValue = CGSize.zero
}

extension EnvironmentValues {
    var windowLayout: WindowLayout {
        get { self[WindowLayoutKey.self] }
        set { self[WindowLayoutKey.self] = newValue }
    }

    /// The window's size in points (the editor reports it to its view model).
    var windowSize: CGSize {
        get { self[WindowSizeKey.self] }
        set { self[WindowSizeKey.self] = newValue }
    }
}

/// Feeds `\.windowLayout` from the root view's geometry. The width is written from `onGeometryChange`'s action (after layout,
/// at the root, above the NavigationStack), never from inside a pushed screen: a state write from layout during a push cancelled it.
/// The first value comes from the window scene so the first frame already has the right layout.
private struct WindowLayoutProvider: ViewModifier {
    @State private var size = WindowLayoutProvider.sceneSize()

    func body(content: Content) -> some View {
        content
            .environment(\.windowLayout, WindowLayout.companion.of(widthDp: Int32(size.width)))
            .environment(\.windowSize, size)
            .background {
                Color.clear
                    .ignoresSafeArea()
                    .onGeometryChange(for: CGSize.self, of: { CGSize(width: $0.size.width.rounded(), height: $0.size.height.rounded()) }, action: { newSize in
                        if newSize.width > 0 && newSize.height > 0 && newSize != size { size = newSize }
                    })
            }
    }

    private static func sceneSize() -> CGSize {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        let bounds = scene?.effectiveGeometry.coordinateSpace.bounds ?? UIScreen.main.bounds
        return CGSize(width: bounds.width.rounded(), height: bounds.height.rounded())
    }
}

extension View {
    func windowLayoutProvider() -> some View { modifier(WindowLayoutProvider()) }
}
