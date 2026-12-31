import SwiftUI
import Shared

/// Design tokens. Presentation only. Future Factory Mobile Slicer : fond noir profond, jaune Stade Rochelais
/// #FFCC00 en accent (bouton principal, sélection), gris très foncé, texte blanc cassé. Les deux variantes
/// (clair/sombre) portent la même palette noire : l'app est noire quel que soit le réglage d'apparence.
enum Theme {
    static let background = dynamic(0x0A0A0A, 0x0A0A0A)
    /// Settings and grouped pages.
    static let page = dynamic(0x0A0A0A, 0x0A0A0A)
    static let settingsPage = dynamic(0x0A0A0A, 0x0A0A0A)
    static let text = dynamic(0xF5F5F5, 0xF5F5F5)
    static let secondary = dynamic(0xA8A8A8, 0xA8A8A8)
    /// Text, icons, selection and tint. Fills behind white content use [accentFill].
    static let accent = dynamic(0xFFCC00, 0xFFCC00)
    static let accentFill = Color(hex: 0xFFCC00)
    /// Texte/icônes sur fond jaune #FFCC00 : noir (blanc illisible sur jaune).
    static let onAccent = Color(hex: 0x0A0A0A)
    static let destructive = dynamic(0xB42318, 0xFF7A70)
    static let destructiveFill = Color(hex: 0xB42318)
    static let row = dynamic(0x161616, 0x161616)
    /// Dialogs, menus, segmented thumb.
    static let elevated = dynamic(0x1F1F1F, 0x1F1F1F)
    static let rowSelected = dynamic(0xFFCC00, 0xFFCC00, lightAlpha: 0.16, darkAlpha: 0.16)
    static let separator = dynamic(0x2A2A2A, 0x2A2A2A)
    /// Thin divider lines that are a shade darker than [separator] in light.
    static let divider = dynamic(0x333333, 0x333333)
    static let fill = dynamic(0x767680, 0x767680, lightAlpha: 0.12, darkAlpha: 0.28)
    /// Outline of swatches and thumbnails.
    static let hairline = dynamic(0x000000, 0xFFFFFF, lightAlpha: 0.12, darkAlpha: 0.18)
    /// Edge of a card that only has a shadow in light (a black shadow does not show on the dark page).
    static let cardOutline = dynamic(0x000000, 0xFFFFFF, lightAlpha: 0, darkAlpha: 0.12)
    /// Behind a project thumbnail: the page color in light, a step above it in dark.
    static let thumbnail = dynamic(0x161616, 0x161616)
    /// Outline of filament colours: a white one must stay visible on a white row.
    static let hairlineStrong = dynamic(0x000000, 0xFFFFFF, lightAlpha: 0.28, darkAlpha: 0.28)
    /// Faint button or field fill inside a card (black in light, white in dark).
    static func tint(_ light: Double) -> Color { dynamic(0x000000, 0xFFFFFF, lightAlpha: light, darkAlpha: light * 1.6) }
    /// Unchecked circles and drag handles.
    static let control = dynamic(0xC7C7CC, 0x72747D)
    static let chip = dynamic(0x1F1F1F, 0x1F1F1F)
    static let disabledFill = dynamic(0x2A2A2A, 0x2A2A2A)
    static let disabledText = dynamic(0xAEAEB2, 0x6B6D75)
    /// Amber cards and tags; [light] is the light value of the place (they differ slightly).
    static func warningFill(_ light: UInt32) -> Color { dynamic(light, 0x3A2D0C) }
    static func warningInk(_ light: UInt32) -> Color { dynamic(light, 0xFFD88A) }
    static func errorFill(_ light: UInt32) -> Color { dynamic(light, 0x4A1A16) }
    static let errorInk = dynamic(0x912018, 0xFFB4AB)
    static let success = dynamic(0x15803D, 0x4ADE80)

    static func dynamic(_ light: UInt32, _ dark: UInt32, lightAlpha: Double = 1, darkAlpha: Double = 1) -> Color {
        Color(uiColor: UIColor { traits in
            let isDark = traits.userInterfaceStyle == .dark
            return UIColor(Color(hex: isDark ? dark : light)).withAlphaComponent(isDark ? darkAlpha : lightAlpha)
        })
    }

    /// White frosted glass in light, the dark row color in dark (dark icons would not read on adaptive glass).
    static func glassTint(_ opacity: Double) -> Color { dynamic(0x161616, 0x161616, lightAlpha: opacity, darkAlpha: opacity) }

    /// The panel of an open setup chip in the sidebar: a step away from the sidebar, rows still stand out on it.
    static let sidebarPanel = dynamic(0x101010, 0x101010)

    /// Ubuntu (brand) for titles; body uses SF.
    static func title(_ size: CGFloat) -> Font { .custom("Ubuntu-Bold", size: size) }
}

extension Color {
    init(hex: UInt32) {
        self.init(red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }

    /// Kotlin colors are 0xAARRGGBB longs.
    init(argb: Int64) {
        self.init(
            .sRGB,
            red: Double((argb >> 16) & 0xFF) / 255,
            green: Double((argb >> 8) & 0xFF) / 255,
            blue: Double(argb & 0xFF) / 255,
            opacity: Double((argb >> 24) & 0xFF) / 255
        )
    }
}

extension View {
    /// Liquid Glass with a white tint: plain glass adapts to the backdrop and turns dark over the dark preview,
    /// which makes our dark icons and text unreadable. The tint keeps it a light, frosted glass.
    /// [steady]: strong tint so the brightness does not follow the backdrop (tab bar; every
    /// overlay button and control follows the tab bar).
    /// The editor's floating controls over the canvas (top bar buttons, view cube, Objects button, setup chips, layer slider):
    /// lighter than [steady], so the plate shows through a bit; all of them share it so they look alike.
    func floatingGlass<S: Shape>(_ shape: S, interactive: Bool = false) -> some View {
        let glass = Glass.regular.tint(Theme.glassTint(0.5))
        return glassEffect(interactive ? glass.interactive() : glass, in: shape)
    }

    func lightGlass<S: Shape>(_ shape: S, interactive: Bool = false, steady: Bool = false) -> some View {
        // Thin white tint (thinner glass); enough to keep dark icons legible over the dark print preview.
        let glass = Glass.regular.tint(Theme.glassTint(steady ? 0.75 : 0.15))
        return glassEffect(interactive ? glass.interactive() : glass, in: shape)
    }

    /// Glass of a card that holds white tiles (Arrange sheet). Adaptive glass turns near white over a light scene, so a white tint
    /// made the white tiles vanish; a light grey tint keeps the card a shade darker than its tiles on any background.
    func cardGlass<S: Shape>(_ shape: S) -> some View {
        glassEffect(Glass.regular.tint(Theme.dynamic(0x161616, 0x161616, lightAlpha: 0.7, darkAlpha: 0.7)), in: shape)
    }

    /// The glow under every primary (accent-filled) button (standard on both platforms). Mirror: `AccentButton` /
    /// `Modifier.accentGlow` in AccentGlow.kt. [color]: the button's fill (always the accent, also for delete).
    func accentGlow(_ enabled: Bool = true, color: Color = Theme.accentFill) -> some View {
        shadow(color: color.opacity(enabled ? 0.35 : 0), radius: 12, y: 8)
    }
}

/// Tablet layout: unless the window is Compact the floating tab bar and the sheets above it are at most
/// `TabletLayout.barMaxWidth` wide, centred; Compact (phones) is unchanged. The editor passes `state.layout`, other screens use the
/// environment's window layout. Mirror: `tabletBarWidth(layout:)` in WindowLayout.kt.
private struct TabletBarWidth: ViewModifier {
    let layout: WindowLayout?
    @Environment(\.windowLayout) private var windowLayout

    func body(content: Content) -> some View {
        content.frame(maxWidth: (layout ?? windowLayout) != .compact ? CGFloat(TabletLayout.shared.barMaxWidth) : .infinity)
    }
}

extension View {
    func tabletBarWidth(layout: WindowLayout? = nil) -> some View { modifier(TabletBarWidth(layout: layout)) }
}

/// Animates changes of [value] only between two shown values (a selection moving from row to row). The first value (sheet opened,
/// list loaded, tab switched) applies without animation, so the content is just there instead of growing in.
struct ChangeAnimation<V: Equatable>: ViewModifier {
    let animation: Animation
    let value: V?
    @State private var shown: V?

    func body(content: Content) -> some View {
        content
            .animation(shown != nil && value != nil ? animation : nil, value: value)
            .onChange(of: value, initial: true) { _, new in shown = new }
    }
}

extension View {
    func changeAnimation<V: Equatable>(_ animation: Animation, value: V?) -> some View {
        modifier(ChangeAnimation(animation: animation, value: value))
    }
}

extension Array {
    /// nil for an empty array (for [View.changeAnimation]: no selection yet = nothing shown).
    var nilIfEmpty: [Element]? { isEmpty ? nil : self }
}

/// The pencil of a printer, filament or process row. The whole end of the row takes the click, not only the lines of the icon.
struct RowEditIcon: View {
    var body: some View {
        Image(systemName: "pencil").font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.accent)
            .frame(width: 48, height: 60)
            .contentShape(Rectangle())
            // Takes up less room than it reacts on: the icon and the row's height stay as they are.
            .padding(EdgeInsets(top: -8, leading: -4, bottom: -8, trailing: -4))
    }
}
