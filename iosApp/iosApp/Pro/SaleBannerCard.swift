import SwiftUI
import Shared

/// The sale card (pro spec AC28), shared by the paywall and the project list: dark gradient, white text, title and "ENDS IN" on the
/// first line, the headline and the four countdown tiles on the second. `state.dismissLabel` non-nil = the project list's white X,
/// answered with `onDismiss`. No state, no text of its own.
struct SaleBannerCard: View {
    let state: SaleBannerState
    let onTap: () -> Void
    var onDismiss: (() -> Void)? = nil

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            Button(action: onTap) {
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(state.title).kerning(0.66).lineLimit(1)
                        Spacer(minLength: 8)
                        if let label = state.countdownLabel { Text(label).kerning(0.66).lineLimit(1) }
                    }
                    .font(.system(size: 11, weight: .bold)).foregroundStyle(.white.opacity(0.85))
                    HStack(spacing: 8) {
                        Text(state.text).font(Theme.title(19)).foregroundStyle(.white).lineLimit(1).minimumScaleFactor(0.7).layoutPriority(-1)
                        Spacer(minLength: 0)
                        if let tiles = state.countdownTiles {
                            HStack(spacing: 4) {
                                ForEach(Array(tiles.enumerated()), id: \.offset) { _, tile in
                                    HStack(alignment: .firstTextBaseline, spacing: 1) {
                                        Text(tile.number).font(.system(size: 14, weight: .bold)).monospacedDigit().foregroundStyle(.white)
                                        Text(tile.unit).font(.system(size: 10, weight: .semibold)).foregroundStyle(.white.opacity(0.8))
                                    }
                                    .padding(.horizontal, 6).padding(.vertical, 3)
                                    .background(Color(red: 80.0 / 255, green: 22.0 / 255, blue: 0).opacity(0.2), in: RoundedRectangle(cornerRadius: 7))
                                }
                            }
                            .fixedSize()
                            .accessibilityElement(children: .ignore)
                            .accessibilityLabel(state.countdownA11y ?? "")
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.leading, 14).padding(.trailing, onDismiss == nil ? 14 : 2)
                .padding(.top, 10).padding(.bottom, 12)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if let onDismiss, let label = state.dismissLabel {
                Button(action: onDismiss) {
                    Image(systemName: "xmark").font(.system(size: 13, weight: .semibold)).foregroundStyle(.white)
                        .frame(width: 40, height: 40)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(label)
            }
        }
        .background(
            LinearGradient(colors: [Color(hex: 0x2A2A2A), Color(hex: 0x161616)], startPoint: .topLeading, endPoint: .bottomTrailing),
            in: RoundedRectangle(cornerRadius: 12)
        )
        .shadow(color: Theme.accent.opacity(0.2), radius: 6, x: 0, y: 4)
    }
}
