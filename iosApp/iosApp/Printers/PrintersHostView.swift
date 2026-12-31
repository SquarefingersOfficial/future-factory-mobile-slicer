import SwiftUI
import Shared

/// Everything the Printer tab shows above the sheet: delete / reset confirmation, the add flow, the printer
/// editor (full screen; a centred modal on wide windows) and the toast. All state comes from `PrintersState`.
/// Mirror: composeApp/.../ui/printers/PrintersHost.kt
struct PrintersHostView: View {
    let state: PrintersState
    let viewModel: PrintersViewModel
    @State private var addSnapshot = AddSnapshot()

    var body: some View {
        let _ = state.add.map { addSnapshot.last = $0 }
        ZStack {
            VStack {
                if let toast = state.toast {
                    ToastView(toast: toast, onAction: {}, onExpired: { viewModel.onToastShown() })
                        .padding(.top, 64)
                        .besideSidebar()
                        .transition(.offset(y: -40).combined(with: .opacity))
                }
                Spacer()
            }
            .zIndex(3)
        }
        .animation(.easeOut(duration: 0.2), value: state.toast?.id)
        // Own presentation context: the editor has a NavigationStack of its own, and a NavigationStack nested inside the
        // app's Projects -> editor stack resets the outer path (that popped the project). Only Kotlin closes it.
        .addFlowCover(isPresented: state.add != nil) {
            // The last flow state stays on screen while the cover slides away (Kotlin state is already nil then).
            if let add = state.add ?? addSnapshot.last {
                PrinterAddView(add: add, viewModel: viewModel)
                    .onAppear { addSnapshot.last = add }
            }
        }
        .fullScreenCover(
            item: Binding(get: { state.editor.map { SettingsEditorItem(editor: $0) } }, set: { _ in })
        ) { item in
            SettingsEditorHost(editor: item.editor)
                .presentationBackground(.clear)
        }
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

/// The last add flow state (the flow is nil in Kotlin while its cover is still dismissing).
final class AddSnapshot { var last: PrinterAddState? }

/// One open profile editor; a new `SettingsEditor` (e.g. after a nozzle re-base) is a new item.
struct SettingsEditorItem: Identifiable {
    let editor: SettingsEditor
    var id: ObjectIdentifier { ObjectIdentifier(editor) }
}

/// The generic settings editor of a profile (printer, filament, print); observes the editor's own state flow. The header action reads
/// `EditState.primaryLabel` ("Done", "Create" for a just created profile).
struct SettingsEditorHost: View {
    let editor: SettingsEditor
    @StateObject private var model: FlowObserver<EditState>

    init(editor: SettingsEditor) {
        self.editor = editor
        _model = StateObject(wrappedValue: FlowObserver(editor.state))
    }

    var body: some View {
        WideModal { SettingsEditorView(state: model.state, editor: editor) }
    }
}

/// Full screen page on phones, a centred modal (dimmed backdrop) on wide windows. Mirror: WideModal in PrintersHost.kt.
/// The presenting cover must use `.presentationBackground(.clear)`.
struct WideModal<Content: View>: View {
    @ViewBuilder let content: () -> Content

    var body: some View {
        GeometryReader { geo in
            if geo.size.width >= 700 {
                ZStack {
                    Color.black.opacity(0.32).ignoresSafeArea()
                    content()
                        // One frame: the clip below has to be as wide as the content, or its corners lie outside it in a wide window.
                        .frame(width: min(960, geo.size.width * 0.9), height: geo.size.height * 0.9)
                        .clipShape(RoundedRectangle(cornerRadius: 28, style: .continuous))
                }
            } else {
                content()
            }
        }
    }
}

/// The add flows (printer, filament, print): a full-screen cover on phones, a page-sized sheet (centred, rounded, dimmed backdrop) at
/// regular width. Only Kotlin closes it (Cancel / Done), so the sheet cannot be swiped away. Own presentation context, see PrintersHostView.
private struct AddFlowCover<Flow: View>: ViewModifier {
    let isPresented: Bool
    @ViewBuilder let flow: () -> Flow
    @Environment(\.windowLayout) private var windowLayout

    func body(content: Content) -> some View {
        content
            .fullScreenCover(isPresented: Binding(get: { isPresented && windowLayout == .compact }, set: { _ in })) { flow() }
            .sheet(isPresented: Binding(get: { isPresented && windowLayout != .compact }, set: { _ in })) {
                flow().presentationSizing(.page).interactiveDismissDisabled()
            }
    }
}

extension View {
    func addFlowCover<Flow: View>(isPresented: Bool, @ViewBuilder flow: @escaping () -> Flow) -> some View {
        modifier(AddFlowCover(isPresented: isPresented, flow: flow))
    }
}
