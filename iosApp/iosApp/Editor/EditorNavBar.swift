import SwiftUI
import Shared

/// Chip navigation (chip-navigation AC1 to AC4, AC8, AC10, AC11): the three setup chips at the bottom of the editor or of the sidebar.
/// Stateless: renders `NavBarState`, forwards `onTabClicked`. Mirror: NavBar in composeApp/.../ui/editor/EditorScreen.kt
struct EditorNavBar: View {
    let bar: NavBarState
    let layout: WindowLayout
    /// In the sidebar: fills its width; solid fills, no glass on the sidebar's glass (AC11).
    var inSidebar = false
    let onTap: (Shared.Tab) -> Void

    /// Chip width shares (AC1): closed / open.
    private static let closedWeights: [CGFloat] = [1.3, 1.15, 0.85]
    private static let openWeights: [CGFloat] = [1.15, 1.05, 0.8]
    /// The row is always this tall; the open chips are inset by the tray's padding (AC4: chips never move).
    static let height: CGFloat = 50
    private static let tray: CGFloat = 3
    /// One white highlight that slides between the chips when the open sheet switches (AC4).
    @Namespace private var highlight
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        let open = bar.open
        WeightedRow(weights: open ? Self.openWeights : Self.closedWeights, spacing: 6) {
            ForEach(bar.chips, id: \.tab.name) { chip in
                NavChip(chip: chip, open: open, inSidebar: inSidebar, highlight: highlight) { onTap(chip.tab) }
                    .padding(open ? Self.tray : 0)
            }
        }
        .frame(height: Self.height)
        .background {
            // Open: a glass tray over the list that scrolls under the chips.
            // Grey-tinted glass, so the white selection stays a shade lighter than the tray on any background.
            if open {
                if inSidebar {
                    // Dark: a tray darker than the selection, so the selected chip still reads as raised.
                    Capsule().fill(colorScheme == .dark ? Theme.background : Theme.fill).transition(.opacity)
                } else {
                    Color.clear
                        .cardGlass(Capsule())
                        .transition(.opacity)
                }
            }
        }
        .tabletBarWidth(layout: inSidebar ? .compact : layout) // compact = no cap
        .padding(.horizontal, 12)
        .animation(.easeInOut(duration: 0.28), value: open)
        .animation(.spring(response: 0.34, dampingFraction: 0.82), value: bar.chips.map(\.selected))
    }
}

private struct NavChip: View {
    let chip: NavChipState
    let open: Bool
    let inSidebar: Bool
    let highlight: Namespace.ID
    let onTap: () -> Void

    /// In the sidebar, down to 300 pt wide, texts shrink a little before they are cut.
    private var textScale: CGFloat { inSidebar ? 0.85 : 1 }

    var body: some View {
        let selected = chip.selected
        let cta = chip.accent && !selected
        let foreground: Color = cta ? .white : (open && !selected ? Theme.secondary : Theme.text)
        Button(action: onTap) {
            // The sidebar row is narrower than a phone: less room around the texts, so they truncate later.
            HStack(spacing: inSidebar ? 6 : 8) {
                if chip.accent {
                    Image(systemName: "plus").font(.system(size: 12, weight: .bold))
                        .frame(width: 26, height: 26)
                        .background(Circle().fill(.white.opacity(cta ? 0.22 : 0)))
                        .foregroundStyle(cta ? Color.white : Theme.accent)
                }
                VStack(alignment: .leading, spacing: 1) {
                    HStack(spacing: 5) {
                        if let color = chip.color {
                            Circle().fill(Color(argb: color.int64Value)).frame(width: 10, height: 10)
                        }
                        if !chip.value.isEmpty {
                            Text(chip.value).font(.system(size: 13, weight: .bold)).lineLimit(1).minimumScaleFactor(textScale)
                        }
                    }
                    HStack(spacing: 4) {
                        // project-changes AC12: the project has changes that are not saved into the profile.
                        if chip.dot { Circle().fill(Theme.accent).frame(width: 6, height: 6) }
                        // AC2: the filament slots' colour dots (overlapping) and "+N", before the materials.
                        if !chip.slotDots.isEmpty {
                            HStack(spacing: -3) {
                                ForEach(Array(chip.slotDots.enumerated()), id: \.offset) { _, dot in
                                    Circle().fill(Color(argb: dot.int64Value)).frame(width: 10, height: 10)
                                        .overlay { Circle().strokeBorder(Theme.row, lineWidth: 1) }
                                }
                            }
                            if let more = chip.more { Text(more).font(.system(size: 11, weight: .bold)).foregroundStyle(Theme.secondary) }
                        }
                        Text(chip.kicker).font(.system(size: 11, weight: .medium)).lineLimit(1).minimumScaleFactor(textScale)
                            .foregroundStyle(cta ? Color.white.opacity(0.85) : (selected ? Theme.secondary : (open ? Theme.secondary : Theme.secondary)))
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .foregroundStyle(foreground)
            .padding(.horizontal, inSidebar ? 8 : 12)
            .frame(maxHeight: .infinity)
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        // AC8: a dimmed chip is still tappable, onTabClicked answers with a toast.
        .background {
            ZStack {
                // Closed: the glass of the old tab bar; open: the selected chip is white, the others sit bare on the tray.
                // Glass ignores opacity: the chip's own glass leaves the tree while the tray is shown.
                if !open && !cta {
                    if inSidebar {
                        Capsule().fill(Theme.fill).transition(.opacity)
                    } else {
                        // The Objects button's glass (the editor's floating controls).
                        Capsule().fill(.clear).floatingGlass(Capsule()).transition(.opacity)
                    }
                }
                Capsule().fill(Theme.accentFill).opacity(cta ? 1 : 0)
                if selected && open {
                    Capsule().fill(Theme.elevated)
                        .shadow(color: .black.opacity(0.12), radius: 4, y: 2)
                        .matchedGeometryEffect(id: "highlight", in: highlight)
                }
            }
        }
        .accentGlow(cta)
        .opacity(chip.enabled ? 1 : 0.5)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(chip.a11y)
        .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
    }
}

/// HStack whose children share the width by weight (flex-grow with a zero basis).
private struct WeightedRow: Layout {
    var weights: [CGFloat]
    var spacing: CGFloat

    var animatableData: AnimatablePair<CGFloat, AnimatablePair<CGFloat, CGFloat>> {
        get { AnimatablePair(weights[0], AnimatablePair(weights[1], weights[2])) }
        set { weights = [newValue.first, newValue.second.first, newValue.second.second] }
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        CGSize(width: proposal.width ?? 300, height: proposal.height ?? EditorNavBar.height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let count = subviews.count
        guard count > 0 else { return }
        let total = weights.prefix(count).reduce(0, +)
        let free = bounds.width - spacing * CGFloat(count - 1)
        var x = bounds.minX
        for (index, subview) in subviews.enumerated() {
            let width = free * weights[min(index, weights.count - 1)] / total
            subview.place(at: CGPoint(x: x, y: bounds.minY), anchor: .topLeading, proposal: ProposedViewSize(width: width, height: bounds.height))
            x += width + spacing
        }
    }
}
