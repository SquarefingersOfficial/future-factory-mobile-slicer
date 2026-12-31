import SwiftUI
import Shared

/// An open setup chip's content with its title and buttons, as the phone's sheet; its drag / detent behaviour is off (always
/// "expanded"). In the sidebar's panel and in `ChipCard`.
struct ChipContent: View {
    let sheet: SheetState
    let printers: PrintersState
    let filaments: FilamentsState
    let prints: PrintsState
    let vm: EditorViewModel
    /// Free space above the title, larger than 0: the lists fade out under the title.
    let headerTop: CGFloat

    var body: some View {
        SheetBody(
            sheet: sheet,
            printers: printers,
            printersViewModel: vm.printers,
            filaments: filaments,
            filamentsViewModel: vm.filaments,
            prints: prints,
            printsViewModel: vm.prints,
            expanded: true,
            onHeight: { _ in },
            onPulledDown: {},
            onScrolledBack: {},
            drag: DragGesture(),
            headerTop: headerTop
        )
    }
}

/// Split view with the sidebar hidden (chip-navigation AC14): an open chip's content in a card that rises around the chip row; the
/// canvas beside it stays usable. The chips themselves are drawn above it by the editor. Mirror: ChipCard.kt
struct ChipCard: View {
    /// Null = closed.
    let sheet: SheetState?
    let printers: PrintersState
    let filaments: FilamentsState
    let prints: PrintsState
    let vm: EditorViewModel
    /// Kept free for the top bar.
    let topInset: CGFloat

    @State private var keyboardHeight: CGFloat = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.windowSize) private var windowSize
    private static let padding = CGFloat(ChipCardLayout.shared.PADDING)
    private static let shape = RoundedRectangle(cornerRadius: EditorNavBar.height / 2 + padding, style: .continuous)

    var body: some View {
        VStack(spacing: 0) {
            Spacer(minLength: topInset)
            if let sheet {
                ZStack {
                    ChipContent(sheet: sheet, printers: printers, filaments: filaments, prints: prints, vm: vm, headerTop: 10)
                        .geometryGroup()
                        .id(sheet.tab)
                        .transition(.opacity) // another chip: cross-fades in place
                }
                // The chip row; with the keyboard up (filament search) the card stands on the keyboard instead.
                .padding(.bottom, keyboardHeight > 0 ? 0 : EditorNavBar.height + Self.padding)
                .clipShape(Self.shape)
                .cardGlass(Self.shape) // as the object sheet and the sidebar
                .frame(maxWidth: CGFloat(ChipCardLayout.shared.WIDTH), maxHeight: CGFloat(ChipCardLayout.shared.height(windowHeight: Double(windowSize.height))))
                .transition(reduceMotion ? .opacity : .move(edge: .bottom).combined(with: .opacity))
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        // The chip row is 28 from the screen edge.
        .padding(.bottom, keyboardHeight > 0 ? keyboardHeight + 8 : 28 - Self.padding)
        .ignoresSafeArea(edges: .bottom)
        .animation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(response: 0.42, dampingFraction: 0.9), value: sheet?.tab.name)
        .animation(.snappy, value: keyboardHeight)
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { note in
            guard let end = (note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? NSValue)?.cgRectValue else { return }
            let screen = (UIApplication.shared.connectedScenes.first as? UIWindowScene)?.screen.bounds.height ?? 0
            keyboardHeight = max(0, screen - end.minY)
        }
    }
}
