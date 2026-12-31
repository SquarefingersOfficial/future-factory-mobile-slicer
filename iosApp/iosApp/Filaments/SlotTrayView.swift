import SwiftUI
import Shared

/// Multi-color slot tray in the Filaments sheet's title area (multi-color spec AC1-AC7): slot pills, "Add color"
/// and, with several slots, the active slot's row. The pill menu is a popover driven by `tray.menu` (colours, move, remove).
/// Mirror: composeApp/.../ui/filaments/SlotTray.kt
struct SlotTrayView: View {
    let tray: SlotTrayState
    let viewModel: FilamentsViewModel

    var body: some View {
        Group {
            if tray.tabs {
                tabTray
            } else {
                singleTray
            }
        }
        // Switching to the Filaments tab: the sheet's slide-in animation must not reach the tray, else the slot row grows in from 0.
        // Until the tray has settled it takes no inherited animation; its own tab change animation (`.animation(value: activeKey)`) is inside.
        .transaction { if !settled { $0.animation = nil } }
        .onAppear { DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { settled = true } }
    }

    @State private var settled = false

    @State private var stripWidth: CGFloat = 0
    @State private var activeFrame: CGRect = .zero
    /// How far the strip is scrolled away from its start / end (pt); drives the clip-edge hairlines.
    @State private var overflowStart: CGFloat = 0
    @State private var overflowEnd: CGFloat = 0

    /// Several slots: a folder-tab strip; the active tab merges into the tinted panel with the slot row, the list below shares the tint.
    /// The strip is clipped to the panel's width; where the active tab sits in it (layout only) decides the panel's top corners and the tab's fillets.
    private var tabTray: some View {
        // Distance of the active tab to the panel's edges. Fillet and panel corner shrink together at the same rate (t = gap / 28): their sum
        // is the gap, so they never overlap; flush with the edge both are 0.
        let gapStart = stripWidth == 0 ? (tray.panelSquareStart ? 0 : 28) : max(0, activeFrame.minX)
        let gapEnd = stripWidth == 0 ? 28 : max(0, stripWidth - activeFrame.maxX)
        let tStart = min(1, gapStart / 28), tEnd = min(1, gapEnd / 28)
        let filletStart = 12 * tStart, filletEnd = 12 * tEnd
        let cornerStart = 16 * tStart, cornerEnd = 16 * tEnd
        return VStack(alignment: .leading, spacing: 0) {
            ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(alignment: .bottom, spacing: 2) {
                    ForEach(tray.pills, id: \.index) { pill in
                        SlotTabView(pill: pill, filletStart: filletStart, filletEnd: filletEnd)
                            .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .named("slotStrip")) }) { if pill.active { activeFrame = $0 } }
                            .onTapGesture { viewModel.onSlotPillTapped(index: pill.index) }
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel(pill.a11y)
                            .accessibilityAddTraits(.isButton)
                            .id(Int(pill.index))
                    }
                    if tray.addLabel != nil {
                        // Same 26 pt circle as the slot number circles; the 44 pt frame is the hit target.
                        Button { viewModel.onAddSlotClicked() } label: {
                            Image(systemName: "plus").font(.system(size: 12, weight: .bold))
                                .foregroundStyle(Theme.accent)
                                .frame(width: 26, height: 26)
                                .overlay { Circle().strokeBorder(Theme.accent.opacity(0.35), lineWidth: 1.5) }
                                .overlay(alignment: .topTrailing) {
                                    if let badge = tray.addBadge { ProBadge(label: badge, size: .row).offset(x: 10, y: -8) }
                                }
                                .frame(width: 44, height: 44)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .offset(y: 2) // the 44 pt frame's centre on the 40 pt tabs' centre
                        .accessibilityLabel(tray.addA11y)
                    }
                    if let settingsTab = tray.settingsTab {
                        SettingsTabView(tab: settingsTab, filletStart: filletStart, filletEnd: filletEnd)
                            .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .named("slotStrip")) }) { if settingsTab.active { activeFrame = $0 } }
                            .onTapGesture { viewModel.onSettingsTabTapped() }
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel(settingsTab.a11y)
                            .accessibilityAddTraits(.isButton)
                            .id(-1)
                    }
                }
                .padding(.top, 4)
            }
            .coordinateSpace(name: "slotStrip")
            .onScrollGeometryChange(for: [CGFloat].self, of: { g in
                [max(0, g.contentOffset.x + g.contentInsets.leading), max(0, g.contentSize.width - g.containerSize.width - g.contentOffset.x - g.contentInsets.leading)]
            }) { overflowStart = $1[0]; overflowEnd = $1[1] }
            // A tab cut off at the strip's edge gets a hairline there (fades in with the overflow) so it does not clip in mid air.
            .overlay(alignment: .leading) { ClipHairline().opacity(min(1, overflowStart / 8)) }
            .overlay(alignment: .trailing) { ClipHairline().opacity(min(1, overflowEnd / 8)) }
            .onGeometryChange(for: CGFloat.self, of: { $0.size.width }) { stripWidth = $0 }
            // The strip scrolls the new active tab into view (animated, same ~0.25 s as the tab itself).
            .onChange(of: activeKey) { _, key in withAnimation(.snappy(duration: 0.25)) { proxy.scrollTo(key, anchor: .center) } }
            }
            .padding(.horizontal, 8)
            if let row = tray.active {
                ActiveSlotRowView(row: row, menu: tray.menu, removePicker: tray.removePicker, viewModel: viewModel, onTint: true)
                    .padding(.horizontal, 8).padding(.top, 12).padding(.bottom, 10)
                    .background(
                        tray.listTint.map { Color.slot($0.int64Value) } ?? .clear,
                        in: UnevenRoundedRectangle(topLeadingRadius: cornerStart, topTrailingRadius: cornerEnd)
                    )
                    .padding(.horizontal, 8)
            }
            // No slot row (one slot, or the settings tab is active): the panel's top edge, so the tab and its fillets have something to
            // merge into and the panel gets its round top corners.
            if tray.active == nil {
                Color.clear.frame(height: 10)
                    .background(
                        tray.listTint.map { Color.slot($0.int64Value) } ?? .clear,
                        in: UnevenRoundedRectangle(topLeadingRadius: cornerStart, topTrailingRadius: cornerEnd)
                    )
                    .padding(.horizontal, 8)
            }
        }
        // Tab change: the old tab shrinks (48 -> 40, name fades out), the new one grows (name fades in), tab + panel tint crossfade.
        .animation(.snappy(duration: 0.25), value: activeKey)
    }

    /// Slot index of the active tab, -1 = the Multi color settings tab (animation / scroll key).
    private var activeKey: Int { tray.pills.first(where: { $0.active }).map { Int($0.index) } ?? (tray.settingsTab?.active == true ? -1 : -2) }

    private var singleTray: some View {
        VStack(alignment: .leading, spacing: 6) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(tray.pills, id: \.index) { pill in
                        SlotPillView(pill: pill)
                            .onTapGesture { viewModel.onSlotPillTapped(index: pill.index) }
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel(pill.a11y)
                            .accessibilityAddTraits(.isButton)
                    }
                    if let label = tray.addLabel {
                        Button { viewModel.onAddSlotClicked() } label: {
                            HStack(spacing: 6) {
                                Image(systemName: "plus").font(.system(size: 13, weight: .bold))
                                Text(label).font(.system(size: 15, weight: .semibold)).lineLimit(1)
                                if let badge = tray.addBadge { ProBadge(label: badge, size: .row) }
                            }
                            .foregroundStyle(Theme.accent)
                            .padding(.horizontal, 14).frame(height: 40)
                            .background(Theme.fill, in: Capsule())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(tray.addA11y)
                    }
                }
                .padding(.horizontal, 16).padding(.vertical, 3)
            }
            if let row = tray.active {
                ActiveSlotRowView(row: row, menu: tray.menu, removePicker: tray.removePicker, viewModel: viewModel)
                    .padding(.horizontal, 16)
            }
        }
    }
}

/// Vertical 0.5 pt line at a clipped strip edge: transparent at the top, the separator colour over the tabs' height, transparent again at the bottom.
private struct ClipHairline: View {
    var body: some View {
        LinearGradient(
            stops: [.init(color: Theme.separator.opacity(0), location: 0), .init(color: Theme.separator, location: 0.3), .init(color: Theme.separator, location: 0.7), .init(color: Theme.separator.opacity(0), location: 1)],
            startPoint: .top, endPoint: .bottom
        )
        .frame(width: 0.5)
        .allowsHitTesting(false)
    }
}

/// Concave corner where the active tab meets the panel (browser-tab style): the square's corner minus a quarter circle.
private struct TabFillet: Shape {
    let leading: Bool
    func path(in rect: CGRect) -> Path {
        var p = Path()
        if leading {
            p.move(to: CGPoint(x: rect.maxX, y: rect.minY))
            p.addArc(center: CGPoint(x: rect.minX, y: rect.minY), radius: rect.width, startAngle: .degrees(0), endAngle: .degrees(90), clockwise: false)
            p.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
        } else {
            p.move(to: CGPoint(x: rect.minX, y: rect.minY))
            p.addArc(center: CGPoint(x: rect.maxX, y: rect.minY), radius: rect.width, startAngle: .degrees(180), endAngle: .degrees(90), clockwise: true)
            p.addLine(to: CGPoint(x: rect.minX, y: rect.maxY))
        }
        p.closeSubpath()
        return p
    }
}

/// The "Multi color settings" tab (AC46): the slot tabs' geometry; a sliders icon, plus the label while active. Mirror: composeApp/.../SlotTray.kt `SettingsTabView`.
private struct SettingsTabView: View {
    let tab: SettingsTabState
    var filletStart: CGFloat = 0
    var filletEnd: CGFloat = 0

    var body: some View {
        let active = tab.active
        HStack(spacing: 8) {
            Image(systemName: "slider.horizontal.3").font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.text).frame(width: 26, height: 26)
            if active {
                Text(tab.label).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(1).frame(maxWidth: 190, alignment: .leading)
                    .transition(.opacity)
            }
        }
        .padding(.leading, 8).padding(.trailing, active ? 14 : 8)
        .frame(height: 40) // active and inactive alike: selecting a tab only widens it, it never grows vertically
        .background(
            tab.tint.map { Color.slot($0.int64Value) } ?? .clear,
            in: UnevenRoundedRectangle(topLeadingRadius: active ? 16 : 20, bottomLeadingRadius: active ? 0 : 20, bottomTrailingRadius: active ? 0 : 20, topTrailingRadius: active ? 16 : 20)
        )
        .overlay(alignment: .bottomLeading) {
            if active, filletStart > 0, let tint = tab.tint { TabFillet(leading: true).fill(Color.slot(tint.int64Value)).frame(width: filletStart, height: filletStart).offset(x: -filletStart).transition(.opacity) }
        }
        .overlay(alignment: .bottomTrailing) {
            if active, filletEnd > 0, let tint = tab.tint { TabFillet(leading: false).fill(Color.slot(tint.int64Value)).frame(width: filletEnd, height: filletEnd).offset(x: filletEnd).transition(.opacity) }
        }
        .opacity(active ? 1 : 0.85)
        .contentShape(Rectangle())
        // Inactive 40 pt tab 4 pt above the panel: its centre lines up with the 48 pt active tab.
    }
}

private struct SlotTabView: View {
    let pill: SlotPill
    /// Fillet radii where the active tab meets the panel (0 = none).
    var filletStart: CGFloat = 0
    var filletEnd: CGFloat = 0

    var body: some View {
        let active = pill.active
        HStack(spacing: 8) {
            ZStack {
                if pill.empty {
                    Circle().strokeBorder(Theme.secondary, lineWidth: 2)
                    Text(pill.number).font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.secondary)
                } else {
                    Circle().fill(Color.slot(pill.color))
                    Circle().strokeBorder(Theme.hairlineStrong, lineWidth: 1)
                    Text(pill.number).font(.system(size: 12, weight: .bold))
                        .foregroundStyle(FilamentsStateKt.isLightArgb(argb: pill.color) ? Color.black.opacity(0.8) : Color.white)
                }
            }
            .frame(width: 26, height: 26)
            if let name = pill.name {
                Text(name).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(1).frame(maxWidth: 150, alignment: .leading)
                    .transition(.opacity)
            }
        }
        .padding(.leading, 8).padding(.trailing, active ? 14 : 8)
        .frame(height: 40) // active and inactive alike: selecting a tab only widens it, it never grows vertically
        .background(
            pill.tint.map { Color.slot($0.int64Value) } ?? .clear,
            in: UnevenRoundedRectangle(topLeadingRadius: active ? 16 : 20, bottomLeadingRadius: active ? 0 : 20, bottomTrailingRadius: active ? 0 : 20, topTrailingRadius: active ? 16 : 20)
        )
        .overlay(alignment: .bottomLeading) {
            if active, filletStart > 0, let tint = pill.tint { TabFillet(leading: true).fill(Color.slot(tint.int64Value)).frame(width: filletStart, height: filletStart).offset(x: -filletStart).transition(.opacity) }
        }
        .overlay(alignment: .bottomTrailing) {
            if active, filletEnd > 0, let tint = pill.tint { TabFillet(leading: false).fill(Color.slot(tint.int64Value)).frame(width: filletEnd, height: filletEnd).offset(x: filletEnd).transition(.opacity) }
        }
        .opacity(active ? 1 : 0.85)
        .contentShape(Rectangle())
        // Inactive 40 pt tab 4 pt above the panel: its centre lines up with the 48 pt active tab.
    }
}

private struct SlotPillView: View {
    let pill: SlotPill

    var body: some View {
        HStack(spacing: 8) {
            if !pill.empty {
                Circle().fill(Color.slot(pill.color)).frame(width: 20, height: 20)
                    .overlay { Circle().strokeBorder(Theme.hairlineStrong, lineWidth: 1) }
            }
            if !pill.number.isEmpty { Text(pill.number).font(.system(size: 15, weight: .bold)).foregroundStyle(Theme.text) }
            if let name = pill.name {
                Text(name).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(1).frame(maxWidth: 180, alignment: .leading)
            }
        }
        .padding(.horizontal, 12).frame(height: 40)
        .background(pill.active ? Theme.row : Theme.fill, in: Capsule())
        .overlay {
            if pill.empty {
                Capsule().strokeBorder(Theme.secondary, style: StrokeStyle(lineWidth: 1.5, dash: [5, 4]))
            } else if pill.active {
                Capsule().strokeBorder(Theme.accent, lineWidth: 2)
            }
        }
        .contentShape(Capsule())
    }
}

private struct ActiveSlotRowView: View {
    let row: ActiveSlotRow
    let menu: SlotMenuState?
    let removePicker: SlotRemovePickerState?
    let viewModel: FilamentsViewModel
    var onTint = false

    var body: some View {
        HStack(spacing: 4) {
            VStack(alignment: .leading, spacing: 1) {
                Text(row.title).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(1)
            }
            .padding(.leading, 4)
            Spacer(minLength: 4)
            iconButton(label: row.colorA11y, enabled: true, action: { viewModel.onActiveSlotColorClicked() }) {
                Circle().fill(Color.slot(row.color)).frame(width: 24, height: 24).overlay { Circle().strokeBorder(Theme.hairlineStrong, lineWidth: 1) }
            }
            .slotMenu(menu: menu, shown: menu != nil, viewModel: viewModel)
            iconButton(label: row.moveLeftA11y, enabled: row.canMoveLeft, action: { viewModel.onActiveSlotMoved(delta: -1) }) {
                Image(systemName: "chevron.left").font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.text)
            }
            iconButton(label: row.moveRightA11y, enabled: row.canMoveRight, action: { viewModel.onActiveSlotMoved(delta: 1) }) {
                Image(systemName: "chevron.right").font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.text)
            }
            iconButton(label: row.removeA11y, enabled: row.canRemove, action: { viewModel.onActiveSlotRemoveClicked() }) {
                Image(systemName: "trash").font(.system(size: 16, weight: .medium)).foregroundStyle(row.canRemove ? Theme.accent : Theme.text)
            }
            .removePicker(picker: removePicker, viewModel: viewModel)
        }
    }

    private func iconButton<Content: View>(label: String, enabled: Bool, action: @escaping () -> Void, @ViewBuilder content: () -> Content) -> some View {
        Button(action: action) {
            content().frame(width: 40, height: 40).opacity(enabled ? 1 : 0.35)
                .background(onTint ? Theme.row.opacity(0.8) : .clear, in: Circle())
                .contentShape(Rectangle())
        }
            .buttonStyle(.plain)
            .disabled(!enabled)
            .accessibilityLabel(label)
    }
}

private extension View {
    /// The pill menu: a popover (compact adaptation keeps it a small bubble on iPhone) with the 8 colours and, when `full`, Move left / right and Remove.
    func slotMenu(menu: SlotMenuState?, shown: Bool, viewModel: FilamentsViewModel) -> some View {
        popover(
            isPresented: Binding(get: { shown && menu != nil }, set: { if !$0 { viewModel.onSlotMenuDismissed() } }),
            arrowEdge: .top
        ) {
            if let menu {
                SlotMenuView(menu: menu, viewModel: viewModel).presentationCompactAdaptation(.popover)
            }
        }
    }
}

extension View {
    /// The replacement picker of Remove on a used slot (AC6): a popover anchored to the remove button, driven by `tray.removePicker`.
    fileprivate func removePicker(picker: SlotRemovePickerState?, viewModel: FilamentsViewModel) -> some View {
        popover(
            isPresented: Binding(get: { picker != nil }, set: { if !$0 { viewModel.onSlotRemovePickerDismissed() } }),
            arrowEdge: .top
        ) {
            if let picker {
                SlotRemovePickerView(picker: picker, viewModel: viewModel).presentationCompactAdaptation(.popover)
            }
        }
    }
}

private struct SlotRemovePickerView: View {
    let picker: SlotRemovePickerState
    let viewModel: FilamentsViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(picker.title).font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.secondary).lineLimit(1)
                .padding(.horizontal, 14).padding(.top, 12).padding(.bottom, 6)
            ForEach(picker.rows, id: \.slot) { row in
                Divider()
                Button { viewModel.onSlotRemoveReplacementPicked(replacement: row.slot) } label: {
                    HStack(spacing: 10) {
                        SlotSwatchView(colors: [row.color], number: row.number, size: 26)
                        Text(row.name.isEmpty ? "-" : row.name).font(.system(size: 17)).lineLimit(1)
                        Spacer(minLength: 8)
                    }
                    .foregroundStyle(Theme.text)
                    .padding(.horizontal, 14).frame(height: 46).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            Divider()
            Button { viewModel.onSlotRemovePickerDismissed() } label: {
                HStack { Text(picker.cancelLabel).font(.system(size: 17)); Spacer() }
                    .foregroundStyle(Theme.text).padding(.horizontal, 14).frame(height: 46).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        .frame(width: 280)
    }
}

private struct SlotMenuView: View {
    let menu: SlotMenuState
    let viewModel: FilamentsViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(menu.title).font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.secondary)
                .padding(.horizontal, 14).padding(.top, 12).padding(.bottom, 6)
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: 8), spacing: 2) {
                ForEach(Array(menu.colors.enumerated()), id: \.offset) { _, option in
                    Button { viewModel.onSlotColorPicked(argb: option.argb) } label: {
                        Circle().fill(Color.slot(option.argb)).frame(width: option.selected ? 26 : 22, height: option.selected ? 26 : 22)
                            .overlay { Circle().strokeBorder(option.selected ? Theme.accent : Theme.hairlineStrong, lineWidth: option.selected ? 2 : 1) }
                            .frame(width: 30, height: 30)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(option.a11y)
                }
            }
            .padding(.horizontal, 10).padding(.bottom, 10)
            if let reset = menu.resetLabel {
                Divider()
                menuButton(reset, icon: "arrow.uturn.backward", enabled: true) { viewModel.onSlotColorReset() }
            }
        }
        .frame(width: 270)
    }

    private func menuButton(_ title: String, icon: String, enabled: Bool, destructive: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon).frame(width: 20)
                Text(title).font(.system(size: 17))
                Spacer()
            }
            .foregroundStyle(destructive && enabled ? Theme.accent : Theme.text)
            .padding(.horizontal, 14).frame(height: 46).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.4)
    }
}

/// Number of a slot that uses the row's filament, in the slot's colour.
struct SlotBadgeView: View {
    let badge: SlotBadge

    var body: some View {
        Text(badge.number)
            .font(.system(size: 10, weight: .bold))
            .foregroundStyle(FilamentsStateKt.isLightArgb(argb: badge.color) ? Color.black.opacity(0.8) : Color.white)
            .frame(width: 18, height: 18)
            .background(Color.slot(badge.color), in: Circle())
            .overlay { Circle().strokeBorder(badge.active ? Theme.accent : Theme.hairlineStrong, lineWidth: badge.active ? 2 : 1) }
            .accessibilityLabel(badge.a11y)
    }
}

extension Color {
    /// A slot colour (0xAARRGGBB from Kotlin).
    static func slot(_ argb: Int64) -> Color {
        Color(
            .sRGB,
            red: Double((argb >> 16) & 0xFF) / 255,
            green: Double((argb >> 8) & 0xFF) / 255,
            blue: Double(argb & 0xFF) / 255,
            opacity: Double((argb >> 24) & 0xFF) / 255
        )
    }
}
