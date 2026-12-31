import SwiftUI
import Shared

private let amber = Theme.warningFill(0xFFF4D1)
private let amberText = Theme.warningInk(0x8A5A00)
private let bg = Theme.page
private let heartYellow = Color(hex: 0xF5B000)
private let heart = "M12 20.5s-7.5-4.6-9.3-9.2C1.5 8 3.6 4.5 7 4.5c2 0 3.6 1.1 5 2.9 1.4-1.8 3-2.9 5-2.9 3.4 0 5.5 3.5 4.3 6.8-1.8 4.6-9.3 9.2-9.3 9.2Z"

/// The paywall (pro spec AC10 to AC15). Stateless: renders PaywallState, forwards intents. A NavigationStack with
/// the system toolbar close button, shown as a native sheet (a form sheet = centered panel at regular width) by `PaywallPresenter`.
/// Mirror: composeApp/.../ui/pro/PaywallSheet.kt
struct PaywallSheetView: View {
    @ObservedObject var model: StateObserver<PaywallViewModel, PaywallState>

    private var state: PaywallState { model.state }
    private var vm: PaywallViewModel { model.viewModel }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    if state.showsResult { result } else if state.showsKeep { keep } else { plans }
                }
                .frame(maxWidth: 560)
                .frame(maxWidth: .infinity)
                .padding(.horizontal, 20)
                .padding(.top, state.showsCloseButton ? 4 : 28)
                .padding(.bottom, 12)
            }
            .background(bg.ignoresSafeArea())
            // Scroll-edge glass top and bottom ("not clear you can scroll"): the navigation bar and the footer bar get the hard
            // system edge effect once content runs under them; the footer is a safeAreaBar so it joins that effect instead of an opaque strip.
            .scrollEdgeEffectStyle(.hard, for: .top)
            .scrollEdgeEffectStyle(.hard, for: .bottom)
            .safeAreaBar(edge: .bottom) { footer }
            .toolbar {
                if state.showsCloseButton {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { vm.onCloseClicked() } label: { Image(systemName: "xmark") }
                            .disabled(!state.closeEnabled)
                            .accessibilityLabel(state.closeLabel)
                    }
                }
            }
            .toolbar(state.showsCloseButton ? .visible : .hidden, for: .navigationBar)
            .navigationBarTitleDisplayMode(.inline)
        }
        .interactiveDismissDisabled(!state.closeEnabled)
        .tint(Theme.accent)
        .foregroundStyle(Theme.text)
    }

    // MARK: Plans

    @ViewBuilder private var plans: some View {
        VStack(spacing: 8) {
            ZStack(alignment: .bottomTrailing) {
                Image("ProPaywallPhoto").resizable().scaledToFill()
                    .frame(width: 116, height: 116).clipShape(Circle())
                    .overlay(Circle().stroke(.white, lineWidth: 3))
                    .shadow(color: .black.opacity(0.12), radius: 7, y: 4)
                SvgPathShape(data: heart).fill(heartYellow).frame(width: 18, height: 18)
                    .frame(width: 34, height: 34).background(amber, in: Circle())
                    .overlay(Circle().stroke(bg, lineWidth: 3))
                    .offset(x: 2)
            }
            .accessibilityLabel(Text(verbatim: "Christian"))
            if let kicker = state.kicker {
                Text(kicker).font(.system(size: 13, weight: .bold)).foregroundStyle(amberText)
                    .padding(.horizontal, 10).padding(.vertical, 4).background(amber, in: Capsule()).padding(.top, 4)
            }
            Text(state.title).font(Theme.title(26)).padding(.top, 4)
            Text(state.intro).font(.system(size: 15)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center)
                .lineSpacing(3).frame(maxWidth: 330)
        }
        if let banner = state.saleBanner {
            SaleBannerCard(state: banner, onTap: { vm.onSaleBannerClicked() })
        }
        card {
            ForEach(Array(state.plans.enumerated()), id: \.element.id) { index, plan in
                Button { vm.onPlanSelected(id: plan.id) } label: { planRow(plan) }
                    .buttonStyle(.plain).disabled(state.busy)
                    // Outside the button: iOS 26 rounds a plain button's label; the highlight is a full-width band clipped only by the card.
                    .background(plan.selected ? amber : Color.clear, in: Rectangle())
                if let box = plan.discountBox {
                    discountBox(box).background(plan.selected ? amber : Color.clear, in: Rectangle())
                }
                if index < state.plans.count - 1 { Divider().padding(.leading, 52) }
            }
        }
        .accessibilityLabel(state.plansLabel)
        if let line = state.pricesUnavailable {
            Text(line).font(.system(size: 13)).foregroundStyle(Theme.destructive).multilineTextAlignment(.center)
        }
        card {
            ForEach(Array(state.features.enumerated()), id: \.element.id) { index, feature in
                featureRow(feature)
                if index < state.features.count - 1 { Divider().padding(.leading, 58) }
            }
        }
        Text(state.note).font(.system(size: 13)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center)
            .lineSpacing(2).padding(.horizontal, 4)
    }

    private func card<C: View>(@ViewBuilder _ content: () -> C) -> some View {
        VStack(spacing: 0) { content() }
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12))
            .clipShape(RoundedRectangle(cornerRadius: 12))
    }

    private func planRow(_ plan: PlanRow) -> some View {
        HStack(spacing: 14) {
            Circle().stroke(plan.selected ? Theme.accent : Theme.control, lineWidth: 2).frame(width: 22, height: 22)
                .overlay { if plan.selected { Circle().fill(Theme.accent).frame(width: 10, height: 10) } }
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 8) {
                    Text(plan.name).font(.system(size: 16, weight: .medium))
                    if let tag = plan.tag {
                        if plan.highlight {
                            // AC28: the sale tag, white on the accent colour.
                            Text(tag).font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.onAccent)
                                .padding(.horizontal, 8).padding(.vertical, 2).background(Theme.accentFill, in: Capsule())
                        } else {
                            Text(tag).font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.warningInk(0x7A5200))
                                .padding(.horizontal, 8).padding(.vertical, 2).background(Color(red: 1, green: 194.0 / 255, blue: 26.0 / 255).opacity(0.24), in: Capsule())
                        }
                    }
                }
                Text(plan.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 1) {
                // AC26: the full Lifetime price, crossed out above the subscriber price.
                if let original = plan.originalPrice {
                    Text(original).font(.system(size: 13)).strikethrough().foregroundStyle(Theme.secondary)
                        .accessibilityLabel(plan.originalPriceA11y ?? original)
                }
                if plan.highlight {
                    Text(plan.price).font(.system(size: 16, weight: .bold)).foregroundStyle(Theme.accent)
                } else {
                    Text(plan.price).font(.system(size: 15, weight: .semibold))
                }
            }
        }
        .padding(.horizontal, 16).padding(.vertical, 10).frame(minHeight: 60)
        .contentShape(Rectangle())
    }

    /// Cross-app spec P6: the discount box under the Lifetime row, indented to the row text.
    private func discountBox(_ box: DiscountBoxState) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(box.kicker.uppercased()).font(.system(size: 11, weight: .bold)).tracking(0.66)
                .foregroundStyle(Theme.accent).padding(.bottom, 2)
            ForEach(0..<box.rows.count, id: \.self) { i in
                let row: DiscountRow = box.rows[i]
                if row.orBefore {
                    HStack(spacing: 10) {
                        Rectangle().fill(Theme.divider).frame(height: 0.5)
                        Text("or").font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.secondary)
                        Rectangle().fill(Theme.divider).frame(height: 0.5)
                    }
                    .padding(.leading, 6)
                }
                HStack(spacing: 10) {
                    let applied = row.pillStyle == PillStyle.applied
                    Text(row.pill).font(.system(size: 14, weight: .bold))
                        .strikethrough(row.pillStyle == PillStyle.notadded)
                        .foregroundStyle(applied ? Theme.onAccent : Theme.secondary)
                        .frame(width: 48).padding(.vertical, 4)
                        .background(applied ? Theme.accentFill : Theme.chip, in: Capsule())
                    VStack(alignment: .leading, spacing: 1) {
                        Text(row.title).font(.system(size: 15, weight: .medium))
                        Text(row.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                    }
                    Spacer(minLength: 4)
                    if row.showsGet {
                        Button { vm.onGetOctoAppClicked(rowId: row.id) } label: {
                            Text(row.getLabel).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.accent)
                                .padding(.horizontal, 14).frame(minWidth: 60, minHeight: 32)
                                .overlay(Capsule().stroke(Theme.accent.opacity(0.3), lineWidth: 1))
                                .contentShape(Capsule())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(row.getA11y)
                    }
                }
                .frame(minHeight: 44)
            }
        }
        .padding(.leading, 52).padding(.trailing, 16).padding(.top, 4).padding(.bottom, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func featureRow(_ feature: FeatureRow) -> some View {
        HStack(spacing: 12) {
            SvgIcon(path: feature.iconPath, size: 18).foregroundStyle(Theme.accent)
                .frame(width: 32, height: 32)
                .background(feature.highlighted ? Theme.row : Theme.accent.opacity(0.12), in: RoundedRectangle(cornerRadius: 8))
            VStack(alignment: .leading, spacing: 2) {
                Text(feature.title).font(.system(size: 16, weight: .medium))
                Text(feature.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14).padding(.vertical, 11)
        .background(feature.highlighted ? amber : Color.clear, in: Rectangle())
    }

    // MARK: Keep (AC17)

    @ViewBuilder private var keep: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(state.title).font(Theme.title(26)).frame(maxWidth: .infinity, alignment: .leading).padding(.top, 4)
            Text(state.intro).font(.system(size: 15)).foregroundStyle(Theme.secondary).lineSpacing(3)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        card {
            ForEach(Array(state.keepRows.enumerated()), id: \.element.id) { index, row in
                Button { vm.onKeepRowSelected(id: row.id) } label: { keepRow(row) }.buttonStyle(.plain)
                if index < state.keepRows.count - 1 { Divider().padding(.leading, 52) }
            }
        }
        .accessibilityLabel(state.keepListLabel)
    }

    private func keepRow(_ row: KeepRow) -> some View {
        HStack(spacing: 14) {
            Circle().stroke(row.selected ? Theme.accent : Theme.control, lineWidth: 2).frame(width: 22, height: 22)
                .overlay { if row.selected { Circle().fill(Theme.accent).frame(width: 10, height: 10) } }
            VStack(alignment: .leading, spacing: 2) {
                Text(row.name).font(.system(size: 16, weight: .medium)).lineLimit(1)
                if let sub = row.subtitle { Text(sub).font(.system(size: 13)).foregroundStyle(Theme.secondary) }
            }
            Spacer(minLength: 8)
        }
        .padding(.horizontal, 16).padding(.vertical, 10).frame(minHeight: 60)
        .contentShape(Rectangle())
        .accessibilityAddTraits(row.selected ? [.isButton, .isSelected] : .isButton)
    }

    // MARK: Result

    @ViewBuilder private var result: some View {
        VStack(spacing: 10) {
            Group {
                switch state.resultKind {
                case .error: Text("!").font(.system(size: 30, weight: .bold)).foregroundStyle(Theme.destructive)
                case .info: Text("?").font(.system(size: 30, weight: .bold)).foregroundStyle(Theme.accent)
                case .warning: Text("!").font(.system(size: 30, weight: .bold)).foregroundStyle(amberText)
                case .busy: ProgressView().controlSize(.large)
                default: SvgPathShape(data: heart).fill(heartYellow).frame(width: 40, height: 40)
                }
            }
            .frame(width: 76, height: 76)
            .background(resultTint, in: Circle())
            Text(state.resultTitle ?? "").font(Theme.title(26)).multilineTextAlignment(.center).padding(.top, 4)
            if let text = state.resultText {
                Text(text).font(.system(size: 15)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center).lineSpacing(3).frame(maxWidth: 330)
            }
        }
        .padding(.top, 18).padding(.horizontal, 8)
    }

    private var resultTint: Color {
        switch state.resultKind {
        case .error: return Theme.errorFill(0xFDE8E6)
        case .info, .busy: return Theme.accent.opacity(0.12)
        default: return amber
        }
    }

    // MARK: Footer

    @ViewBuilder private var footer: some View {
        VStack(spacing: 8) {
            if state.showsResult {
                ForEach(state.resultActions, id: \.id) { action in
                    if action.style == .primary {
                        primary(action.label, enabled: action.enabled, busy: false) { vm.onResultAction(id: action.id) }
                    } else {
                        secondary(action.label) { vm.onResultAction(id: action.id) }
                    }
                }
            } else if state.showsKeep {
                primary(state.primaryLabel, enabled: true, busy: false) { vm.onKeepConfirmed() }
                if let unlock = state.keepUnlockLabel {
                    secondary(unlock) { vm.onKeepUnlockClicked() }
                }
            } else {
                if let test = state.testStoreNote {
                    Text(test).font(.system(size: 13, weight: .semibold)).foregroundStyle(amberText).multilineTextAlignment(.center)
                        .padding(.horizontal, 12).padding(.vertical, 8).frame(maxWidth: .infinity)
                        .background(amber, in: RoundedRectangle(cornerRadius: 12))
                }
                primary(state.primaryLabel, enabled: state.primaryEnabled, busy: state.busy) { vm.onPrimaryClicked() }
                if let note = state.footnote {
                    Text(note).font(.system(size: 12)).foregroundStyle(Theme.secondary).multilineTextAlignment(.center)
                }
                if let instead = state.showKeepInstead {
                    secondary(instead, enabled: !state.busy) { vm.onKeepInsteadClicked() }
                }
                if state.showRestore {
                    secondary(state.restoreLabel, enabled: !state.busy) { vm.onRestoreClicked() }
                }
            }
        }
        .frame(maxWidth: 560)
        .padding(.horizontal, 20).padding(.top, 10).padding(.bottom, 8)
        .frame(maxWidth: .infinity)
    }

    /// Secondary footer action: a small accent link, like Restore: Close / quiet result actions, Keep this printer instead, Unlock.
    private func secondary(_ label: String, enabled: Bool = true, action: @escaping () -> Void) -> some View {
        Button(label, action: action)
            .buttonStyle(.plain).font(.system(size: 14, weight: .medium)).foregroundStyle(Theme.accent)
            .frame(minHeight: 30).contentShape(Rectangle()).disabled(!enabled)
    }

    private func primary(_ label: String, enabled: Bool, busy: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Group {
                if busy { ProgressView().tint(.white) } else {
                    // Subscribe / Buy / Start free trial morph into each other when the plan changes.
                    Text(label).font(.system(size: 17, weight: .semibold)).foregroundStyle(.white)
                        .contentTransition(.interpolate)
                        .animation(.smooth(duration: 0.3), value: label)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 34)
        }
        // Prominent glass tinted with the accent; the label keeps an explicit white (iOS 26 re-tinted untinted labels in the bottom bar).
        .buttonStyle(.glassProminent)
        .tint(Theme.accentFill)
        .foregroundStyle(Theme.onAccent)
        .controlSize(.regular)
        // Same glow as the editor's Slice button (EditorScreen.swift).
        .accentGlow(enabled || busy)
        .disabled(!enabled && !busy)
        .allowsHitTesting(enabled)
    }
}

/// Presents the paywall as a native sheet from the topmost view controller, so any gate on any screen (also inside other sheets and covers)
/// can open it. Only Kotlin decides when it is visible; a swipe down reports `onCloseClicked`.
private struct PaywallHost: ViewModifier {
    @ObservedObject var model: StateObserver<PaywallViewModel, PaywallState>
    @State private var presenter = TopSheetPresenter(root: { PaywallHost.keyWindow()?.rootViewController })
    /// "Keeping <name>": drawn in the key window above every sheet, so it is seen after the paywall closed over a sheet.
    @State private var toastHost: UIViewController?

    func body(content: Content) -> some View {
        content
            .onChange(of: model.state.visible) { _, visible in sync(visible) }
            .onChange(of: model.state.showsResult) { _, _ in presentedDetents() }
            .onChange(of: model.state.showsKeep) { _, _ in presentedDetents() }
            .onChange(of: model.state.toast?.id) { _, _ in syncToast() }
            // AC26: the store's subscription management after a switch to lifetime.
            .onChange(of: model.state.openUrl) { _, url in
                guard let url else { return }
                if let target = URL(string: url) { UIApplication.shared.open(target) }
                model.viewModel.onUrlOpened()
            }
            // Cross-app spec P7: OctoApp's store page / purchase screen (a universal link opens OctoApp when it is installed).
            .onChange(of: model.state.octoAppLaunch?.url) { _, url in
                guard let url, let target = URL(string: url) else { return }
                UIApplication.shared.open(target)
                model.viewModel.onOctoAppLaunched()
            }
            .onAppear { if model.state.visible { DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { sync(model.state.visible) } } }
    }

    private func sync(_ visible: Bool) {
        guard visible else { return presenter.hide() }
        presenter.show(
            make: { top in
                let host = UIHostingController(rootView: PaywallSheetView(model: model))
                host.view.backgroundColor = UIColor(Theme.page)
                let regular = top.traitCollection.horizontalSizeClass == .regular
                host.modalPresentationStyle = regular ? .formSheet : .pageSheet
                applyDetents(host, regular: regular)
                return host
            },
            onSwipedAway: { [weak model] in model?.viewModel.onCloseClicked() }
        )
    }

    private func syncToast() {
        toastHost?.view.removeFromSuperview()
        toastHost = nil
        guard let toast = model.state.toast, let window = Self.keyWindow() else { return }
        let overlay = VStack {
            Spacer()
            ToastView(toast: toast, onAction: {}, onExpired: { [weak model] in model?.viewModel.onToastShown() })
                .padding(.horizontal, 16).padding(.bottom, 24)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        let host = UIHostingController(rootView: overlay)
        host.view.backgroundColor = .clear
        host.view.isUserInteractionEnabled = false
        host.view.frame = window.bounds
        host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        window.addSubview(host.view)
        toastHost = host
    }

    private func presentedDetents() {
        guard let host = presenter.sheet else { return }
        applyDetents(host, regular: host.modalPresentationStyle == .formSheet)
    }

    private func applyDetents(_ host: UIViewController, regular: Bool) {
        let result = model.state.showsResult
        let keep = model.state.showsKeep
        if regular {
            host.preferredContentSize = CGSize(width: 520, height: result ? 460 : keep ? 620 : 740)
        } else if let sheet = host.sheetPresentationController {
            sheet.prefersGrabberVisible = true
            let detents: [UISheetPresentationController.Detent] = result
                ? [.custom(identifier: .init("result")) { _ in 470 }]
                : keep ? [.custom(identifier: .init("keep")) { context in context.maximumDetentValue * 0.8 }] : [.large()]
            sheet.animateChanges { sheet.detents = detents }
        }
    }

    private static func keyWindow() -> UIWindow? {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first { $0.activationState == .foregroundActive }
            ?? UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        return scene?.keyWindow
    }
}

extension View {
    func paywallHost(_ model: StateObserver<PaywallViewModel, PaywallState>) -> some View { modifier(PaywallHost(model: model)) }
}
