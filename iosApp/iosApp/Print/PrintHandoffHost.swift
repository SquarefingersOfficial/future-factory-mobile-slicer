import SwiftUI
import Shared

/// App-level host of the Print sheet: the sheet, the mismatch alert, the result toast, the system share sheet and the hand-off
/// to OctoApp (opens the Kotlin-built `octoapp-print://` link; the result comes back as a `pocketknife://print-result` URL or the App Group key).
/// Mirror: composeApp/.../ui/print/PrintSheet.kt (`PrintHost`).
private struct PrintHandoffHost: ViewModifier {
    @ObservedObject var model: StateObserver<PrintSheetViewModel, PrintSheetState>
    @Environment(\.scenePhase) private var scenePhase

    private var state: PrintSheetState { model.state }
    private var vm: PrintSheetViewModel { model.viewModel }

    func body(content: Content) -> some View {
        content
            .overlay { PrintHandoffSheet(state: state, viewModel: vm) }
            .overlay(alignment: .top) {
                if let toast = state.toast {
                    ToastView(toast: toast, onAction: { vm.onToastActionClicked() }, onExpired: { vm.onToastExpired() })
                        .padding(.top, 114).padding(.horizontal, 16)
                        .besideSidebar()
                        .transition(.offset(y: -40).combined(with: .opacity))
                }
            }
            .animation(.spring(duration: 0.35, bounce: 0.1), value: state.toast?.id)
            .alert(
                "",
                isPresented: Binding(get: { state.mismatch != nil }, set: { if !$0 && state.mismatch != nil { vm.onMismatchCancelled() } }),
                presenting: state.mismatch,
                actions: { dialog in
                    Button(dialog.confirmLabel) { vm.onMismatchConfirmed() }
                    Button(dialog.cancelLabel, role: .cancel) { vm.onMismatchCancelled() }
                },
                message: { dialog in Text(dialog.message) }
            )
            .sheet(isPresented: Binding(get: { state.share != nil }, set: { if !$0 { vm.onShareDismissed() } })) {
                if let share = state.share {
                    ShareSheet(url: URL(fileURLWithPath: share.path))
                        .presentationDetents([.medium, .large])
                }
            }
            .onChange(of: state.handoff?.id) { _, _ in
                guard let request = state.handoff else { return }
                open(request)
            }
            .onChange(of: state.launch.map { ObjectIdentifier($0) }) { _, _ in
                guard let target = state.launch else { return }
                launch(target)
            }
            .onChange(of: scenePhase) { _, phase in
                switch phase {
                case .active: vm.onAppForegrounded()
                case .background: vm.onAppBackgrounded()
                default: break
                }
            }
            .onAppear { vm.onAppForegrounded() }
    }

    /// The file is already in the App Group container; the link carries printer, action and the return URL.
    private func open(_ request: HandoffRequest) {
        guard let url = URL(string: request.url) else {
            vm.onHandoffFailed(id: request.id, message: "bad url")
            return
        }
        NapierProxy.shared.i(tag: "PrintHandoffHost", message: "Opening OctoApp for handoff \(request.handoffId)")
        UIApplication.shared.open(url) { opened in
            DispatchQueue.main.async {
                if opened { vm.onHandoffStarted(id: request.id) } else { vm.onHandoffFailed(id: request.id, message: "not opened") }
            }
        }
    }

    private func launch(_ target: LaunchTarget) {
        let link: String
        if target is LaunchTargetOpenOctoApp {
            link = "octoapp://"
        } else if let store = target as? LaunchTargetStore {
            link = store.url
        } else {
            vm.onLaunched()
            return
        }
        if let url = URL(string: link) { UIApplication.shared.open(url) }
        vm.onLaunched()
    }
}

extension View {
    func printHandoffHost(_ model: StateObserver<PrintSheetViewModel, PrintSheetState>) -> some View {
        modifier(PrintHandoffHost(model: model))
    }
}
