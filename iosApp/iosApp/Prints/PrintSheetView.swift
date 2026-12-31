import SwiftUI
import Shared

/// Settings tab content below the sheet title (print-settings.md AC2): the user's print profiles, rows with a native context menu, skeleton / empty
/// states. The library is reached through "+" (PrintAddView).
/// Mirror: composeApp/.../ui/prints/PrintSheet.kt
struct PrintListView<G: Gesture>: View {
    let state: PrintsState
    let viewModel: PrintsViewModel
    /// Height of the sheet title, which floats over the list (the rows scroll under its glass background).
    var topInset: CGFloat = 0
    /// Detent and gestures of the sheet (`sheetScrolling`): drag-to-expand at the half detent, pull-down-to-collapse at the top.
    let expanded: Bool
    let drag: G
    let onPulledDown: () -> Void
    let onScrolledBack: () -> Void
    var onContentHeight: (CGFloat) -> Void = { _ in }

    var body: some View {
        SheetScroll(topInset: topInset, expanded: expanded, drag: drag, onPulledDown: onPulledDown, onScrolledBack: onScrolledBack, emptyShown: state.empty != nil, onContentHeight: onContentHeight) {
            if !state.loaded {
                SheetSkeletonView()
            } else if let empty = state.empty {
                SheetEmptyView(empty: empty, onPrimary: { viewModel.onAddClicked() }, onSecondary: { viewModel.onImportHelpClicked() })
            } else {
                LazyVStack(spacing: 0) {
                    ForEach(Array(state.sections.enumerated()), id: \.element.id) { sectionIndex, section in
                        SheetSectionHeader(title: section.title, first: sectionIndex == 0)
                        ForEach(Array(section.rows.enumerated()), id: \.element.id) { index, row in
                            PrintRowView(row: row, first: index == 0, last: index == section.rows.count - 1, viewModel: viewModel).equatable()
                        }
                    }
                }
                // The profiles of another nozzle fade in (nozzle-and-plate AC4); keyed on the nozzle card so other list changes stay as they were.
                .changeAnimation(.smooth, value: state.cards?.nozzle.value)
                // Selection changes crossfade: tint, check, pencil.
                .changeAnimation(.smooth, value: state.sections.flatMap { $0.rows }.first(where: { $0.selected })?.id)
            }
        }
    }
}

private struct PrintRowView: View {
    let row: PrintProfileRow
    let first: Bool
    let last: Bool
    let viewModel: PrintsViewModel

    /// True while the context menu preview is up: the source row is hidden, iOS keeps a row with a custom preview visible under it.
    @State private var previewShown = false

    var body: some View {
        let shape = UnevenRoundedRectangle(
            topLeadingRadius: first ? 16 : 0,
            bottomLeadingRadius: last ? 16 : 0,
            bottomTrailingRadius: last ? 16 : 0,
            topTrailingRadius: first ? 16 : 0
        )
        HStack(spacing: 12) {
            // Selection on the left: a radio circle, filled accent with a check when selected.
            ZStack {
                if row.selected {
                    Circle().fill(Theme.accentFill)
                    Image(systemName: "checkmark").font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.onAccent)
                } else {
                    Circle().strokeBorder(Theme.separator, lineWidth: 1.5)
                }
            }
            .frame(width: 24, height: 24)
            .frame(width: 34, height: 34)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(row.name).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(SheetLayout.nameMaxLines)
                    PrintTagView(row: row)
                }
                Text(row.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1)
            }
            Spacer(minLength: 4)
            // The pencil on the selected row only; fades in and out with the selection.
            if row.canEdit {
                Button { viewModel.onEditClicked(id: row.id) } label: {
                    RowEditIcon()
                }
                .buttonStyle(.plain)
                .accessibilityLabel(row.editA11y)
                .transition(.opacity)
            }
        }
        .padding(.leading, 16).padding(.trailing, 4)
        .padding(.vertical, 10)
        .frame(minHeight: 60)
        .contentShape(Rectangle())
        .background(row.selected ? Theme.rowSelected : .clear, in: shape)
        .background(Theme.row, in: shape)
        .overlay(alignment: .bottom) { if !last { Theme.separator.frame(height: 0.5) } }
        .onTapGesture { viewModel.onPrintProfilePicked(id: row.id) }
        .accessibilityAddTraits(.isButton)
        .opacity(previewShown ? 0 : 1)
        .contextMenu {
            ForEach(row.menuItems, id: \.action) { item in
                Button(role: item.destructive ? .destructive : nil) {
                    viewModel.onMenuActionPicked(id: row.id, action: item.action)
                } label: {
                    Text(item.label)
                    if !item.enabled, let hint = item.hint { Text(hint) }
                }
                .disabled(!item.enabled)
            }
        } preview: {
            Group {
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(row.name).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(SheetLayout.nameMaxLines)
                        Text(row.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                    }
                    PrintTagView(row: row)
                }
                .padding(.horizontal, 16).padding(.vertical, 12)
                .frame(width: 340, alignment: .leading)
                .background(Theme.row)
            }
            .onAppear { previewShown = true }
            .onDisappear { previewShown = false }
        }
    }
}

private struct PrintTagView: View {
    let row: PrintProfileRow
    var body: some View {
        let edited = row.tag == .edited
        if let label = row.tagLabel {
            Text(label)
                .font(.system(size: 11, weight: .semibold))
                .foregroundStyle(edited ? Theme.accent : Theme.secondary)
                .padding(.horizontal, 8).padding(.vertical, 2)
                .background(edited ? Theme.accent.opacity(0.14) : Theme.fill, in: Capsule())
        }
    }
}

/// Re-render a row only when its content changes: a re-render while its context menu is open makes iOS show the
/// source row again under the lifted preview ("a clone pops in").
extension PrintRowView: Equatable {
    static func == (a: PrintRowView, b: PrintRowView) -> Bool { a.row.isEqual(b.row) && a.first == b.first && a.last == b.last }
}
