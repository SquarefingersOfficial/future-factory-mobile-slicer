import SwiftUI
import Shared

/// "Match filaments" (multi-color AC38 to AC41): the file, notes, one row per file filament with the slot it goes to (tap = filament picker), Import / Cancel.
/// Mirror: composeApp/.../ui/editor/MatchFilamentsUi.kt
struct MatchFilamentsSheet: View {
    let state: MatchFilamentsState
    let vm: EditorViewModel

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 12) {
                        Image(systemName: "doc").font(.system(size: 18)).foregroundStyle(Theme.text)
                            .frame(width: 40, height: 40)
                            .background(Theme.row, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                        VStack(alignment: .leading, spacing: 1) {
                            Text(state.fileName).font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.text).lineLimit(1)
                            Text(state.sub).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                        }
                    }
                    ForEach(Array(state.notes.enumerated()), id: \.offset) { _, note in
                        Text(note.text).font(.system(size: 14))
                            .foregroundStyle(note.warning ? Theme.warningInk(0x8A4B00) : Theme.dynamic(0x3C3C43, 0xD1D1D6))
                            .fixedSize(horizontal: false, vertical: true)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(14)
                            .background(note.warning ? Theme.warningFill(0xFFF4E5) : Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    Text(state.sectionTitle).font(.system(size: 13)).foregroundStyle(Theme.secondary).padding(.leading, 4).padding(.top, 4)
                    VStack(spacing: 0) {
                        ForEach(Array(state.rows.enumerated()), id: \.offset) { index, row in
                            MatchRowView(row: row, state: state, vm: vm)
                            if index != state.rows.count - 1 { Divider().padding(.leading, 14) }
                        }
                    }
                    .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .padding(.horizontal, 16).padding(.top, 8).padding(.bottom, 12)
            }
            .background(Theme.page)
            .safeAreaInset(edge: .bottom) {
                Button { vm.onMatchImportClicked() } label: {
                    Text(state.importLabel).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent).lineLimit(1)
                        .frame(maxWidth: .infinity).frame(height: 52)
                        .background(Theme.accentFill, in: .capsule).accentGlow()
                }
                .padding(.horizontal, 16).padding(.vertical, 8)
            }
            .navigationTitle(state.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(state.cancelLabel) { vm.onMatchCancelled() }
                }
            }
        }
        .sheet(isPresented: Binding(
            get: { state.picker != nil },
            set: { if !$0 && state.picker != nil { vm.onMatchPickerDismissed() } }
        )) {
            if let picker = state.picker { MatchPickerView(picker: picker, vm: vm) }
        }
    }
}

private struct MatchRowView: View {
    let row: MatchRowState
    let state: MatchFilamentsState
    let vm: EditorViewModel

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                Circle().fill(Color(argb: row.fileColor)).frame(width: 28, height: 28)
                    .overlay(Circle().stroke(Theme.hairlineStrong, lineWidth: 1))
                VStack(alignment: .leading, spacing: 1) {
                    Text(row.name).font(.system(size: 15, weight: .medium)).foregroundStyle(Theme.text).lineLimit(1)
                    if !row.sub.isEmpty { Text(row.sub).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1) }
                }
                Spacer(minLength: 0)
            }
            Button { vm.onMatchSlotTapped(row: row.index) } label: {
                HStack(spacing: 8) {
                    SlotSwatchView(colors: [row.slotColor], number: row.slotNumber, size: 24)
                    Text(row.slotName).font(.system(size: 15)).foregroundStyle(Theme.text).lineLimit(1)
                    Spacer(minLength: 4)
                    if let tag = row.tag {
                        Text(tag).font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.accent)
                            .padding(.horizontal, 8).padding(.vertical, 2)
                            .background(Theme.accent.opacity(0.12), in: .capsule)
                    }
                    Image(systemName: "chevron.up.chevron.down").font(.system(size: 11, weight: .semibold)).foregroundStyle(Theme.secondary)
                }
                .padding(.horizontal, 12).frame(minHeight: 40)
                .background(Theme.page, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(row.a11y)
        }
        .padding(.horizontal, 14).padding(.vertical, 12)
    }
}

/// The filament picker of a row (AC39): search, "Your filaments", "Library", "Same as slot N"; a sheet over the Match sheet with a NavigationStack,
/// like the Filaments "+" list. Mirror: composeApp/.../ui/editor/MatchFilamentsUi.kt `MatchPickerSheet`.
private struct MatchPickerView: View {
    let picker: MatchPickerState
    let vm: EditorViewModel

    var body: some View {
        NavigationStack {
            List {
                if let none = picker.noResults {
                    Text(none).font(.system(size: 15)).foregroundStyle(Theme.secondary)
                        .frame(maxWidth: .infinity).listRowBackground(Color.clear)
                }
                if !picker.yours.isEmpty {
                    Section(picker.yoursTitle) {
                        ForEach(picker.yours, id: \.ref) { row in choiceRow(row) }
                    }
                }
                if !picker.same.isEmpty {
                    Section(picker.sameTitle) {
                        ForEach(picker.same, id: \.slot) { row in
                            Button { vm.onMatchSlotPicked(slot: row.slot) } label: {
                                HStack(spacing: 12) {
                                    SlotSwatchView(colors: [row.color], number: row.number, size: 28)
                                    VStack(alignment: .leading, spacing: 1) {
                                        HStack(spacing: 8) {
                                            Text(row.title).font(.system(size: 17)).lineLimit(1)
                                            if let badge = row.badge { ProBadge(label: badge, size: .row) }
                                        }
                                        Text(row.name).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1)
                                    }
                                    Spacer(minLength: 8)
                                    if row.current { Image(systemName: "checkmark").font(.system(size: 14, weight: .bold)).foregroundStyle(Theme.accent) }
                                }
                                .foregroundStyle(Theme.text)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
                if !picker.library.isEmpty {
                    Section(picker.libraryTitle) {
                        ForEach(picker.library, id: \.ref) { row in choiceRow(row) }
                    }
                }
            }
            .searchable(
                text: Binding(get: { picker.query }, set: { vm.onMatchSearchChanged(query: $0) }),
                placement: .navigationBarDrawer(displayMode: .always),
                prompt: picker.searchPlaceholder
            )
            .autocorrectionDisabled()
            .textInputAutocapitalization(.never)
            .navigationTitle(picker.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(picker.cancelLabel) { vm.onMatchPickerDismissed() }
                }
            }
        }
        .tint(Theme.accent)
        .foregroundStyle(Theme.text)
    }

    private func choiceRow(_ row: MatchChoiceRow) -> some View {
        Button { vm.onMatchFilamentPicked(ref: row.ref) } label: {
            HStack(spacing: 12) {
                Circle().fill(Color(argb: row.color)).frame(width: 28, height: 28)
                    .overlay(Circle().stroke(Theme.hairlineStrong, lineWidth: 1))
                VStack(alignment: .leading, spacing: 1) {
                    Text(row.name).font(.system(size: 17)).lineLimit(1)
                    if !row.subtitle.isEmpty { Text(row.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1) }
                }
                Spacer(minLength: 8)
                if let tag = row.tag {
                    Text(tag).font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.accent)
                        .padding(.horizontal, 8).padding(.vertical, 2)
                        .background(Theme.accent.opacity(0.12), in: .capsule)
                }
                if row.current { Image(systemName: "checkmark").font(.system(size: 14, weight: .bold)).foregroundStyle(Theme.accent) }
            }
            .foregroundStyle(Theme.text)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
