import SwiftUI
import Shared

/// "Slice in the background" explainer before the system notification prompt (spec background-slicing AC1).
/// iPhone: floating sheet. iPad: width capped, exact layout later.
/// Mirror: composeApp/.../ui/editor/NotificationExplainerSheet.kt. Stateless.
struct NotificationExplainerSheet: View {
    let state: NotificationExplainerState?
    let onAllow: () -> Void
    let onDismiss: () -> Void

    @State private var dragOffset: CGFloat = 0

    var body: some View {
        ZStack(alignment: .bottom) {
            if state != nil {
                Color.black.opacity(0.32)
                    .ignoresSafeArea()
                    .contentShape(Rectangle())
                    .onTapGesture(perform: onDismiss)
                    .transition(.opacity)
            }
            if let state {
                content(state)
                    .offset(y: dragOffset)
                    .gesture(
                        DragGesture()
                            .onChanged { dragOffset = max(0, $0.translation.height) }
                            .onEnded { value in
                                if value.translation.height > 120 || value.predictedEndTranslation.height > 300 {
                                    onDismiss()
                                } else {
                                    withAnimation(.spring(duration: 0.3)) { dragOffset = 0 }
                                }
                            }
                    )
                    .transition(.move(edge: .bottom))
                    .onAppear { dragOffset = 0 }
            }
        }
        // 8 pt from the screen edge (over the tab bar), concentric with the display corners.
        .ignoresSafeArea(edges: .bottom)
        .animation(.spring(duration: 0.32, bounce: 0.1), value: state != nil)
    }

    private func content(_ state: NotificationExplainerState) -> some View {
        VStack(alignment: .leading, spacing: 24) {
            Capsule()
                .fill(Theme.tint(0.18))
                .frame(width: 36, height: 5)
                .frame(maxWidth: .infinity)
            illustration(state)
            VStack(alignment: .leading, spacing: 10) {
                Text(state.title).font(Theme.title(24))
                Text(state.message)
                    .font(.system(size: 15))
                    .foregroundStyle(Theme.secondary)
                    .lineSpacing(4)
                    .fixedSize(horizontal: false, vertical: true)
            }
            VStack(alignment: .leading, spacing: 16) {
                ForEach(state.bullets, id: \.title) { bullet in
                    HStack(alignment: .top, spacing: 14) {
                        Image(systemName: bullet.icon.symbol)
                            .font(.system(size: 17, weight: .medium))
                            .foregroundStyle(Theme.accent)
                            .frame(width: 36, height: 36)
                            .background(Theme.accent.opacity(0.12), in: RoundedRectangle(cornerRadius: 10))
                        VStack(alignment: .leading, spacing: 2) {
                            Text(bullet.title).font(.system(size: 15, weight: .semibold))
                            Text(bullet.text)
                                .font(.system(size: 13))
                                .foregroundStyle(Theme.secondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }
            }
            VStack(spacing: 10) {
                Button(action: onAllow) {
                    Text(state.allowLabel)
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Theme.onAccent)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(Theme.accentFill, in: Capsule()).accentGlow()
                }
                Button(action: onDismiss) {
                    Text(state.notNowLabel)
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(Theme.accent)
                        .frame(maxWidth: .infinity, minHeight: 44)
                }
                Text(state.footnote)
                    .font(.system(size: 12))
                    .foregroundStyle(Theme.secondary)
            }
            .padding(.top, 6)
        }
        .padding(EdgeInsets(top: 12, leading: 28, bottom: 30, trailing: 28))
        .background(Theme.page, in: RoundedRectangle(cornerRadius: 38, style: .continuous))
        .shadow(color: .black.opacity(0.25), radius: 20, y: -8)
        .frame(maxWidth: 560)
        .padding(8)
    }

    /// Dark lock screen with the notification the user will get.
    private func illustration(_ state: NotificationExplainerState) -> some View {
        ZStack(alignment: .top) {
            LinearGradient(colors: [Color(hex: 0x3A3D44), Color(hex: 0x17181B)], startPoint: .topLeading, endPoint: .bottomTrailing)
            RoundedRectangle(cornerRadius: 16)
                .fill(Color.white.opacity(0.35))
                .frame(height: 44)
                .padding(.horizontal, 34)
                .padding(.top, 18)
            HStack(spacing: 10) {
                Image(uiImage: UIImage(named: "notification-app-icon") ?? UIImage())
                    .resizable()
                    .frame(width: 36, height: 36)
                    .clipShape(RoundedRectangle(cornerRadius: 9, style: .continuous))
                VStack(alignment: .leading, spacing: 1) {
                    HStack {
                        Text(state.previewApp).fontWeight(.semibold)
                        Spacer()
                        Text(state.previewTime)
                    }
                    .font(.system(size: 12))
                    .foregroundStyle(Theme.secondary)
                    Text(state.previewTitle).font(.system(size: 14, weight: .semibold))
                    Text(state.previewText)
                        .font(.system(size: 12.5))
                        .foregroundStyle(Color(hex: 0x3C3C43))
                        .lineLimit(1)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(Color.white.opacity(0.92), in: RoundedRectangle(cornerRadius: 18))
            .shadow(color: .black.opacity(0.3), radius: 10, y: 6)
            .padding(.horizontal, 30) // card ≈ 82 % of the illustration width
            .padding(.top, 34)
        }
        .frame(height: 128)
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .accessibilityHidden(true)
        // A picture of the lock screen and its light notification card: the same in both appearances.
        .environment(\.colorScheme, .light)
    }
}

private extension ExplainerIcon {
    var symbol: String {
        switch self {
        case .phone: return "iphone"
        case .bell: return "bell"
        case .shield: return "shield"
        default: return "circle"
        }
    }
}
