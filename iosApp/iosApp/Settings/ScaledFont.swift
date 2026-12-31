import SwiftUI
import UIKit

/// Settings editor type scale: the base sizes follow Dynamic Type (capped at 2x so layouts keep working).
extension Font {
    static func scaled(_ size: CGFloat, weight: Font.Weight = .regular, design: Font.Design = .default) -> Font {
        .system(size: scaledSize(size), weight: weight, design: design)
    }

    static func scaledTitle(_ size: CGFloat) -> Font {
        .custom("Ubuntu-Bold", fixedSize: min(UIFontMetrics.default.scaledValue(for: size), size * 1.35))
    }

    private static func scaledSize(_ size: CGFloat) -> CGFloat {
        min(UIFontMetrics.default.scaledValue(for: size), size * 2)
    }
}
