import SwiftUI
import Shared

/// The drag handle beside the sidebar's right edge (tablet-layout AC25, AC26): a short bar in a 24 pt wide target outside the
/// sidebar, resize pointer with a mouse, double tap = standard width. Reports the drag; Kotlin holds the width.
/// Mirror: SidebarResizeHandle.kt
struct SidebarResizeHandle: View {
    let state: SidebarWidthState
    let vm: SidebarResizeViewModel

    /// The hit area; it starts at the sidebar's edge and covers none of its content.
    static let width: CGFloat = 24

    var body: some View {
        Capsule()
            .fill(Theme.secondary.opacity(state.dragging ? 0.9 : 0.5))
            .frame(width: 5, height: 36)
            // In the middle of the gap between the sidebar and the canvas.
            .padding(.leading, (CGFloat(WindowLayout.companion.SIDEBAR_GAP) - 5) / 2)
            .frame(width: Self.width, height: 88, alignment: .leading)
            .allowsHitTesting(false)
            .background(ResizeGestureArea(vm: vm))
            .accessibilityElement()
            .accessibilityLabel(state.handleLabel)
            .accessibilityValue(state.handleValue)
            .accessibilityAdjustableAction { direction in
                switch direction {
                case .increment: vm.onStepped(direction: 1)
                case .decrement: vm.onStepped(direction: -1)
                @unknown default: break
                }
            }
    }
}

/// UIKit, for the pointer (SwiftUI has no resize pointer style on iPadOS) and a drag measured in window coordinates, which stay
/// put while the handle moves with the width. iPad: a pointer shaped as a double arrow. A Mac keeps its normal
/// pointer: there is no public API for it here.
private struct ResizeGestureArea: UIViewRepresentable {
    let vm: SidebarResizeViewModel

    func makeCoordinator() -> Coordinator { Coordinator(vm: vm) }

    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.backgroundColor = .clear
        let pan = UIPanGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.panned))
        pan.allowedScrollTypesMask = []
        view.addGestureRecognizer(pan)
        let doubleTap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.doubleTapped))
        doubleTap.numberOfTapsRequired = 2
        view.addGestureRecognizer(doubleTap)
        if !ProcessInfo.processInfo.isiOSAppOnMac {
            view.addInteraction(UIPointerInteraction(delegate: context.coordinator))
        }
        return view
    }

    func updateUIView(_ view: UIView, context: Context) {}

    final class Coordinator: NSObject, UIPointerInteractionDelegate {
        private let vm: SidebarResizeViewModel

        init(vm: SidebarResizeViewModel) { self.vm = vm }

        @objc func panned(_ pan: UIPanGestureRecognizer) {
            let translation = Int32(pan.translation(in: pan.view?.window).x.rounded())
            switch pan.state {
            case .began:
                vm.onDragStarted()
                vm.onDragged(translation: translation)
            case .changed:
                vm.onDragged(translation: translation)
            case .ended, .cancelled, .failed:
                vm.onDragEnded()
            default: break
            }
        }

        @objc func doubleTapped() { vm.onReset() }

        func pointerInteraction(_ interaction: UIPointerInteraction, styleFor region: UIPointerRegion) -> UIPointerStyle? {
            UIPointerStyle(shape: .path(Self.doubleArrow))
        }

        /// A left-right double arrow around the pointer's position.
        private static let doubleArrow: UIBezierPath = {
            let path = UIBezierPath()
            let points: [(CGFloat, CGFloat)] = [
                (-11, 0), (-5, -6), (-5, -1.5), (5, -1.5), (5, -6), (11, 0), (5, 6), (5, 1.5), (-5, 1.5), (-5, 6),
            ]
            path.move(to: CGPoint(x: points[0].0, y: points[0].1))
            for point in points.dropFirst() { path.addLine(to: CGPoint(x: point.0, y: point.1)) }
            path.close()
            return path
        }()
    }
}
