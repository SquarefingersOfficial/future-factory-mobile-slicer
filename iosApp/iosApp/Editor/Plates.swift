import SwiftUI
import Shared

/// Multi-plate UI (multi-plate spec AC1 to AC8). Stateless: renders EditorState, forwards intents.
/// Mirror: composeApp/.../ui/editor/Plates.kt

private let successGreen = Color(hex: 0x15803D)
/// Neutral so it sits on the glass popover (the peach tint clashed with it).
private let currentRowTint = Color.primary.opacity(0.07)

private func toneColor(_ tone: Tone) -> Color {
    switch tone {
    case .success: return Theme.success
    case .accent: return Theme.accent
    case .error: return .red
    default: return Theme.secondary
    }
}

/// Plate picture, or the bed tile in the first model's colour.
struct PlateThumb: View {
    let thumb: PlateThumbState
    let size: CGFloat

    var body: some View {
        if thumb.empty {
            // Empty plate: light tile with a dashed outline. Mirror: PlateThumb in Plates.kt.
            RoundedRectangle(cornerRadius: size / 4, style: .continuous)
                .fill(Theme.dynamic(0xF1F2F4, 0x2A2B30))
                .overlay(
                    RoundedRectangle(cornerRadius: size / 4 - 1, style: .continuous)
                        .inset(by: 1)
                        .stroke(Theme.dynamic(0xA3A8B0, 0x6B6D75), style: StrokeStyle(lineWidth: 1.5, dash: [3, 2.5]))
                )
                .frame(width: size, height: size)
        } else {
            picture
        }
    }

    private var picture: some View {
        ZStack {
            if let path = thumb.imagePath, let image = UIImage(contentsOfFile: path) {
                Image(uiImage: image).resizable().scaledToFill()
                    .id(thumb.imageVersion) // rewritten under the same path
            } else {
                let tile = Color(argb: thumb.color)
                LinearGradient(
                    stops: [
                        .init(color: Color(hex: 0x3A3D44), location: 0), .init(color: Color(hex: 0x3A3D44), location: 0.45),
                        .init(color: tile, location: 0.45), .init(color: tile, location: 0.75),
                        .init(color: Color(hex: 0x2C2E33), location: 0.75), .init(color: Color(hex: 0x2C2E33), location: 1),
                    ],
                    startPoint: .topLeading, endPoint: .bottomTrailing
                )
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: size / 4, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: size / 4, style: .continuous).stroke(Theme.hairline, lineWidth: 1))
    }
}

/// The dropdown pill that opens the plate menu: next to Back on the phone, first in the canvas' top row in the split view.
struct PlateDropdown: View {
    let state: EditorState
    let vm: EditorViewModel

    var body: some View {
        if let switcher = state.plateSwitcher {
            Button { vm.onPlateMenuClicked() } label: {
                HStack(spacing: 8) {
                    SwitcherThumb(switcher: switcher, size: 32)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(switcher.name).font(.system(size: 15, weight: .semibold)).lineLimit(1)
                        Text(switcher.subtitle).font(.system(size: 12)).foregroundStyle(Theme.secondary).lineLimit(1)
                    }
                    Image(systemName: "chevron.down").font(.system(size: 12, weight: .bold))
                }
                .padding(.leading, 6).padding(.trailing, 12)
                .frame(height: 44)
                .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .foregroundStyle(Theme.text)
            .floatingGlass(Capsule(), interactive: true)
            .disabled(!switcher.enabled)
            .animation(.smooth(duration: 0.3), value: switcher.name + switcher.subtitle) // width changes animate
            .accessibilityLabel(switcher.accessibilityLabel)
            // AC2a: split view = a popover whose arrow points at the pill.
            .popover(
                isPresented: Binding(get: { state.plateMenu?.popover == true }, set: { if !$0 { vm.onPlateMenuDismissed() } }),
                arrowEdge: .top
            ) {
                if let menu = state.plateMenu {
                    PlatePopoverView(state: state, menu: menu, vm: vm)
                        .presentationCompactAdaptation(.popover)
                }
            }
        }
    }
}

/// The dropdown's thumbnail; a locked current plate gets a small padlock badge at the bottom trailing corner. Mirror: SwitcherThumb in Plates.kt
private struct SwitcherThumb: View {
    let switcher: PlateSwitcherState
    let size: CGFloat

    var body: some View {
        PlateThumb(thumb: switcher.thumbnail, size: size)
            .overlay(alignment: .bottomTrailing) {
                if switcher.locked {
                    Image(systemName: "lock.fill")
                        .font(.system(size: 8, weight: .bold)).foregroundStyle(.white)
                        .frame(width: 14, height: 14)
                        .background(Color(hex: 0x3A3A3C), in: Circle())
                        .padding(1.5).background(Theme.row, in: Circle())
                        .offset(x: 4, y: 4)
                }
            }
    }
}

/// The plate sheet of the phone (AC2). Done = onPlateMenuDismissed. The delete alert sits on it so it shows over it.
private struct PlateMenuView: View {
    let state: EditorState
    let menu: PlateMenuState
    let vm: EditorViewModel

    var body: some View {
        NavigationStack {
            ScrollView {
                PlateMenuContent(menu: menu, vm: vm)
                    .padding(16)
            }
            .background(Theme.page)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    PlateMenuTitle(menu: menu)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(menu.doneLabel) { vm.onPlateMenuDismissed() }
                }
            }
        }
        .plateDialogs(state: state, vm: vm)
    }
}

/// AC2a: the split view's popover. The sheet's content and actions without Done (a tap outside closes it).
private struct PlatePopoverView: View {
    let state: EditorState
    let menu: PlateMenuState
    let vm: EditorViewModel

    var body: some View {
        FittingPopover(width: 360) {
            VStack(spacing: 12) {
                PlateMenuTitle(menu: menu)
                PlateMenuContent(menu: menu, vm: vm)
            }
        }
        .plateDialogs(state: state, vm: vm)
    }
}

private struct PlateMenuTitle: View {
    let menu: PlateMenuState

    var body: some View {
        VStack(spacing: 1) {
            Text(menu.title).font(.headline)
            Text(menu.header).font(.system(size: 12)).foregroundStyle(Theme.secondary).lineLimit(1)
        }
    }
}

/// Totals, plate rows, actions and footnote: the same in the sheet and in the popover.
private struct PlateMenuContent: View {
    let menu: PlateMenuState
    let vm: EditorViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let summary = menu.summary {
                Text(summary).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.text).padding(.horizontal, 4)
            }
            // The card's rounded clip cuts the current row's tint (a plain rectangle, edge to edge).
            list
                .background(Theme.row)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            // The actions are their own rounded group under the plates.
            actions
                .background(Theme.row)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            if let footnote = menu.footnote {
                Text(footnote).font(.system(size: 13)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.horizontal, 4)
            }
        }
    }

    private var list: some View {
        VStack(spacing: 0) {
            ForEach(menu.rows, id: \.id) { row in
                HStack(spacing: 0) {
                    Button { vm.onPlatePicked(plateId: row.id) } label: {
                        HStack(spacing: 12) {
                            // Sliced: green check badge on the thumbnail, neutral text.
                            PlateThumb(thumb: row.thumbnail, size: 36)
                                // Current plate: accent tile with a white check over the thumbnail, like the printer list.
                                .overlay {
                                    if row.current {
                                        RoundedRectangle(cornerRadius: 9, style: .continuous).fill(Theme.accentFill)
                                            .overlay(Image(systemName: "checkmark").font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.onAccent))
                                    }
                                }
                                .overlay(alignment: .bottomTrailing) {
                                    if row.statusTone == .success {
                                        Image(systemName: "checkmark")
                                            .font(.system(size: 8, weight: .heavy)).foregroundStyle(Theme.onAccent)
                                            .frame(width: 14, height: 14)
                                            .background(successGreen, in: Circle())
                                            .padding(1.5).background(Theme.row, in: Circle())
                                            .offset(x: 4, y: 4)
                                    }
                                }
                            VStack(alignment: .leading, spacing: 1) {
                                Text(row.name).font(.system(size: 16, weight: row.current ? .semibold : .medium)).lineLimit(1)
                                Text(row.status).font(.system(size: 13))
                                    .foregroundStyle(toneColor(row.statusTone == .success ? .neutral : row.statusTone)).lineLimit(1)
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(.leading, 12).padding(.trailing, 4).padding(.vertical, 6)
                        .frame(minHeight: 58)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    // AC29: open padlock = unlocked; closed + tinted background = locked.
                    Button { vm.onPlateLockToggled(plateId: row.id) } label: {
                        Image(systemName: row.locked ? "lock.fill" : "lock.open").font(.system(size: 15, weight: .medium))
                            .frame(width: 40, height: 40)
                            .background(row.locked ? Color(hex: 0x767680).opacity(0.14) : .clear, in: Circle())
                    }
                    .buttonStyle(.plain).foregroundStyle(row.locked ? Theme.text : Theme.secondary)
                    .accessibilityLabel(row.lockLabel)
                    Button { vm.onPlateSettingsClicked(plateId: row.id) } label: {
                        Image(systemName: "slider.horizontal.3").font(.system(size: 15, weight: .medium)).frame(width: 40, height: 40).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain).foregroundStyle(Theme.accent)
                    .accessibilityLabel(row.settingsLabel)
                    Button { vm.onPlateDeleteClicked(plateId: row.id) } label: {
                        Image(systemName: "trash").font(.system(size: 15, weight: .medium)).frame(width: 40, height: 40).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain).foregroundStyle(Theme.accent.opacity(row.deleteEnabled ? 1 : 0.3))
                    .disabled(!row.deleteEnabled)
                    .accessibilityLabel(row.deleteLabel)
                    .padding(.trailing, 6)
                }
                .background { Rectangle().fill(row.current ? currentRowTint : Color.clear) }
                if row.id != menu.rows.last?.id { Divider() }
            }
        }
    }

    private var actions: some View {
        VStack(spacing: 0) {
            if let overview = menu.overviewLabel {
                actionRow(icon: "list.bullet", label: overview, enabled: true) { vm.onPlatesOverviewClicked() }
                Divider()
            }
            actionRow(icon: "square.stack.3d.up", label: menu.arrangeLabel, enabled: menu.arrangeEnabled) { vm.onArrangeAllPlates() }
            Divider()
            actionRow(icon: "trash", label: menu.deleteEmptyLabel, enabled: menu.deleteEmptyEnabled) { vm.onDeleteEmptyPlatesClicked() }
            Divider()
            actionRow(icon: "plus", label: menu.addLabel, enabled: true) { vm.onAddPlateClicked() }
        }
    }

    /// An action under the plate list: accent icon in a tint circle + accent text. Mirror: PlateActionRow in Plates.kt
    private func actionRow(icon: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon).font(.system(size: 13, weight: .bold))
                    .frame(width: 28, height: 28)
                    .background(Theme.accent.opacity(0.12), in: Circle())
                Text(label).font(.system(size: 16, weight: .medium))
                Spacer(minLength: 0)
            }
            .foregroundStyle(Theme.accent)
            .padding(.horizontal, 14)
            .frame(minHeight: 50)
            .contentShape(Rectangle())
            .opacity(enabled ? 1 : 0.38)
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }
}

/// Which plate sheet is up (the split view's plate menu is a popover, not one of these). One `.sheet(item:)` for both, so going from the plate sheet to the overview swaps them cleanly.
private enum PlateSheet: String, Identifiable {
    case menu, overview
    var id: String { rawValue }
}

extension View {
    /// The plate sheet (AC2) and the overview (AC28).
    func plateAlerts(state: EditorState, vm: EditorViewModel) -> some View {
        self.sheet(
            item: Binding<PlateSheet?>(
                get: { state.plateMenu?.popover == false ? .menu : state.platesOverview != nil ? .overview : nil },
                set: { if $0 == nil { if state.plateMenu?.popover == false { vm.onPlateMenuDismissed() } else if state.platesOverview != nil { vm.onPlatesOverviewDismissed() } } }
            )
        ) { sheet in
            switch sheet {
            case .menu:
                if let menu = state.plateMenu {
                    PlateMenuView(state: state, menu: menu, vm: vm)
                        .presentationDetents([.medium, .large])
                        .presentationDragIndicator(.visible)
                }
            case .overview:
                if let overview = state.platesOverview {
                    PlatesOverviewSheet(overview: overview, vm: vm)
                        .presentationDetents([.medium, .large])
                        .presentationDragIndicator(.visible)
                }
            }
        }
    }

    /// Delete confirmation (AC7). The text lives in Kotlin. On the plate sheet.
    fileprivate func plateDialogs(state: EditorState, vm: EditorViewModel) -> some View {
        self
            .alert(
                state.plateDelete?.title ?? "",
                isPresented: Binding(get: { state.plateDelete != nil }, set: { if !$0 { vm.onPlateDeleteDismissed() } }),
                presenting: state.plateDelete,
                actions: { d in
                    Button(d.deleteLabel, role: .destructive) { vm.onPlateDeleteConfirmed() }
                    Button(d.cancelLabel, role: .cancel) { vm.onPlateDeleteDismissed() }
                },
                message: { d in Text(d.message) }
            )
    }
}

/// Multi-plate AC9: the Slice button with an arrow part for two or more plates. The main part slices the current plate,
/// the arrow opens the slice menu (a popover driven by `button.menu`). `fullWidth`: tablet sidebar.
/// Mirror: SplitSliceButton in composeApp/.../ui/editor/Plates.kt
struct SplitSliceButton: View {
    let button: ButtonState
    let vm: EditorViewModel
    let fullWidth: Bool

    var body: some View {
        HStack(spacing: 0) {
            Button { vm.onSliceClicked() } label: {
                Text(button.label)
                    .font(.system(size: 17, weight: .semibold))
                    .padding(.leading, 28).padding(.trailing, 22)
                    .frame(maxWidth: fullWidth ? .infinity : nil)
                    .frame(height: 52)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Rectangle().fill(Color.white.opacity(0.4)).frame(width: 1, height: 28)
            Button { vm.onSliceMenuClicked() } label: {
                Image(systemName: "chevron.up")
                    .font(.system(size: 14, weight: .heavy))
                    .frame(width: 48, height: 52)
                    .background(button.menu != nil ? Color.black.opacity(0.15) : .clear)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(button.moreLabel)
            .popover(
                isPresented: Binding(get: { button.menu != nil }, set: { if !$0 { vm.onSliceMenuDismissed() } }),
                arrowEdge: .bottom
            ) {
                if let menu = button.menu {
                    SliceMenuView(menu: menu, vm: vm).presentationCompactAdaptation(.popover)
                }
            }
        }
        .foregroundStyle(Theme.onAccent)
        .frame(maxWidth: fullWidth ? .infinity : nil)
        .background(Theme.accentFill.opacity(button.enabled ? 1 : 0.4), in: .capsule)
        .clipShape(Capsule())
        .accentGlow(button.enabled)
        .disabled(!button.enabled)
    }
}

private struct SliceMenuView: View {
    let menu: SliceMenuState
    let vm: EditorViewModel

    var body: some View {
        VStack(spacing: 0) {
            item(icon: "square.3.layers.3d.down.right", title: menu.thisLabel, subtitle: menu.thisSubtitle) { vm.onSliceClicked() }
            Divider()
            item(icon: "square.stack.3d.up", title: menu.allLabel, subtitle: menu.allSubtitle) { vm.onSliceAllClicked() }
        }
        .frame(width: 300)
    }

    private func item(icon: String, title: String, subtitle: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon).font(.system(size: 17)).frame(width: 22)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.system(size: 16))
                    Text(subtitle).font(.system(size: 12)).foregroundStyle(Theme.secondary).multilineTextAlignment(.leading)
                }
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 14).padding(.vertical, 8)
            .frame(minHeight: 56)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .foregroundStyle(Theme.text)
    }
}

/// Rows of the Slice all card (AC11): thumbnail 22, name, status in its tone.
struct SliceAllRowsView: View {
    let rows: [SliceAllRowState]

    var body: some View {
        VStack(spacing: 6) {
            ForEach(Array(rows.enumerated()), id: \.offset) { _, row in
                HStack(spacing: 10) {
                    PlateThumb(thumb: row.thumbnail, size: 22)
                    Text(row.name).font(.system(size: 14)).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                    Text(row.status).font(.system(size: 13, weight: .semibold)).foregroundStyle(toneColor(row.tone)).lineLimit(1)
                }
            }
        }
    }
}

/// AC27: "All plates · 4h 05m ›" under the result card's subtitle. Mirror: AllPlatesLink in Plates.kt
struct AllPlatesLinkView: View {
    let text: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 4) {
                Text(text).font(.system(size: 14, weight: .semibold))
                Image(systemName: "chevron.right").font(.system(size: 10, weight: .bold))
            }
            .foregroundStyle(Theme.accent)
            .frame(minHeight: 28)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// AC28: the "All plates" sheet: stat tiles, FILAMENT table, PLATES list. Done in the NavigationStack toolbar.
/// Mirror: PlatesOverviewSheet in Plates.kt
struct PlatesOverviewSheet: View {
    let overview: PlatesOverviewState
    let vm: EditorViewModel

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 8) {
                        ForEach(Array(overview.stats.enumerated()), id: \.offset) { _, stat in
                            VStack(alignment: .leading, spacing: 1) {
                                Text(stat.value).font(.system(size: 17, weight: .bold)).monospacedDigit().lineLimit(1)
                                Text(stat.caption).font(.system(size: 12)).foregroundStyle(Theme.secondary).lineLimit(1)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 14).padding(.vertical, 12)
                            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        }
                    }
                    header(overview.filamentHeader)
                    VStack(spacing: 0) {
                        HStack(spacing: 8) {
                            ForEach([overview.modelLabel, overview.supportLabel, overview.totalLabel], id: \.self) {
                                Text($0).font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.secondary).frame(maxWidth: .infinity, alignment: .leading)
                            }
                        }
                        .padding(.horizontal, 14).padding(.vertical, 8)
                        ForEach(Array(overview.filamentRows.enumerated()), id: \.offset) { _, row in
                            Divider()
                            VStack(alignment: .leading, spacing: 6) {
                                HStack(spacing: 8) {
                                    RoundedRectangle(cornerRadius: 4).fill(Color(argb: row.color)).frame(width: 14, height: 14)
                                    Text(row.name).font(.system(size: 14, weight: .semibold)).lineLimit(1)
                                }
                                HStack(spacing: 8) {
                                    cell(row.modelGrams, row.modelLength, bold: false)
                                    cell(row.supportGrams, row.supportLength, bold: false)
                                    cell(row.totalGrams, row.totalLength, bold: true)
                                }
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 14).padding(.vertical, 10)
                        }
                    }
                    .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    header(overview.platesHeader)
                    VStack(spacing: 0) {
                        ForEach(Array(overview.plateRows.enumerated()), id: \.offset) { index, row in
                            if index > 0 { Divider().padding(.leading, 60) }
                            Button { vm.onPlatePicked(plateId: row.id) } label: {
                                HStack(spacing: 12) {
                                    PlateThumb(thumb: row.thumbnail, size: 34)
                                        .overlay(alignment: .bottomTrailing) {
                                            if row.sliced {
                                                Image(systemName: "checkmark")
                                                    .font(.system(size: 8, weight: .heavy)).foregroundStyle(.white)
                                                    .frame(width: 14, height: 14)
                                                    .background(successGreen, in: Circle())
                                                    .padding(1.5).background(Theme.row, in: Circle())
                                                    .offset(x: 4, y: 4)
                                            }
                                        }
                                    VStack(alignment: .leading, spacing: 1) {
                                        Text(row.name).font(.system(size: 15, weight: .medium)).lineLimit(1)
                                        Text(row.sub).font(.system(size: 12)).foregroundStyle(Theme.secondary).lineLimit(1)
                                    }
                                    Spacer(minLength: 8)
                                    Text(row.time).font(.system(size: 15, weight: .semibold)).monospacedDigit()
                                    Image(systemName: "chevron.right").font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.disabledText)
                                }
                                .foregroundStyle(Theme.text)
                                .padding(.horizontal, 12).padding(.vertical, 8)
                                .frame(minHeight: 56)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .padding(.horizontal, 16).padding(.top, 4).padding(.bottom, 12)
            }
            .background(Theme.page)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    VStack(spacing: 0) {
                        Text(overview.title).font(.system(size: 17, weight: .semibold))
                        Text(overview.subtitle).font(.system(size: 12)).foregroundStyle(Theme.secondary)
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button(overview.doneLabel) { vm.onPlatesOverviewDismissed() }.fontWeight(.semibold)
                }
            }
        }
    }

    private func header(_ text: String) -> some View {
        Text(text).font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.secondary).padding(.leading, 4).padding(.top, 4)
    }

    private func cell(_ grams: String, _ length: String, bold: Bool) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(grams).font(.system(size: 14, weight: bold ? .bold : .regular)).monospacedDigit()
            Text(length).font(.system(size: 12)).foregroundStyle(Theme.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
