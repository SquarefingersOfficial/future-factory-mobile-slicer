import SwiftUI
import Shared

/// Color painting AC3 to AC5, AC8, AC11: the slot row that replaces the three brush tiles in Color mode:
/// 44 pt hit targets with a 34 pt slot-colour circle, the Erase checkerboard, "+" or the wide "Add a color", up to 12 slots wrapping, more
/// scrolling with a fade at the right edge, and the 12 pt line under it. Renders `PaintSlotRowState` 1:1.
/// Mirror: composeApp/.../ui/editor/PaintSlotRow.kt
struct PaintSlotRowView: View {
    let row: PaintSlotRowState
    let vm: EditorViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Group {
                if row.scrolls {
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 4) { items }
                            .padding(.horizontal, 3).padding(.vertical, 4).padding(.trailing, 28)
                    }
                    .mask {
                        HStack(spacing: 0) {
                            Rectangle()
                            LinearGradient(colors: [.black, .black.opacity(0.05)], startPoint: .leading, endPoint: .trailing).frame(width: 36)
                        }
                    }
                } else {
                    PaintFlowLayout(spacing: 4, lineSpacing: 10) { items }
                        .padding(.horizontal, 3).padding(.vertical, 4)
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityLabel(row.accessibilityLabel)
            HStack(spacing: 6) {
                if let dot = row.line.dotColor {
                    Circle().fill(Color(argb: dot.int64Value)).frame(width: 10, height: 10)
                } else if row.erase.selected {
                    Circle().strokeBorder(Color(hex: 0x8E8E93), style: StrokeStyle(lineWidth: 1.5, dash: [3, 2])).frame(width: 10, height: 10)
                }
                Text(row.line.text).font(.system(size: 12, weight: .medium)).foregroundStyle(Theme.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(.horizontal, 4).frame(minHeight: 18, alignment: .leading)
        }
    }

    @ViewBuilder
    private var items: some View {
        ForEach(row.swatches, id: \.slot) { swatch in
            Button { vm.onPaintSlotSelected(slot: swatch.slot) } label: { SlotSwatchButton(swatch: swatch) }
                .buttonStyle(.plain)
                .accessibilityLabel(swatch.accessibilityLabel)
                .accessibilityAddTraits(swatch.selected ? [.isButton, .isSelected] : .isButton)
        }
        Button { vm.onPaintEraseSelected() } label: { EraseSwatchButton(selected: row.erase.selected) }
            .buttonStyle(.plain)
            .accessibilityLabel(row.erase.accessibilityLabel)
            .accessibilityAddTraits(row.erase.selected ? [.isButton, .isSelected] : .isButton)
        if let add = row.add {
            Button { vm.onPaintAddSlotClicked() } label: { AddSlotLabel(add: add) }
                .buttonStyle(.plain)
                .accessibilityLabel(add.label)
        }
    }
}

private struct SlotSwatchButton: View {
    let swatch: PaintSlotSwatch

    var body: some View {
        ZStack {
            // The selection ring sits under the Part tag, which hangs over it.
            Circle().stroke(Theme.accent, lineWidth: swatch.selected ? 2.5 : 0)
                .frame(width: 44, height: 44).padding(-1.25)
            Circle().fill(Color(argb: swatch.color)).frame(width: 34, height: 34)
                .overlay(Circle().strokeBorder(Theme.hairlineStrong, lineWidth: 1))
                .overlay {
                    Text(swatch.number).font(.system(size: 13, weight: .bold))
                        .foregroundStyle(swatch.darkNumber ? Color(hex: 0x1C1C1E) : Color.white)
                }
                .opacity(swatch.locked ? 0.55 : 1)
            if let tag = swatch.partTag {
                Text(tag).font(.system(size: 9, weight: .bold)).foregroundStyle(Theme.text)
                    .padding(.horizontal, 5).frame(height: 13)
                    .background(Theme.row, in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                    .overlay(RoundedRectangle(cornerRadius: 6, style: .continuous).strokeBorder(Theme.hairline, lineWidth: 1))
                    .offset(y: 22 + 7 - 6.5)
            }
            if swatch.locked { PaintProCorner().offset(x: 22 - 8 + 1, y: -(22 - 8 + 1)) }
        }
        .frame(width: 44, height: 44)
        .contentShape(Circle())
    }
}

/// The heart on #FFF1CC with a white ring at the top right of a locked swatch / the "+".
private struct PaintProCorner: View {
    var body: some View {
        Circle().fill(Theme.warningFill(0xFFF1CC)).frame(width: 16, height: 16)
            .overlay(Circle().stroke(Theme.row, lineWidth: 1.5))
            .overlay {
                SvgPathShape(data: "M12 20.5s-7.5-4.6-9.3-9.2C1.5 8 3.6 4.5 7 4.5c2 0 3.6 1.1 5 2.9 1.4-1.8 3-2.9 5-2.9 3.4 0 5.5 3.5 4.3 6.8-1.8 4.6-9.3 9.2-9.3 9.2Z")
                    .fill(Color(hex: 0xF5B000)).frame(width: 9, height: 9)
            }
            .accessibilityHidden(true)
    }
}

private struct EraseSwatchButton: View {
    let selected: Bool

    var body: some View {
        Canvas { context, size in
            context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(.white))
            let cell: CGFloat = 10
            var row = 0
            var y: CGFloat = 0
            while y < size.height {
                var col = 0
                var x: CGFloat = 0
                while x < size.width {
                    if (row + col) % 2 == 0 { context.fill(Path(CGRect(x: x, y: y, width: cell, height: cell)), with: .color(Color(hex: 0xE5E5EA))) }
                    x += cell; col += 1
                }
                y += cell; row += 1
            }
        }
        .frame(width: 34, height: 34)
        .clipShape(Circle())
        .overlay(Circle().strokeBorder(Theme.hairlineStrong, lineWidth: 1))
        .frame(width: 44, height: 44)
        .overlay(Circle().stroke(Theme.accent, lineWidth: selected ? 2.5 : 0).padding(-1.25))
        .contentShape(Circle())
    }
}

private struct AddSlotLabel: View {
    let add: PaintAddSlotButton
    private let ring = Theme.accent.opacity(0.4)

    var body: some View {
        if add.wide {
            HStack(spacing: 6) {
                Image(systemName: "plus").font(.system(size: 14, weight: .bold))
                Text(add.label).font(.system(size: 14, weight: .semibold))
                if add.pro { ProBadge(label: add.proLabel, size: .small) }
            }
            .foregroundStyle(Theme.accent)
            .padding(.horizontal, 14).frame(height: 40)
            .overlay(Capsule().strokeBorder(ring, lineWidth: 1.5))
            .padding(.leading, 4)
            .contentShape(Capsule())
        } else {
            Image(systemName: "plus").font(.system(size: 16, weight: .bold)).foregroundStyle(Theme.accent)
                .frame(width: 40, height: 40)
                .overlay(Circle().strokeBorder(ring, lineWidth: 1.5))
                .overlay(alignment: .topTrailing) { if add.pro { PaintProCorner().offset(x: 2, y: -2) } }
                .padding(.leading, 2)
                .contentShape(Circle())
        }
    }
}

/// Wraps its children onto several lines (up to 12 slots, AC3).
struct PaintFlowLayout: Layout {
    var spacing: CGFloat
    var lineSpacing: CGFloat

    private func lines(in width: CGFloat, subviews: Subviews) -> [[(Int, CGSize)]] {
        var result: [[(Int, CGSize)]] = [[]]
        var x: CGFloat = 0
        for (i, view) in subviews.enumerated() {
            let size = view.sizeThatFits(.unspecified)
            if x > 0 && x + size.width > width { result.append([]); x = 0 }
            result[result.count - 1].append((i, size))
            x += size.width + spacing
        }
        return result
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        let rows = lines(in: width, subviews: subviews)
        var totalHeight: CGFloat = 0
        var widest: CGFloat = 0
        for row in rows {
            var rowHeight: CGFloat = 0
            var rowWidth: CGFloat = 0
            for item in row {
                rowHeight = max(rowHeight, item.1.height)
                rowWidth += item.1.width
            }
            rowWidth += spacing * CGFloat(max(row.count - 1, 0))
            totalHeight += rowHeight
            widest = max(widest, rowWidth)
        }
        totalHeight += lineSpacing * CGFloat(max(rows.count - 1, 0))
        return CGSize(width: proposal.width ?? widest, height: totalHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in lines(in: bounds.width, subviews: subviews) {
            let height = row.map { $0.1.height }.max() ?? 0
            var x = bounds.minX
            for (i, size) in row {
                subviews[i].place(at: CGPoint(x: x, y: y + (height - size.height) / 2), proposal: ProposedViewSize(size))
                x += size.width + spacing
            }
            y += height + lineSpacing
        }
    }
}

/// Color painting AC9: the Add slot sheet over the Filaments tab's list pieces (same rows, search and chips). A native sheet with a
/// NavigationStack: Cancel in the toolbar (system button), title + subtitle in the centre; iPad shows it as a centred card, swipe down
/// closes it. Mirror: composeApp/.../ui/editor/PaintSlotRow.kt `PaintAddSlotSheet`.
struct PaintAddSlotSheet: View {
    let sheet: PaintAddSlotSheetState
    let vm: EditorViewModel

    var body: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(spacing: 0) {
                    if let search = sheet.search {
                        SheetSearchField(search: search, onChanged: { vm.onPaintAddSlotSearchChanged(query: $0) }, autoFocus: false)
                            .padding(.bottom, 8)
                    }
                    if !sheet.typeChips.isEmpty {
                        FilamentTypeChipsView(chips: sheet.typeChips, onPicked: { vm.onPaintAddSlotTypeChipPicked(id: $0) })
                            .padding(.horizontal, -4).padding(.bottom, 8)
                    }
                    if let empty = sheet.empty {
                        VStack(spacing: 8) {
                            Text(empty.title).font(.system(size: 18, weight: .semibold)).foregroundStyle(Theme.text).multilineTextAlignment(.center)
                            if let message = empty.message {
                                Text(message).font(.system(size: 14)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center)
                            }
                        }
                        .padding(24).frame(maxWidth: .infinity)
                        .background(Theme.row, in: RoundedRectangle(cornerRadius: 16))
                    } else {
                        if let search = sheet.search {
                            SheetNoResultsView(search: search, onChanged: { vm.onPaintAddSlotSearchChanged(query: $0) })
                        }
                        ForEach(Array(sheet.sections.enumerated()), id: \.element.id) { sectionIndex, section in
                            SheetSectionHeader(title: section.title, first: sectionIndex == 0)
                            ForEach(Array(section.rows.enumerated()), id: \.element.id) { index, row in
                                FilamentRowView(row: row, first: index == 0, last: index == section.rows.count - 1, onPick: { vm.onPaintAddSlotPicked(filamentId: row.id) }, viewModel: nil, showSelection: false).equatable()
                            }
                        }
                    }
                }
                .padding(.horizontal, 16).padding(.bottom, 16)
            }
            .background(Theme.page)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(sheet.cancelLabel) { vm.onPaintAddSlotDismissed() }
                }
                ToolbarItem(placement: .principal) {
                    VStack(spacing: 0) {
                        Text(sheet.title).font(.system(size: 17, weight: .bold)).foregroundStyle(Theme.text)
                        Text(sheet.subtitle).font(.system(size: 12)).foregroundStyle(Theme.secondary)
                    }
                }
            }
        }
        .tint(Theme.accent)
    }
}
