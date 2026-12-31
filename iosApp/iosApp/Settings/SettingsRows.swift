import SwiftUI
import Shared

enum SettingsStyle {
    /// Hairline under the sticky toolbar: the system separator at 80 % alpha.
    static let toolbarHairline = Color(UIColor.separator).opacity(0.8)
    /// Marker gutter before the label and indent of a control under the label: 36 on both platforms (Android `SettingsGutter`).
    static let gutter: CGFloat = 36
    /// Number fields grow with the text up to this scale (Android `MAX_FIELD_TEXT_SCALE`).
    static let maxFieldTextScale: CGFloat = 1.6
    static let page = Theme.settingsPage
    static let amber = Theme.warningInk(0x8A5A00)
    static let amberFill = Theme.warningFill(0xFFF0C2)
    static let accentFill = Theme.rowSelected
    static let error = Theme.dynamic(0xBA1A1A, 0xFF7A70)
    static let field = Theme.fill
}

/// One row inside its grouped inset card. Takes the row value (not the observer) and is Equatable, so a keystroke
/// re-renders only the changed row. Mirror: Rows.kt
struct SettingsRowView: View, Equatable {
    let row: EditRow
    let first: Bool
    let last: Bool
    let flash: Bool
    let labels: EditLabels
    let editor: SettingsEditor

    static func == (lhs: SettingsRowView, rhs: SettingsRowView) -> Bool {
        lhs.row == rhs.row && lhs.first == rhs.first && lhs.last == rhs.last && lhs.flash == rhs.flash
    }

    @State private var highlight: Double = 0
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let interactive = row.enabled && !row.readOnly
        let stacked = row.kind == .areas || row.kind == .gcode
        // Large text rule (Android `isLargeText`: font scale >= 1.35, about the start of the accessibility sizes): the control moves under the label (no mid-word wrapping, no unit under the info button).
        let controlBelow = dynamicTypeSize.isAccessibilitySize && interactive && [.number, .pick, .text, .colour].contains(row.kind)
        VStack(alignment: .leading, spacing: 0) {
        HStack(alignment: stacked ? .top : .center, spacing: 0) {
            Group {
                if row.marker != .off {
                    // Accent dot = unsaved change (tap undoes), grey ring = differs from the library (tap asks to reset).
                    // End editing first: a focused field keeps its own text and would hide the restored value.
                    Button {
                        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                        editor.onMarkerTapped(rowId: row.id)
                    } label: {
                        Group {
                            if row.marker == .unsaved {
                                Circle().fill(Theme.accent)
                            } else {
                                Circle().strokeBorder(Theme.secondary.opacity(0.55), lineWidth: 1.5)
                            }
                        }
                        .frame(width: 8, height: 8).frame(width: SettingsStyle.gutter, height: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(row.markerA11y ?? "")
                } else {
                    Color.clear.frame(width: SettingsStyle.gutter, height: 44)
                }
            }
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 8) {
                    Text(row.label).font(.scaled(17)).foregroundStyle(Theme.text)
                    // AC19: an Advanced row that is read-only after a lapse (the whole row asks the paywall on tap).
                    if let badge = row.proBadge { ProBadge(label: badge, size: .row) }
                }
                if let error = row.error {
                    Text(error).font(.scaled(12)).foregroundStyle(SettingsStyle.error)
                } else if let warning = row.warning {
                    Text(warning).font(.scaled(12)).foregroundStyle(SettingsStyle.amber)
                } else if let hint = row.hint {
                    Text(hint).font(.scaled(12)).foregroundStyle(Theme.secondary)
                }
                if row.autoCapable && !row.auto_ && interactive {
                    Button { editor.onAutoCleared(rowId: row.id) } label: {
                        Text(labels.useDefault).font(.scaled(13, weight: .bold)).foregroundStyle(Theme.accent).padding(.vertical, 4)
                    }
                    .buttonStyle(.plain)
                }
                if row.kind == .areas && interactive { AreasBody(row: row, labels: labels, editor: editor) }
                if row.kind == .gcode { GcodePreview(row: row, labels: labels) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, 10)
            if !controlBelow { control(interactive: interactive, labels: labels).padding(.leading, 8) }
            Group {
                if row.hasHelp {
                    Button { editor.onHelpOpened(rowId: row.id) } label: {
                        Image(systemName: "info.circle").font(.scaled(18)).foregroundStyle(Theme.secondary).frame(width: 40, height: 44).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(labels.helpA11y)
                } else {
                    Color.clear.frame(width: 40, height: 44)
                }
            }
        }
        if controlBelow {
            control(interactive: interactive, labels: labels).padding(.leading, SettingsStyle.gutter).padding(.trailing, 12).padding(.bottom, 10)
        }
        }
        .frame(minHeight: 56)
        .animation(.easeInOut(duration: 0.25), value: row.areas.count) // adding / removing / resetting excluded areas
        .opacity(row.enabled ? 1 : 0.5)
        .modifier(ProLockedTap(active: row.proBadge != nil, rowId: row.id, editor: editor))
        // Highlight over the row colour (a second .background would sit underneath the opaque row and never show).
        .background { ZStack { Theme.row; Theme.accent.opacity(0.24 * highlight) } }
        .overlay(alignment: .bottom) { if !last { Rectangle().fill(Theme.separator).frame(height: 0.5).padding(.leading, SettingsStyle.gutter) } }
        .clipShape(UnevenRoundedRectangle(
            topLeadingRadius: first ? 22 : 0, bottomLeadingRadius: last ? 22 : 0,
            bottomTrailingRadius: last ? 22 : 0, topTrailingRadius: first ? 22 : 0
        ))
        .padding(.horizontal, 16)
        .padding(.bottom, last ? 12 : 0)
        // initial: a search result's row is created on the pushed page with the flag already set (onChange alone never fired).
        // Double pulse, then a fade.
        .onChange(of: flash, initial: true) { _, on in
            guard on else { return }
            highlight = 0
            withAnimation(.easeOut(duration: 0.2)) { highlight = 1 } completion: {
                withAnimation(.easeInOut(duration: 0.25)) { highlight = 0.25 } completion: {
                    withAnimation(.easeOut(duration: 0.2)) { highlight = 1 } completion: {
                        withAnimation(.easeOut(duration: 1.2)) { highlight = 0 }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func control(interactive: Bool, labels: EditLabels) -> some View {
        switch row.kind {
        case .areas where interactive:
            EmptyView()
        case .gcode:
            if interactive {
                Button { editor.onGcodeEditRequested(rowId: row.id) } label: {
                    Text(labels.edit).font(.scaled(15, weight: .bold)).foregroundStyle(Theme.accent).frame(minHeight: 44).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        case .number where interactive:
            HStack(spacing: 8) {
                NumberField(row: row, editor: editor, doneLabel: labels.done, narrow: row.unitSwitch != nil)
                if let unitSwitch = row.unitSwitch {
                    UnitSwitchView(unitSwitch: unitSwitch) { editor.onUnitSwitched(rowId: row.id) }
                }
            }
        case .toggle:
            Toggle("", isOn: Binding(get: { row.checked }, set: { editor.onToggled(rowId: row.id, on: $0) }))
                .labelsHidden().tint(Theme.accentFill).disabled(!interactive)
        case .pick where interactive:
            Button { editor.onPickerOpened(rowId: row.id) } label: { pickLabel }
                .buttonStyle(.plain)
        case .colour where interactive:
            ColourControl(row: row, labels: labels, editor: editor)
        case .text where interactive:
            TextRowField(row: row, editor: editor)
        default:
            Text(row.value).font(.scaled(17)).foregroundStyle(Theme.secondary).lineLimit(1).frame(maxWidth: 190, alignment: .trailing)
        }
    }

    private var pickLabel: some View {
        HStack(spacing: 4) {
            Text(row.value).font(.scaled(17)).lineLimit(1)
            Image(systemName: "chevron.up.chevron.down").font(.scaled(12, weight: .semibold))
        }
        .foregroundStyle(Theme.accent)
        .frame(minHeight: 44)
    }
}

struct UnitSwitchView: View {
    let unitSwitch: UnitSwitch
    let onSwitch: () -> Void

    var body: some View {
        SegmentedControl(options: unitSwitch.options, selected: Int(unitSwitch.index), capsule: true, enabled: unitSwitch.enabled) { index in
            _ = index; onSwitch() // any tap on the control toggles
        }
        .opacity(unitSwitch.enabled ? 1 : 0.4)
        .fixedSize()
        .layoutPriority(2)
    }
}

/// Segmented control shared by Simple | Advanced and mm | %: the white thumb slides to the selected segment
/// (UI-only animation); a tap calls `onSelect` immediately.
struct SegmentedControl: View {
    let options: [String]
    let selected: Int
    var capsule = true
    var enabled = true
    /// Pro badge text per option (nil = none), drawn after the label.
    var badges: [String?] = []
    let onSelect: (Int) -> Void
    @Namespace private var thumb

    var body: some View {
        HStack(spacing: 0) {
            ForEach(Array(options.enumerated()), id: \.offset) { index, option in
                let isSelected = index == selected
                Button { onSelect(index) } label: {
                    HStack(spacing: 4) {
                        Text(option)
                            .lineLimit(1).fixedSize()
                            .font(.scaled(12, weight: isSelected ? .bold : .medium))
                            .foregroundStyle(isSelected ? Theme.accent : Theme.text)
                        if index < badges.count, let badge = badges[index] { ProBadge(label: badge, size: .small) }
                    }
                        .padding(.horizontal, capsule ? 10 : 12).padding(.vertical, 7)
                        .background {
                            if isSelected { thumbShape.fill(Theme.elevated).matchedGeometryEffect(id: "thumb", in: thumb) }
                        }
                }
                .buttonStyle(.plain)
                .disabled(!enabled)
            }
        }
        .padding(2)
        .background(SettingsStyle.accentFill, in: containerShape)
        .animation(.easeInOut(duration: 0.2), value: selected)
    }

    private var thumbShape: AnyShape { capsule ? AnyShape(Capsule()) : AnyShape(RoundedRectangle(cornerRadius: 8)) }
    private var containerShape: AnyShape { capsule ? AnyShape(Capsule()) : AnyShape(RoundedRectangle(cornerRadius: 10)) }
}

struct SwatchView: View {
    let hex: String?
    let size: CGFloat
    var ring = false

    var body: some View {
        Circle()
            .fill(Self.color(hex) ?? Color.clear)
            .frame(width: size, height: size)
            .overlay { Circle().stroke(ring ? Theme.accent : Theme.hairlineStrong, lineWidth: ring ? 3 : 1) }
    }

    static func color(_ hex: String?) -> Color? {
        guard let hex else { return nil }
        let digits = hex.hasPrefix("#") ? String(hex.dropFirst()) : hex
        guard digits.count == 6, let value = UInt32(digits, radix: 16) else { return nil }
        return Color(hex: value)
    }
}

private struct ColourControl: View {
    let row: EditRow
    let labels: EditLabels
    let editor: SettingsEditor
    @State private var open = false

    var body: some View {
        Button { open = true } label: {
            HStack(spacing: 8) {
                SwatchView(hex: row.swatchHex, size: 22)
                Text(row.value).font(.scaled(17, weight: .medium)).lineLimit(1)
                Image(systemName: "chevron.right").font(.scaled(12, weight: .semibold))
            }
            .foregroundStyle(Theme.accent)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .sheet(isPresented: $open) {
            ColourSheet(row: row, labels: labels, editor: editor, onClose: { open = false })
                .presentationDetents([.medium])
        }
    }
}

private struct GcodePreview: View {
    let row: EditRow
    let labels: EditLabels

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if row.gcodePreview.isEmpty {
                Text(labels.gcodeEmpty).font(.scaled(15)).foregroundStyle(Theme.secondary)
            } else {
                ForEach(Array(row.gcodePreview.enumerated()), id: \.offset) { _, line in
                    Text(line.isEmpty ? " " : line).font(.scaled(12, design: .monospaced)).foregroundStyle(Theme.text).lineLimit(1)
                }
                if let more = row.gcodeMoreLines { Text(more).font(.scaled(12)).foregroundStyle(Theme.secondary) }
            }
        }
        .padding(.top, 4).padding(.trailing, 12)
    }
}

/// Excluded areas: a line of four cells + remove per area, the area error under it, then "Add area".
private struct AreasBody: View {
    let row: EditRow
    let labels: EditLabels
    let editor: SettingsEditor

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(row.areas, id: \.index) { area in
                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 6) {
                        AreaCellField(row: row, area: area, cell: "x", value: area.x, editor: editor, doneLabel: labels.done)
                        AreaCellField(row: row, area: area, cell: "y", value: area.y, editor: editor, doneLabel: labels.done)
                        AreaCellField(row: row, area: area, cell: "w", value: area.w, editor: editor, doneLabel: labels.done)
                        AreaCellField(row: row, area: area, cell: "d", value: area.d, editor: editor, doneLabel: labels.done)
                        Button { editor.onAreaRemoved(rowId: row.id, index: area.index) } label: {
                            Image(systemName: "minus.circle.fill").font(.scaled(22)).foregroundStyle(Theme.accent).frame(width: 36, height: 36).contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("\(labels.removeAreaA11y) \(Int(area.index) + 1)")
                    }
                    if let error = area.error { Text(error).font(.scaled(12)).foregroundStyle(SettingsStyle.error) }
                }
            }
            Button { editor.onAreaAdded(rowId: row.id) } label: {
                HStack(spacing: 6) {
                    Image(systemName: "plus").font(.scaled(14, weight: .bold))
                    Text(labels.addArea).font(.scaled(15, weight: .bold))
                }
                .foregroundStyle(Theme.accent)
                .padding(.vertical, 8)
            }
            .buttonStyle(.plain)
        }
        .padding(.top, 4).padding(.trailing, 12)
    }
}

/// One X / Y / W / D cell: same text input contract as number rows, per cell.
private struct AreaCellField: View {
    let row: EditRow
    let area: AreaRow
    let cell: String
    let value: String
    let editor: SettingsEditor
    let doneLabel: String
    @State private var text = ""
    @State private var seeded = ""
    @FocusState private var focused: Bool
    private var failed: Bool { area.errorCell == cell }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(cell.uppercased()).font(.scaled(10, weight: .bold)).foregroundStyle(Theme.secondary)
            TextField("", text: Binding(get: { focused ? text : value }, set: { text = $0 }))
                .focused($focused)
                .keyboardType(.decimalPad)
                .font(.scaled(15))
                .foregroundStyle(failed ? SettingsStyle.error : Theme.text)
                .frame(minHeight: 24)
        }
        .padding(.horizontal, 8).padding(.vertical, 4)
        .frame(maxWidth: .infinity)
        .background(SettingsStyle.field, in: RoundedRectangle(cornerRadius: 8))
        .overlay { if failed { RoundedRectangle(cornerRadius: 8).stroke(SettingsStyle.error, lineWidth: 1.5) } }
        .accessibilityLabel("\(row.label) \(Int(area.index) + 1) \(cell)")
        .onChange(of: focused) { _, isFocused in
            if isFocused {
                text = value
                seeded = value
            } else {
                editor.onTextCommitted(rowId: row.id)
            }
        }
        .onChange(of: text) { _, next in
            guard focused, next != seeded else { return }
            seeded = next
            editor.onAreaCellChanged(rowId: row.id, index: area.index, cell: cell, text: next)
        }
    }
}

/// Number field per the text input contract: while focused the text lives in `text`, every change goes to
/// `onTextChanged`, blur / Done commits; unfocused it shows `row.value`.
private struct NumberField: View {
    let row: EditRow
    let editor: SettingsEditor
    let doneLabel: String
    var narrow = false
    @State private var text = ""
    @State private var seeded = ""
    @FocusState private var focused: Bool
    @ScaledMetric(relativeTo: .body) private var textScale: CGFloat = 1

    var body: some View {
        let widthScale = min(max(textScale, 1), SettingsStyle.maxFieldTextScale)
        let placeholder = row.auto_ && !focused
        HStack(spacing: 4) {
            TextField("", text: Binding(get: { focused ? text : row.value }, set: { text = $0 }))
                .focused($focused)
                .keyboardType(.decimalPad)
                .multilineTextAlignment(.trailing)
                .font(.scaled(17))
                .italic(placeholder)
                .foregroundStyle(row.error != nil ? SettingsStyle.error : (placeholder ? Theme.secondary : Theme.text))
                .lineLimit(1).minimumScaleFactor(0.6)
                .frame(minWidth: (narrow ? 56 : 72) * widthScale, maxWidth: (narrow ? 64 : 72) * widthScale)
            if !row.unit.isEmpty && !narrow {
                Text(row.unit).font(.scaled(13)).foregroundStyle(Theme.secondary).lineLimit(1).fixedSize()
            }
        }
        .padding(.horizontal, 12)
        .frame(minHeight: 40)
        .background(SettingsStyle.field, in: RoundedRectangle(cornerRadius: 10))
        .overlay { if row.error != nil { RoundedRectangle(cornerRadius: 10).stroke(SettingsStyle.error, lineWidth: 1.5) } }
        .onChange(of: focused) { _, isFocused in
            if isFocused {
                let seed = row.auto_ ? "" : row.value
                text = seed
                seeded = seed
            } else {
                editor.onTextCommitted(rowId: row.id)
            }
        }
        .onChange(of: text) { _, next in
            guard focused, next != seeded else { return }
            seeded = next
            editor.onTextChanged(rowId: row.id, text: next)
        }
    }
}

private struct TextRowField: View {
    let row: EditRow
    let editor: SettingsEditor
    @State private var text = ""
    @State private var seeded = ""
    @FocusState private var focused: Bool

    var body: some View {
        TextField("", text: Binding(get: { focused ? text : row.value }, set: { text = $0 }))
            .focused($focused)
            .submitLabel(.done)
            .multilineTextAlignment(.trailing)
            .font(.scaled(17))
            .foregroundStyle(row.error != nil ? SettingsStyle.error : Theme.text)
            .lineLimit(1)
            .padding(.horizontal, 12)
            .frame(width: 190, alignment: .trailing)
            .frame(minHeight: 40)
            // Same bordered field as the number inputs.
            .background(SettingsStyle.field, in: RoundedRectangle(cornerRadius: 10))
            .overlay { if row.error != nil { RoundedRectangle(cornerRadius: 10).stroke(SettingsStyle.error, lineWidth: 1.5) } }
            .onChange(of: focused) { _, isFocused in
                if isFocused {
                    text = row.value
                    seeded = row.value
                } else {
                    editor.onTextCommitted(rowId: row.id)
                }
            }
            .onChange(of: text) { _, next in
                guard focused, next != seeded else { return }
                seeded = next
                editor.onTextChanged(rowId: row.id, text: next)
            }
            .onSubmit { focused = false }
    }
}

/// AC19: a tap anywhere on a row that is read-only after a lapse asks the paywall; other rows are left untouched.
private struct ProLockedTap: ViewModifier {
    let active: Bool
    let rowId: String
    let editor: SettingsEditor

    func body(content: Content) -> some View {
        if active {
            content.contentShape(Rectangle()).onTapGesture { editor.onProLockedTapped(rowId: rowId) }
        } else {
            content
        }
    }
}
