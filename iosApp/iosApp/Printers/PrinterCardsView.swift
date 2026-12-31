import SwiftUI
import Shared

/// Nozzle and Bed surface cards under the selected library printer's row (nozzle-and-plate AC8, AC9):
/// two equal white cards on the row's tint, native `Menu` with a check on the selected option. A card without options is read only
/// (no chevron, not tappable). Mirror: composeApp/.../ui/printers/PrinterCards.kt
struct PrinterCardsView: View {
    let cards: PrinterRowCards
    let onNozzle: (String) -> Void
    let onPlate: (String) -> Void
    /// The Printer tab sits inside the row (12 / 12); the Process sheet puts the cards under its title (20 / 10, like the list).
    var horizontalPadding: CGFloat = 12
    var bottomPadding: CGFloat = 12

    var body: some View {
        HStack(spacing: 8) {
            PrinterCardView(card: cards.nozzle, onPick: onNozzle) {
                NozzleIllustration(look: cards.nozzle.look, size: Double(cards.nozzle.size))
                    .frame(width: 30, height: 34)
            }
            PrinterCardView(card: cards.plate, onPick: onPlate) {
                PlateIllustration(look: cards.plate.look)
                    .frame(width: 30, height: 30)
            }
        }
        .padding(.horizontal, horizontalPadding).padding(.top, 2).padding(.bottom, bottomPadding)
    }
}

private struct PrinterCardView<Illustration: View>: View {
    let card: RowCard
    let onPick: (String) -> Void
    @ViewBuilder let illustration: () -> Illustration

    var body: some View {
        if card.options.isEmpty {
            content
        } else {
            Menu {
                ForEach(card.options, id: \.id) { option in
                    Button {
                        onPick(option.id)
                    } label: {
                        if option.selected {
                            Label(option.label, systemImage: "checkmark")
                        } else {
                            Text(option.label)
                        }
                    }
                }
            } label: {
                content.overlay(alignment: .trailing) {
                    Image(systemName: "chevron.up.chevron.down")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundStyle(Theme.text.opacity(0.45))
                        .padding(.trailing, 10)
                }
            }
            .buttonStyle(.plain)
            .disabled(!card.enabled)
        }
    }

    private var content: some View {
        HStack(spacing: 8) {
            illustration()
            VStack(alignment: .leading, spacing: 1) {
                Text(card.value).font(.system(size: 14, weight: .bold)).foregroundStyle(Theme.text).lineLimit(1)
                Text(card.subtitle).font(.system(size: 11, weight: .medium)).foregroundStyle(Theme.secondary).lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .padding(.leading, 8).padding(.trailing, 22).padding(.vertical, 6)
        .frame(maxWidth: .infinity, minHeight: 58, alignment: .leading)
        .background(Theme.row, in: RoundedRectangle(cornerRadius: 14))
        .shadow(color: .black.opacity(0.1), radius: 1.5, y: 1)
        .opacity(card.enabled ? 1 : 0.5)
        .contentShape(RoundedRectangle(cornerRadius: 14))
    }
}

private func polygon(_ k: CGFloat, _ points: [(CGFloat, CGFloat)]) -> Path {
    Path { path in
        path.move(to: CGPoint(x: points[0].0 * k, y: points[0].1 * k))
        for point in points.dropFirst() { path.addLine(to: CGPoint(x: point.0 * k, y: point.1 * k)) }
        path.closeSubpath()
    }
}

/// Nozzle: brass or steel colours, the tip's width scales with `size` (mm). Drawn on a 30 x 34 grid.
private struct NozzleIllustration: View {
    let look: String
    let size: Double

    var body: some View {
        let steel = look == "steel"
        let c1 = steel ? Color(red: 0x7C / 255, green: 0x85 / 255, blue: 0x91 / 255) : Color(red: 0xE8 / 255, green: 0xA3 / 255, blue: 0x3D / 255)
        let c2 = steel ? Color(red: 0x5A / 255, green: 0x62 / 255, blue: 0x6D / 255) : Color(red: 0xC9 / 255, green: 0x87 / 255, blue: 0x22 / 255)
        Canvas { context, canvas in
            let k = canvas.width / 30
            let w = CGFloat(1 + size * 4)
            context.fill(polygon(k, [(7, 2), (23, 2), (23, 11), (7, 11)]), with: .color(c1))
            context.fill(polygon(k, [(5, 11), (25, 11), (25, 17), (5, 17)]), with: .color(c2))
            context.fill(polygon(k, [(8, 17), (22, 17), (18, 27), (12, 27)]), with: .color(c1))
            context.fill(polygon(k, [(15 - w, 27), (15 + w, 27), (15 + 0.6 * w, 30), (15 - 0.6 * w, 30)]), with: .color(c2))
            let r = CGFloat(0.6 + size * 2.2) * k
            let drop = Path(ellipseIn: CGRect(x: 15 * k - r, y: 32.3 * k - r, width: 2 * r, height: 2 * r))
            context.fill(drop, with: .color(Color(red: 0xC2 / 255, green: 0x41 / 255, blue: 0x0C / 255)))
        }
        .accessibilityHidden(true)
    }
}

/// Bed plate: isometric plate, top colour and texture strokes follow the look. Drawn on a 30 x 30 grid.
private struct PlateIllustration: View {
    let look: String

    private static let strokes: [(CGFloat, CGFloat)] = [(8, 17), (12, 15), (16, 13), (11, 19), (15, 17), (19, 15), (14, 21), (18, 19)]

    var body: some View {
        let top: Color = look == "textured" ? Color(red: 0x5B / 255, green: 0x5F / 255, blue: 0x68 / 255)
            : look == "cool" ? Color(red: 0x3B / 255, green: 0x4A / 255, blue: 0x63 / 255)
            : Color(red: 0x6E / 255, green: 0x74 / 255, blue: 0x80 / 255)
        Canvas { context, canvas in
            let k = canvas.width / 30
            let face = polygon(k, [(3, 18), (15, 11), (27, 18), (15, 25)])
            context.fill(face, with: .color(top))
            context.stroke(face, with: .color(.black.opacity(0.25)), lineWidth: 0.8 * k)
            context.fill(polygon(k, [(3, 18), (3, 21), (15, 28), (15, 25)]), with: .color(Color(red: 0x3A / 255, green: 0x3D / 255, blue: 0x44 / 255)))
            context.fill(polygon(k, [(27, 18), (27, 21), (15, 28), (15, 25)]), with: .color(Color(red: 0x2C / 255, green: 0x2E / 255, blue: 0x33 / 255)))
            if look == "textured" {
                for (x, y) in Self.strokes {
                    var line = Path()
                    line.move(to: CGPoint(x: x * k, y: y * k))
                    line.addLine(to: CGPoint(x: (x + 2) * k, y: (y + 1) * k))
                    context.stroke(line, with: .color(.white.opacity(0.35)), lineWidth: 0.8 * k)
                }
            }
        }
        .accessibilityHidden(true)
    }
}
