import SwiftUI
import Shared

/// Preview colour dropdown and per-layer items (multi-color AC29 to AC36): "Color by filament / feature", slider markers, the "+" menu and
/// the item sheet. Mirror: composeApp/.../ui/editor/LayerItemsUi.kt
enum LayerItemStyle {
    static func color(_ type: LayerItemType) -> Color {
        if type == LayerItemType.pause { return Color(hex: 0x2563EB) }
        if type == LayerItemType.filamentchange { return Color(hex: 0x16A34A) }
        return Color(hex: 0x6B7280)
    }

    static func symbol(_ type: LayerItemType) -> String {
        if type == LayerItemType.pause { return "pause" }
        if type == LayerItemType.filamentchange { return "arrow.left.arrow.right" }
        return "chevron.left.forwardslash.chevron.right"
    }
}

/// "Color by filament / Color by feature" (AC29): a dropdown chip, first in the legend row.
struct ColorModeDropdown: View {
    let state: ColorModeState
    let vm: EditorViewModel

    var body: some View {
        Menu {
            Picker(
                state.accessibilityLabel,
                selection: Binding(get: { state.byFilament }, set: { vm.onColorModeSelected(byFilament: $0) })
            ) {
                Text(state.filamentLabel).tag(true)
                Text(state.featureLabel).tag(false)
            }
        } label: {
            HStack(spacing: 4) {
                Text(state.currentLabel).font(.system(size: 13, weight: .medium)).lineLimit(1)
                Image(systemName: "chevron.down").font(.system(size: 10, weight: .bold))
            }
            .foregroundStyle(Theme.text)
            .padding(.horizontal, 12)
            .frame(height: 32)
            .lightGlass(Capsule(), steady: true)
        }
        .accessibilityLabel(state.accessibilityLabel + ", " + state.currentLabel)
    }
}

/// A marker on the layer slider (AC34).
struct LayerMarkerView: View {
    let marker: LayerMarkerState
    let vm: EditorViewModel

    var body: some View {
        Button { vm.onLayerMarkerTapped(id: marker.id) } label: {
            Image(systemName: LayerItemStyle.symbol(marker.type))
                .font(.system(size: 10, weight: .bold)).foregroundStyle(.white)
                .frame(width: 22, height: 22)
                .background(LayerItemStyle.color(marker.type), in: Circle())
                .overlay { Circle().strokeBorder(Color.white, lineWidth: 2) }
                .shadow(color: .black.opacity(0.3), radius: 2, y: 1)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(marker.accessibilityLabel)
    }
}

/// The "+" at the slider thumb (AC30); its menu "At layer N · Z mm" is a popover driven by `items.menu`.
struct LayerAddButton: View {
    let items: LayerItemsState
    let vm: EditorViewModel

    var body: some View {
        Button { vm.onLayerAddClicked() } label: {
            Image(systemName: "plus").font(.system(size: 16, weight: .bold)).foregroundStyle(Theme.onAccent)
                .frame(width: 36, height: 36)
                .background(Theme.accentFill, in: Circle())
                .shadow(color: .black.opacity(0.25), radius: 3, y: 1)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(items.addLabel)
        .popover(
            isPresented: Binding(get: { items.menu != nil }, set: { if !$0 && items.menu != nil { vm.onLayerAddDismissed() } }),
            arrowEdge: .trailing
        ) {
            if let menu = items.menu {
                LayerAddMenuView(menu: menu, vm: vm).presentationCompactAdaptation(.popover)
            }
        }
    }
}

private struct LayerAddMenuView: View {
    let menu: LayerAddMenuState
    let vm: EditorViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(menu.title).font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.secondary).lineLimit(1)
                .padding(.horizontal, 14).padding(.top, 12).padding(.bottom, 6)
            ForEach(Array(menu.items), id: \.label) { item in
                Divider()
                Button { vm.onLayerAddPicked(type: item.type) } label: {
                    HStack(spacing: 12) {
                        Image(systemName: LayerItemStyle.symbol(item.type)).font(.system(size: 16)).frame(width: 22)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(item.label).font(.system(size: 17))
                            if let hint = item.hint {
                                Text(hint).font(.system(size: 12)).foregroundStyle(Theme.secondary).fixedSize(horizontal: false, vertical: true)
                            }
                        }
                        Spacer(minLength: 0)
                    }
                    .foregroundStyle(item.enabled ? Theme.text : Theme.disabledText)
                    .padding(.horizontal, 14).padding(.vertical, 10).frame(minHeight: 46).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .disabled(!item.enabled)
            }
        }
        .frame(width: 280)
    }
}

/// The type's coloured dot with its icon (selector card, menu rows).
private struct ItemDot: View {
    let type: LayerItemType
    let size: CGFloat

    var body: some View {
        Image(systemName: LayerItemStyle.symbol(type))
            .font(.system(size: size * 0.45, weight: .bold)).foregroundStyle(.white)
            .frame(width: size, height: size)
            .background(LayerItemStyle.color(type), in: Circle())
    }
}

/// The item sheet (AC32 to AC34): selector card with a native item menu + Done (shared SheetHeader), Layer stepper with trash, type segments,
/// slot rows or the monospace G-code field. Edits are drafts; Done and swipe down apply them.
struct LayerItemSheet: View {
    let state: LayerItemSheetState
    let vm: EditorViewModel

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                SheetHeader(doneLabel: state.doneLabel, onDone: { vm.onLayerItemDone() }) {
                    Menu {
                        ForEach(Array(state.listGroups), id: \.title) { group in
                            Section(group.title) {
                                ForEach(Array(group.rows), id: \.id) { row in
                                    Button { vm.onLayerItemPicked(id: row.id) } label: {
                                        if row.selected {
                                            Label { Text(row.label); Text(row.z) } icon: { Image(systemName: "checkmark") }
                                        } else {
                                            Text(row.label); Text(row.z)
                                        }
                                    }
                                }
                            }
                        }
                    } label: {
                        HStack(spacing: 12) {
                            ItemDot(type: state.type, size: 24)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(state.selectorName).font(.system(size: 15, weight: .semibold)).lineLimit(1)
                                Text(state.selectorSubtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1)
                            }
                            Spacer(minLength: 0)
                            Image(systemName: "chevron.up.chevron.down").font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.secondary)
                        }
                        .foregroundStyle(Theme.text)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .contentShape(Rectangle())
                    }
                    .accessibilityLabel(state.listA11y + ", " + state.selectorName)
                } trailing: {
                    EmptyView()
                }
                HStack(spacing: 8) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(state.layerTitle).font(.system(size: 15)).foregroundStyle(Theme.text)
                        Text(state.zText).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                    }
                    Spacer(minLength: 0)
                    roundButton("minus", label: state.layerDownA11y, enabled: state.canLayerDown) { vm.onLayerItemLayerStepped(direction: -1) }
                    Text(state.layerValue).font(.system(size: 17, weight: .semibold).monospacedDigit()).foregroundStyle(Theme.text)
                        .contentTransition(.numericText()).frame(minWidth: 40)
                    roundButton("plus", label: state.layerUpA11y, enabled: state.canLayerUp) { vm.onLayerItemLayerStepped(direction: 1) }
                    Button { vm.onLayerItemDeleted() } label: {
                        Image(systemName: "trash").font(.system(size: 17, weight: .regular)).foregroundStyle(Theme.accent)
                            .frame(width: 40, height: 40)
                            .background(Theme.accent.opacity(0.14), in: Circle())
                    }
                    .padding(.leading, 2)
                    .accessibilityLabel(state.deleteA11y)
                }
                .animation(.snappy(duration: 0.25), value: state.canLayerDown)
                .animation(.snappy(duration: 0.25), value: state.canLayerUp)
                .padding(.horizontal, 14).padding(.vertical, 6)
                .background(Theme.row, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .shadow(color: .black.opacity(0.12), radius: 1.5, y: 1)
                Picker(
                    state.typeLabel,
                    selection: Binding(
                        get: { state.type },
                        set: { vm.onLayerItemTypeSelected(type: $0) }
                    )
                ) {
                    ForEach(Array(state.types), id: \.label) { option in
                        Text(option.label).tag(option.type)
                    }
                }
                .pickerStyle(.segmented)
                if state.type == LayerItemType.custom {
                    Text(state.gcodeTitle).font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.secondary)
                    StateTextEditor(text: state.gcode) { vm.onLayerItemGcodeChanged(text: $0) }
                        .font(.system(size: 14, design: .monospaced))
                        .scrollContentBackground(.hidden)
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)
                        .padding(8)
                        .frame(minHeight: 130)
                        .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .accessibilityLabel(state.gcodeTitle)
                }
                if state.type == LayerItemType.filamentchange && !state.slots.isEmpty {
                    Text(state.slotsTitle).font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.secondary)
                    VStack(spacing: 0) {
                        ForEach(Array(state.slots), id: \.slot) { slot in
                            Button { vm.onLayerItemSlotSelected(slot: slot.slot) } label: {
                                HStack(spacing: 12) {
                                    SlotSwatchView(colors: [slot.color], number: slot.number, size: 28)
                                    Text(slot.name).font(.system(size: 16)).lineLimit(1)
                                    Spacer(minLength: 8)
                                    if slot.selected { Image(systemName: "checkmark").font(.system(size: 14, weight: .bold)).foregroundStyle(Theme.accent) }
                                }
                                .foregroundStyle(Theme.text)
                                .padding(.horizontal, 14).frame(height: 52).contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            if slot.slot != state.slots.last?.slot { Divider().padding(.leading, 14) }
                        }
                    }
                    .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                Text(state.note).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                if let error = state.error {
                    Text(error).font(.system(size: 13)).foregroundStyle(Theme.destructive)
                }
            }
            .padding(.horizontal, 16).padding(.top, 8).padding(.bottom, 16)
        }
        .background(Theme.page)
        .scrollBounceBehavior(.basedOnSize)
        .scrollDismissesKeyboard(.interactively)
    }

    private func roundButton(_ icon: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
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
