import SwiftUI
import Shared

/// Everything the Filaments tab shows above the sheet: reset confirmation (alert), the add flow (full screen cover), the filament editor
/// (full screen cover; a centred modal on wide windows) and the toast. All state comes from `FilamentsState`.
/// Mirror: composeApp/.../ui/filaments/FilamentsHost.kt
struct FilamentsHostView: View {
    let state: FilamentsState
    let viewModel: FilamentsViewModel
    @State private var addSnapshot = FilamentAddSnapshot()

    var body: some View {
        let _ = state.add.map { addSnapshot.last = $0 }
        VStack {
            if let toast = state.toast {
                ToastView(
                    toast: toast,
                    onAction: { viewModel.onUndoDelete() },
                    onExpired: { viewModel.onToastDismissed() },
                    expires: toast.actionLabel == nil
                )
                .padding(.top, 64)
                .besideSidebar()
                .transition(.offset(y: -40).combined(with: .opacity))
            }
            Spacer()
        }
        .animation(.easeOut(duration: 0.2), value: state.toast?.id)
        .allowsHitTesting(state.toast != nil)
        // Own presentation context, see PrintersHostView. The last add state stays on screen while the cover slides away.
        .addFlowCover(isPresented: state.add != nil) {
            if let add = state.add ?? addSnapshot.last {
                FilamentAddView(add: add, viewModel: viewModel)
                    .onAppear { addSnapshot.last = add }
            }
        }
        .fullScreenCover(
            item: Binding(get: { state.editor.map { SettingsEditorItem(editor: $0) } }, set: { _ in })
        ) { item in
            SettingsEditorHost(editor: item.editor)
                .presentationBackground(.clear)
        }
        // An alert like the printer host: on iOS 26 a confirmationDialog attached here would pop over as a bubble anchored in the list.
        .changesSheet(prompt: state.switchPrompt, onPicked: { viewModel.onSwitchPromptPicked(action: $0) })
        .alert(
            state.confirm?.title ?? "",
            isPresented: Binding(get: { state.confirm != nil }, set: { if !$0 { viewModel.onConfirmDismissed() } }),
            presenting: state.confirm
        ) { confirm in
            Button(confirm.cancel, role: .cancel) { viewModel.onConfirmDismissed() }
            Button(confirm.confirm, role: confirm.destructive ? .destructive : nil) { viewModel.onConfirm() }
        } message: { confirm in
            Text(confirm.message)
        }
    }
}
