import SwiftUI
import Shared

/// Objects sheet (multi-color AC11 to AC13, phones): title with "N objects · M parts", Select / Cancel and Done, the card with the object and part
/// rows, and in select mode the "Set filament" footer. The slot picker is a popover driven by `state.picker`.
/// Mirror: composeApp/.../ui/editor/ObjectsSheet.kt
struct ObjectsSheetView: View {
    let state: ObjectListState
    let add: AddButtonState
    let vm: EditorViewModel

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 10) {
                    ObjectRowsView(state: state, vm: vm)
                    Text(state.note).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 6)
                }
                .padding(.horizontal, 16).padding(.top, 4).padding(.bottom, 12)
            }
            .background(Theme.page)
            .safeAreaInset(edge: .bottom) {
                if state.footer != nil {
                    ObjectsFooterView(state: state, vm: vm).padding(.horizontal, 16).padding(.vertical, 8)
                } else {
                    // Multi-plate AC32: Add model at the bottom (select mode has its own footer).
                    AddModelButton(add: add, vm: vm).padding(.horizontal, 16).padding(.vertical, 8)
                }
            }
            .navigationTitle(state.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(state.selectLabel) { vm.onObjectSelectModeToggled() }
                }
                ToolbarItem(placement: .principal) {
                    VStack(spacing: 0) {
                        Text(state.title).font(.system(size: 17, weight: .semibold))
                        Text(state.subtitle).font(.system(size: 12)).foregroundStyle(Theme.secondary)
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button(state.doneLabel) { vm.onObjectsDismissed() }.fontWeight(.semibold)
                }
            }
        }
    }
}

/// Footer of select mode: the wide "Set filament" button (the slot picker opens from it), then round Edit settings and Delete buttons
/// (whole objects only, AC13a / AC13b).
struct ObjectsFooterView: View {
    let state: ObjectListState
    let vm: EditorViewModel

    var body: some View {
        if let footer = state.footer {
            HStack(spacing: 10) {
                Button { vm.onAssignSlotClicked() } label: {
                    Text(footer.label).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent)
                        .frame(maxWidth: .infinity).frame(height: 52)
                        .background(Theme.accentFill.opacity(footer.enabled ? 1 : 0.4), in: .capsule)
                        .accentGlow(footer.enabled)
                }
                .disabled(!footer.enabled)
                .slotPicker(picker: state.picker, anchor: SlotPickerState.companion.FOOTER_ANCHOR, vm: vm)
                footerIcon(systemName: "slider.horizontal.3", label: footer.settingsA11y, enabled: footer.settingsEnabled, tint: Theme.accent) { vm.onObjectsSettingsClicked() }
                footerIcon(systemName: "scissors", label: footer.cutA11y, enabled: footer.cutEnabled, tint: Theme.accent) { vm.onObjectsCutClicked() }
                footerIcon(systemName: "trash", label: footer.deleteA11y, enabled: footer.deleteEnabled, tint: Theme.accent) { vm.onObjectsDeleteClicked() }
            }
        }
    }

    private func footerIcon(systemName: String, label: String, enabled: Bool, tint: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: systemName).font(.system(size: 19, weight: .regular)).foregroundStyle(tint)
                .frame(width: 52, height: 52)
                .glassEffect(.regular.interactive(), in: .circle)
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.4)
        .accessibilityLabel(label)
    }
}

/// The grouped rows: caret, name + sub, swatch (and the checkbox in select mode). Used by the sheet and the tablet sidebar.
struct ObjectRowsView: View {
    let state: ObjectListState
    let vm: EditorViewModel
    var background: Color = Theme.row

    var body: some View {
        VStack(spacing: 0) {
            ForEach(Array(state.rows.enumerated()), id: \.element.key) { index, row in
                ObjectRowView(row: row, state: state, vm: vm)
                if index != state.rows.count - 1 { Divider().padding(.leading, 14) }
            }
        }
        .background(background, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .opacity(state.enabled ? 1 : 0.5)
        .allowsHitTesting(state.enabled)
    }
}

private struct ObjectRowView: View {
    let row: ObjectRowState
    let state: ObjectListState
    let vm: EditorViewModel

    var body: some View {
        HStack(spacing: 4) {
            if state.selecting {
                Button { vm.onObjectRowChecked(objectId: row.objectId, partId: row.partId) } label: {
                    ZStack {
                        Circle().fill(row.checked ? Theme.accentFill : Color.clear)
                        if row.checked {
                            Image(systemName: "checkmark").font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.onAccent)
                        } else {
                            Circle().strokeBorder(Theme.control, lineWidth: 2)
                        }
                    }
                    .frame(width: 24, height: 24).frame(width: 44, height: 44).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(row.clone)
                .opacity(row.clone ? 0.4 : 1)
                .accessibilityLabel(row.checkA11y)
                .accessibilityAddTraits(row.checked ? .isSelected : [])
            }
            if row.expandable {
                Button { vm.onObjectExpandToggled(objectId: row.objectId) } label: {
                    Image(systemName: "chevron.right").font(.system(size: 13, weight: .bold)).foregroundStyle(Theme.secondary)
                        .rotationEffect(.degrees(row.expanded ? 90 : 0))
                        .frame(width: 44, height: 44).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(row.caretA11y)
            } else if !state.selecting {
                Color.clear.frame(width: row.level == 0 ? 10 : 40, height: 1)
            } else if row.level == 1 {
                Color.clear.frame(width: 12, height: 1)
            }
            Button { vm.onObjectRowTapped(objectId: row.objectId, partId: row.partId) } label: {
                VStack(alignment: .leading, spacing: 1) {
                    HStack(spacing: 8) {
                        Text(row.name).font(.system(size: row.level == 0 ? 17 : 16, weight: row.selected ? .semibold : .medium))
                            .foregroundStyle(row.selected ? Theme.accent : Theme.text).lineLimit(1).truncationMode(.middle)
                        // instances.md AC9: "×12" on a clone group row.
                        if let count = row.countLabel {
                            Text(count).font(.system(size: 12, weight: .bold)).monospacedDigit().foregroundStyle(Theme.accent)
                                .padding(.horizontal, 8).padding(.vertical, 2)
                                .background(Theme.accent.opacity(0.1), in: Capsule())
                        }
                    }
                    Text(row.sub).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1)
                }
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Button { vm.onObjectSwatchTapped(objectId: row.objectId, partId: row.partId) } label: {
                SlotSwatchView(colors: row.swatchColors.map { $0.int64Value }, number: row.swatchNumber, size: row.level == 0 ? 32 : 30)
                    .frame(width: 44, height: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(state.selecting || row.clone)
            .accessibilityLabel(row.swatchA11y)
            .slotPicker(picker: state.picker, anchor: row.key, vm: vm)
        }
        .padding(.leading, 6).padding(.trailing, 12)
        .frame(minHeight: row.level == 0 ? 58 : 52)
        .background(row.selected ? Theme.accent.opacity(0.12) : Color.clear)
    }
}

/// A round slot swatch: one colour, or equal pie slices for a multi-part object with several slots (AC11); `number` inside.
struct SlotSwatchView: View {
    let colors: [Int64]
    let number: String
    let size: CGFloat

    var body: some View {
        ZStack {
            if colors.count <= 1 {
                Circle().fill(Color.slot(colors.first ?? 0xFFCCCCCC))
            } else {
                ZStack {
                    ForEach(Array(colors.enumerated()), id: \.offset) { i, c in
                        PieSlice(start: -90 + Double(i) * 360 / Double(colors.count), end: -90 + Double(i + 1) * 360 / Double(colors.count)).fill(Color.slot(c))
                    }
                }
                .clipShape(Circle())
            }
            Circle().strokeBorder(Theme.hairlineStrong, lineWidth: 1)
            if !number.isEmpty {
                Text(number).font(.system(size: 12, weight: .bold))
                    .foregroundStyle(colors.count == 1 && FilamentsStateKt.isLightArgb(argb: colors[0]) ? Color.black.opacity(0.8) : Color.white)
            }
        }
        .frame(width: size, height: size)
    }
}

private struct PieSlice: Shape {
    let start: Double
    let end: Double

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let center = CGPoint(x: rect.midX, y: rect.midY)
        path.move(to: center)
        path.addArc(center: center, radius: rect.width / 2, startAngle: .degrees(start), endAngle: .degrees(end), clockwise: false)
        path.closeSubpath()
        return path
    }
}

extension View {
    /// The slot picker (AC12): a popover (compact adaptation keeps it a small bubble on iPhone) when `picker` is anchored here.
    func slotPicker(picker: SlotPickerState?, anchor: String, vm: EditorViewModel) -> some View {
        popover(
            isPresented: Binding(get: { picker?.anchor == anchor }, set: { if !$0 && picker?.anchor == anchor { vm.onSlotPickerDismissed() } }),
            arrowEdge: (anchor == SlotPickerState.companion.FOOTER_ANCHOR || anchor == SlotPickerState.companion.ARRANGE_ANCHOR) ? .bottom : .top
        ) {
            if let picker {
                SlotPickerView(picker: picker, vm: vm).presentationCompactAdaptation(.popover)
            }
        }
    }
}

private struct SlotPickerView: View {
    let picker: SlotPickerState
    let vm: EditorViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(picker.target).font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.secondary).lineLimit(1)
                .padding(.horizontal, 14).padding(.top, 12).padding(.bottom, 6)
            ForEach(picker.rows, id: \.slot) { row in
                Divider()
                Button { vm.onSlotPicked(slot: row.slot) } label: {
                    HStack(spacing: 10) {
                        SlotSwatchView(colors: [row.color], number: row.number, size: 26)
                        Text(row.name.isEmpty ? "-" : row.name).font(.system(size: 17)).lineLimit(1)
                        if let badge = row.badge { ProBadge(label: badge, size: .row) }
                        Spacer(minLength: 8)
                        if row.current { Image(systemName: "checkmark").font(.system(size: 14, weight: .bold)).foregroundStyle(Theme.accent) }
                    }
                    .foregroundStyle(Theme.text)
                    .padding(.horizontal, 14).frame(height: 46).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            Divider()
            Button { vm.onManageFilamentsClicked() } label: {
                HStack { Text(picker.manageLabel).font(.system(size: 17)); Spacer() }
                    .foregroundStyle(Theme.text).padding(.horizontal, 14).frame(height: 46).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        .frame(width: 280)
    }
}

/// AC10: the bar above the tab bar on phones: "Objects · N parts" (slot dots) next to Slice.
struct ObjectsBarView: View {
    let bar: ObjectsBarState
    let slice: ButtonState?
    let vm: EditorViewModel

    var body: some View {
        HStack(spacing: 10) {
            Button { vm.onObjectsClicked() } label: {
                HStack(spacing: 10) {
                    HStack(spacing: -4) {
                        ForEach(Array(bar.dots.enumerated()), id: \.offset) { _, c in
                            Circle().fill(Color.slot(c.int64Value)).frame(width: 16, height: 16).overlay { Circle().strokeBorder(Theme.row, lineWidth: 1.5) }
                        }
                    }
                    Text(bar.label).font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.text).frame(maxWidth: .infinity, alignment: .leading)
                    Text(bar.sub).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                    Image(systemName: "chevron.up").font(.system(size: 11, weight: .bold)).foregroundStyle(Color(hex: 0x8E8E93))
                }
                .padding(.horizontal, 14).frame(height: 52)
                .floatingGlass(Capsule(), interactive: true)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(bar.accessibilityLabel)
            if let button = slice, button.split {
                SplitSliceButton(button: button, vm: vm, fullWidth: false)
            }
            if let button = slice, !button.split {
                Button { vm.onSliceClicked() } label: {
                    Text(button.label).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent)
                        .padding(.horizontal, 28).frame(height: 52)
                        .background(Theme.accentFill.opacity(button.enabled ? 1 : 0.4), in: .capsule)
                        .accentGlow(button.enabled)
                }
                .disabled(!button.enabled)
            }
        }
    }
}
