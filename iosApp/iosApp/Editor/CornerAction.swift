import SwiftUI
import Shared

/// The split view's hint, warning, Slice button or progress card in the canvas' lower right corner (tablet-layout AC22). Stateless.
/// Mirror: composeApp/.../ui/editor/CornerAction.kt
struct CornerActionView: View {
    let state: EditorState
    let vm: EditorViewModel

    var body: some View {
        VStack(alignment: .trailing, spacing: 8) {
            if let hint = state.hint {
                Text(hint)
                    .font(.system(size: 13, weight: .medium))
                    .multilineTextAlignment(.trailing)
                    .foregroundStyle(Theme.destructive)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .lightGlass(Capsule(), steady: true)
                    .frame(maxWidth: 360, alignment: .trailing)
            }
            if let warning = state.warning {
                PlateWarningView(state: state, warning: warning, vm: vm)
                    .frame(maxWidth: 360, alignment: .trailing)
            }
            if let button = state.sliceButton, button.split {
                SplitSliceButton(button: button, vm: vm, fullWidth: false)
                    .transition(Self.morph)
            }
            if let button = state.sliceButton, !button.split {
                Button { vm.onSliceClicked() } label: {
                    Text(button.label)
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Theme.onAccent)
                        .padding(.horizontal, 32)
                        .frame(height: 52)
                        .background(Theme.accentFill.opacity(button.enabled ? 1 : 0.4), in: .capsule)
                        .accentGlow(button.enabled)
                }
                .disabled(!button.enabled)
                .transition(Self.morph)
            }
            if let progress = state.progress {
                ProgressCardView(progress: progress, onCancel: { vm.onCancelClicked() }, glass: true)
                    .frame(width: 320)
                    .transition(Self.morph)
            }
        }
        // Texts keep their own size; only the pieces above limit the width.
        .fixedSize(horizontal: false, vertical: true)
        .animation(.spring(response: 0.4, dampingFraction: 0.85), value: state.progress != nil)
    }

    private static let morph = AnyTransition.scale(scale: 0.92, anchor: .bottomTrailing).combined(with: .opacity)
}

/// Where a view sits, for keeping the corner and the centred cards apart (tablet-layout AC23).
struct CornerObstacle: Equatable {
    var size: CGSize = .zero
    /// Lower edge in global coordinates.
    var maxY: CGFloat = 0

    static func of(_ proxy: GeometryProxy) -> CornerObstacle {
        CornerObstacle(size: proxy.size, maxY: proxy.frame(in: .global).maxY.rounded())
    }
}
