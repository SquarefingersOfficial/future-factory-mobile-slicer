import SwiftUI
import MessageUI
import Shared

/// Bug report / feedback sheet (bug-reports spec). Stateless: renders ReportSheetState, forwards intents of
/// `AppSettingsViewModel.reportSheet`. Mirror: composeApp/.../ui/appsettings/ReportSheet.kt
struct ReportSheetView: View {
    let state: ReportSheetState
    let vm: ReportSheetViewModel
    @FocusState private var focused: Bool
    /// Set by the hidden long press so the tap that ends the same touch does not also send.
    @State private var longPressed = false

    private let bg = Theme.page

    var body: some View {
        NavigationStack {
            content
                .navigationTitle(state.title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { toolbarItems }
        }
        .tint(Theme.accent)
        .animation(.spring(duration: 0.35, bounce: 0.1), value: state.toast?.id)
        .foregroundStyle(Theme.text)
        .interactiveDismissDisabled(!state.swipeDismissAllowed)
        .onAppear { focused = true }
        // AC11: the in-app composer (OS framework).
        .sheet(isPresented: Binding(get: { state.send is SendRequestMail }, set: { _ in })) {
            if let mail = state.send as? SendRequestMail {
                MailComposer(request: mail) { vm.onMailResult(result: $0) }.ignoresSafeArea()
            }
        }
        // AC12: mailto with the upload id; AC13 when nothing opens it.
        .onChange(of: (state.send as? SendRequestMailTo)?.id) { _, id in
            guard id != nil, let request = state.send as? SendRequestMailTo, let url = URL(string: request.url) else { return }
            #if DEBUG
            if ProcessInfo.processInfo.environment["PK_DEBUG"]?.contains("mailtoFail") == true { vm.onMailtoFailed(); return }
            #endif
            UIApplication.shared.open(url) { opened in
                DispatchQueue.main.async { if opened { vm.onMailLaunched() } else { vm.onMailtoFailed() } }
            }
        }
        .alert(state.alert?.title ?? "", isPresented: Binding(get: { state.alert != nil }, set: { _ in }), presenting: state.alert) { alert in
            Button(alert.okLabel) { vm.onAlertDismissed() }
        } message: { alert in Text(alert.message) }
        .sheet(isPresented: Binding(get: { state.share != nil }, set: { if !$0 { vm.onShareDismissed() } })) {
            if let share = state.share {
                ShareSheet(url: URL(fileURLWithPath: share.path)).presentationDetents([.medium, .large])
            }
        }
    }

    private var content: some View {
        ZStack(alignment: .bottom) {
            bg.ignoresSafeArea()
            VStack(spacing: 0) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 20) {
                        textArea
                        VStack(alignment: .leading, spacing: 6) {
                            if let explainer = state.uploadExplainer {
                                Text(explainer).font(.system(size: 13)).foregroundStyle(Theme.secondary).padding(.horizontal, 4).padding(.bottom, 4)
                            }
                            Text(state.attachLabel.uppercased()).font(.system(size: 13)).foregroundStyle(Theme.secondary).padding(.leading, 16)
                            VStack(spacing: 0) {
                                ForEach(Array(state.rows.enumerated()), id: \.offset) { index, row in
                                    attachRow(row)
                                    if index < state.rows.count - 1 { Divider().padding(.leading, 16) }
                                }
                            }
                            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12))
                            Text(state.note).font(.system(size: 13)).foregroundStyle(Theme.secondary).padding(.horizontal, 16).padding(.top, 2)
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 24)
                }
                .scrollDismissesKeyboard(.interactively)
            }
            if let toast = state.toast {
                ToastView(toast: toast, onAction: {}, onExpired: { vm.onToastDismissed() })
                    .padding(.horizontal, 16).padding(.bottom, 24)
                    .transition(.offset(y: 40).combined(with: .opacity))
            }
        }
    }

    @ToolbarContentBuilder
    private var toolbarItems: some ToolbarContent {
        ToolbarItem(placement: .cancellationAction) {
            Button(state.cancelLabel, role: .cancel) { vm.onCancelClicked() }
                .disabled(state.building)
        }
        ToolbarItem(placement: .confirmationAction) {
            if state.building {
                ProgressView()
            } else {
                // Long-press is the hidden support escape hatch (AC14): no visual hint. A button cannot take onLongPressGesture
                // without swallowing the tap, so a simultaneous long press sets a flag that the tap that ends the touch consumes.
                Button(state.sendLabel, role: .confirm) {
                    if longPressed { longPressed = false } else { vm.onSendClicked() }
                }
                .buttonStyle(.glassProminent).tint(Theme.accentFill).foregroundStyle(Theme.onAccent)
                .disabled(!state.sendEnabled)
                .simultaneousGesture(LongPressGesture(minimumDuration: 0.6).onEnded { _ in
                    guard state.sendEnabled else { return }
                    longPressed = true
                    vm.onSendLongPressed()
                })
            }
        }
    }

    private var textArea: some View {
        ZStack(alignment: .topLeading) {
            StateTextEditor(text: state.text) { vm.onTextChanged(text: $0) }
                .focused($focused)
                .font(.system(size: 16))
                .scrollContentBackground(.hidden)
                .disabled(state.building)
                .padding(.horizontal, 11).padding(.vertical, 6)
                .frame(minHeight: 180)
            if state.text.isEmpty {
                Text(state.placeholder).font(.system(size: 16)).foregroundStyle(Theme.secondary)
                    .padding(.horizontal, 16).padding(.vertical, 14).allowsHitTesting(false)
            }
        }
        .background(Theme.row, in: RoundedRectangle(cornerRadius: 12))
    }

    private func attachRow(_ row: AttachRow) -> some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                Text(row.label).font(.system(size: 16, weight: .medium))
                if let sub = row.subtitle { Text(sub).font(.system(size: 13)).foregroundStyle(Theme.secondary) }
            }
            Spacer()
            // Locked row (bug logs): dimmed, taps ignored.
            Toggle("", isOn: Binding(get: { row.checked }, set: { vm.onAttachToggled(kind: row.kind, on: $0) }))
                .labelsHidden()
                .tint(Theme.accentFill)
                .disabled(row.locked || state.building)
                .opacity(row.locked ? 0.5 : 1)
        }
        .padding(.leading, 16).padding(.trailing, 14).frame(minHeight: 60)
    }
}

/// `MFMailComposeViewController` with recipient, subject, body and `data.zip` attached (AC11). Thin: the result goes back to Kotlin.
struct MailComposer: UIViewControllerRepresentable {
    let request: SendRequestMail
    let onResult: (MailResult) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(onResult: onResult) }

    func makeUIViewController(context: Context) -> MFMailComposeViewController {
        let controller = MFMailComposeViewController()
        controller.mailComposeDelegate = context.coordinator
        controller.setToRecipients([request.to])
        controller.setSubject(request.subject)
        controller.setMessageBody(request.body, isHTML: false)
        if let path = request.zipPath, let data = FileManager.default.contents(atPath: path) {
            controller.addAttachmentData(data, mimeType: "application/zip", fileName: "data.zip")
        }
        return controller
    }

    func updateUIViewController(_ controller: MFMailComposeViewController, context: Context) {}

    final class Coordinator: NSObject, MFMailComposeViewControllerDelegate {
        let onResult: (MailResult) -> Void
        init(onResult: @escaping (MailResult) -> Void) { self.onResult = onResult }

        func mailComposeController(_ controller: MFMailComposeViewController, didFinishWith result: MFMailComposeResult, error: Error?) {
            let mapped: MailResult
            switch result {
            case .sent: mapped = .sent
            case .saved: mapped = .saved
            case .cancelled: mapped = .cancelled
            default: mapped = .failed
            }
            if error != nil { onResult(.failed) } else { onResult(mapped) }
        }
    }
}
