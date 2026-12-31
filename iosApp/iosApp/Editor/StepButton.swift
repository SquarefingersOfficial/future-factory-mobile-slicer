import SwiftUI
import Shared

/// Round step button. Tap = one step; holding repeats, getting faster (layers have thousands of moves).
/// Mirror: StepButton in EditorScreen.kt
struct StepButton: View {
    let systemImage: String
    let state: StepButtonState
    let size: CGFloat
    let onStep: () -> Void

    @State private var repeatTask: Task<Void, Never>?

    var body: some View {
        Image(systemName: systemImage)
            .font(.system(size: 15, weight: .semibold))
            .foregroundStyle(Theme.text.opacity(state.enabled ? 1 : 0.35))
            .frame(width: size, height: size)
            .background(Theme.fill, in: Circle())
            .contentShape(Circle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { _ in
                        guard repeatTask == nil, state.enabled else { return }
                        onStep()
                        repeatTask = Task { @MainActor in
                            try? await Task.sleep(for: .milliseconds(400))
                            var interval = 120.0
                            while !Task.isCancelled {
                                onStep()
                                try? await Task.sleep(for: .milliseconds(interval))
                                interval = max(16, interval * 0.85)
                            }
                        }
                    }
                    .onEnded { _ in
                        repeatTask?.cancel()
                        repeatTask = nil
                    }
            )
            .onChange(of: state.enabled) { _, enabled in
                if !enabled {
                    repeatTask?.cancel()
                    repeatTask = nil
                }
            }
            .accessibilityElement()
            .accessibilityLabel(state.accessibilityLabel)
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { if state.enabled { onStep() } }
    }
}
