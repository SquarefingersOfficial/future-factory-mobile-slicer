import SwiftUI
import Shared

/// Debug route (PK_DEBUG=settingsDemo[Large], debug builds): the settings editor over the demo schema.
struct DemoEditorHost: View {
    @StateObject private var model: StateObserver<DemoEditorViewModel, EditState>

    init(viewModel: DemoEditorViewModel) {
        _model = StateObject(wrappedValue: StateObserver(viewModel, state: { $0.state }))
    }

    var body: some View {
        if model.state.closed {
            VStack(spacing: 12) {
                Text(Strings.shared.EDIT_CLOSED_TITLE).font(Theme.title(22))
                Button(Strings.shared.EDIT_REOPEN) { model.viewModel.onReopen() }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(SettingsStyle.page)
        } else {
            SettingsEditorView(state: model.state, editor: model.viewModel.editor)
        }
    }
}
