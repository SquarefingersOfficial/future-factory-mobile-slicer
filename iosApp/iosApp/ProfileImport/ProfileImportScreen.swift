import SwiftUI
import Shared

/// The import flow pages: help, Reading, the list (Choosing / Importing), Done, error. Own `NavigationStack`
/// (the host presents it in its own cover), Cancel in the toolbar, inline title. Renders `state`, forwards intents. No logic.
/// Mirror: composeApp/.../ui/profileimport/ProfileImportScreen.kt
struct ProfileImportScreen: View {
    let state: ProfileImportState
    let viewModel: ProfileImportViewModel

    var body: some View {
        // Kotlin owns the page stack (state.pages): pushes only, no back button (Cancel instead), so the path setter has nothing to do.
        let pages = state.pages
        NavigationStack(path: Binding(get: { pages.dropFirst().map { Int($0.index) } }, set: { _ in })) {
            page(pages.first?.phase ?? state.phase, title: pages.first?.title ?? state.title)
                .navigationDestination(for: Int.self) { index in
                    if index < pages.count { page(pages[index].phase, title: pages[index].title) }
                }
        }
        .tint(Theme.accent)
        .foregroundStyle(Theme.text)
        .interactiveDismissDisabled(state.busy)
        // A swipe down is Cancel (Kotlin ignores it while importing); the cover itself is only closed by state.
    }

    @ViewBuilder
    private func page(_ phase: ImportPhase, title: String) -> some View {
        Group {
            switch phase {
            case .done:
                MessagePage(icon: "checkmark", error: false, title: state.doneTitle, message: state.doneMessage,
                            primary: state.doneLabel, onPrimary: { viewModel.onDone() }, secondary: nil, onSecondary: {})
            case .failed:
                MessagePage(icon: "exclamationmark.circle", error: true, title: state.errorTitle, message: state.errorMessage,
                            primary: state.okLabel, onPrimary: { viewModel.onDone() },
                            secondary: state.howToExportLabel, onSecondary: { viewModel.onHowToExport() })
            case .help:
                HelpPage(state: state, viewModel: viewModel)
            case .reading:
                VStack(spacing: 0) {
                    FileRow(state: state)
                    ProgressView().controlSize(.large).padding(.top, 48)
                    Spacer()
                }
            default:
                ListPage(state: state, viewModel: viewModel)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Theme.page.ignoresSafeArea())
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden(true)
        .toolbar {
            if phase != .done && phase != .failed {
                ToolbarItem(placement: .topBarLeading) {
                    Button(state.cancelLabel) { viewModel.onCancel() }.disabled(!state.cancelEnabled)
                }
            }
        }
    }
}

private struct FileRow: View {
    let state: ProfileImportState

    var body: some View {
        HStack(spacing: 12) {
            RoundedRectangle(cornerRadius: 10).fill(Theme.accent.opacity(0.14)).frame(width: 36, height: 36)
                .overlay(Image(systemName: "arrow.down.doc").font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.accent))
            VStack(alignment: .leading, spacing: 1) {
                Text(state.fileName).font(.system(size: 15, weight: .semibold)).lineLimit(1)
                Text(state.fileSubtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary)
            }
            Spacer()
        }
        .padding(.horizontal, 14).padding(.vertical, 10)
        .background(Theme.row, in: RoundedRectangle(cornerRadius: 16))
        .padding(.horizontal, 16).padding(.top, 8)
    }
}

private struct ListPage: View {
    let state: ProfileImportState
    let viewModel: ProfileImportViewModel

    var body: some View {
        VStack(spacing: 0) {
            FileRow(state: state)
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(state.groups.enumerated()), id: \.offset) { _, group in
                        GroupView(group: group, viewModel: viewModel)
                    }
                    if let skipped = state.skipped {
                        SkippedView(skipped: skipped, onToggle: { viewModel.onSkippedToggled() })
                    }
                }
                .padding(.horizontal, 16).padding(.bottom, 16)
            }
            .opacity(state.busy ? 0.5 : 1)
            Button { viewModel.onImportClicked() } label: {
                HStack(spacing: 10) {
                    if state.busy { ProgressView().tint(Theme.onAccent) }
                    Text(state.importLabel).font(.system(size: 17, weight: .semibold))
                }
                .foregroundStyle(Theme.onAccent).frame(maxWidth: .infinity).frame(height: 52)
                .background(Theme.accentFill.opacity(state.importEnabled || state.busy ? 1 : 0.4), in: .capsule).accentGlow(state.importEnabled || state.busy)
            }
            .disabled(!state.importEnabled)
            .padding(.horizontal, 16).padding(.vertical, 12)
        }
    }
}

private struct GroupView: View {
    let group: ImportGroupState
    let viewModel: ProfileImportViewModel

    var body: some View {
        Text(group.title).font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.secondary)
            .padding(.leading, 4).padding(.top, 16).padding(.bottom, 6)
        let rows = group.rows
        VStack(spacing: 0) {
            ForEach(Array(rows.enumerated()), id: \.element.id) { index, row in
                RowView(row: row, viewModel: viewModel)
                if index < rows.count - 1 { Divider().padding(.leading, 52) }
            }
        }
        .background(Theme.row, in: RoundedRectangle(cornerRadius: 16))
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }
}

private struct RowView: View {
    let row: ImportRowState
    let viewModel: ProfileImportViewModel

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: row.checked ? "checkmark.circle.fill" : "circle")
                .font(.system(size: 22))
                .foregroundStyle(row.checked ? Theme.accent : Theme.secondary.opacity(0.6))
                .padding(.top, 2)
            VStack(alignment: .leading, spacing: 2) {
                Text(row.title).font(.system(size: 17, weight: .semibold))
                if !row.detail.isEmpty { Text(row.detail).font(.system(size: 13)).foregroundStyle(Theme.secondary) }
                if let based = row.basedOn { Text(based).font(.system(size: 13)).foregroundStyle(Theme.secondary) }
                if let status = row.statusText {
                    Text(status).font(.system(size: 13)).foregroundStyle(row.warning ? Color.red : Theme.secondary).padding(.top, 2)
                }
                if let conflict = row.conflict {
                    SegmentedControl(
                        options: [conflict.keepLabel, conflict.replaceLabel],
                        selected: conflict.replaceSelected ? 1 : 0,
                        enabled: row.enabled
                    ) { viewModel.onConflictChosen(id: row.id, replace: $0 == 1) }
                    .padding(.top, 6)
                    Text(conflict.note).font(.system(size: 13)).foregroundStyle(Theme.secondary).padding(.top, 2)
                }
            }
            .opacity(row.enabled || row.warning ? 1 : 0.6)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14).padding(.vertical, 10)
        .contentShape(Rectangle())
        .onTapGesture { if row.enabled { viewModel.onToggle(id: row.id) } }
    }
}

private struct SkippedView: View {
    let skipped: ImportSkippedState
    let onToggle: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button(action: onToggle) {
                HStack {
                    Text(skipped.title).font(.system(size: 15))
                    Spacer()
                    Image(systemName: skipped.expanded ? "chevron.down" : "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.secondary)
                }
                .padding(.horizontal, 16).padding(.vertical, 14).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if skipped.expanded {
                VStack(alignment: .leading, spacing: 2) {
                    ForEach(skipped.keys, id: \.self) { Text($0).font(.system(size: 13, design: .monospaced)).foregroundStyle(Theme.secondary) }
                }
                .padding(.horizontal, 16).padding(.bottom, 14)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.row, in: RoundedRectangle(cornerRadius: 16))
        .padding(.top, 20)
    }
}

private struct HelpPage: View {
    let state: ProfileImportState
    let viewModel: ProfileImportViewModel

    var body: some View {
        let help = state.help
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text(help.intro).font(.system(size: 15)).foregroundStyle(Theme.secondary)
                    ForEach(Array(help.steps.enumerated()), id: \.offset) { index, step in
                        HStack(alignment: .top, spacing: 12) {
                            Circle().fill(Theme.accent.opacity(0.14)).frame(width: 28, height: 28)
                                .overlay(Text("\(index + 1)").font(.system(size: 14, weight: .bold)).foregroundStyle(Theme.accent))
                            VStack(alignment: .leading, spacing: 2) {
                                Text(step.title).font(.system(size: 16, weight: .medium))
                                Text(step.detail).font(.system(size: 14)).foregroundStyle(Theme.secondary)
                            }
                        }
                    }
                    Text(help.bambuNote).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
            }
            VStack(spacing: 4) {
                Button { viewModel.onChooseFile() } label: {
                    Text(help.chooseFileLabel).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent)
                        .frame(maxWidth: .infinity).frame(height: 52).background(Theme.accentFill, in: .capsule).accentGlow()
                }
                Button(help.closeLabel) { viewModel.onCancel() }.font(.system(size: 17, weight: .semibold)).frame(height: 44)
            }
            .padding(.horizontal, 16).padding(.vertical, 12)
        }
    }
}

private struct MessagePage: View {
    let icon: String
    let error: Bool
    let title: String
    let message: String
    let primary: String
    let onPrimary: () -> Void
    let secondary: String?
    let onSecondary: () -> Void

    var body: some View {
        VStack(spacing: 0) {
            Spacer()
            Circle().fill((error ? Color.red : Theme.accent).opacity(0.14)).frame(width: 72, height: 72)
                .overlay(Image(systemName: icon).font(.system(size: 30, weight: .semibold)).foregroundStyle(error ? Color.red : Theme.accent))
            Text(title).font(.system(size: 22, weight: .bold)).multilineTextAlignment(.center).padding(.top, 20)
            Text(message).font(.system(size: 15)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center).padding(.top, 8)
            Spacer()
            VStack(spacing: 4) {
                Button(action: onPrimary) {
                    Text(primary).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent)
                        .frame(maxWidth: .infinity).frame(height: 52).background(Theme.accentFill, in: .capsule).accentGlow()
                }
                if let secondary {
                    Button(secondary, action: onSecondary).font(.system(size: 17, weight: .semibold)).frame(height: 44)
                }
            }
        }
        .padding(.horizontal, 32).padding(.vertical, 12)
    }
}
