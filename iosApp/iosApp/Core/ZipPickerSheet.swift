import SwiftUI
import Shared

/// ZIP picker (zip-picker spec AC1 to AC12): the ZIP's models as one tree in a system sheet (NavigationStack, Cancel leading,
/// Import trailing, full height (large detent only)). Stateless: renders the flat row list of `ZipPickerState`; swipe down = dismiss.
/// Mirror: composeApp/.../ui/common/ZipPickerSheet.kt
extension View {
    func zipPickerSheet(
        state: ZipPickerState?,
        onEntryToggled: @escaping (String) -> Void,
        onFolderExpandToggled: @escaping (String) -> Void,
        onSelectAllToggled: @escaping () -> Void,
        onImport: @escaping () -> Void,
        onDismiss: @escaping () -> Void
    ) -> some View {
        sheet(isPresented: Binding(get: { state != nil }, set: { if !$0 { onDismiss() } })) {
            if let state {
                ZipPickerSheet(
                    state: state,
                    onEntryToggled: onEntryToggled,
                    onFolderExpandToggled: onFolderExpandToggled,
                    onSelectAllToggled: onSelectAllToggled,
                    onImport: onImport,
                    onDismiss: onDismiss
                )
                .presentationDetents([.large])
            }
        }
    }
}

private let maxIndentDepth = 4

struct ZipPickerSheet: View {
    let state: ZipPickerState
    let onEntryToggled: (String) -> Void
    let onFolderExpandToggled: (String) -> Void
    let onSelectAllToggled: () -> Void
    let onImport: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Button(action: onSelectAllToggled) {
                        HStack(spacing: 12) {
                            CheckBox(state: state.selectAll)
                                .accessibilityHidden(true)
                            Text(state.selectAllLabel).font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.text)
                            Spacer()
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(state.selectAllAccessibilityLabel)
                }
                Section {
                    ForEach(state.rows, id: \.id) { row in
                        ZipRow(row: row, onEntryToggled: onEntryToggled, onFolderExpandToggled: onFolderExpandToggled)
                    }
                } footer: {
                    if let hint = state.hint {
                        Text(hint).font(.system(size: 14)).foregroundStyle(.red)
                    }
                }
            }
            .listStyle(.insetGrouped)
            .navigationTitle(state.title)
            .navigationSubtitle(state.subtitle)
            .navigationBarTitleDisplayMode(.large)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(state.cancelLabel, role: .cancel, action: onDismiss)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(state.importLabel, role: .confirm, action: onImport)
                        .disabled(!state.importEnabled)
                        .buttonStyle(.glassProminent).tint(Theme.accentFill).foregroundStyle(Theme.onAccent)
                }
            }
        }
        .tint(Theme.accent)
    }
}

private struct ZipRow: View {
    let row: ZipPickerRowState
    let onEntryToggled: (String) -> Void
    let onFolderExpandToggled: (String) -> Void

    var body: some View {
        HStack(spacing: 8) {
            if row.isFolder {
                Button { onFolderExpandToggled(row.id) } label: {
                    Image(systemName: row.expanded ? "chevron.down" : "chevron.right")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(Theme.secondary)
                        .frame(width: 24, height: 32)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.borderless)
                .accessibilityLabel(row.expandAccessibilityLabel ?? "")
            } else {
                Color.clear.frame(width: 24, height: 1)
            }
            Button { onEntryToggled(row.id) } label: {
                CheckBox(state: row.check).frame(width: 32, height: 32).contentShape(Rectangle())
            }
            .buttonStyle(.borderless)
            .accessibilityLabel(row.checkAccessibilityLabel)
            Button {
                if row.isFolder { onFolderExpandToggled(row.id) } else { onEntryToggled(row.id) }
            } label: {
                HStack(spacing: 8) {
                    Text(row.name)
                        .font(.system(size: 16, weight: row.isFolder ? .medium : .regular))
                        .foregroundStyle(Theme.text)
                        .lineLimit(1)
                        .truncationMode(.middle)
                    Spacer(minLength: 8)
                    Text(row.detail).font(.system(size: 14)).foregroundStyle(Theme.secondary)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.borderless)
            .accessibilityHidden(true)
        }
        .padding(.leading, CGFloat(min(Int(row.depth), maxIndentDepth)) * 18)
    }
}

private struct CheckBox: View {
    let state: CheckState

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: 22))
            .foregroundStyle(state == .unchecked ? Theme.control : Theme.accent)
    }

    private var symbol: String {
        switch state {
        case .checked: return "checkmark.square.fill"
        case .partial: return "minus.square.fill"
        default: return "square"
        }
    }
}
