import SwiftUI

/// A stroke icon drawn from SVG path data (24 x 24 viewBox) ; Kotlin owns the data
/// (`SectionSummary.iconPath`). Supports M L H V C S Q A Z in absolute and relative form.
struct SvgIcon: View {
    let path: String
    var size: CGFloat = 20
    var stroke: CGFloat = 1.9

    var body: some View {
        SvgPathShape(data: path)
            .stroke(style: StrokeStyle(lineWidth: stroke * size / 24, lineCap: .round, lineJoin: .round))
            .frame(width: size, height: size)
    }
}

struct SvgPathShape: Shape {
    let data: String

    func path(in rect: CGRect) -> Path {
        let scale = min(rect.width, rect.height) / 24
        var parser = SvgPathParser(data)
        return parser.parse().applying(CGAffineTransform(scaleX: scale, y: scale))
    }
}

private struct SvgPathParser {
    private let chars: [Character]
    private var i = 0

    init(_ data: String) { chars = Array(data) }

    mutating func parse() -> Path {
        var path = Path()
        var cur = CGPoint.zero
        var start = CGPoint.zero
        var lastCtrl: CGPoint?
        var cmd: Character = "M"
        while true {
            skipSeparators()
            guard i < chars.count else { break }
            if chars[i].isLetter { cmd = chars[i]; i += 1 }
            let rel = cmd.isLowercase
            let ox = rel ? cur.x : 0
            let oy = rel ? cur.y : 0
            var ctrl: CGPoint?
            switch cmd {
            case "M", "m":
                guard let x = number(), let y = number() else { return path }
                cur = CGPoint(x: ox + x, y: oy + y); start = cur
                path.move(to: cur)
                cmd = rel ? "l" : "L"
            case "L", "l":
                guard let x = number(), let y = number() else { return path }
                cur = CGPoint(x: ox + x, y: oy + y); path.addLine(to: cur)
            case "H", "h":
                guard let x = number() else { return path }
                cur = CGPoint(x: ox + x, y: cur.y); path.addLine(to: cur)
            case "V", "v":
                guard let y = number() else { return path }
                cur = CGPoint(x: cur.x, y: oy + y); path.addLine(to: cur)
            case "C", "c":
                guard let a = number(), let b = number(), let c = number(), let d = number(), let x = number(), let y = number() else { return path }
                let c2 = CGPoint(x: ox + c, y: oy + d)
                path.addCurve(to: CGPoint(x: ox + x, y: oy + y), control1: CGPoint(x: ox + a, y: oy + b), control2: c2)
                cur = CGPoint(x: ox + x, y: oy + y); ctrl = c2
            case "S", "s":
                guard let c = number(), let d = number(), let x = number(), let y = number() else { return path }
                let c1 = lastCtrl.map { CGPoint(x: 2 * cur.x - $0.x, y: 2 * cur.y - $0.y) } ?? cur
                let c2 = CGPoint(x: ox + c, y: oy + d)
                path.addCurve(to: CGPoint(x: ox + x, y: oy + y), control1: c1, control2: c2)
                cur = CGPoint(x: ox + x, y: oy + y); ctrl = c2
            case "Q", "q":
                guard let a = number(), let b = number(), let x = number(), let y = number() else { return path }
                path.addQuadCurve(to: CGPoint(x: ox + x, y: oy + y), control: CGPoint(x: ox + a, y: oy + b))
                cur = CGPoint(x: ox + x, y: oy + y)
            case "A", "a":
                guard let rx = number(), let ry = number(), let rot = number(), let large = flag(), let sweep = flag(), let x = number(), let y = number() else { return path }
                let end = CGPoint(x: ox + x, y: oy + y)
                Self.arc(&path, from: cur, to: end, rx: rx, ry: ry, rotation: rot, large: large, sweep: sweep)
                cur = end
            case "Z", "z":
                path.closeSubpath(); cur = start
            default:
                return path
            }
            lastCtrl = ctrl
        }
        return path
    }

    private mutating func skipSeparators() {
        while i < chars.count, chars[i] == " " || chars[i] == "," || chars[i] == "\n" { i += 1 }
    }

    private mutating func number() -> CGFloat? {
        skipSeparators()
        var s = ""
        var dot = false
        if i < chars.count, chars[i] == "-" || chars[i] == "+" { s.append(chars[i]); i += 1 }
        while i < chars.count {
            let c = chars[i]
            if c.isNumber { s.append(c) } else if c == ".", !dot { dot = true; s.append(c) } else { break }
            i += 1
        }
        return Double(s).map { CGFloat($0) }
    }

    /// Arc flags are single digits and may be written without a separator ("a1 1 0 011 1").
    private mutating func flag() -> Bool? {
        skipSeparators()
        guard i < chars.count, chars[i] == "0" || chars[i] == "1" else { return nil }
        defer { i += 1 }
        return chars[i] == "1"
    }

    /// SVG endpoint arc to cubic Beziers (W3C implementation notes F.6).
    private static func arc(_ path: inout Path, from p0: CGPoint, to p1: CGPoint, rx rx0: CGFloat, ry ry0: CGFloat, rotation: CGFloat, large: Bool, sweep: Bool) {
        var rx = abs(rx0), ry = abs(ry0)
        if rx == 0 || ry == 0 || p0 == p1 { path.addLine(to: p1); return }
        let phi = rotation * .pi / 180
        let cosPhi = cos(phi), sinPhi = sin(phi)
        let dx = (p0.x - p1.x) / 2, dy = (p0.y - p1.y) / 2
        let x1 = cosPhi * dx + sinPhi * dy
        let y1 = -sinPhi * dx + cosPhi * dy
        let lambda = (x1 * x1) / (rx * rx) + (y1 * y1) / (ry * ry)
        if lambda > 1 { rx *= sqrt(lambda); ry *= sqrt(lambda) }
        let num = rx * rx * ry * ry - rx * rx * y1 * y1 - ry * ry * x1 * x1
        let den = rx * rx * y1 * y1 + ry * ry * x1 * x1
        var coef = den == 0 ? 0 : sqrt(max(0, num / den))
        if large == sweep { coef = -coef }
        let cxp = coef * rx * y1 / ry
        let cyp = -coef * ry * x1 / rx
        let cx = cosPhi * cxp - sinPhi * cyp + (p0.x + p1.x) / 2
        let cy = sinPhi * cxp + cosPhi * cyp + (p0.y + p1.y) / 2
        func angle(_ ux: CGFloat, _ uy: CGFloat, _ vx: CGFloat, _ vy: CGFloat) -> CGFloat {
            let a = atan2(ux * vy - uy * vx, ux * vx + uy * vy)
            return a
        }
        let theta1 = angle(1, 0, (x1 - cxp) / rx, (y1 - cyp) / ry)
        var delta = angle((x1 - cxp) / rx, (y1 - cyp) / ry, (-x1 - cxp) / rx, (-y1 - cyp) / ry)
        if !sweep && delta > 0 { delta -= 2 * .pi }
        if sweep && delta < 0 { delta += 2 * .pi }
        let segments = Int(ceil(abs(delta) / (.pi / 2)))
        let step = delta / CGFloat(segments)
        let t = 4.0 / 3.0 * tan(step / 4)
        var a = theta1
        for _ in 0..<segments {
            let b = a + step
            func point(_ ang: CGFloat, _ dx: CGFloat, _ dy: CGFloat) -> CGPoint {
                let ex = rx * (cos(ang) - dx * sin(ang)) // ellipse point + tangent offset
                let ey = ry * (sin(ang) + dy * cos(ang))
                return CGPoint(x: cosPhi * ex - sinPhi * ey + cx, y: sinPhi * ex + cosPhi * ey + cy)
            }
            let c1 = point(a, t, t)
            let c2 = point(b, -t, -t)
            let end = point(b, 0, 0)
            path.addCurve(to: end, control1: c1, control2: c2)
            a = b
        }
    }
}
