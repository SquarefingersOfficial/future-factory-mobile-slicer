import SwiftUI

/// Container of the editor's bottom sheets (Arrange sheet, prime tower panel): card glass, scrolls above 560 pt, swipe down = Done.
/// One place so the sheets cannot drift apart. Mirror: composeApp/.../ui/editor/SheetChrome.kt
struct SheetCard<Content: View>: View {
    let onDone: () -> Void
    @ViewBuilder let content: () -> Content

    var body: some View {
        ScrollView {
            VStack(spacing: 8) { content() }
                .padding(12)
        }
        .scrollBounceBehavior(.basedOnSize)
        .frame(maxHeight: 560)
        .fixedSize(horizontal: false, vertical: true)
        .cardGlass(RoundedRectangle(cornerRadius: 30, style: .continuous))
        // Swipe down = Done (arrange-objects AC8).
        .simultaneousGesture(
            DragGesture(minimumDistance: 30).onEnded { value in
                if value.translation.height > 80, abs(value.translation.width) < value.translation.height / 2 { onDone() }
            }
        )
    }
}

/// Header of a sheet: a white title card (the [card] content), [trailing] and the Done button; hairline below.
struct SheetHeader<Card: View, Trailing: View>: View {
    let doneLabel: String
    let onDone: () -> Void
    @ViewBuilder let card: () -> Card
    @ViewBuilder let trailing: () -> Trailing

    var body: some View {
        HStack(spacing: 8) {
            card()
                .padding(.horizontal, 14)
                .frame(minHeight: 52)
                .background(Theme.row, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .shadow(color: .black.opacity(0.12), radius: 1.5, y: 1)
                .foregroundStyle(Theme.text)
            trailing()
            Button(action: onDone) {
                Text(doneLabel).font(.system(.callout, weight: .semibold)).foregroundStyle(Theme.accent).padding(.horizontal, 8).frame(minHeight: 44)
            }
        }
        .padding(.top, 4)
        // Hairline between the header and the content (Android: HorizontalDivider in outlineVariant).
        Rectangle().fill(Theme.divider).frame(height: 0.5).padding(.vertical, 2)
    }
}
