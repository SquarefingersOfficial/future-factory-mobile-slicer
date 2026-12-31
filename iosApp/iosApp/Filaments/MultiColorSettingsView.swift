import SwiftUI
import Shared

private let cellWidth: CGFloat = 56
private let cellHeight: CGFloat = 44
private let headerWidth: CGFloat = 64
private let matrixMaxHeight: CGFloat = 520

/// Content of the "Multi color settings" tab (multi-color spec AC46 to AC52): the prime tower controls (same as the canvas panel) and the
/// flushing volumes (Orca's dialog). Stateless; shown in the tinted panel instead of the filament list.
/// Mirror: composeApp/.../ui/filaments/MultiColorSettings.kt
struct MultiColorSettingsView: View {
    let settings: MultiColorSettingsState
    let viewModel: FilamentsViewModel

    var body: some View {
        VStack(spacing: 0) {
            if let tower = settings.tower {
                towerCard(tower, first: true)
            }
            if let flush = settings.flush {
                FlushCardView(section: flush, first: settings.tower == nil, viewModel: viewModel)
            }
        }
    }

    private func towerCard(_ section: TowerSection, first: Bool) -> some View {
        let state = section.panel
        return VStack(spacing: 0) {
            SheetSectionHeader(title: section.sectionTitle, first: first)
            VStack(spacing: 0) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(state.title).font(.system(size: 15)).foregroundStyle(Theme.text)
                        Text(state.subtitle).font(.system(size: 12)).foregroundStyle(state.error ? Theme.destructive : Theme.secondary).lineLimit(1).contentTransition(.opacity)
                    }
                    Spacer()
                    Toggle(state.title, isOn: Binding(get: { state.on }, set: { _ in viewModel.onSettingsTowerSwitchToggled() }))
                        .labelsHidden()
                        .tint(Theme.accentFill)
                }
                .padding(.horizontal, 14).padding(.vertical, 8)
                divider
                TowerWallRow(state: state, onSelected: { viewModel.onSettingsTowerWallTypeSelected(id: $0) })
                if state.widthShown {
                    VStack(spacing: 0) {
                        divider
                        SettingsStepper(title: state.widthTitle, value: state.widthValue, minus: state.narrowerA11y, plus: state.widerA11y,
                                        canMinus: state.canNarrower, canPlus: state.canWider,
                                        onMinus: { viewModel.onSettingsTowerWidthStepped(direction: -1) }, onPlus: { viewModel.onSettingsTowerWidthStepped(direction: 1) })
                    }
                    .transition(.move(edge: .top).combined(with: .opacity))
                }
                divider
                SettingsStepper(title: state.brimTitle, value: state.brimValue, minus: state.smallerA11y, plus: state.biggerA11y,
                                canMinus: state.canSmaller, canPlus: state.canBigger,
                                onMinus: { viewModel.onSettingsTowerBrimStepped(direction: -1) }, onPlus: { viewModel.onSettingsTowerBrimStepped(direction: 1) })
                divider
                Button { viewModel.onSettingsTowerAllSettingsClicked() } label: {
                    HStack(spacing: 4) {
                        Text(state.allSettingsLabel).font(.system(size: 15, weight: .semibold))
                        Image(systemName: "chevron.right").font(.system(size: 12, weight: .bold))
                    }
                    .foregroundStyle(Theme.accent)
                    .padding(.horizontal, 14).frame(height: 44)
                    .frame(maxWidth: .infinity, alignment: .trailing)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .animation(.snappy(duration: 0.25), value: state.widthShown)
        .animation(.snappy(duration: 0.25), value: state.error)
        .animation(.snappy(duration: 0.25), value: state.wallValue)
    }

    private var divider: some View {
        Theme.separator.frame(height: 0.5).padding(.leading, 14)
    }
}

private struct SettingsStepper: View {
    let title: String
    let value: String
    let minus: String
    let plus: String
    let canMinus: Bool
    let canPlus: Bool
    let onMinus: () -> Void
    let onPlus: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Text(title).font(.system(size: 15)).foregroundStyle(Theme.text)
            Spacer()
            round("minus", label: minus, enabled: canMinus, action: onMinus)
            Text(value).font(.system(size: 15, weight: .semibold).monospacedDigit()).foregroundStyle(Theme.text).contentTransition(.numericText())
                .frame(minWidth: 56)
            round("plus", label: plus, enabled: canPlus, action: onPlus)
        }
        .padding(.horizontal, 14).padding(.vertical, 6)
    }

    private func round(_ icon: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Theme.text.opacity(enabled ? 1 : 0.35))
                .frame(width: 40, height: 40)
                .background(Theme.fill, in: Circle())
        }
        .disabled(!enabled)
        .accessibilityLabel(label)
    }
}

private struct FlushCardView: View {
    let section: FlushSection
    let first: Bool
    let viewModel: FilamentsViewModel

    var body: some View {
        VStack(spacing: 0) {
            SheetSectionHeader(title: section.sectionTitle, first: first)
            VStack(spacing: 0) {
                HStack {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(section.autoLabel).font(.system(size: 15)).foregroundStyle(Theme.text)
                        Text(section.autoHint).font(.system(size: 12)).foregroundStyle(Theme.secondary).fixedSize(horizontal: false, vertical: true)
                    }
                    Spacer(minLength: 12)
                    Toggle(section.autoLabel, isOn: Binding(get: { section.isAuto }, set: { viewModel.onFlushAutoChanged(on: $0) }))
                        .labelsHidden()
                        .tint(Theme.accentFill)
                }
                .padding(.horizontal, 14).padding(.vertical, 8)
                divider
                SettingsStepper(title: section.multiplierTitle, value: section.multiplierValue, minus: section.lowerA11y, plus: section.higherA11y,
                                canMinus: section.canLower, canPlus: section.canHigher,
                                onMinus: { viewModel.onFlushMultiplierStepped(direction: -1) }, onPlus: { viewModel.onFlushMultiplierStepped(direction: 1) })
                if let row = section.tableRow {
                    divider
                    Button { viewModel.onFlushTableClicked() } label: {
                        HStack(spacing: 6) {
                            Text(row.title).font(.system(size: 15)).foregroundStyle(Theme.text)
                            Spacer()
                            Text(row.value).font(.system(size: 15)).foregroundStyle(Theme.secondary)
                            Image(systemName: "chevron.right").font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.secondary)
                        }
                        .padding(.horizontal, 14).frame(minHeight: 48)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(row.a11y)
                }
            }
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
        .sheet(isPresented: Binding(get: { section.sheet != nil }, set: { if !$0 { viewModel.onFlushTableDismissed() } })) {
            if let sheet = section.sheet {
                FlushSheetView(sheet: sheet, viewModel: viewModel)
            }
        }
    }

    private var divider: some View {
        Theme.separator.frame(height: 0.5).padding(.leading, 14)
    }
}

/// The "Flushing volumes" sheet: nozzle selector, note and the matrix; Done (and Reset to auto) in the toolbar.
private struct FlushSheetView: View {
    let sheet: FlushSheetState
    let viewModel: FilamentsViewModel

    /// Scroll offset of the matrix body; the row and column headers follow it (sticky headers in both directions).
    @State private var offset: CGPoint = .zero

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                if !sheet.nozzles.isEmpty {
                    HStack(spacing: 8) {
                        ForEach(sheet.nozzles, id: \.index) { nozzle in
                            Text(nozzle.label).font(.system(size: 14, weight: .semibold))
                                .foregroundStyle(nozzle.selected ? Theme.onAccent : Theme.text)
                                .padding(.horizontal, 14).padding(.vertical, 8)
                                .background(nozzle.selected ? Theme.accentFill : Theme.fill, in: Capsule())
                                .contentShape(Capsule())
                                .onTapGesture { viewModel.onFlushNozzlePicked(index: nozzle.index) }
                                .accessibilityAddTraits(.isButton)
                        }
                        Spacer()
                    }
                    .padding(.horizontal, 16).padding(.top, 8)
                }
                Text(sheet.unitNote).font(.system(size: 12)).foregroundStyle(Theme.secondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 16).padding(.vertical, 10)
                VStack(spacing: 0) {
                    if sheet.loading {
                        Text(sheet.loadingText).font(.system(size: 14)).foregroundStyle(Theme.secondary)
                            .frame(maxWidth: .infinity, alignment: .leading).padding(14)
                    } else {
                        matrix
                    }
                }
                .background(Theme.row, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                .padding(.horizontal, 16)
                Spacer(minLength: 0)
            }
            .background(Theme.background.ignoresSafeArea())
            .navigationTitle(sheet.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .bottomBar) {
                    Button(sheet.resetLabel) { viewModel.onFlushResetClicked() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(sheet.doneLabel, role: .confirm) { viewModel.onFlushTableDismissed() }.buttonStyle(.glassProminent).tint(Theme.accentFill).foregroundStyle(Theme.onAccent)
                }
            }
        }
        .tint(Theme.accent)
        .presentationDetents([.large])
        .alert(sheet.edit?.title ?? "", isPresented: Binding(get: { sheet.edit != nil }, set: { if !$0 { viewModel.onFlushEditCancelled() } })) {
            TextField(sheet.edit?.range ?? "", text: Binding(get: { sheet.edit?.text ?? "" }, set: { viewModel.onFlushEditChanged(text: $0) }))
                .keyboardType(.numberPad)
            Button(sheet.edit?.cancelLabel ?? "", role: .cancel) { viewModel.onFlushEditCancelled() }
            Button(sheet.edit?.saveLabel ?? "") { viewModel.onFlushEditSaved() }
        } message: {
            Text(sheet.edit?.range ?? "")
        }
    }

    private var matrix: some View {
        let n = sheet.slots.count
        let bodyHeight = min(cellHeight * CGFloat(n), matrixMaxHeight)
        return VStack(spacing: 0) {
            HStack(spacing: 0) {
                Text(sheet.corner).font(.system(size: 11)).foregroundStyle(Theme.secondary).lineLimit(1)
                    .frame(width: headerWidth, height: cellHeight)
                // The width comes from the available space (the clear base); the headers overflow it, are shifted by the body's scroll offset and clipped.
                Color.clear.frame(maxWidth: .infinity).frame(height: cellHeight)
                    .overlay(alignment: .leading) {
                        HStack(spacing: 0) {
                            ForEach(Array(sheet.slots.enumerated()), id: \.offset) { _, slot in
                                header(slot).frame(width: cellWidth, height: cellHeight)
                            }
                        }
                        .fixedSize()
                        .offset(x: -offset.x)
                    }
                    .clipped()
            }
            Theme.separator.frame(height: 0.5)
            HStack(spacing: 0) {
                VStack(spacing: 0) {
                    ForEach(Array(sheet.slots.enumerated()), id: \.offset) { _, slot in
                        header(slot).frame(width: headerWidth, height: cellHeight)
                    }
                }
                .offset(y: -offset.y)
                .frame(width: headerWidth, height: bodyHeight, alignment: .top)
                .clipped()
                ScrollView([.horizontal, .vertical]) {
                    VStack(spacing: 0) {
                        ForEach(Array(sheet.rows.enumerated()), id: \.offset) { from, row in
                            HStack(spacing: 0) {
                                ForEach(Array(row.cells.enumerated()), id: \.offset) { to, cell in
                                    cellView(cell, from: from, to: to)
                                }
                            }
                        }
                    }
                }
                .scrollIndicators(.hidden)
                .onScrollGeometryChange(for: CGPoint.self, of: { $0.contentOffset }) { _, new in offset = new }
                .frame(height: bodyHeight)
            }
        }
        .padding(.horizontal, 10).padding(.bottom, 12)
    }

    private func header(_ slot: FlushHeader) -> some View {
        ZStack {
            Circle().fill(Color.slot(slot.color)).frame(width: 28, height: 28)
            Circle().strokeBorder(Theme.hairlineStrong, lineWidth: 1).frame(width: 28, height: 28)
            Text(slot.number).font(.system(size: 12, weight: .bold))
                .foregroundStyle(FilamentsStateKt.isLightArgb(argb: slot.color) ? Color.black.opacity(0.8) : Color.white)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(slot.a11y)
    }

    @ViewBuilder
    private func cellView(_ cell: FlushCell, from: Int, to: Int) -> some View {
        let content = Text(cell.text)
            .font(.system(size: 15, weight: cell.edited ? .bold : .regular))
            .foregroundStyle(cell.edited ? Theme.accent : (cell.diagonal ? Theme.secondary : Theme.text))
            .frame(width: cellWidth, height: cellHeight)
            .background(cell.diagonal ? Theme.fill : Color.clear)
            .overlay { Rectangle().strokeBorder(Theme.hairlineStrong, lineWidth: 0.5) }
        if cell.diagonal {
            content
        } else {
            content
                .contentShape(Rectangle())
                .onTapGesture { viewModel.onFlushCellTapped(from: Int32(from), to: Int32(to)) }
                .accessibilityLabel(cell.a11y)
                .accessibilityAddTraits(.isButton)
        }
    }
}
