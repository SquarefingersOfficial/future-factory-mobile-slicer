import SwiftUI
import Shared

/// Isometric cube from the design (camera views). `face` is highlighted: filled with the accent, or dashed when
/// `hidden` (face on the far side). No face = plain outline (the cube button). Mirror: ui/theme/CubeIcon.kt
struct CubeIcon: View {
    var face: CubeFace?
    var hidden: Bool = false
    var color: Color = Theme.text
    var size: CGFloat = 20

    var body: some View {
        Canvas { context, canvasSize in
            let s = canvasSize.width / 24
            func poly(_ points: [(CGFloat, CGFloat)]) -> Path {
                var path = Path()
                path.addLines(points.map { CGPoint(x: $0.0 * s, y: $0.1 * s) })
                path.closeSubpath()
                return path
            }
            let top = poly([(12, 3), (20, 7.5), (12, 12), (4, 7.5)])
            let left = poly([(4, 7.5), (12, 12), (12, 21), (4, 16.5)])
            let right = poly([(12, 12), (20, 7.5), (20, 16.5), (12, 21)])
            let highlighted: Path? = switch face {
            case .top: top
            case .left: left
            case .right: right
            default: nil
            }
            if let highlighted, !hidden { context.fill(highlighted, with: .color(Theme.accent)) }
            let stroke = StrokeStyle(lineWidth: 1.6 * s, lineCap: .round, lineJoin: .round)
            for path in [top, left, right] { context.stroke(path, with: .color(color), style: stroke) }
            if let highlighted, hidden {
                context.stroke(highlighted, with: .color(Theme.accent), style: StrokeStyle(lineWidth: 1.6 * s, lineJoin: .round, dash: [2.5 * s, 2 * s]))
            }
        }
        .frame(width: size, height: size)
    }
}
