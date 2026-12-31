import SwiftUI

/// Text sizes of the Pro badge (inline row text 12, search results and segmented control 10 / 11).
enum ProBadgeSize {
    /// Search result tag, segmented control.
    case small
    /// After a row label.
    case row
    /// Menu items, tool tiles, settings rows.
    case large

    var points: CGFloat {
        switch self {
        case .small: return 10
        case .row: return 11
        case .large: return 12
        }
    }
}

/// The Pro badge (pro spec AC5): a see-through yellow pill with a yellow heart and the word Pro.
/// `label` comes from the Kotlin state (`Strings.Pro.BADGE`); callers draw it only when the state carries one.
struct ProBadge: View {
    let label: String
    var size: ProBadgeSize = .large

    var body: some View {
        HStack(spacing: 3) {
            SvgPathShape(data: "M12 20.5s-7.5-4.6-9.3-9.2C1.5 8 3.6 4.5 7 4.5c2 0 3.6 1.1 5 2.9 1.4-1.8 3-2.9 5-2.9 3.4 0 5.5 3.5 4.3 6.8-1.8 4.6-9.3 9.2-9.3 9.2Z")
                .fill(Color(hex: 0xF5B000))
                .frame(width: size.points, height: size.points)
            Text(label)
                .font(.system(size: size.points, weight: .bold))
                .tracking(0.1)
                .foregroundStyle(Theme.warningInk(0x7A5200))
                .lineLimit(1)
                .fixedSize()
        }
        .padding(.leading, 5).padding(.trailing, 7).padding(.vertical, 1)
        .background(Color(red: 1, green: 194.0 / 255, blue: 26.0 / 255).opacity(0.24), in: Capsule())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(label)
    }
}

extension ProBadge {
    /// The badge as a bitmap that keeps its colors (native menu items, which can't hold a custom view).
    @MainActor
    static func menuImage(label: String) -> UIImage {
        let renderer = ImageRenderer(content: ProBadge(label: label, size: .large))
        renderer.scale = UIScreen.main.scale
        return (renderer.uiImage ?? UIImage()).withRenderingMode(.alwaysOriginal)
    }
}

/// The badge on a white base with a soft shadow, hanging off the top right corner of a tool tile.
struct ProBadgeCorner: View {
    let label: String

    var body: some View {
        ProBadge(label: label, size: .large)
            .background(Theme.row, in: Capsule())
            .shadow(color: .black.opacity(0.15), radius: 2, y: 1)
    }
}
