import SwiftUI
import Shared

/// Presets + custom hex. Edits are live (`onColourPicked`); Cancel restores the value from opening; Done is off while the hex is invalid.
struct ColourSheet: View {
    let row: EditRow
    let labels: EditLabels
    let editor: SettingsEditor
    let onClose: () -> Void
    @State private var original = ""
    @State private var text = ""
    @State private var seeded = ""
    @FocusState private var focused: Bool

    var body: some View {
        NavigationStack {
            colourBody
                .background(SettingsStyle.page)
                .navigationTitle(labels.colourTitle)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(labels.cancel, role: .cancel) {
                            editor.onColourPicked(rowId: row.id, hex: original)
                            onClose()
                        }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(labels.done, role: .confirm, action: onClose).disabled(row.error != nil).buttonStyle(.glassProminent).tint(Theme.accentFill).foregroundStyle(Theme.onAccent)
                    }
                }
        }
        .tint(Theme.accent)
        .onAppear {
            original = row.value
            text = String(row.value.drop(while: { $0 == "#" }))
            seeded = text
        }
        .onChange(of: text) { _, next in
            let cleaned = String(next.drop(while: { $0 == "#" }).prefix(8)).uppercased()
            if cleaned != next { text = cleaned; return }
            guard cleaned != seeded else { return }
            seeded = cleaned
            editor.onColourPicked(rowId: row.id, hex: "#" + cleaned)
        }
    }

    private var colourBody: some View {
        let columns = Array(repeating: GridItem(.flexible(), spacing: 0), count: 5)
        return VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    LazyVGrid(columns: columns, spacing: 12) {
                        ForEach(labels.colourPresets, id: \.hex) { preset in
                            Button {
                                text = String(preset.hex.dropFirst())
                                seeded = text
                                editor.onColourPicked(rowId: row.id, hex: preset.hex)
                            } label: {
                                VStack(spacing: 4) {
                                    SwatchView(hex: preset.hex, size: 40, ring: preset.hex.caseInsensitiveCompare(row.value) == .orderedSame)
                                    Text(preset.name).font(.scaled(11)).foregroundStyle(Theme.secondary)
                                }
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.top, 4) // the selection ring overflows the swatch; the scroll view clips it otherwise
                    Text(labels.colourCustom).font(.scaled(13, weight: .bold)).foregroundStyle(Theme.secondary)
                    HStack(spacing: 8) {
                        SwatchView(hex: row.swatchHex, size: 24)
                        Text("#").font(.scaled(17)).foregroundStyle(Theme.secondary)
                        TextField("", text: $text)
                            .focused($focused)
                            .font(.scaled(17, design: .monospaced))
                            .textInputAutocapitalization(.characters)
                            .autocorrectionDisabled()
                            .foregroundStyle(row.error != nil ? SettingsStyle.error : Theme.text)
                    }
                    .padding(.horizontal, 12).frame(height: 48)
                    .background(Theme.row, in: RoundedRectangle(cornerRadius: 12))
                    .overlay { if row.error != nil { RoundedRectangle(cornerRadius: 12).stroke(SettingsStyle.error, lineWidth: 1.5) } }
                    if let error = row.error { Text(error).font(.scaled(12)).foregroundStyle(SettingsStyle.error) }
                }
                .padding(.horizontal, 16).padding(.bottom, 16)
            }
        }
    }
}

/// Options with descriptions and a check on the selected one; searchable adds a search field (bottom).
struct PickerSheet: View {
    let picker: PickerState
    let labels: EditLabels
    let editor: SettingsEditor
    @State private var query = ""

    var body: some View {
        NavigationStack {
            pickerBody
                .background(SettingsStyle.page)
                .navigationTitle(picker.title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(labels.cancel, role: .cancel) { editor.onPickerDismissed() }
                    }
                }
        }
        .tint(Theme.accent)
    }

    private var pickerBody: some View {
        VStack(spacing: 0) {
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(picker.options, id: \.id) { option in
                        let selected = option.id == picker.selectedId
                        Button { editor.onOptionPicked(optionId: option.id) } label: {
                            HStack(spacing: 12) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(option.label).font(.scaled(17, weight: selected ? .bold : .regular)).foregroundStyle(option.enabled ? Theme.text : Theme.secondary.opacity(0.6))
                                    if let description = option.description_ {
                                        Text(description).font(.scaled(12)).foregroundStyle(Theme.secondary)
                                    }
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                if selected { Image(systemName: "checkmark").foregroundStyle(Theme.accent) }
                            }
                            .padding(.horizontal, 16).padding(.vertical, 10)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .disabled(!option.enabled)
                        if option.id != picker.options.last?.id { Divider().padding(.leading, 16) }
                    }
                }
                .background(Theme.row, in: RoundedRectangle(cornerRadius: 16))
                .padding(.horizontal, 16)
            }
            if picker.searchable {
                HStack(spacing: 10) {
                    Image(systemName: "magnifyingglass").foregroundStyle(Theme.secondary)
                    TextField(labels.pickerSearch, text: $query)
                        .autocorrectionDisabled()
                        .textInputAutocapitalization(.never)
                }
                .padding(.horizontal, 16).frame(height: 48)
                .background(Theme.row, in: Capsule())
                .padding(16)
                .onChange(of: query) { _, next in editor.onPickerQueryChanged(query: next) }
            }
        }
    }
}

/// Help sheet of one row: grabber (from the presentation), native toolbar (title, "Section > Group" subtitle, Done), text, range line.
struct HelpSheet: View {
    let help: HelpState
    let labels: EditLabels
    let editor: SettingsEditor

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    Text(help.text).font(.scaled(17)).foregroundStyle(Theme.text)
                    if let range = help.rangeLine {
                        Text(range).font(.scaled(15)).foregroundStyle(Theme.text)
                            .padding(12).frame(maxWidth: .infinity, alignment: .leading)
                            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12))
                            .padding(.top, 8)
                    }
                }
                .padding(.horizontal, 20).padding(.top, 20).padding(.bottom, 24)
            }
            .background(SettingsStyle.page.ignoresSafeArea())
            .navigationTitle(help.title)
            .navigationSubtitle(help.path)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(labels.done) { editor.onHelpDismissed() }
                }
            }
        }
        .tint(Theme.accent)
    }
}
