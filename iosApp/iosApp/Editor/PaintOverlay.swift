import SwiftUI
import Shared

/// Paint workspace (painting AC4 to AC10): custom overlay buttons like Lay on face (not a toolbar),
/// hint chip or support-off banner, floating Undo / Clear column and the tools panel (phone: bottom card, tablet: left sidebar)
/// over the canvas, which keeps every touch outside these controls. Edge swipe from the left = Cancel (AC19).
/// Renders `PaintState` 1:1. Mirror: PaintOverlay in PaintOverlay.kt
struct PaintOverlay: View {
    let state: PaintState
    let layout: WindowLayout
    /// tablet-layout AC25: the panel is as wide as the sidebar.
    let sidebar: SidebarWidthState
    let vm: EditorViewModel

    private var tablet: Bool { layout == WindowLayout.expanded }

    var body: some View {
        ZStack {
            if tablet {
                HStack(spacing: 0) {
                    panel
                        .frame(width: CGFloat(sidebar.width))
                        .padding(.leading, WindowLayoutConstants.sidebarInset)
                        .padding(.vertical, 8)
                    Spacer(minLength: 0)
                }
            }
            VStack(spacing: 0) {
                if !tablet { topBar }
                VStack(spacing: 12) {
                    if !state.preparing {
                        if let warning = state.warning {
                            warningBanner(warning)
                        } else if let hint = state.hint {
                            hintChip(hint)
                        }
                    }
                    if !state.preparing {
                        HStack {
                            Spacer(minLength: 0)
                            floatingColumn
                        }
                    }
                }
                .padding(.top, tablet ? 12 : 8)
                .padding(.horizontal, 16)
                .padding(.leading, tablet ? CGFloat(sidebar.footprint) - 16 : 0)
                Spacer(minLength: 0)
            }
            if !tablet {
                VStack {
                    Spacer()
                    panel
                        .tabletBarWidth()
                        .frame(maxWidth: .infinity)
                        .padding(.horizontal, 12)
                }
            }
            // Edge swipe = Cancel; a thin strip so the canvas keeps the rest.
            HStack {
                Color.clear.frame(width: 18).contentShape(Rectangle())
                    .gesture(DragGesture(minimumDistance: 20).onEnded { if $0.translation.width > 60 { vm.onPaintCancel() } })
                Spacer()
            }
        }
        .sheet(isPresented: Binding(get: { state.addSlotSheet != nil }, set: { if !$0 && state.addSlotSheet != nil { vm.onPaintAddSlotDismissed() } })) {
            if let sheet = state.addSlotSheet {
                PaintAddSlotSheet(sheet: sheet, vm: vm)
                    .presentationDetents([.height(520), .large])
                    .presentationDragIndicator(.visible)
            }
        }
    }

    // MARK: Top bar

    private var topBar: some View {
        titleRow
            .padding(.horizontal, 16)
    }

    private var titleRow: some View {
        ZStack {
            VStack(spacing: 0) {
                Text(state.title).font(.system(.body, weight: .bold)).lineLimit(1)
                Text(state.subtitle).font(.system(.caption)).foregroundStyle(Theme.secondary).lineLimit(1).truncationMode(.middle)
            }
            .padding(.horizontal, tablet ? 84 : 96)
            HStack {
                Button { vm.onPaintCancel() } label: {
                    Text(state.cancelLabel).font(.system(.subheadline, weight: .semibold)).padding(.horizontal, 16).frame(minHeight: 44)
                }
                .lightGlass(Capsule(), interactive: true, steady: true)
                Spacer()
                Button { vm.onPaintDone() } label: {
                    Text(state.doneLabel).font(.system(.subheadline, weight: .semibold))
                        .foregroundStyle(Theme.onAccent)
                        .padding(.horizontal, 18).frame(minHeight: 44)
                        .background(Theme.accentFill, in: Capsule())
                }
                .buttonStyle(.plain)
                .accentGlow(state.doneEnabled)
                .disabled(!state.doneEnabled)
                .opacity(state.doneEnabled ? 1 : 0.5)
            }
        }
    }

    // MARK: Hint and warning

    private func hintChip(_ text: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "hand.draw").font(.system(size: 14)).foregroundStyle(Theme.accent)
            Text(text).font(.system(.footnote, weight: .medium))
        }
        .padding(.horizontal, 14).padding(.vertical, 8)
        .lightGlass(Capsule(), steady: true)
    }

    /// AC26: the amber banner; its button opens the choice (confirmation dialog, popover on iPad).
    private func warningBanner(_ warning: PaintWarningState) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "exclamationmark.triangle").font(.system(size: 16, weight: .semibold))
            Text(warning.text).font(.system(size: 13)).fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
            Button { vm.onPaintEnableSupportClicked() } label: {
                Text(warning.actionLabel).font(.system(size: 13, weight: .bold)).foregroundStyle(Theme.accent)
                    .padding(.horizontal, 12).frame(minHeight: 40)
                    .background(Theme.row, in: Capsule())
            }
            .buttonStyle(.plain)
            .enableSupportDialog(choice: state.enableSupportChoice, vm: vm)
        }
        .foregroundStyle(Theme.warningInk(0x7A4E00))
        .padding(.leading, 14).padding(.trailing, 8).padding(.vertical, 10)
        .frame(maxWidth: tablet ? 520 : .infinity)
        .background(Theme.warningFill(0xFFF4D6), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .shadow(color: .black.opacity(0.08), radius: 7, y: 4)
    }

    // MARK: Floating column

    private var floatingColumn: some View {
        VStack(alignment: .trailing, spacing: 10) {
            Button { vm.onPaintUndo() } label: {
                Image(systemName: "arrow.uturn.backward").font(.system(size: 18, weight: .medium)).frame(width: 44, height: 44)
            }
            .lightGlass(Circle(), interactive: true, steady: true)
            .disabled(!state.undoEnabled)
            .opacity(state.undoEnabled ? 1 : 0.4)
            .accessibilityLabel(state.undoAccessibilityLabel)
            Button { vm.onPaintClear() } label: {
                Image(systemName: "trash").font(.system(size: 18, weight: .medium)).foregroundStyle(Theme.accent).frame(width: 44, height: 44)
            }
            .lightGlass(Circle(), interactive: true, steady: true)
            .disabled(!state.clearEnabled)
            .opacity(state.clearEnabled ? 1 : 0.4)
            .accessibilityLabel(state.clearAccessibilityLabel)
            if let toggle = state.fingerToggle {
                Toggle(isOn: Binding(get: { toggle.on }, set: { vm.onPaintFingerToggled(on: $0) })) {
                    Text(toggle.label).font(.system(.footnote, weight: .medium))
                }
                .tint(Theme.accentFill)
                .fixedSize()
                .padding(.leading, 14).padding(.trailing, 8).padding(.vertical, 6)
                .lightGlass(Capsule(), steady: true)
            }
        }
        .foregroundStyle(Theme.text)
    }

    // MARK: Panel

    private var panel: some View {
        VStack(spacing: 14) {
            if tablet { titleRow.padding(.bottom, 2) }
            if state.preparing {
                HStack(spacing: 12) {
                    ProgressView()
                    Text(state.preparingText).font(.system(.callout, weight: .medium))
                }
                .frame(maxWidth: .infinity, minHeight: 110)
            } else {
                controls
                if tablet { legend }
            }
            if tablet { Spacer(minLength: 0) }
        }
        .padding(16)
        .frame(maxHeight: tablet ? .infinity : nil, alignment: .top)
        .cardGlass(RoundedRectangle(cornerRadius: 30, style: .continuous))
    }

    private var controls: some View {
        VStack(spacing: 14) {
            // AC8: Supports | Seam, the native segmented control (what to paint).
            Picker(
                "",
                selection: Binding(
                    get: { state.modes.first(where: { $0.selected })?.id ?? PaintMode.supports },
                    set: { vm.onPaintModeSelected(mode: $0) }
                )
            ) {
                ForEach(state.modes, id: \.id) { mode in
                    Text(mode.label).tag(mode.id)
                }
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            if let slotRow = state.slotRow {
                PaintSlotRowView(row: slotRow, vm: vm)
            } else {
            HStack(spacing: 6) {
                ForEach(state.brushes, id: \.id) { brush in
                    Button { vm.onPaintBrushSelected(brush: brush.id) } label: {
                        VStack(spacing: 6) {
                            PaintSwatchView(swatch: brush.swatch, size: 22)
                            Text(brush.label).font(.system(.caption, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.8)
                        }
                        .foregroundStyle(Theme.text)
                        .frame(maxWidth: .infinity, minHeight: 64)
                        .background(Theme.row, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .overlay(RoundedRectangle(cornerRadius: 14, style: .continuous).stroke(Theme.accent, lineWidth: brush.selected ? 2 : 0))
                        .shadow(color: .black.opacity(0.08), radius: 1.5, y: 1)
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(brush.selected ? .isSelected : [])
                }
            }
            }
            HStack(spacing: 10) {
                // AC35: icon-only Brush | Fill, the native segmented control.
                Picker(
                    "",
                    selection: Binding(
                        get: { state.tools.first(where: { $0.selected })?.id ?? PaintTool.brush },
                        set: { vm.onPaintToolSelected(tool: $0) }
                    )
                ) {
                    ForEach(state.tools, id: \.id) { tool in
                        Image(systemName: tool.id == PaintTool.fill ? "drop.fill" : "paintbrush.pointed")
                            .accessibilityLabel(tool.label)
                            .tag(tool.id)
                    }
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .frame(width: 96)
                VStack(alignment: .leading, spacing: 0) {
                    Text(state.sliderLabel).font(.system(size: 12, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.8)
                    if state.fillSelected {
                        Slider(
                            value: Binding(get: { Double(state.fillAngleDeg) }, set: { vm.onPaintFillAngleChanged(deg: Int32($0.rounded())) }),
                            in: Double(state.fillAngleMinDeg)...Double(state.fillAngleMaxDeg),
                            step: 1
                        )
                        .tint(Theme.accent)
                        .accessibilityLabel(state.sliderLabel)
                        .id("angleSlider") // own view: a reused slider reports its old value for the new range
                    } else {
                        Slider(
                            value: Binding(get: { Double(state.sizeMm) }, set: { vm.onPaintSizeChanged(mm: Int32($0.rounded())) }),
                            in: Double(state.sizeMinMm)...Double(state.sizeMaxMm),
                            step: 1
                        )
                        .tint(Theme.accent)
                        .accessibilityLabel(state.sliderLabel)
                        .id("sizeSlider")
                    }
                }
                Text(state.fillSelected ? state.fillAngleLabel : state.sizeLabel)
                    .font(.system(.footnote, weight: .semibold)).monospacedDigit().frame(width: 48, alignment: .trailing)
            }
            .frame(minHeight: 44)
            .padding(.horizontal, 6)
        }
    }

    /// AC10: "ON THIS MODEL" rows and the note (tablet sidebar).
    private var legend: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(state.legendTitle).font(.system(.caption, weight: .semibold)).tracking(0.5).foregroundStyle(Theme.secondary)
                .padding(.leading, 4).padding(.top, 6)
            VStack(spacing: 0) {
                ForEach(Array(state.legend.enumerated()), id: \.offset) { index, row in
                    HStack(spacing: 10) {
                        if let color = row.color {
                            Circle().fill(Color(argb: color.int64Value)).frame(width: 18, height: 18)
                                .overlay(Circle().strokeBorder(Theme.hairline, lineWidth: 1))
                        } else {
                            PaintSwatchView(swatch: row.swatch, size: 18)
                        }
                        Text(row.label).font(.system(.subheadline))
                        Spacer(minLength: 0)
                        Text(row.value).font(.system(.footnote)).foregroundStyle(Theme.secondary)
                    }
                    .padding(.horizontal, 12).frame(minHeight: 44)
                    .opacity(row.dimmed ? 0.45 : 1)
                    if index < state.legend.count - 1 { Divider() }
                }
            }
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .foregroundStyle(Theme.text)
    }
}

/// A brush / legend swatch: Add #16A34A, Block #7C3AED hatched, Seam #0891B2, NoSeam #DB2777 hatched, Erase checker (AC8).
struct PaintSwatchView: View {
    let swatch: PaintSwatch
    let size: CGFloat

    var body: some View {
        Canvas { context, canvasSize in
            let w = canvasSize.width, h = canvasSize.height
            func hatched(_ color: Color, reverse: Bool) {
                context.fill(Path(CGRect(x: 0, y: 0, width: w, height: h)), with: .color(color.opacity(0.5)))
                let step: CGFloat = 6, band: CGFloat = 3
                var x = -h
                while x < w + h {
                    var p = Path()
                    if reverse {
                        p.move(to: CGPoint(x: x, y: 0)); p.addLine(to: CGPoint(x: x + band, y: 0))
                        p.addLine(to: CGPoint(x: x + band + h, y: h)); p.addLine(to: CGPoint(x: x + h, y: h))
                    } else {
                        p.move(to: CGPoint(x: x, y: h)); p.addLine(to: CGPoint(x: x + band, y: h))
                        p.addLine(to: CGPoint(x: x + band + h, y: 0)); p.addLine(to: CGPoint(x: x + h, y: 0))
                    }
                    p.closeSubpath()
                    context.fill(p, with: .color(color))
                    x += step
                }
            }
            switch swatch {
            case .add: context.fill(Path(CGRect(x: 0, y: 0, width: w, height: h)), with: .color(Color(hex: 0x16A34A)))
            case .seam: context.fill(Path(CGRect(x: 0, y: 0, width: w, height: h)), with: .color(Color(hex: 0x0891B2)))
            case .block: hatched(Color(hex: 0x7C3AED), reverse: false)
            case .noseam: hatched(Color(hex: 0xDB2777), reverse: true)
            default:
                context.fill(Path(CGRect(x: 0, y: 0, width: w, height: h)), with: .color(.white))
                let cell = w / 3
                for i in 0..<3 { for j in 0..<3 where (i + j) % 2 == 0 {
                    context.fill(Path(CGRect(x: CGFloat(i) * cell, y: CGFloat(j) * cell, width: cell, height: cell)), with: .color(Color(hex: 0xE5E5EA)))
                } }
            }
        }
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 6, style: .continuous).stroke(Theme.hairline, lineWidth: 1))
        .accessibilityHidden(true)
    }
}

extension View {
    /// AC27 / AC28: This object / Whole project as a confirmation dialog (popover on iPad) anchored to the button that opened it.
    func enableSupportDialog(choice: EnableSupportChoiceState?, vm: EditorViewModel) -> some View {
        confirmationDialog(
            choice?.title ?? "",
            isPresented: Binding(get: { choice != nil }, set: { if !$0 && choice != nil { vm.onPaintEnableSupportDismissed() } }),
            titleVisibility: .visible,
            presenting: choice,
            actions: { c in
                Button(c.objectLabel) { vm.onPaintEnableSupportPicked(project: false) }
                Button(c.projectLabel) { vm.onPaintEnableSupportPicked(project: true) }
                Button(c.cancelLabel, role: .cancel) { vm.onPaintEnableSupportDismissed() }
            }
        )
    }
}

/// Non-blocking warning above the Slice button (arrange-objects AC27); painting AC28: with an Enable support button.
struct PlateWarningView: View {
    let state: EditorState
    let warning: String
    let vm: EditorViewModel

    var body: some View {
        HStack(spacing: 8) {
            Text(warning)
                .font(.system(size: 13, weight: .medium))
                .multilineTextAlignment(state.warningActionLabel == nil ? .center : .leading)
                // Wraps instead of being cut off when the column above the panels is short of height.
                .fixedSize(horizontal: false, vertical: true)
            if let label = state.warningActionLabel {
                Button { vm.onEnableSupportWarningClicked() } label: {
                    Text(label).font(.system(size: 13, weight: .bold)).padding(.horizontal, 10).frame(minHeight: 36).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .enableSupportDialog(choice: state.enableSupportChoice, vm: vm)
            }
        }
        .foregroundStyle(Theme.warningInk(0x8A5A00))
        .padding(.leading, 14).padding(.trailing, state.warningActionLabel == nil ? 14 : 6).padding(.vertical, 8)
        .background(Theme.warningFill(0xFFF0C2), in: RoundedRectangle(cornerRadius: 18, style: .continuous))
    }
}
