import SwiftUI
import Shared

/// Printer tab content of the editor sheet (printers.md AC1 to AC6): add button, rows (check tile, name, Modified tag, subtitle,
/// pencil; long-press opens a native context menu with the row as its preview, items from `row.menuItems`) or the empty state.
/// Mirror: composeApp/.../ui/printers/PrinterSheet.kt
struct PrinterRowsView: View {
    let state: PrintersState
    let viewModel: PrintersViewModel

    var body: some View {
        if !state.loaded {
            SheetSkeletonView()
        } else if let empty = state.empty {
            SheetEmptyView(empty: empty, onPrimary: { viewModel.onAddClicked() }, onSecondary: { viewModel.onImportHelpClicked() })
        } else {
            VStack(spacing: 0) {
                ForEach(Array(state.sections.enumerated()), id: \.element.id) { sectionIndex, section in
                    SheetSectionHeader(title: section.title, first: sectionIndex == 0)
                    ForEach(Array(section.rows.enumerated()), id: \.element.id) { index, row in
                        PrinterRowView(row: row, first: index == 0, last: index == section.rows.count - 1, viewModel: viewModel).equatable()
                    }
                }
            }
            // Selection changes crossfade: tint, check tile, pencil; the cards expand under the new row and collapse under the old one.
            .changeAnimation(.smooth, value: state.sections.flatMap { $0.rows }.first(where: { $0.selected })?.id)
        }
    }
}

private struct PrinterRowView: View {
    let row: PrinterRowState
    let first: Bool
    let last: Bool
    let viewModel: PrintersViewModel

    /// True while the context menu preview is up: the source row is hidden, iOS keeps a row with a custom preview visible under it.
    @State private var previewShown = false

    var body: some View {
        let shape = UnevenRoundedRectangle(
            topLeadingRadius: first ? 16 : 0,
            bottomLeadingRadius: last ? 16 : 0,
            bottomTrailingRadius: last ? 16 : 0,
            topTrailingRadius: first ? 16 : 0
        )
        VStack(spacing: 0) {
            HStack(spacing: 12) {
                RoundedRectangle(cornerRadius: 10)
                    .fill(row.selected ? Theme.accentFill : Theme.fill)
                    .frame(width: 36, height: 36)
                    .overlay(
                        Image(systemName: row.selected ? "checkmark" : "printer")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(row.selected ? Theme.onAccent : Theme.text)
                    )
                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 6) {
                        Text(row.title).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(1)
                        // AC18: a locked printer keeps its readable name, then the Pro badge and a lock.
                        if let badge = row.proBadge { ProBadge(label: badge, size: .row) }
                        if row.locked {
                            Image(systemName: "lock").font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.secondary)
                                .accessibilityLabel(row.lockedA11y ?? "")
                        }
                        if let tag = row.modifiedTag {
                            Text(tag)
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(Theme.accent)
                                .padding(.horizontal, 8).padding(.vertical, 2)
                                .background(Theme.accent.opacity(0.14), in: Capsule())
                        }
                        if let tag = row.projectOnlyTag {
                            Text(tag)
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(Theme.secondary)
                                .padding(.horizontal, 8).padding(.vertical, 2)
                                .background(Theme.fill, in: Capsule())
                        }
                    }
                    // Swaps without a crossfade (two overlapping subtitles of different length read as a glitch).
                    Text(row.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary).transaction { $0.animation = nil }
                }
                Spacer(minLength: 4)
                // AC10: the pencil on the selected row only.
                if row.canEdit {
                    Button { viewModel.onEditClicked(id: row.id) } label: {
                        RowEditIcon()
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(row.editA11y)
                }
            }
            .padding(.leading, 16).padding(.trailing, 4)
            .frame(minHeight: 60)
            .contentShape(Rectangle())
            .onTapGesture { viewModel.onPrinterPicked(id: row.id) }
            .accessibilityAddTraits(.isButton)
            .opacity(previewShown ? 0 : 1)
            .contextMenu {
                ForEach(row.menuItems, id: \.action) { item in
                    Button(role: item.destructive ? .destructive : nil) {
                        viewModel.onMenuActionPicked(id: row.id, action: item.action)
                    } label: {
                        Text(item.label)
                    }
                    .disabled(!item.enabled)
                }
            } preview: {
                Group {
                    PrinterRowPreview(row: row)
                }
                .onAppear { previewShown = true }
                .onDisappear { previewShown = false }
            }
            // AC8: the selected library printer's cards sit under the row on the same tint; the row's bottom corners are the card row's.
            if let cards = row.cards {
                PrinterCardsView(
                    cards: cards,
                    onNozzle: { viewModel.onRowNozzlePicked(printerId: row.id, sizeId: $0) },
                    onPlate: { viewModel.onRowPlatePicked(printerId: row.id, plateId: $0) }
                )
                // Fades in while the row grows; leaves at once while the row shrinks (a fading-out copy overlaps the moving header).
                .transition(.asymmetric(insertion: .opacity, removal: .identity))
            }
        }
        .background(row.selected ? Theme.rowSelected : .clear, in: shape)
        .background(Theme.row, in: shape)
        .clipShape(shape)
        .overlay(alignment: .bottom) { if !last { Theme.separator.frame(height: 0.5) } }
    }
}

/// The row as the context menu preview: tile, name, tag, subtitle on the row surface.
private struct PrinterRowPreview: View {
    let row: PrinterRowState

    var body: some View {
        HStack(spacing: 12) {
            RoundedRectangle(cornerRadius: 10)
                .fill(row.selected ? Theme.accentFill : Theme.fill)
                .frame(width: 36, height: 36)
                .overlay(
                    Image(systemName: row.selected ? "checkmark" : "printer")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(row.selected ? Theme.onAccent : Theme.text)
                )
            VStack(alignment: .leading, spacing: 2) {
                Text(row.title).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(1)
                Text(row.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary)
            }
            if let tag = row.modifiedTag {
                Text(tag)
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(Theme.accent)
                    .padding(.horizontal, 8).padding(.vertical, 2)
                    .background(Theme.accent.opacity(0.14), in: Capsule())
            }
            if let tag = row.projectOnlyTag {
                Text(tag)
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(Theme.secondary)
                    .padding(.horizontal, 8).padding(.vertical, 2)
                    .background(Theme.fill, in: Capsule())
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 12)
        .frame(width: 320, alignment: .leading)
        .background(Theme.row)
    }
}

/// Re-render a row only when its content changes: a re-render while its context menu is open makes iOS show the
/// source row again under the lifted preview ("a clone pops in").
extension PrinterRowView: Equatable {
    static func == (a: PrinterRowView, b: PrinterRowView) -> Bool { a.row.isEqual(b.row) && a.first == b.first && a.last == b.last }
}
