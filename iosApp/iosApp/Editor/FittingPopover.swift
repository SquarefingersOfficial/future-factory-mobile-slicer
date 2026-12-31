import SwiftUI

/// The content of a popover with an arrow at its button (split view: plate menu, multi-plate AC2a; project menu, tablet-layout AC27):
/// as tall as [content], scrolling when the window is too low for it.
/// Mirror: AnchoredPopover.kt
struct FittingPopover<Content: View>: View {
    let width: CGFloat
    @ViewBuilder let content: Content
    @State private var height: CGFloat = 0

    var body: some View {
        ScrollView {
            content
                .padding(16)
                .onGeometryChange(for: CGFloat.self, of: { $0.size.height }) { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .frame(width: width)
        .frame(idealHeight: height, maxHeight: height > 0 ? height : nil)
        .presentationBackground(Theme.page)
    }
}
