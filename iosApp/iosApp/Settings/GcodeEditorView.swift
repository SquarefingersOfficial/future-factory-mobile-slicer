import SwiftUI
import UIKit
import Shared

/// Full screen G-code editor (AC15 to AC17): native toolbar Cancel / title / Save, line count row, UITextView, chip bar above the
/// keyboard and an Info sheet. The text view owns the text. Mirror: GcodeEditor.kt
struct GcodeEditorView: View {
    let gcode: GcodeEditorState
    let labels: EditLabels
    let editor: SettingsEditor
    @State private var handle = CodeEditorHandle()

    var body: some View {
        NavigationStack {
            content
                .navigationTitle(gcode.title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(labels.cancel, role: .cancel) { editor.onCancel() }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button(labels.save, role: .confirm) { editor.onGcodeSaved() }
                            .disabled(!gcode.canSave)
                            .buttonStyle(.glassProminent).tint(Theme.accentFill).foregroundStyle(Theme.onAccent)
                    }
                }
        }
        .tint(Theme.accent)
        .sheet(isPresented: Binding(get: { gcode.infoOpen }, set: { if !$0 { editor.onGcodeInfoDismissed() } })) {
            GcodeInfoSheet(gcode: gcode, labels: labels, editor: editor, handle: handle)
                .presentationDetents([.medium, .large])
        }
    }

    private var content: some View {
        VStack(spacing: 0) {
            HStack {
                Text(gcode.lineCount).frame(maxWidth: .infinity, alignment: .leading)
                Text(labels.gcodeMeta)
            }
            .font(.scaled(12)).foregroundStyle(Theme.text)
            .padding(.horizontal, 16).padding(.vertical, 6)
            .background(SettingsStyle.field)
            CodeTextView(
                initialText: gcode.initialText,
                revision: Int(gcode.revision),
                cursor: Int(gcode.cursor),
                handle: handle,
                onChanged: { editor.onGcodeChanged(text: $0) }
            )
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(Theme.row)
            HStack(spacing: 0) {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(gcode.chips, id: \.insert) { chip in
                            Button { editor.onGcodeInsert(insert: chip.insert, cursor: Int32(handle.cursor())) } label: {
                                Text(chip.label).font(.scaled(13, design: .monospaced)).foregroundStyle(Theme.text)
                                    .padding(.horizontal, 12).padding(.vertical, 11)
                                    .background(Theme.row, in: RoundedRectangle(cornerRadius: 10))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, 10)
                }
                .frame(minHeight: 44)
                // A horizontal ScrollView is greedy vertically; without this it took half the height from the text view.
                .fixedSize(horizontal: false, vertical: true)
                Button { editor.onGcodeInfoToggled() } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "info.circle").font(.scaled(15))
                        Text(labels.gcodeInfo).font(.scaled(15, weight: .bold))
                    }
                    .foregroundStyle(Theme.onAccent)
                    .padding(.horizontal, 14).padding(.vertical, 11)
                    .background(Theme.accentFill, in: Capsule())
                }
                .buttonStyle(.plain)
                .padding(.horizontal, 10)
            }
            .padding(.vertical, 8)
            .background(SettingsStyle.field.opacity(1))
            .background(SettingsStyle.page)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(SettingsStyle.page.ignoresSafeArea())
    }
}

private struct GcodeInfoSheet: View {
    let gcode: GcodeEditorState
    let labels: EditLabels
    let editor: SettingsEditor
    let handle: CodeEditorHandle

    var body: some View {
        NavigationStack {
            list
                .navigationTitle(labels.gcodeInfoTitle)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button(labels.done) { editor.onGcodeInfoDismissed() }
                    }
                }
        }
        .tint(Theme.accent)
    }

    private var list: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Text(labels.gcodeInfoIntro).font(.scaled(13)).foregroundStyle(Theme.secondary).padding(.horizontal, 16).padding(.top, 16).padding(.bottom, 8)
                    ForEach(gcode.infoGroups, id: \.title) { group in
                        Text(group.title.uppercased()).font(.scaled(13, weight: .semibold)).foregroundStyle(Theme.secondary)
                            .padding(.horizontal, 16).padding(.top, 12).padding(.bottom, 6)
                        VStack(spacing: 0) {
                            ForEach(Array(group.items.enumerated()), id: \.offset) { index, item in
                                Button {
                                    editor.onGcodeInsert(insert: item.insert, cursor: Int32(handle.cursor()))
                                    editor.onGcodeInfoDismissed()
                                } label: {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(item.insert.replacingOccurrences(of: "\n", with: " ")).font(.scaled(13, design: .monospaced)).foregroundStyle(Theme.accent)
                                        Text(item.label).font(.scaled(12)).foregroundStyle(Theme.secondary)
                                    }
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .padding(.horizontal, 16).padding(.vertical, 10)
                                    .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                if index != group.items.count - 1 { Rectangle().fill(Theme.hairline).frame(height: 0.5) }
                            }
                        }
                        .background(Theme.row, in: RoundedRectangle(cornerRadius: 16))
                        .padding(.horizontal, 16)
                    }
                }
                .padding(.bottom, 16)
            }
        }
    }
}

/// Lets the chip bar read the caret of the UITextView without state.
final class CodeEditorHandle {
    var cursor: () -> Int = { 0 }
}

/// UITextView: monospace, soft wrap, no autocorrect / autocapitalization / smart quotes. Loads `initialText` only when
/// `revision` changes (typing never round-trips the text), reports every change.
private struct CodeTextView: UIViewRepresentable {
    let initialText: String
    let revision: Int
    let cursor: Int
    let handle: CodeEditorHandle
    let onChanged: (String) -> Void

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> UITextView {
        let view = UITextView()
        view.font = UIFont.monospacedSystemFont(ofSize: 13, weight: .regular)
        view.backgroundColor = .clear
        view.autocorrectionType = .no
        view.autocapitalizationType = .none
        view.smartQuotesType = .no
        view.smartDashesType = .no
        view.smartInsertDeleteType = .no
        view.spellCheckingType = .no
        view.keyboardDismissMode = .interactive
        view.textContainerInset = UIEdgeInsets(top: 12, left: 12, bottom: 12, right: 12)
        view.delegate = context.coordinator
        view.textColor = UIColor(Theme.text)
        context.coordinator.view = view
        handle.cursor = { [weak view] in view?.selectedRange.location ?? 0 }
        return view
    }

    func updateUIView(_ view: UITextView, context: Context) {
        let coordinator = context.coordinator
        coordinator.onChanged = onChanged
        guard coordinator.loadedRevision != revision else { return }
        coordinator.loadedRevision = revision
        coordinator.loading = true
        view.text = initialText
        let length = (view.text as NSString).length
        view.selectedRange = NSRange(location: min(max(cursor, 0), length), length: 0)
        coordinator.loading = false
        if revision == 0 { DispatchQueue.main.async { view.becomeFirstResponder() } }
    }

    final class Coordinator: NSObject, UITextViewDelegate {
        var loadedRevision = -1
        var loading = false
        var onChanged: (String) -> Void = { _ in }
        weak var view: UITextView?

        func textViewDidChange(_ textView: UITextView) {
            if !loading { onChanged(textView.text) }
        }
    }
}
