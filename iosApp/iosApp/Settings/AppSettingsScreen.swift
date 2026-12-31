import SwiftUI
import Shared

/// App settings (app-settings spec). Stateless: renders AppSettingsState, forwards intents.
/// One NavigationStack page per entry of `stackTitles` (Main, Licenses, License), pushed in the Projects stack with the system toolbar
/// (phone and tablet). Mirror: composeApp/.../ui/appsettings/AppSettingsScreen.kt
struct AppSettingsPageView: View {
    @ObservedObject var model: StateObserver<AppSettingsViewModel, AppSettingsState>
    /// 0 = main, 1 = licenses, 2 = license detail.
    let index: Int

    /// Kept while the page slides out after Kotlin already went back (its title / detail are gone from the state by then).
    @State private var title = ""
    @State private var detail: LicenseDetail?
    /// Tutoriel de prise en main, rouvert depuis Réglages → Aide.
    @State private var showingTutorial = false

    private var state: AppSettingsState { model.state }
    private var vm: AppSettingsViewModel { model.viewModel }

    private let bg = Theme.page

    var body: some View {
        page
            .navigationTitle(index < state.stackTitles.count ? state.stackTitles[index] : title)
            .navigationBarTitleDisplayMode(index == 0 ? .large : .inline)
            .onAppear { remember() }
            .onChange(of: state.stackTitles) { _, _ in remember() }
            .onChange(of: state.license) { _, _ in remember() }
    }

    private func remember() {
        if index < state.stackTitles.count { title = state.stackTitles[index] }
        if index == 2, let license = state.license { detail = license }
    }

    @ViewBuilder private var page: some View {
        if index == 0 {
            scroll { mainPage }.modifier(MainPageEffects(model: model))
        } else if index == 1 {
            scroll { licensesPage }
        } else {
            scroll { licensePage }
        }
    }

    private func scroll<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        let body = content()
        return ScrollViewReader { proxy in
            ScrollView {
                body
                    .frame(maxWidth: 560)
                    .frame(maxWidth: .infinity)
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                    .padding(.bottom, 32)
            }
            #if DEBUG
            .onReceive(NotificationCenter.default.publisher(for: .pkSettingsScrollEnd)) { _ in
                withAnimation { proxy.scrollTo("footer", anchor: .bottom) }
            }
            #endif
        }
        .background(bg.ignoresSafeArea())
        .foregroundStyle(Theme.text)
    }

    // MARK: Main page

    private var mainPage: some View {
        VStack(alignment: .leading, spacing: 20) {
            // Fork Squarefingers : carte abonnement Pro masquee (multi deblocage, aucun achat).
            ForEach(state.groups, id: \.label) { group in
                VStack(alignment: .leading, spacing: 6) {
                    Text(group.label.uppercased())
                        .font(.system(size: 13)).foregroundStyle(Theme.secondary).padding(.leading, 16)
                    CardList(count: group.rows.count) { index in
                        AppSettingRowView(row: group.rows[index], vm: vm)
                    }
                }
            }
            VStack(alignment: .leading, spacing: 6) {
                Text("AIDE")
                    .font(.system(size: 13)).foregroundStyle(Theme.secondary).padding(.leading, 16)
                CardList(count: 1) { _ in
                    Button { showingTutorial = true } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "graduationcap.fill")
                                .font(.system(size: 16, weight: .medium))
                                .foregroundStyle(Theme.accent)
                                .frame(width: 32, height: 32)
                                .background(Theme.accent.opacity(0.12), in: RoundedRectangle(cornerRadius: 8))
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Tutoriel de prise en main").font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.text)
                                Text("Revoir les bases, écran par écran").font(.system(size: 13)).foregroundStyle(Theme.secondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            Image(systemName: "chevron.right")
                                .font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.secondary)
                        }
                        .padding(.leading, 12).padding(.trailing, 14).padding(.vertical, 8)
                        .frame(minHeight: 56)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            footer
        }
        .sheet(isPresented: $showingTutorial) {
            TutorialView()
        }
    }

    /// "Pocket Knife Pro" (AC16): heart disc, title, tier line; a chevron when a tap does something.
    private func proCard(_ row: ProRowState) -> some View {
        let tappable = row.action != .none
        return Button { vm.onProRowClicked() } label: {
            HStack(spacing: 14) {
                SvgPathShape(data: "M12 20.5s-7.5-4.6-9.3-9.2C1.5 8 3.6 4.5 7 4.5c2 0 3.6 1.1 5 2.9 1.4-1.8 3-2.9 5-2.9 3.4 0 5.5 3.5 4.3 6.8-1.8 4.6-9.3 9.2-9.3 9.2Z")
                    .fill(Color(hex: 0xF5B000)).frame(width: 26, height: 26)
                    .frame(width: 48, height: 48).background(Theme.warningFill(0xFFF4D1), in: Circle())
                VStack(alignment: .leading, spacing: 2) {
                    Text(row.title).font(Theme.title(18)).foregroundStyle(Theme.text)
                    Text(row.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary).multilineTextAlignment(.leading)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if tappable { Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.secondary) }
            }
            .padding(14)
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .allowsHitTesting(tappable)
    }

    private func footerLink(_ label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(label).underline().foregroundStyle(Theme.accent).frame(minHeight: 44)
        }
    }

    private var footer: some View {
        let footer = state.footer
        return VStack(spacing: 0) {
            boldedText(footer.versionLine, footer.boldParts)
            boldedText(footer.madeLine, footer.boldParts)
            if let engine = footer.engineLine { Text(engine) }
            HStack(spacing: 6) {
                footerLink(footer.privacyLabel) { vm.onPrivacyClicked() }
                Text(footer.linkSeparator.trimmingCharacters(in: .whitespaces))
                footerLink(footer.termsLabel) { vm.onTermsClicked() }
                Text(footer.linkSeparator.trimmingCharacters(in: .whitespaces))
                footerLink(footer.licensesLabel) { vm.onLicensesClicked() }
            }
        }
        .font(.system(size: 15))
        .foregroundStyle(Theme.secondary)
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .padding(.top, 8)
        .id("footer")
    }

    // MARK: Licenses

    private var licensesPage: some View {
        let page = state.licenses
        return VStack(alignment: .leading, spacing: 20) {
            if let page {
                Text(leadText(page))
                    .font(.system(size: 15)).foregroundStyle(Theme.secondary).padding(.horizontal, 4)
                    .environment(\.openURL, OpenURLAction { _ in vm.onSourceLinkClicked(); return .handled })
                CardList(count: page.rows.count) { index in
                    let row = page.rows[index]
                    Button { vm.onLicenseClicked(id: row.id) } label: {
                        HStack(spacing: 12) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(row.name).font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.text)
                                Text(row.license).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                            }
                            Spacer()
                            Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.secondary)
                        }
                        .padding(.leading, 16).padding(.trailing, 14).frame(minHeight: 56)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    private func leadText(_ page: LicensesPage) -> AttributedString {
        var text = AttributedString(page.lead)
        if let range = text.range(of: page.linkText) {
            text[range].link = URL(string: "futurefactorymobileslicer://source")
            text[range].foregroundColor = Theme.accent
            text[range].underlineStyle = .single
        }
        return text
    }

    private var licensePage: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let detail = state.license ?? detail {
                if let url = detail.url {
                    Button { vm.onLicenseUrlClicked() } label: {
                        Text("\(detail.urlLabel): \(url)").font(.system(size: 15)).underline().foregroundStyle(Theme.accent).multilineTextAlignment(.leading)
                    }
                    .padding(.horizontal, 4)
                }
                LazyVStack(alignment: .leading, spacing: 12) {
                    ForEach(Array(detail.paragraphs.enumerated()), id: \.offset) { _, paragraph in
                        Text(paragraph).font(.system(size: 13)).foregroundStyle(Theme.secondary).padding(.horizontal, 4)
                    }
                }
                .textSelection(.enabled)
            }
        }
    }
}

/// Sheets, dialogs, toast, loader and URL opening of the settings; attached to the main page (the bottom of the settings stack).
private struct MainPageEffects: ViewModifier {
    @ObservedObject var model: StateObserver<AppSettingsViewModel, AppSettingsState>
    @Environment(\.windowLayout) private var windowLayout

    private var state: AppSettingsState { model.state }
    private var vm: AppSettingsViewModel { model.viewModel }

    func body(content: Content) -> some View {
        let tablet = windowLayout != .compact
        content
            .sheet(isPresented: Binding(get: { state.exportSheet != nil }, set: { if !$0 { vm.onExportDismissed() } })) {
                if let sheet = state.exportSheet {
                    ExportSheetView(sheet: sheet, vm: vm)
                        .presentationDetents([.height(tablet ? 520 : 560)])
                        .presentationDragIndicator(.visible)
                }
            }
            .sheet(isPresented: Binding(get: { state.share != nil }, set: { if !$0 { vm.onShareDismissed() } })) {
                if let share = state.share {
                    ShareSheet(url: URL(fileURLWithPath: share.path)).presentationDetents([.medium, .large])
                }
            }
            .sheet(isPresented: Binding(get: { state.reportSheet != nil }, set: { if !$0 { vm.reportSheet?.onCancelClicked() } })) {
                if let report = state.reportSheet, let reportVm = vm.reportSheet {
                    ReportSheetView(state: report, vm: reportVm).presentationDragIndicator(.visible)
                }
            }
            .modifier(DeleteConfirm(dialog: state.deleteDialog, tablet: tablet, vm: vm))
            .onChange(of: state.openUrl) { _, url in
                guard let url, let target = URL(string: url) else { return }
                UIApplication.shared.open(target)
                vm.onUrlOpened()
            }
            .overlay(alignment: .bottom) {
                if let toast = state.toast {
                    ToastView(toast: toast, onAction: {}, onExpired: { vm.onToastExpired() })
                        .padding(.horizontal, 16)
                        .padding(.bottom, 32)
                        .transition(.offset(y: 40).combined(with: .opacity))
                }
            }
            .animation(.spring(duration: 0.35, bounce: 0.1), value: state.toast?.id)
            .overlay { BlockingLoader(state: state.blockingLoader) }
    }
}

/// White rounded list card with hairlines between rows.
private struct CardList<Row: View>: View {
    let count: Int
    @ViewBuilder let row: (Int) -> Row

    var body: some View {
        VStack(spacing: 0) {
            ForEach(0..<count, id: \.self) { index in
                row(index)
                if index < count - 1 { Divider().padding(.leading, 16) }
            }
        }
        .background(Theme.row, in: RoundedRectangle(cornerRadius: 12))
    }
}

private struct AppSettingRowView: View {
    let row: SettingsRow
    let vm: AppSettingsViewModel

        private var tint: Color { Theme.accent }

    var body: some View {
        content
            .padding(.leading, 12).padding(.trailing, 14).padding(.vertical, 8)
            .frame(minHeight: 56)
            .opacity(row.enabled ? 1 : 0.4)
    }

    @ViewBuilder private var content: some View {
        if row.kind == .choice {
            HStack(spacing: 12) {
                tile
                labels
                Menu {
                    Picker(row.label, selection: Binding(
                        get: { Int(row.selectedIndex) },
                        set: { chosen(Int32($0)) }
                    )) {
                        ForEach(Array(row.options.enumerated()), id: \.offset) { index, option in
                            Text(option).tag(index)
                        }
                    }
                } label: {
                    HStack(spacing: 4) {
                        Text(row.value ?? "").font(.system(size: 15))
                        Image(systemName: "chevron.up.chevron.down").font(.system(size: 12, weight: .semibold))
                    }
                    .foregroundStyle(Theme.secondary)
                }
            }
        } else if row.kind == .toggle {
            HStack(spacing: 12) {
                tile
                labels
                Toggle("", isOn: Binding(get: { row.checked }, set: { toggled($0) }))
                    .labelsHidden().tint(Theme.accentFill)
            }
        } else {
            Button { tapped() } label: {
                HStack(spacing: 12) {
                    tile
                    labels
                    Image(systemName: row.kind == .externallink ? "arrow.up.right" : "chevron.right")
                        .font(.system(size: 13, weight: .semibold)).foregroundStyle(Theme.secondary)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .disabled(!row.enabled)
        }
    }

    private var tile: some View {
        SvgIcon(path: row.iconPath, size: 18)
            .foregroundStyle(tint)
            .frame(width: 32, height: 32)
            .background(Theme.accent.opacity(0.12), in: RoundedRectangle(cornerRadius: 8))
    }

    private var labels: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: 6) {
                Text(row.label).font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.text)
                if let badge = row.badge { ProBadge(label: badge, size: .large) }
            }
            if let sub = row.subtitle {
                Text(sub).font(.system(size: 13)).foregroundStyle(Theme.secondary).multilineTextAlignment(.leading)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func chosen(_ index: Int32) {
        switch row.id {
        case .appearance: vm.onAppearanceSelected(index: index)
        case .previewdetail: vm.onPreviewDetailSelected(index: index)
        default: break
        }
    }

    private func toggled(_ on: Bool) {
        switch row.id {
        case .animatepreview: vm.onAnimatePreviewToggled(on: on)
        case .backgroundslicing: vm.onBackgroundSlicingToggled(on: on)
        case .allowmixedtemperatures: vm.onAllowMixedTemperaturesToggled(on: on)
        case .smoothedges: vm.onSmoothEdgesToggled(on: on)
        default: vm.onCrashReportingToggled(on: on)
        }
    }

    private func tapped() {
        switch row.id {
        case .importprofiles: vm.onImportProfilesClicked()
        case .exportprofiles: vm.onExportClicked()
        case .deleteallprofiles: vm.onDeleteAllClicked()
        case .faq: vm.onFaqClicked()
        case .restorepurchase: vm.onRestoreClicked()
        case .managesubscription: vm.onManageSubscriptionClicked()
        case .switchtolifetime: vm.onSwitchToLifetimeClicked()
        case .bugreport: vm.onBugReportClicked()
        case .rateapp: vm.onRateAppClicked()
        default: vm.onFeedbackClicked()
        }
    }
}

private struct ExportSheetView: View {
    let sheet: ExportSheetState
    let vm: AppSettingsViewModel

    var body: some View {
        NavigationStack {
            content
                .navigationTitle(sheet.title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button(sheet.cancelLabel, role: .cancel) { vm.onExportDismissed() }
                    }
                }
        }
        .tint(Theme.accent)
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(sheet.lead).font(.system(size: 15)).foregroundStyle(Theme.secondary)
            CardList(count: sheet.rows.count) { index in
                let row = sheet.rows[index]
                Button { vm.onExportRowToggled(kind: row.kind) } label: {
                    HStack(spacing: 14) {
                        Image(systemName: row.checked ? "checkmark.circle.fill" : "circle")
                            .font(.system(size: 22)).foregroundStyle(row.checked ? Theme.accent : Theme.control)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(row.label).font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.text)
                            Text(row.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                        }
                        Spacer()
                    }
                    .padding(.horizontal, 16).frame(minHeight: 60)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            Text(sheet.footnote).font(.system(size: 13)).foregroundStyle(Theme.secondary)
            Button { vm.onExportConfirmed() } label: {
                Text(sheet.exportLabel).font(.system(size: 17, weight: .semibold)).foregroundStyle(sheet.exportEnabled ? Theme.onAccent : Theme.secondary)
                    .frame(maxWidth: .infinity).frame(height: 52)
                    .background(sheet.exportEnabled ? Theme.accentFill : Theme.fill, in: Capsule())
                    .accentGlow(sheet.exportEnabled)
            }
            .disabled(!sheet.exportEnabled)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 20)
        .padding(.top, 8)
        .padding(.bottom, 12)
        .background(Theme.page.ignoresSafeArea())
        .foregroundStyle(Theme.text)
    }
}

/// Delete all (AC9): action sheet on a phone, alert on a tablet.
private struct DeleteConfirm: ViewModifier {
    let dialog: DeleteAllDialogState?
    let tablet: Bool
    let vm: AppSettingsViewModel

    func body(content: Content) -> some View {
        let open = Binding(get: { dialog != nil }, set: { if !$0 { vm.onDeleteAllCancelled() } })
        if tablet {
            content.alert(dialog?.title ?? "", isPresented: open, presenting: dialog) { d in
                Button(d.dialogConfirmLabel, role: .destructive) { vm.onDeleteAllConfirmed() }
                Button(d.cancelLabel, role: .cancel) {}
            } message: { d in Text(d.message) }
        } else {
            content.confirmationDialog(dialog?.title ?? "", isPresented: open, titleVisibility: .visible, presenting: dialog) { d in
                Button(d.confirmLabel, role: .destructive) { vm.onDeleteAllConfirmed() }
                Button(d.cancelLabel, role: .cancel) {}
            } message: { d in Text(d.message) }
        }
    }
}

/// Text with the given parts in bold (the version, "for you"); presentation only.
private func boldedText(_ text: String, _ parts: [String]) -> Text {
    var result = Text("")
    var rest = Substring(text)
    while !rest.isEmpty {
        let hit = parts.compactMap { part in rest.range(of: part).map { ($0, part) } }.min { $0.0.lowerBound < $1.0.lowerBound }
        guard let (range, part) = hit else { result = result + Text(String(rest)); break }
        result = result + Text(String(rest[rest.startIndex..<range.lowerBound])) + Text(part).bold().foregroundColor(Theme.text)
        rest = rest[range.upperBound...]
    }
    return result
}
