import SwiftUI
import Shared

/// The Print sheet: OctoApp printers, matching tags, Upload and print / Upload only / Share G-code.
/// Mirror: composeApp/.../ui/print/PrintSheet.kt. Stateless: all text and flags come from Kotlin.
struct PrintHandoffSheet: View {
    let state: PrintSheetState
    let viewModel: PrintSheetViewModel

    @State private var dragOffset: CGFloat = 0
    /// Height of the sheet content (the sheet is as tall as it, up to 90 % of the screen, then scrolls).
    @State private var contentHeight: CGFloat = 400

    var body: some View {
        ZStack(alignment: .bottom) {
            if state.visible {
                Color.black.opacity(0.25)
                    .ignoresSafeArea()
                    .contentShape(Rectangle())
                    .onTapGesture { viewModel.onDismissed() }
                    .transition(.opacity)
            }
            if state.visible {
                content(state)
                    .offset(y: dragOffset)
                    .gesture(
                        DragGesture()
                            .onChanged { dragOffset = max(0, $0.translation.height) }
                            .onEnded { value in
                                if value.translation.height > 120 || value.predictedEndTranslation.height > 300 {
                                    viewModel.onDismissed()
                                } else {
                                    withAnimation(.spring(duration: 0.3)) { dragOffset = 0 }
                                }
                            }
                    )
                    .transition(.move(edge: .bottom))
                    .onAppear { dragOffset = 0 }
            }
        }
        .ignoresSafeArea(edges: .bottom)
        .animation(.spring(duration: 0.32, bounce: 0.1), value: state.visible)
    }

    private func content(_ live: PrintSheetState) -> some View {
        let inner = VStack(spacing: 14) {
            header(live)
            if let stale = live.stale { staleBanner(stale) }
            body(of: live)
        }
        .padding(EdgeInsets(top: 12, leading: 16, bottom: 24, trailing: 16))
        // Short content sizes the sheet; long content (many printers) scrolls inside 90 % of the screen.
        return ScrollView {
            inner.onGeometryChange(for: CGFloat.self) { $0.size.height } action: { contentHeight = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .frame(height: min(contentHeight, UIScreen.main.bounds.height * 0.9))
        .frame(maxWidth: 480)
        .background(alignment: .top) {
            RoundedRectangle(cornerRadius: 34, style: .continuous).fill(Theme.page)
                .shadow(color: .black.opacity(0.18), radius: 20, y: 12)
                .overlay(alignment: .top) {
                    Capsule().fill(Theme.control).frame(width: 36, height: 5).padding(.top, 8)
                }
        }
        .clipShape(RoundedRectangle(cornerRadius: 34, style: .continuous))
        .padding(8)
    }

    private func header(_ live: PrintSheetState) -> some View {
        HStack(spacing: 12) {
            Image(systemName: "doc.text")
                .font(.system(size: 20, weight: .medium))
                .foregroundStyle(Theme.accent)
                .frame(width: 44, height: 44)
                .background(Theme.accent.opacity(0.12), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            VStack(alignment: .leading, spacing: 2) {
                Text(live.title).font(Theme.title(19)).lineLimit(1).truncationMode(.tail)
                Text(live.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1)
            }
            Spacer(minLength: 0)
            Button { viewModel.onDismissed() } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 13, weight: .bold))
                    .foregroundStyle(Theme.secondary)
                    .frame(width: 32, height: 32)
                    .background(Theme.fill, in: Circle())
            }
            .accessibilityLabel(live.closeLabel)
        }
        .padding(.horizontal, 4)
        .padding(.top, 14)
    }

    private func staleBanner(_ stale: StaleWarning) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "exclamationmark.triangle").font(.system(size: 15, weight: .semibold))
            Text(stale.message).font(.system(size: 14)).frame(maxWidth: .infinity, alignment: .leading)
            Button { viewModel.onSliceAgainClicked() } label: {
                Text(stale.actionLabel).font(.system(size: 14, weight: .semibold))
                    .padding(.horizontal, 12).frame(minHeight: 36)
                    .background(Theme.tint(0.06), in: Capsule())
            }
        }
        .foregroundStyle(Theme.warningInk(0x7A4E00))
        .padding(EdgeInsets(top: 10, leading: 14, bottom: 10, trailing: 10))
        .background(Theme.warningFill(0xFFF4D6), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    @ViewBuilder
    private func body(of live: PrintSheetState) -> some View {
        switch live.content {
        case let loading as PrintSheetContentLoading:
            if live.loading {
                HStack(spacing: 10) {
                    ProgressView()
                    Text(loading.message).font(.system(size: 14)).foregroundStyle(Theme.secondary)
                }
                .padding(.vertical, 16)
            }
        case let printers as PrintSheetContentPrinters:
            printersContent(live, printers)
        case let none as PrintSheetContentNoPrinters:
            infoCard {
                octoAppIcon(size: 56)
                Text(none.title).font(Theme.title(18)).multilineTextAlignment(.center)
                Text(none.message).font(.system(size: 13)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center)
                tonalButton(none.openLabel) { viewModel.onOpenOctoAppClicked() }
            }
            shareRow(live)
        case let update as PrintSheetContentUpdateNeeded:
            card {
                Button { viewModel.onUpdateOctoAppClicked() } label: {
                    HStack(spacing: 12) {
                        octoAppIcon(size: 36)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(update.title).font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.text)
                            Text(update.message).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        Image(systemName: "arrow.up.right").font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.secondary)
                    }
                    .padding(EdgeInsets(top: 10, leading: 16, bottom: 10, trailing: 12))
                    .frame(minHeight: 64)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            shareRow(live)
        case let missing as PrintSheetContentNotInstalled:
            if let promo = missing.promo { promoCard(promo) }
            shareRow(live)
            if let reopen = missing.reopenLabel {
                Button { viewModel.onPromoReopened() } label: {
                    Text(reopen).font(.system(size: 14)).underline().foregroundStyle(Theme.secondary)
                        .frame(maxWidth: .infinity, minHeight: 44)
                }
            }
        default:
            EmptyView()
        }
    }

    private func printersContent(_ live: PrintSheetState, _ content: PrintSheetContentPrinters) -> some View {
        let stale = live.stale != nil
        return VStack(spacing: 14) {
            VStack(alignment: .leading, spacing: 6) {
                Text(content.header)
                    .font(.system(size: 13)).foregroundStyle(Theme.secondary)
                    .padding(.leading, 16)
                card {
                    ForEach(Array(content.rows.enumerated()), id: \.element.id) { index, row in
                        Button { viewModel.onPrinterClicked(id: row.id) } label: { printerRow(row) }
                            .buttonStyle(.plain)
                            .disabled(stale)
                        if index < content.rows.count - 1 {
                            Rectangle().fill(Theme.separator).frame(height: 0.5)
                        }
                    }
                }
            }
            .opacity(stale ? 0.45 : 1)
            VStack(spacing: 8) {
                pillButton(content.uploadAndPrintLabel, enabled: content.actionsEnabled, tonal: false, height: 52) { viewModel.onUploadAndPrintClicked() }
                pillButton(content.uploadOnlyLabel, enabled: content.actionsEnabled, tonal: true, height: 48) { viewModel.onUploadOnlyClicked() }
                Button { viewModel.onShareClicked() } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "square.and.arrow.up").font(.system(size: 15, weight: .semibold))
                        Text(live.shareLabel).font(.system(size: 15, weight: .semibold))
                    }
                    .foregroundStyle(live.shareEnabled ? Theme.accent : Theme.secondary)
                    .frame(maxWidth: .infinity, minHeight: 44)
                }
                .disabled(!live.shareEnabled)
            }
        }
    }

    private func printerRow(_ row: PrinterRow) -> some View {
        HStack(alignment: .top, spacing: 14) {
            ZStack {
                Circle().stroke(row.selected ? Theme.accent : Theme.control, lineWidth: 2).frame(width: 22, height: 22)
                if row.selected { Circle().fill(Theme.accent).frame(width: 10, height: 10) }
            }
            .padding(.top, 1)
            VStack(alignment: .leading, spacing: 3) {
                Text(row.name).font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.text)
                Text(row.detail).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                if let tag = row.tag {
                    Text(tag)
                        .font(.system(size: 11, weight: .bold))
                        .foregroundStyle(tagColor(row.tagKind).1)
                        .padding(.horizontal, 7).padding(.vertical, 2)
                        .background(tagColor(row.tagKind).0, in: RoundedRectangle(cornerRadius: 6))
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 16).padding(.vertical, 12)
        .opacity(row.dimmed ? 0.5 : 1)
        .contentShape(Rectangle())
    }

    private func tagColor(_ kind: TagKind) -> (Color, Color) {
        switch kind {
        case .accent: return (Theme.accent.opacity(0.12), Theme.accent)
        case .warning: return (Theme.warningFill(0xFFF4D6), Theme.warningInk(0x7A4E00))
        default: return (Theme.fill, Theme.secondary)
        }
    }

    private func promoCard(_ promo: Promo) -> some View {
        infoCard {
            octoAppIcon(size: 56)
            Text(promo.title).font(Theme.title(18)).multilineTextAlignment(.center)
            Text(promo.message).font(.system(size: 13)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center)
            pillButton(promo.buttonLabel, enabled: true, tonal: false, height: 52) { viewModel.onGetOctoAppClicked() }
        }
        .overlay(alignment: .topTrailing) {
            Button { viewModel.onPromoDismissed() } label: {
                Image(systemName: "xmark").font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.secondary)
                    .frame(width: 32, height: 32).background(Theme.fill, in: Circle())
            }
            .padding(8)
            .accessibilityLabel(promo.dismissLabel)
        }
    }

    private func shareRow(_ live: PrintSheetState) -> some View {
        card {
            Button { viewModel.onShareClicked() } label: {
                HStack(spacing: 12) {
                    Image(systemName: "square.and.arrow.up")
                        .font(.system(size: 17, weight: .medium)).foregroundStyle(Theme.text)
                        .frame(width: 36, height: 36).background(Theme.fill, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    VStack(alignment: .leading, spacing: 2) {
                        Text(live.shareLabel).font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.text)
                        Text(live.shareHint).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .padding(EdgeInsets(top: 10, leading: 16, bottom: 10, trailing: 12))
                .frame(minHeight: 64)
            }
            .buttonStyle(.plain)
            .disabled(!live.shareEnabled)
        }
    }

    private func card<C: View>(@ViewBuilder _ content: () -> C) -> some View {
        VStack(spacing: 0) { content() }
            .frame(maxWidth: .infinity)
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func infoCard<C: View>(@ViewBuilder _ content: () -> C) -> some View {
        VStack(spacing: 8) { content() }
            .padding(EdgeInsets(top: 20, leading: 20, bottom: 16, trailing: 20))
            .frame(maxWidth: .infinity)
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func octoAppIcon(size: CGFloat) -> some View {
        Image(uiImage: UIImage(named: "octoapp-icon") ?? UIImage())
            .resizable()
            .frame(width: size, height: size)
            .clipShape(RoundedRectangle(cornerRadius: size * 0.27, style: .continuous))
            .accessibilityHidden(true)
    }

    private func pillButton(_ label: String, enabled: Bool, tonal: Bool, height: CGFloat, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label)
                .font(.system(size: height >= 52 ? 17 : 16, weight: .semibold))
                .foregroundStyle(!enabled ? Theme.secondary : (tonal ? Theme.accent : Theme.onAccent))
                .frame(maxWidth: .infinity, minHeight: height)
                .background(!enabled || tonal ? (tonal && enabled ? Theme.accent.opacity(0.12) : Theme.fill) : Theme.accentFill, in: Capsule())
        }
        .disabled(!enabled)
    }

    private func tonalButton(_ label: String, action: @escaping () -> Void) -> some View {
        pillButton(label, enabled: true, tonal: true, height: 48, action: action)
    }
}
