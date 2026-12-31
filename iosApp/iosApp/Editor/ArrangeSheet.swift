import SwiftUI
import Shared

/// The Arrange sheet (arrange-objects spec). Stateless: renders ArrangeState,
/// forwards intents. Swipe down on the sheet = Done. Mirror: composeApp/.../ui/editor/ArrangeSheet.kt
struct ArrangeSheet: View {
    let state: ArrangeState
    let vm: EditorViewModel
    /// Models popover is open (presentation only; what it lists and what a tap does come from Kotlin).

    var body: some View {
        SheetCard(onDone: { vm.onArrangeDone() }) {
            header
            Group {
                switch state.panel {
                case .tools: tools
                case .move: if let move = state.move { panel { movePanel(move) } }
                case .rotate: if let rotate = state.rotate { panel { rotatePanel(rotate) } }
                case .scale: if let scale = state.scale { panel { scalePanel(scale) } }
                case .theCopy: if let copy = state.copyPanel { panel { copyPanel(copy) } }
                default: EmptyView()
                }
            }
            .transition(.opacity)
        }
        // Tools <-> panels animate in EditorScreen's bottom stack (it positions the sheet), not here.
        // How much of the screen the sheet covers from the bottom: the canvas centres the model in the rest (Kotlin debounces).
        .background(GeometryReader { proxy in
            let frame = proxy.frame(in: .global)
            Color.clear
                .onChange(of: frame.minY, initial: true) { _, minY in report(minY: minY) }
                .onChange(of: frame.height) { _, _ in report(minY: frame.minY) }
        })
    }

    private func report(minY: CGFloat) {
        let screen = UIScreen.main.bounds.height
        guard screen > 0 else { return }
        vm.onArrangeSheetCoverage(fraction: Double((screen - minY) / screen))
    }

    // MARK: Header

    private var headerLabel: some View {
        HStack(spacing: 8) {
            // No colour square: the Filament tile below shows the filament.
            Text(state.title).font(.system(.body, weight: .semibold)).lineLimit(1).truncationMode(.middle)
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(state.countLabel)
                .font(.system(.footnote, weight: state.countAccent ? .bold : .medium))
                .foregroundStyle(state.countAccent ? Theme.accent : Theme.secondary)
                .lineLimit(1).fixedSize(horizontal: true, vertical: false)
            Image(systemName: "chevron.up.chevron.down").font(.system(size: 11, weight: .bold)).foregroundStyle(Color(hex: 0x8E8E93))
        }
    }

    private var header: some View {
        // Multi-color AC10: the header opens the Objects sheet (replaces the "N models" menu).
        SheetHeader(doneLabel: state.doneLabel, onDone: { vm.onArrangeDone() }) {
            Button { vm.onObjectsClicked() } label: { headerLabel }
                .buttonStyle(.plain)
                .accessibilityLabel(state.labels.menuA11y)
        } trailing: {
            if let cloneMenu = state.cloneMenu { cloneMenuButton(cloneMenu) }
        }
    }

    /// "…" of a selected clone (instances.md AC10): native Menu with a header, Make independent, Delete all, Delete this clone.
    private func cloneMenuButton(_ menu: CloneMenuState) -> some View {
        Menu {
            Section(menu.header) {
                Button { vm.onMakeIndependent() } label: {
                    // SF Symbols has no broken link; "branch off" reads as leaving the group.
                    Label {
                        Text(menu.makeIndependentLabel)
                        Text(menu.makeIndependentSub)
                    } icon: {
                        Image(systemName: "arrow.triangle.branch")
                    }
                }
                Button(role: .destructive) { vm.onDeleteAllClones() } label: { Label(menu.deleteAllLabel, systemImage: "trash") }
                Button(role: .destructive) { vm.onDeleteOtherClones() } label: { Label(menu.deleteOthersLabel, systemImage: "trash") }
                Button(role: .destructive) { vm.onDeleteThisClone() } label: { Label(menu.deleteThisLabel, systemImage: "trash") }
            }
        } label: {
            Image(systemName: "ellipsis").font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.text)
                .frame(width: 44, height: 44)
                .background(Theme.row.opacity(0.78), in: Circle())
        }
        .accessibilityLabel(menu.accessibilityLabel)
    }

    // MARK: Tools

    private func infoTile<Icon: View>(label: String, value: String, enabled: Bool, a11y: String?, action: @escaping () -> Void, @ViewBuilder icon: () -> Icon) -> some View {
        Button(action: action) {
            HStack(spacing: 8) {
                icon()
                // Always two value lines high so the Filament and Settings tiles match, text centred vertically:
                // a hidden two-line copy reserves the height, the real text sits centred over it.
                ZStack(alignment: .leading) {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(label).font(.system(.caption2))
                        Text(value).font(.system(.footnote, weight: .semibold)).lineLimit(2, reservesSpace: true)
                    }
                    .hidden()
                    VStack(alignment: .leading, spacing: 0) {
                        Text(label).font(.system(.caption2)).foregroundStyle(Theme.secondary)
                        Text(value).font(.system(.footnote, weight: .semibold)).lineLimit(2).multilineTextAlignment(.leading)
                    }
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 11, weight: .bold)).foregroundStyle(Color(hex: 0x8E8E93))
            }
            .padding(.horizontal, 10).padding(.vertical, 6)
            .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .shadow(color: .black.opacity(0.12), radius: 1.5, y: 1)
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(a11y ?? "\(label), \(value)")
    }

    private var tools: some View {
        VStack(spacing: 8) {
            // Filament (multi-plate AC33) and Settings (AC10) tiles side by side.
            HStack(spacing: 8) {
                infoTile(label: state.filament.label, value: state.filament.value, enabled: state.filament.enabled, a11y: state.filament.accessibilityLabel, action: { vm.onArrangeFilamentClicked() }) {
                    SlotSwatchView(colors: state.filament.colors.map { $0.int64Value }, number: "", size: 20)
                }
                .slotPicker(picker: state.filament.picker, anchor: SlotPickerState.companion.ARRANGE_ANCHOR, vm: vm)
                infoTile(label: state.labels.settingsLabel, value: state.settingsSummary, enabled: true, a11y: nil, action: { vm.onModelSettingsOpened() }) {
                    Image(systemName: "slider.horizontal.3").font(.system(size: 16)).foregroundStyle(Theme.accent)
                }
            }

            Grid(horizontalSpacing: 6, verticalSpacing: 6) {
                ForEach(Array(state.toolRows.enumerated()), id: \.offset) { _, row in
                    GridRow {
                        ForEach(row, id: \.tool) { item in toolTile(item) }
                        // Short rows keep the tile width of a full row.
                        let columns = Int(ArrangeRenderer.shared.TOOLS_PER_ROW)
                        if row.count < columns { Color.clear.gridCellColumns(columns - row.count).frame(height: 0) }
                    }
                }
            }
            // instances.md AC5 / AC6: why Copy is disabled.
            if let note = state.toolNote {
                HStack(alignment: .top, spacing: 8) {
                    Image(systemName: "exclamationmark.circle").font(.system(size: 14))
                    Text(note.text).font(.footnote).frame(maxWidth: .infinity, alignment: .leading)
                }
                .foregroundStyle(note.error ? Theme.destructive : Theme.secondary)
                .padding(.horizontal, 2).padding(.top, 2)
                .transition(.opacity)
            }
        }
    }

    private func toolTile(_ item: ArrangeToolState) -> some View {
        let icon: String
        switch item.tool {
        case .move: icon = "arrow.up.and.down.and.arrow.left.and.right"
        case .rotate: icon = "arrow.counterclockwise"
        case .layonface: icon = "square.3.layers.3d.down.forward"
        case .paint: icon = "paintbrush.pointed"
        case .scale: icon = "arrow.up.left.and.arrow.down.right"
        case .theCopy: icon = "square.on.square"
        case .cut: icon = "scissors"
        default: icon = "trash"
        }
        let tint = Theme.accent
        return Button { vm.onToolPicked(tool: item.tool) } label: {
            VStack(spacing: 6) {
                Image(systemName: icon).font(.system(size: 20, weight: .medium)).foregroundStyle(tint)
                Text(item.label).font(.system(.caption, weight: .semibold)).multilineTextAlignment(.center)
            }
            .foregroundStyle(Theme.text)
            .padding(.vertical, 8).padding(.horizontal, 4)
            .frame(maxWidth: .infinity, minHeight: 64, maxHeight: .infinity)
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .shadow(color: .black.opacity(0.08), radius: 1.5, y: 1)
            .opacity(item.enabled ? 1 : 0.38)
        }
        .buttonStyle(.plain)
        .disabled(!item.enabled)
        // AC5: the Pro badge hangs off the tile's top right corner.
        .overlay(alignment: .topTrailing) {
            if let badge = item.badge { ProBadgeCorner(label: badge).offset(x: 8, y: -8).allowsHitTesting(false) }
        }
        // Painting AC3: small green dot while the object has paint.
        .overlay(alignment: .topTrailing) {
            if item.dot {
                Circle().fill(Color(hex: 0x16A34A)).frame(width: 9, height: 9)
                    .overlay(Circle().stroke(Theme.row, lineWidth: 1.5))
                    .padding(.top, 8).padding(.trailing, 10)
                    .accessibilityLabel(item.dotLabel ?? "")
            }
        }
    }

    // MARK: Panels

    private func panel<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        VStack(spacing: 8) {
            ZStack {
                Text(state.panelTitle).font(.system(.subheadline, weight: .bold))
                HStack {
                    Button { vm.onBackToTools() } label: {
                        HStack(spacing: 2) {
                            Image(systemName: "chevron.left").font(.system(size: 14, weight: .semibold))
                            Text(state.backToToolsLabel).font(.system(.subheadline, weight: .semibold))
                        }
                        .foregroundStyle(Theme.accent)
                        .frame(minHeight: 40)
                    }
                    Spacer()
                }
            }
            content()
        }
    }

    private func movePanel(_ move: MovePanelState) -> some View {
        HStack(spacing: 12) {
            Grid(horizontalSpacing: 8, verticalSpacing: 8) {
                GridRow {
                    Color.clear.frame(width: 44, height: 44)
                    RepeatButton(systemImage: "arrow.up", label: state.labels.nudgeUpA11y) { vm.onNudge(direction: .up) }
                    Color.clear.frame(width: 44, height: 44)
                }
                GridRow {
                    RepeatButton(systemImage: "arrow.left", label: state.labels.nudgeLeftA11y) { vm.onNudge(direction: .left) }
                    RepeatButton(systemImage: "scope", label: move.centerLabel, tint: Theme.accent, repeats: false) { vm.onCenter() }
                    RepeatButton(systemImage: "arrow.right", label: state.labels.nudgeRightA11y) { vm.onNudge(direction: .right) }
                }
                GridRow {
                    Color.clear.frame(width: 44, height: 44)
                    RepeatButton(systemImage: "arrow.down", label: state.labels.nudgeDownA11y) { vm.onNudge(direction: .down) }
                    Color.clear.frame(width: 44, height: 44)
                }
            }
            VStack(spacing: 6) {
                fieldBox(move.xField)
                fieldBox(move.yField)
                actButton(move.stepLabel) { vm.onStepCycle() }
            }
        }
    }

    private func rotatePanel(_ rotate: RotatePanelState) -> some View {
        let active = rotate.axes.first { $0.active }
        return VStack(spacing: 6) {
            HStack(spacing: 0) {
                ForEach(rotate.axes, id: \.axis) { axis in
                    Button { vm.onAxisPicked(axis: axis.axis) } label: {
                        Text("\(axis.label) · \(axis.angleLabel)")
                            .font(.system(.footnote, weight: axis.active ? .bold : .medium)).monospacedDigit()
                            .foregroundStyle(axis.accent ? Theme.accent : Theme.text)
                            .frame(maxWidth: .infinity, minHeight: 36)
                            .background(axis.active ? Theme.elevated : Color.clear, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                            .shadow(color: .black.opacity(axis.active ? 0.12 : 0), radius: 2, y: 1)
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(2)
            .background(Theme.fill, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            HStack(spacing: 6) {
                RepeatButton(systemImage: "arrow.counterclockwise", label: state.labels.rotateLeftA11y) { vm.onRotate(sign: 1) }
                Button { vm.onFieldEditStarted(field: rotate.valueField.field) } label: {
                    HStack(spacing: 6) {
                        Text(active?.hint ?? "").font(.system(.caption)).foregroundStyle(Theme.secondary)
                        Text(rotate.valueField.value).font(.system(.callout, weight: .semibold)).monospacedDigit()
                    }
                    .foregroundStyle(Theme.text)
                    .frame(maxWidth: .infinity, minHeight: 44)
                    .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    .shadow(color: .black.opacity(0.12), radius: 1.5, y: 1)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(rotate.valueField.a11y)
                RepeatButton(systemImage: "arrow.clockwise", label: state.labels.rotateRightA11y) { vm.onRotate(sign: -1) }
                actButton(rotate.stepLabel) { vm.onRotateStepCycle() }.frame(minWidth: 56).fixedSize(horizontal: true, vertical: false)
            }
            actButton(rotate.resetLabel, enabled: rotate.resetEnabled) { vm.onResetRotation() }
        }
    }

    private func scalePanel(_ scale: ScalePanelState) -> some View {
        VStack(spacing: 6) {
            if !scale.locked {
                // Per-axis percent fields get the full width (beside - / + / step they were cut off at large text).
                HStack(spacing: 4) { ForEach(scale.axisFields, id: \.field) { fieldBox($0, compact: true) } }
            }
            HStack(spacing: 6) {
                RepeatButton(systemImage: "minus", label: state.labels.scaleDownA11y) { vm.onScaleStep(sign: -1) }
                if scale.locked {
                    fieldBox(scale.uniformField, center: true)
                } else {
                    Spacer(minLength: 0)
                }
                RepeatButton(systemImage: "plus", label: state.labels.scaleUpA11y) { vm.onScaleStep(sign: 1) }
                actButton(scale.stepLabel) { vm.onScaleStepCycle() }.frame(minWidth: 56).fixedSize(horizontal: true, vertical: false)
            }
            HStack(spacing: 4) { ForEach(scale.sizeFields, id: \.field) { fieldBox($0, compact: true) } }
            Toggle(isOn: Binding(get: { scale.locked }, set: { _ in vm.onLockToggled() })) {
                Text(scale.lockLabel).font(.system(.subheadline))
            }
            .tint(Theme.accentFill)
            .frame(minHeight: 44)
            HStack(spacing: 6) {
                actButton(scale.fitLabel) { vm.onScaleToFit() }
                actButton(scale.resetLabel, enabled: scale.resetEnabled) { vm.onResetScale() }
            }
        }
    }

    private func copyPanel(_ duplicate: CopyPanelState) -> some View {
        VStack(spacing: 8) {
            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(state.labels.copiesLabel).font(.system(.subheadline))
                    // "Calculating copies…" with a spinner cross-fades into the count when it is worked out.
                    HStack(spacing: 5) {
                        if duplicate.hintBusy {
                            ProgressView().controlSize(.mini).transition(.opacity.combined(with: .scale(scale: 0.5)))
                        }
                        Text(duplicate.hint).font(.caption).foregroundStyle(duplicate.hintError ? Theme.destructive : Theme.secondary)
                            .contentTransition(.opacity)
                            .id(duplicate.hint)
                            .transition(.opacity)
                    }
                    .animation(.easeInOut(duration: 0.25), value: duplicate.hint)
                    .animation(.easeInOut(duration: 0.25), value: duplicate.hintBusy)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                HStack(spacing: 0) {
                    stepperButton("minus", label: state.labels.fewerCopiesA11y, enabled: duplicate.minusEnabled) { vm.onCopiesStep(sign: -1) }
                    Text(duplicate.copiesLabel).font(.system(.callout, weight: .semibold)).monospacedDigit().frame(minWidth: 32)
                    stepperButton("plus", label: state.labels.moreCopiesA11y, enabled: duplicate.plusEnabled) { vm.onCopiesStep(sign: 1) }
                }
                .background(Theme.row, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            }
            // instances.md AC2: "Link copies" on adds clones, off independent copies.
            Toggle(isOn: Binding(get: { duplicate.linked }, set: { vm.onLinkCopiesChanged(linked: $0) })) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(duplicate.linkLabel).font(.system(.subheadline, weight: .medium))
                    Text(duplicate.linkSub).font(.caption).foregroundStyle(Theme.secondary)
                }
            }
            .tint(Theme.accentFill)
            .frame(minHeight: 52)
            // AC4: "Arrange after copy" runs Arrange all after Add.
            Toggle(isOn: Binding(get: { duplicate.arrangeAfter }, set: { vm.onArrangeAfterCopyChanged(on: $0) })) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(duplicate.arrangeLabel).font(.system(.subheadline, weight: .medium))
                    Text(duplicate.arrangeSub).font(.caption).foregroundStyle(Theme.secondary)
                }
            }
            .tint(Theme.accentFill)
            .frame(minHeight: 52)
            // AC3: Fill bed (white) next to Add (accent).
            HStack(spacing: 8) {
                Button { vm.onFillBed() } label: {
                    HStack(spacing: 6) {
                        if duplicate.fillBusy {
                            ProgressView().controlSize(.small).tint(Theme.accent)
                        } else {
                            Image(systemName: "square.grid.3x3")
                        }
                        Text(duplicate.fillLabel)
                    }
                        .font(.system(.subheadline, weight: .semibold)).lineLimit(1)
                        .foregroundStyle(duplicate.fillEnabled || duplicate.fillBusy ? Theme.accent : Theme.disabledText)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(Theme.row, in: Capsule())
                        .shadow(color: .black.opacity(0.12), radius: 1.5, y: 1)
                }
                .buttonStyle(.plain)
                .disabled(!duplicate.fillEnabled)
                Button { vm.onAddCopies() } label: {
                    Text(duplicate.addLabel).font(.system(.callout, weight: .semibold)).foregroundStyle(Theme.onAccent).lineLimit(1)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(Theme.accentFill.opacity(duplicate.addEnabled ? 1 : 0.4), in: Capsule())
                }
                .buttonStyle(.plain)
                .disabled(!duplicate.addEnabled)
            }
        }
    }

    // MARK: Parts

    private func stepperButton(_ systemImage: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: systemImage).font(.system(size: 16, weight: .semibold)).frame(width: 44, height: 44)
                .foregroundStyle(Theme.text.opacity(enabled ? 1 : 0.35))
        }
        .disabled(!enabled)
        .accessibilityLabel(label)
    }

    private func actButton(_ label: String, enabled: Bool = true, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).font(.system(.footnote, weight: .semibold)).multilineTextAlignment(.center)
                .foregroundStyle(Theme.text.opacity(enabled ? 1 : 0.38))
                .padding(.horizontal, 10)
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(Theme.fill, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }

    private func fieldBox(_ field: ArrangeFieldState, center: Bool = false, compact: Bool = false) -> some View {
        Button { vm.onFieldEditStarted(field: field.field) } label: {
            HStack(spacing: 4) {
                if !field.label.isEmpty {
                    Text(field.label).font(.system(compact ? .footnote : .subheadline, weight: .semibold)).foregroundStyle(Theme.secondary)
                }
                if !center { Spacer(minLength: 2) }
                Text(field.value).font(.system(center ? .callout : (compact ? .caption : .footnote), weight: center ? .semibold : .regular)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
                if center { Spacer(minLength: 0).frame(width: 0) }
            }
            .foregroundStyle(Theme.text)
            .padding(.horizontal, compact ? 6 : 10)
            .frame(maxWidth: .infinity, minHeight: 44)
            .multilineTextAlignment(center ? .center : .leading)
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .shadow(color: .black.opacity(0.12), radius: 1.5, y: 1)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(field.a11y)
    }
}

/// White 44 pt rounded pad. Tap = one step; holding repeats, getting faster (like the preview step buttons).
private struct RepeatButton: View {
    let systemImage: String
    let label: String
    var tint: Color = Theme.text
    var repeats: Bool = true
    let onStep: () -> Void

    @State private var repeatTask: Task<Void, Never>?

    var body: some View {
        Image(systemName: systemImage)
            .font(.system(size: 17, weight: .semibold))
            .foregroundStyle(tint)
            .frame(width: 44, height: 44)
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .shadow(color: .black.opacity(0.12), radius: 1.5, y: 1)
            .contentShape(RoundedRectangle(cornerRadius: 12))
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        guard repeatTask == nil else { return }
                        onStep()
                        guard repeats else { repeatTask = Task {}; return }
                        repeatTask = Task { @MainActor in
                            try? await Task.sleep(for: .milliseconds(400))
                            var interval = 120.0
                            while !Task.isCancelled {
                                onStep()
                                try? await Task.sleep(for: .milliseconds(interval))
                                interval = max(16, interval * 0.85)
                            }
                        }
                    }
                    .onEnded { _ in
                        repeatTask?.cancel()
                        repeatTask = nil
                    }
            )
            .accessibilityElement()
            .accessibilityLabel(label)
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { onStep() }
    }
}

/// Lay on face (AC20): top bar, hint chip and bottom card over the canvas; touches outside them
/// reach the canvas. Edge swipe from the left = Cancel (AC21). Mirror: LayOnFaceOverlay in ArrangeOverlays.kt
struct LayOnFaceOverlay: View {
    let state: LayOnFaceState
    let vm: EditorViewModel

    var body: some View {
        ZStack {
            VStack(spacing: 0) {
                ZStack {
                    Text(state.title).font(.system(.body, weight: .bold)).lineLimit(1).padding(.horizontal, 96)
                    HStack {
                        Button { vm.onLayOnFaceCancel() } label: {
                            Text(state.cancelLabel).font(.system(.subheadline, weight: .semibold)).padding(.horizontal, 16).frame(minHeight: 44)
                        }
                        .lightGlass(Capsule(), interactive: true, steady: true)
                        Spacer()
                        Button { vm.onLayOnFaceResetView() } label: {
                            Image(systemName: "arrow.counterclockwise").font(.system(size: 18, weight: .medium)).frame(width: 44, height: 44)
                        }
                        .lightGlass(Circle(), interactive: true, steady: true)
                        .accessibilityLabel(state.resetViewLabel)
                    }
                }
                .padding(.horizontal, 16)
                HStack(spacing: 8) {
                    Image(systemName: "hand.draw").font(.system(size: 14)).foregroundStyle(Theme.accent)
                    Text(state.hint).font(.system(.footnote, weight: .medium))
                }
                .padding(.horizontal, 14).padding(.vertical, 8)
                .lightGlass(Capsule(), steady: true)
                .padding(.top, 8)
                Spacer()
            }
            VStack {
                Spacer()
                VStack(spacing: 12) {
                    HStack(spacing: 12) {
                        Image(systemName: "square.3.layers.3d.down.forward").font(.system(size: 17, weight: .medium))
                            .foregroundStyle(state.applyEnabled ? Theme.onAccent : Theme.secondary)
                            .frame(width: 40, height: 40)
                            .background(state.applyEnabled ? Theme.accentFill : Theme.fill, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(state.cardTitle).font(.system(.callout, weight: .semibold))
                            Text(state.cardText).font(.system(.footnote)).foregroundStyle(Theme.secondary)
                        }
                        Spacer(minLength: 0)
                    }
                    Button { vm.onLayOnFaceApply() } label: {
                        Text(state.applyLabel).font(.system(.body, weight: .semibold))
                            .foregroundStyle(state.applyEnabled ? Theme.onAccent : Theme.secondary)
                            .frame(maxWidth: .infinity, minHeight: 52)
                            .background(state.applyEnabled ? Theme.accentFill : Theme.fill, in: Capsule())
                    }
                    .buttonStyle(.plain)
                    .disabled(!state.applyEnabled)
                }
                .padding(14)
                .lightGlass(RoundedRectangle(cornerRadius: 30, style: .continuous), steady: true)
                .tabletBarWidth()
                .frame(maxWidth: .infinity)
                .padding(.horizontal, 12)
            }
            // Edge swipe = Cancel; a thin strip so the canvas keeps the rest.
            HStack {
                Color.clear.frame(width: 18).contentShape(Rectangle())
                    .gesture(DragGesture(minimumDistance: 20).onEnded { if $0.translation.width > 60 { vm.onLayOnFaceCancel() } })
                Spacer()
            }
        }
    }
}

extension View {
    /// Alert with a numeric field (position, angle, %, size). Mirror: NumberFieldDialog in ArrangeOverlays.kt
    func arrangeFieldAlert(
        dialog: FieldDialogState?,
        onTextChanged: @escaping (String) -> Void,
        onConfirm: @escaping () -> Void,
        onDismiss: @escaping () -> Void
    ) -> some View {
        alert(
            dialog?.title ?? "",
            isPresented: Binding(get: { dialog != nil }, set: { if !$0 { onDismiss() } }),
            presenting: dialog,
            actions: { d in
                TextField("", text: Binding(get: { d.text }, set: onTextChanged)).keyboardType(.numbersAndPunctuation)
                Button(d.confirmLabel, action: onConfirm)
                Button(d.cancelLabel, role: .cancel, action: onDismiss)
            }
        )
    }

    /// AC6: "Some models are outside the bed" with Arrange all / Cancel.
    func outsideBedAlert(dialog: OutsideBedDialogState?, vm: EditorViewModel) -> some View {
        alert(
            dialog?.title ?? "",
            isPresented: Binding(get: { dialog != nil }, set: { if !$0 { vm.onOutsideBedCancelled() } }),
            presenting: dialog,
            actions: { d in
                Button(d.arrangeLabel) { vm.onOutsideBedArrangeAll() }
                Button(d.cancelLabel, role: .cancel) { vm.onOutsideBedCancelled() }
            },
            message: { d in Text(d.message) }
        )
    }
}
