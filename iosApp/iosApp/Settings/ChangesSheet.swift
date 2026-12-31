import SwiftUI
import Shared

extension View {
    /// "Unsaved changes to <name>" (project-changes AC9) and "Your changes to <name>" (AC10): a sheet that lists the changes of the Kotlin state
    /// above its actions. Medium and large detent; swipe = Cancel, or no swipe while the state has no Cancel (`canDismiss`).
    /// Mirror: composeApp/.../ui/settings/ChangesSheet.kt
    func changesSheet(prompt: SwitchPromptState?, onPicked: @escaping (SwitchAction) -> Void) -> some View {
        modifier(ChangesSheetModifier(prompt: prompt, onPicked: onPicked))
    }
}

private struct ChangesSheetModifier: ViewModifier {
    let prompt: SwitchPromptState?
    let onPicked: (SwitchAction) -> Void
    /// The last prompt: the sheet keeps its content while it slides out after an answer.
    @State private var shown: SwitchPromptState?

    func body(content: Content) -> some View {
        content
            .onChange(of: prompt != nil, initial: true) { _, _ in if let prompt { shown = prompt } }
            .sheet(isPresented: Binding(get: { prompt != nil }, set: { if !$0 { onPicked(.cancel) } })) {
                if let state = prompt ?? shown {
                    ChangesSheet(state: state, onPicked: onPicked)
                        .presentationDetents([.medium, .large])
                        .presentationDragIndicator(.visible)
                        .interactiveDismissDisabled(!state.canDismiss)
                }
            }
    }
}

private struct ChangesSheet: View {
    let state: SwitchPromptState
    let onPicked: (SwitchAction) -> Void

    var body: some View {
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 4) {
                Text(state.title).font(Theme.title(24)).foregroundStyle(Theme.text)
                Text(state.message).font(.system(size: 15)).foregroundStyle(Theme.secondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 24).padding(.top, 28).padding(.bottom, 8)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(state.groups.enumerated()), id: \.offset) { _, group in
                        Text(group.title).font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.accent)
                            .padding(.top, 12).padding(.bottom, 4)
                        ForEach(Array(group.rows.enumerated()), id: \.offset) { _, row in
                            ChangeRowView(row: row)
                        }
                    }
                }
                .padding(.horizontal, 24).padding(.vertical, 8)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            Divider()
            VStack(spacing: 4) {
                if let primary = state.actions.first {
                    Button { onPicked(primary.action) } label: {
                        Text(primary.label).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent)
                            .frame(maxWidth: .infinity).frame(height: 52).background(Theme.accentFill, in: .capsule)
                            .accentGlow()
                    }
                }
                HStack(spacing: 4) {
                    ForEach(Array(state.actions.dropFirst().enumerated()), id: \.offset) { _, action in
                        Button { onPicked(action.action) } label: {
                            Text(action.label).font(.system(size: 16, weight: .semibold))
                                .foregroundStyle(Theme.text)
                                .frame(maxWidth: .infinity).frame(height: 44)
                        }
                    }
                }
            }
            .padding(.horizontal, 24).padding(.top, 12).padding(.bottom, 8)
        }
        .tabletBarWidth()
        .frame(maxWidth: .infinity)
        .background(Theme.page)
    }
}

private struct ChangeRowView: View {
    let row: ChangeRow

    var body: some View {
        let muted = !row.note.isEmpty
        VStack(alignment: .leading, spacing: 1) {
            Text(row.label).font(.system(size: 16)).foregroundStyle(muted ? Theme.secondary : Theme.text)
            Text(row.value).font(.system(size: 15, weight: .medium)).foregroundStyle(muted ? Theme.secondary : Theme.text)
            if muted { Text(row.note).font(.system(size: 12)).italic().foregroundStyle(Theme.secondary) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.vertical, 6)
        .accessibilityElement(children: .combine)
    }
}
