import SwiftUI

/// `TextEditor` for text that lives in a Kotlin state. A plain `Binding(get: { state.text }, set: { vm.onX($0) })` breaks
/// editing in the middle: the new state arrives one main-loop turn after the keystroke, so SwiftUI first re-renders with
/// the old text, resets the editor and the cursor jumps to the end. This keeps the typed text locally and forwards it;
/// a state value is only taken over when it is not one this editor sent itself (a reset or a switch to other content).
/// Modifiers (`.font`, `.focused`, `.disabled`, `.scrollContentBackground`) apply as on a `TextEditor`.
struct StateTextEditor: View {
    let text: String
    let onChange: (String) -> Void
    @State private var draft: String
    /// Values sent to Kotlin whose state has not come back yet, oldest first.
    @State private var pending: [String] = []

    init(text: String, onChange: @escaping (String) -> Void) {
        self.text = text
        self.onChange = onChange
        _draft = State(initialValue: text)
    }

    var body: some View {
        TextEditor(text: Binding(get: { draft }, set: { newValue in
            guard newValue != draft else { return }
            draft = newValue
            pending.append(newValue)
            onChange(newValue)
        }))
        .onChange(of: text) { _, value in
            if let index = pending.lastIndex(of: value) {
                // Our own edit came back (StateFlow may skip intermediate values).
                pending.removeFirst(index + 1)
            } else {
                pending.removeAll()
                if value != draft { draft = value }
            }
        }
    }
}
