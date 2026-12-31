import SwiftUI
import Shared

/// Parts shared by the editor's Printer, Filaments and Settings sheets, so the three look and behave the same.
/// Mirror: composeApp/.../ui/editor/SheetCommon.kt

/// The empty card: title, optional message, primary button and secondary text button.
struct SheetEmptyView: View {
    let empty: SheetEmptyState
    let onPrimary: () -> Void
    let onSecondary: () -> Void

    var body: some View {
        VStack(spacing: 8) {
            Text(empty.title).font(.system(size: 18, weight: .semibold)).foregroundStyle(Theme.text).multilineTextAlignment(.center)
            if let message = empty.message {
                Text(message).font(.system(size: 14)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center)
            }
            Button(action: onPrimary) {
                Text(empty.primaryLabel).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent)
                    .padding(.horizontal, 28).frame(minHeight: 48).background(Theme.accentFill, in: .capsule).accentGlow()
            }
            .padding(.top, 8)
            Button(empty.secondaryLabel, action: onSecondary)
                .font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.accent)
        }
        .padding(.horizontal, 24).padding(.vertical, 28)
        .frame(maxWidth: .infinity)
        .background(Theme.row, in: RoundedRectangle(cornerRadius: 16))
    }
}

/// Loading placeholder rows.
struct SheetSkeletonView: View {
    var body: some View {
        VStack(spacing: 8) {
            ForEach(0..<6, id: \.self) { _ in RoundedRectangle(cornerRadius: 12).fill(Theme.fill).frame(height: 60) }
        }
    }
}

/// The scroll container of the three sheets: content under the floating title (`topInset`), 16 side padding, 24 bottom room, clipped to the
/// sheet's rounded bottom (38), sheet scrolling and dragging (`sheetScrolling`). Skeleton, empty state and rows all live inside it.
/// The editor's full-screen sheet panel (chip-navigation AC5): the lists run under the top bar and the chip row and fade out there
/// instead of being cut. [top] = top bar area (the header moves below it), [bottom] = chip row area (extra bottom scroll margin).
/// Nil = a classic sheet (sidebar): rounded bottom clip, no extra margins.
struct EditorPanelInsets: Equatable {
    var top: CGFloat
    var bottom: CGFloat
}

private struct EditorPanelKey: EnvironmentKey {
    static let defaultValue: EditorPanelInsets? = nil
}

extension EnvironmentValues {
    var editorPanel: EditorPanelInsets? {
        get { self[EditorPanelKey.self] }
        set { self[EditorPanelKey.self] = newValue }
    }
}

extension View {
    /// Classic sheets clip their scroll view at the rounded bottom corners (38); the editor panel has none (rows fade out instead).
    /// The editor panel's lists run under the chip row (soft scroll edge effect of its safe area bars, chip-navigation AC5).
    @ViewBuilder
    func sheetBottomClip(_ panel: EditorPanelInsets?) -> some View {
        if panel == nil {
            clipShape(UnevenRoundedRectangle(bottomLeadingRadius: 38, bottomTrailingRadius: 38))
        } else {
            self
        }
    }
}

struct SheetScroll<G: Gesture, Content: View>: View {
    @Environment(\.editorPanel) private var panel
    let topInset: CGFloat
    let expanded: Bool
    let drag: G
    let onPulledDown: () -> Void
    let onScrolledBack: () -> Void
    /// Height of the content (the sheet wraps it while the list is empty).
    /// The empty card is shown: bottom gap = side gap (16).
    var emptyShown = false
    var onContentHeight: (CGFloat) -> Void = { _ in }
    @ViewBuilder let content: () -> Content

    var body: some View {
        ScrollView {
            content().padding(.horizontal, 16)
                .onGeometryChange(for: CGFloat.self, of: { $0.size.height }) { onContentHeight($0) }
        }
        .contentMargins(.top, topInset, for: .scrollContent)
        .contentMargins(.bottom, emptyShown ? 16 : 24, for: .scrollContent)
        .sheetBottomClip(panel)
        .sheetScrolling(expanded: expanded, drag: drag, onPulledDown: onPulledDown, onScrolledBack: onScrolledBack)
    }
}

/// Section title above a block of rows ("User presets" / "System presets"); `first` = no top gap.
/// Mirror: composeApp/.../ui/editor/SheetCommon.kt SheetSectionHeader
struct SheetSectionHeader: View {
    let title: String
    let first: Bool

    var body: some View {
        Text(title)
            .font(.system(size: 13, weight: .medium))
            .foregroundStyle(Theme.secondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 16)
            .padding(.top, first ? 4 : 20)
            .padding(.bottom, 6)
            .accessibilityAddTraits(.isHeader)
    }
}

/// Search field under a sheet title (filaments.md AC1b), opened by the search button next to "+"; focused when it appears. Edits go straight to Kotlin.
/// Mirror: composeApp/.../ui/editor/SheetCommon.kt `SheetSearchField`.
struct SheetSearchField: View {
    let search: SheetSearchState
    let onChanged: (String) -> Void
    var autoFocus = true
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: 8) {
            pill
            // Round X while the keyboard is up (like the system search): hides the keyboard, query and filter stay.
            if focused {
                Button { focused = false } label: {
                    Image(systemName: "xmark").font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.text)
                        .frame(width: 40, height: 40)
                        .background(Theme.row, in: Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(search.hideKeyboardLabel)
                .transition(.move(edge: .trailing).combined(with: .opacity))
            }
        }
        .animation(.snappy, value: focused)
        .onAppear { focused = autoFocus }
    }

    private var pill: some View {
        HStack(spacing: 6) {
            Image(systemName: "magnifyingglass").font(.system(size: 15, weight: .medium)).foregroundStyle(Theme.secondary)
            TextField(search.placeholder, text: Binding(get: { search.query }, set: { onChanged($0) }))
                .font(.system(size: 17))
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .submitLabel(.search)
                .focused($focused)
            if !search.query.isEmpty {
                Button { onChanged("") } label: {
                    Image(systemName: "xmark.circle.fill").font(.system(size: 16)).foregroundStyle(Theme.secondary)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(search.clearLabel)
            }
        }
        .padding(.horizontal, 12)
        .frame(height: 40)
        .background(Theme.row, in: Capsule())
    }
}

/// "No filaments match your search." + Clear search, in place of the rows (filaments.md AC1b).
struct SheetNoResultsView: View {
    let search: SheetSearchState
    let onChanged: (String) -> Void

    var body: some View {
        if let noResults = search.noResults {
            VStack(spacing: 8) {
                Text(noResults).font(.system(size: 15)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center)
                Button(search.clearLabel) { onChanged("") }.font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.accent)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 24)
        }
    }
}

/// Round icon button next to "+" in a sheet title (search).
struct SheetIconButton: View {
    let systemName: String
    let selected: Bool
    let description: String
    let action: () -> Void
    /// The editor's top bar style (chip-navigation AC6): glass circle, accent fill while selected.
    var inTopBar = false

    var body: some View {
        Button(action: action) {
            if inTopBar {
                Image(systemName: systemName)
                    .font(.system(size: 18, weight: .medium))
                    .foregroundStyle(selected ? Theme.onAccent : Theme.text)
                    .frame(width: 44, height: 44)
                    .background { if selected { Circle().fill(Theme.accentFill) } }
                    .lightGlass(Circle(), interactive: true, steady: true)
            } else {
                Image(systemName: systemName)
                    .font(.system(size: 17, weight: .medium))
                    .foregroundStyle(selected ? Theme.onAccent : Theme.text)
                    .frame(width: 44, height: 44)
                    .background(selected ? AnyShapeStyle(Theme.accentFill) : AnyShapeStyle(Theme.fill), in: Circle())
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(description)
    }
}

/// Material type chips of the Filaments sheet (filaments.md AC1b), horizontally scrolling.
struct FilamentTypeChipsView: View {
    let chips: [FilamentTypeChip]
    let onPicked: (String) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(chips, id: \.id) { chip in
                    Button { onPicked(chip.id) } label: {
                        Text(chip.label)
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(chip.selected ? Theme.onAccent : Theme.text)
                            .padding(.horizontal, 14)
                            .frame(height: 34)
                            .background(chip.selected ? AnyShapeStyle(Theme.accentFill) : AnyShapeStyle(Theme.row), in: Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 20)
        }
    }
}

/// Shared layout of the process and filament lists. Mirror: NAME_MAX_LINES in composeApp/.../ui/editor/SheetCommon.kt
enum SheetLayout {
    /// Profile names wrap up to this many lines, then end in an ellipsis; the row grows with them.
    static let nameMaxLines = 4
}
