import SwiftUI
import Shared

/// Filaments tab content below the sheet title (filaments.md AC1, AC1b): the user's filaments (search field and type chips sit in the title bar, EditorSheet), rows with a native context menu, skeleton / empty
/// states. The library is reached through "+" (FilamentAddView).
/// Mirror: composeApp/.../ui/filaments/FilamentSheet.kt
struct FilamentListView<G: Gesture>: View {
    let state: FilamentsState
    let viewModel: FilamentsViewModel
    /// Height of the sheet title, which floats over the list (the rows scroll under its glass background).
    var topInset: CGFloat = 0
    /// Detent and gestures of the sheet (`sheetScrolling`): drag-to-expand at the half detent, pull-down-to-collapse at the top.
    let expanded: Bool
    let drag: G
    let onPulledDown: () -> Void
    let onScrolledBack: () -> Void
    var onContentHeight: (CGFloat) -> Void = { _ in }

    /// Active tab (slot index, -1 = Multi color settings): when it changes the panel content fades in again and the tint crossfades (~0.25 s).
    private var tabKey: Int { state.tray?.pills.first(where: { $0.active }).map { Int($0.index) } ?? (state.settings != nil ? -1 : -2) }
    @State private var contentFade: Double = 1

    var body: some View {
        bodyContent
            .onChange(of: tabKey) { _, _ in
                contentFade = 0
                withAnimation(.snappy(duration: 0.25)) { contentFade = 1 }
            }
    }

    @ViewBuilder
    private var bodyContent: some View {
        if let tint = state.tray?.listTint {
            // Several slots: the list is the tinted panel under the active tab (8 pt side margin, round bottom corners); the rows keep their 16 pt inset.
            let shape = UnevenRoundedRectangle(bottomLeadingRadius: 30, bottomTrailingRadius: 30) // sheet radius 38 minus the 8 pt inset: concentric
            // The tint starts below the title band (which floats over the list): the title and the tabs keep the sheet background.
            // The rows are clipped at the header's bottom edge instead of shining through it.
            panelContent(tinted: true)
                .padding(.horizontal, -8)
                .mask {
                    // The rows are clipped 8 pt inside the tinted card on every side, with corners concentric to the card's (30 - 8),
                    // so they keep the same distance to all its edges and corners (chip-navigation AC5).
                    RoundedRectangle(cornerRadius: 22, style: .continuous)
                        .padding(.horizontal, 8).padding(.bottom, 8).padding(.top, topInset + 8)
                }
                // The card clips its own rows: no system scroll edge blur (grey) inside the tint.
                .scrollEdgeEffectHidden(true, for: .all)
                .background(alignment: .bottom) { Color.slot(tint.int64Value).padding(.top, topInset).animation(.snappy(duration: 0.25), value: tint.int64Value) }
                .clipShape(shape).padding(.horizontal, 8).padding(.bottom, 8)
        } else {
            panelContent(tinted: false)
        }
    }

    /// The scrolling list with the search pill below it (bottom of the panel): the list is clipped at the pill; the pill slides in
    /// from the bottom edge and out again (`withAnimation` is in the view model's state change, `.animation` here).
    /// The editor panel's safe area bars keep it above the chip row (chip-navigation AC5).
    private func panelContent(tinted: Bool) -> some View { stackedContent(tinted: tinted) }

    private func stackedContent(tinted: Bool) -> some View {
        VStack(spacing: 0) {
            content.opacity(contentFade)
            if let search = state.search {
                SheetSearchField(search: search, onChanged: { viewModel.onSheetSearchChanged(query: $0) })
                    .padding(.horizontal, 16).padding(.top, 8).padding(.bottom, tinted ? 10 : 8)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(.snappy, value: state.search != nil)
    }

    private var content: some View {
        SheetScroll(topInset: topInset, expanded: expanded, drag: drag, onPulledDown: onPulledDown, onScrolledBack: onScrolledBack, emptyShown: state.empty != nil, onContentHeight: onContentHeight) {
            if !state.loaded {
                SheetSkeletonView()
            } else if let settings = state.settings {
                MultiColorSettingsView(settings: settings, viewModel: viewModel)
            } else if let empty = state.empty {
                SheetEmptyView(empty: empty, onPrimary: { viewModel.onAddClicked() }, onSecondary: { viewModel.onImportHelpClicked() })
            } else {
                LazyVStack(spacing: 0) {
                    if let search = state.search {
                        SheetNoResultsView(search: search, onChanged: { viewModel.onSheetSearchChanged(query: $0) })
                    }
                        if state.resolving {
                            Text(state.resolvingText).font(.system(size: 12)).foregroundStyle(Theme.secondary)
                                .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 4).padding(.bottom, 4)
                        }
                    ForEach(Array(state.sections.enumerated()), id: \.element.id) { sectionIndex, section in
                        SheetSectionHeader(title: section.title, first: sectionIndex == 0)
                        ForEach(Array(section.rows.enumerated()), id: \.element.id) { index, row in
                            FilamentRowView(row: row, first: index == 0, last: index == section.rows.count - 1, onPick: { viewModel.onFilamentPicked(id: row.id) }, viewModel: viewModel).equatable()
                        }
                    }
                }
                // Selection changes crossfade: tint, check, pencil.
                .changeAnimation(.smooth, value: state.sections.flatMap { $0.rows }.filter { $0.selected }.map { $0.id }.nilIfEmpty)
            }
        }
    }
}

/// One filament row. `viewModel` nil = a plain picker row without the pencil and context menu (the paint workspace's Add slot sheet).
struct FilamentRowView: View {
    let row: FilamentRow
    let first: Bool
    let last: Bool
    let onPick: () -> Void
    let viewModel: FilamentsViewModel?
    /// False in the paint workspace's Add slot sheet: the active slot's filament is not "selected" there.
    var showSelection = true

    /// True while the context menu preview is up: the source row is hidden, iOS keeps a row with a custom preview visible under it.
    @State private var previewShown = false

    @ViewBuilder
    var body: some View {
        if let viewModel {
            rowBody(viewModel: viewModel)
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
                    previewCard
                }
        } else {
            rowBody(viewModel: nil)
        }
    }

    private var previewCard: some View {
        Group {
            HStack(spacing: 12) {
                FilamentDot(hex: row.colourHex)
                VStack(alignment: .leading, spacing: 2) {
                    Text(row.name).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(SheetLayout.nameMaxLines)
                    Text(row.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                }
                FilamentTagView(row: row)
            }
            .padding(.horizontal, 16).padding(.vertical, 12)
            .frame(width: 340, alignment: .leading)
            .background(Theme.row)
        }
        .onAppear { previewShown = true }
        .onDisappear { previewShown = false }
    }

    @ViewBuilder
    private func rowBody(viewModel: FilamentsViewModel?) -> some View {
        let shape = UnevenRoundedRectangle(
            topLeadingRadius: first ? 16 : 0,
            bottomLeadingRadius: last ? 16 : 0,
            bottomTrailingRadius: last ? 16 : 0,
            topTrailingRadius: first ? 16 : 0
        )
        HStack(spacing: 12) {
            FilamentDot(hex: row.colourHex, selected: row.selected && showSelection, checkDark: row.checkDark)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(row.name).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(SheetLayout.nameMaxLines)
                    FilamentTagView(row: row)
                }
                HStack(spacing: 6) {
                    ForEach(Array(row.slotBadges.enumerated()), id: \.offset) { _, badge in SlotBadgeView(badge: badge) }
                    if let more = row.slotBadgesMore { Text(more).font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.secondary).lineLimit(1).fixedSize() }
                    Text(row.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1)
                }
            }
            Spacer(minLength: 4)
            // The pencil on the selected row only; fades in and out with the selection. None in the Add slot sheet (no view model).
            if let viewModel, row.canEdit {
                Button { viewModel.onEditClicked(id: row.id) } label: {
                    RowEditIcon()
                }
                .buttonStyle(.plain)
                .accessibilityLabel(row.editA11y)
                .transition(.opacity)
            }
        }
        .padding(.leading, 16).padding(.trailing, viewModel == nil ? 16 : 4)
        .padding(.vertical, 10)
        .frame(minHeight: 60)
        .contentShape(Rectangle())
        .background(row.selected && showSelection ? Theme.rowSelected : .clear, in: shape)
        .background(Theme.row, in: shape)
        .overlay(alignment: .bottom) { if !last { Theme.separator.frame(height: 0.5) } }
        .onTapGesture { onPick() }
        .accessibilityAddTraits(.isButton)
        .opacity(previewShown ? 0 : 1)
    }
}

/// The swatch on the left; selected = accent ring around it with the check inside (selection on the left).
private struct FilamentDot: View {
    let hex: String
    var selected = false
    var checkDark = true
    var body: some View {
        SwatchView(hex: hex, size: selected ? 24 : 28)
            .overlay {
                if selected {
                    Image(systemName: "checkmark").font(.system(size: 12, weight: .bold))
                        .foregroundStyle(checkDark ? Color.black.opacity(0.75) : .white)
                }
            }
            .frame(width: 34, height: 34)
            .overlay { if selected { Circle().strokeBorder(Theme.accent, lineWidth: 2) } }
    }
}

private struct FilamentTagView: View {
    let row: FilamentRow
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
extension FilamentRowView: Equatable {
    static func == (a: FilamentRowView, b: FilamentRowView) -> Bool { a.row.isEqual(b.row) && a.showSelection == b.showSelection && a.first == b.first && a.last == b.last }
}
