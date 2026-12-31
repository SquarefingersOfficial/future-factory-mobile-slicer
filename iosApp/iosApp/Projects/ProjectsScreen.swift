import SwiftUI
import UniformTypeIdentifiers
import Shared

/// Projects (projects spec). Stateless: renders ProjectsState, forwards intents.
/// Mirror: composeApp/.../ui/projects/ProjectsScreen.kt
struct ProjectsScreen: View {
    @ObservedObject var model: StateObserver<ProjectsViewModel, ProjectsState>
    /// Project whose editor is loading: its card shows a spinner.
    var openingId: String? = nil

    private var state: ProjectsState { model.state }
    private var vm: ProjectsViewModel { model.viewModel }

    @Environment(\.windowLayout) private var windowLayout
    @Environment(\.colorScheme) private var colorScheme

    /// Medium + Expanded (tablet-layout AC18): adaptive grid, actions and search in the toolbar instead of the bottom bar.
    private var tablet: Bool { windowLayout != WindowLayout.compact }
    private var sidePadding: CGFloat { tablet ? 40 : 16 }
    private var gap: CGFloat { tablet ? 20 : 12 }
    private var columns: [GridItem] {
        tablet
            ? [GridItem(.adaptive(minimum: 200), spacing: gap)]
            : [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)]
    }

    var body: some View {
        // System navigation bar: large title + system search (drawer under the title). The NavigationStack is in RootView.
        Group {
            content
                .navigationTitle(state.title)
                .navigationBarTitleDisplayMode(.large)
                // Dark plate thumbnails under the transparent bar made iOS 26 flip the title white / black while scrolling:
                // the bar follows the app appearance (never the content under it) and the scroll edge is a solid page-coloured band.
                .toolbarColorScheme(colorScheme, for: .navigationBar)
                .toolbar {
                    if tablet && state.selection == nil {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button { vm.onOpenFileClicked() } label: { Label(state.openFileLabel, systemImage: "square.and.arrow.down").labelStyle(.titleAndIcon) }
                                .disabled(state.blockingLoader != nil)
                        }
                    }
                    if let selection = state.selection {
                        // Selection mode (AC28): Cancel replaces settings; tablets carry Delete up here too.
                        ToolbarItemGroup(placement: .topBarTrailing) {
                            Button(selection.cancelLabel) { vm.onSelectionCancelled() }
                            if tablet {
                                Button(selection.deleteLabel, role: .destructive) { vm.onDeleteSelectedClicked() }
                                    .buttonStyle(.borderedProminent)
                                    .tint(Theme.destructiveFill)
                                    .disabled(!selection.deleteEnabled)
                            }
                        }
                    } else {
                        // App settings (App settings AC1).
                        ToolbarItem(placement: .topBarTrailing) {
                            Button { vm.onSettingsClicked() } label: { SvgIcon(path: state.settingsIconPath, size: 22) }
                                .accessibilityLabel(state.settingsLabel)
                        }
                        // Tablets: New project is the last button, at the edge.
                        if tablet {
                            ToolbarItem(placement: .topBarTrailing) {
                                Button { vm.onNewProjectClicked() } label: { Label(state.newProjectLabel, systemImage: "plus").labelStyle(.titleAndIcon) }
                                    .buttonStyle(.borderedProminent)
                                    .tint(Theme.accentFill)
                            }
                        }
                    }
                }
                .scrollEdgeEffectStyle(.hard, for: .top)
                .modifier(SystemSearch(
                    visible: state.searchVisible,
                    text: Binding(get: { state.searchQuery }, set: { vm.onSearchChanged(query: $0) }),
                    prompt: state.searchPlaceholder
                ))
        }
        .foregroundStyle(Theme.text)
        // Store review (AC7, AC8): the system asks Apple whether the sheet shows; Kotlin only needs to hear the request was handed over.
        .reviewRequest(state.requestReview) { vm.onReviewRequestHandled() }
        .fileImporter(
            isPresented: Binding(get: { state.filePicker }, set: { _ in }),
            allowedContentTypes: [UTType(filenameExtension: "stl") ?? .data, UTType(filenameExtension: "3mf") ?? .data, .zip],
            allowsMultipleSelection: false,
            onCompletion: { result in
                switch result {
                case .success(let urls):
                    if let url = urls.first {
                        vm.onFilePicked(source: url.absoluteString, fileName: url.lastPathComponent)
                    } else {
                        vm.onFilePickCancelled()
                    }
                case .failure(let error):
                    NapierProxy.shared.w(tag: "FilePicker", message: "File picker failed: \(error.localizedDescription)")
                    vm.onFilePickCancelled()
                }
            },
            onCancellation: { vm.onFilePickCancelled() }
        )
        .sheet(isPresented: Binding(get: { state.share != nil }, set: { if !$0 { vm.onShareDismissed() } })) {
            if let share = state.share {
                ShareSheet(url: URL(fileURLWithPath: share.path))
                    .presentationDetents([.medium, .large])
            }
        }
        .zipPickerSheet(
            state: state.zipPicker,
            onEntryToggled: { vm.onZipEntryToggled(id: $0) },
            onFolderExpandToggled: { vm.onZipFolderExpandToggled(id: $0) },
            onSelectAllToggled: { vm.onZipSelectAllToggled() },
            onImport: { vm.onZipImportClicked() },
            onDismiss: { vm.onZipPickerDismissed() }
        )
        .renameAlert(
            dialog: state.renameDialog,
            onTextChanged: { vm.onRenameTextChanged(text: $0) },
            onConfirm: { vm.onRenameConfirmed() },
            onDismiss: { vm.onRenameDismissed() }
        )
        .alert(
            state.dialog?.title ?? "",
            isPresented: Binding(get: { state.dialog != nil }, set: { if !$0 { vm.onDialogDismissed() } }),
            presenting: state.dialog,
            actions: { dialog in Button(dialog.button) { vm.onDialogDismissed() } },
            message: { dialog in Text(dialog.message) }
        )
        // The binding setter does nothing: each button sends its own intent.
        .alert(
            state.confirmDelete?.title ?? "",
            isPresented: Binding(get: { state.confirmDelete != nil }, set: { _ in }),
            presenting: state.confirmDelete,
            actions: { dialog in
                Button(dialog.confirmLabel, role: .destructive) { vm.onDeleteSelectedConfirmed() }
                Button(dialog.cancelLabel, role: .cancel) { vm.onDeleteSelectedDismissed() }
            },
            message: { dialog in Text(dialog.message) }
        )
        // Both buttons send their own intent: the binding setter would dismiss before "Open project" runs.
        .alert(
            state.stoppedDialog?.title ?? "",
            isPresented: Binding(get: { state.stoppedDialog != nil }, set: { _ in }),
            presenting: state.stoppedDialog,
            actions: { dialog in
                Button(dialog.openLabel) { vm.onStoppedDialogOpenClicked() }
                Button(dialog.okLabel, role: .cancel) { vm.onStoppedDialogDismissed() }
            },
            message: { dialog in Text(dialog.message) }
        )
    }

    private var content: some View {
        ZStack {
            Theme.background.ignoresSafeArea()

            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    if let banner = state.saleBanner {
                        SaleBannerCard(state: banner, onTap: { vm.onSaleBannerClicked() }, onDismiss: { vm.onSaleBannerDismissed() })
                            .transition(.opacity)
                    }
                    if state.searchVisible {
                        HStack {
                            // Stacked so the outgoing and incoming view cross-fade in place.
                            ZStack(alignment: .leading) {
                                if let selection = state.selection {
                                    Button(selection.selectAllLabel) { vm.onSelectAllClicked() }
                                        .font(.system(size: 15, weight: .medium))
                                        .foregroundStyle(Theme.accent)
                                        .frame(minHeight: 44)
                                        .transition(.opacity)
                                } else {
                                    Text(state.countLabel).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                                        .transition(.opacity)
                                }
                            }
                            Spacer()
                            if let label = state.selectLabel {
                                Button(label) { vm.onSelectClicked() }
                                    .font(.system(size: 15, weight: .medium))
                                    .foregroundStyle(Theme.accent)
                                    .frame(minHeight: 44)
                                    .padding(.trailing, 12)
                                    .transition(.opacity)
                            }
                            if state.sortVisible {
                                Button { vm.onSortClicked() } label: {
                                    HStack(spacing: 4) {
                                        Text(state.sortLabel)
                                        Image(systemName: "chevron.up.chevron.down").font(.system(size: 11, weight: .semibold))
                                    }
                                    .font(.system(size: 15, weight: .medium))
                                    .foregroundStyle(Theme.accent)
                                    .frame(minHeight: 44)
                                }
                            }
                        }
                    }
                    LazyVGrid(columns: columns, spacing: gap) {
                        ForEach(state.cards, id: \.id) { card in
                            ProjectCard(card: card, vm: vm, opening: card.id == openingId)
                                .transition(.scale(scale: 0.9).combined(with: .opacity))
                        }
                    }
                    .animation(.easeInOut(duration: 0.25), value: state.cards.map { $0.id })
                    if let title = state.emptyTitle {
                        VStack(spacing: 6) {
                            Text(title)
                                .font(.system(size: state.emptyMessage != nil ? 20 : 15, weight: state.emptyMessage != nil ? .semibold : .regular))
                            if let message = state.emptyMessage {
                                Text(message).font(.system(size: 15)).foregroundStyle(Theme.secondary)
                            }
                        }
                        .multilineTextAlignment(.center)
                        .frame(maxWidth: .infinity)
                        .padding(.top, 120)
                    }
                }
                .padding(.horizontal, sidePadding)
                .padding(.bottom, 120)
            }
            .scrollDismissesKeyboard(.interactively)

            if !tablet { bottomBar }

            // The transition sits on the toast itself (not on a full-screen stack), so it slides a short distance.
            VStack {
                Spacer()
                if let toast = state.toast {
                    ToastView(toast: toast, onAction: { vm.onUndoClicked() }, onExpired: { vm.onToastExpired() })
                        .padding(.horizontal, 16)
                        .padding(.bottom, 28 + 52 + 12)
                        .transition(.offset(y: 40).combined(with: .opacity))
                }
            }
            .zIndex(1)

            // The blocking loader ("Opening file" while the system picker is on its way) is drawn by RootView over the whole NavigationStack.
        }
        .animation(.spring(duration: 0.35, bounce: 0.1), value: state.toast?.id)
        .animation(.easeInOut(duration: 0.25), value: state.selection != nil)
    }

    private var bottomBar: some View {
        VStack {
            Spacer()
            // Stacked so the two bars slide past each other instead of squeezing into one row.
            ZStack(alignment: .bottom) {
                if let selection = state.selection {
                    Button { vm.onDeleteSelectedClicked() } label: {
                        Label(selection.deleteLabel, systemImage: "trash")
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundStyle(selection.deleteEnabled ? Color.white : Theme.secondary)
                            .frame(maxWidth: .infinity)
                            .frame(height: 52)
                            .background(selection.deleteEnabled ? Theme.destructiveFill : Theme.disabledFill, in: Capsule())
                    }
                    .disabled(!selection.deleteEnabled)
                    .animation(.easeInOut(duration: 0.2), value: selection.deleteEnabled)
                    .transition(.offset(y: 40).combined(with: .opacity))
                } else {
                    HStack(spacing: 10) {
                        Button { vm.onOpenFileClicked() } label: {
                            Label(state.openFileLabel, systemImage: "square.and.arrow.down")
                                .font(.system(size: 16, weight: .semibold))
                                .padding(.horizontal, 20)
                                .frame(height: 52)
                        }
                        .lightGlass(Capsule(), steady: true)
                        .disabled(state.blockingLoader != nil)
                        Button { vm.onNewProjectClicked() } label: {
                            Label(state.newProjectLabel, systemImage: "plus")
                                .font(.system(size: 17, weight: .semibold))
                                .foregroundStyle(Theme.onAccent)
                                .frame(maxWidth: .infinity)
                                .frame(height: 52)
                                .background(Theme.accentFill, in: Capsule())
                                .accentGlow()
                        }
                    }
                    .transition(.offset(y: 40).combined(with: .opacity))
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 8)
        }
    }
}

private struct ProjectCard: View {
    let card: ProjectCardState
    let vm: ProjectsViewModel
    let opening: Bool

    var body: some View {
        ZStack(alignment: .topTrailing) {
            // Tap + long-press gestures instead of a Button: a long-press starts selection and must not also open the card.
            VStack(alignment: .leading, spacing: 0) {
                    ProjectThumbnail(path: card.thumbnailPath, version: card.thumbnailVersion)
                        .overlay {
                            if opening {
                                ZStack {
                                    Color.black.opacity(0.35)
                                    ProgressView().tint(.white)
                                }
                                .transition(.opacity)
                            }
                        }
                        .animation(.easeOut(duration: 0.2), value: opening)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(card.name).font(.system(size: 15, weight: .semibold)).lineLimit(1)
                        if !card.date.isEmpty {
                            Text(card.date).font(.system(size: 12)).foregroundStyle(Theme.secondary).lineLimit(1)
                        }
                        if !card.meta.isEmpty || !card.filamentColors.isEmpty {
                            HStack(spacing: 4) {
                                ForEach(Array(card.filamentColors.enumerated()), id: \.offset) { _, color in
                                    Circle().fill(Color(argb: color.int64Value)).frame(width: 10, height: 10)
                                        .overlay(Circle().strokeBorder(Theme.hairlineStrong, lineWidth: 1))
                                }
                                Text(card.meta).font(.system(size: 12)).foregroundStyle(Theme.secondary).lineLimit(1)
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 12)
                    .padding(.top, 10)
                    .padding(.bottom, 12)
                }
                .background(Theme.row)
                .clipShape(RoundedRectangle(cornerRadius: 12))
                .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(Theme.cardOutline, lineWidth: 1) }
                .shadow(color: .black.opacity(0.12), radius: 4, y: 1)
            .contentShape(RoundedRectangle(cornerRadius: 12))
            .overlay {
                RoundedRectangle(cornerRadius: 12).stroke(Theme.accent, lineWidth: 3)
                    .opacity(card.selected?.boolValue == true ? 1 : 0)
            }
            // While selecting every card toggles, also the ones that can't be opened.
            .onTapGesture { if card.openEnabled || card.selected != nil { vm.onCardClicked(id: card.id) } }
            .onLongPressGesture { vm.onCardLongPressed(id: card.id) }
            .sensoryFeedback(.selection, trigger: card.selected?.boolValue == true)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(card.selected?.boolValue == true ? [.isButton, .isSelected] : .isButton)

            if let selected = card.selected?.boolValue {
                SelectionCheck(selected: selected)
                    .padding(10)
                    .allowsHitTesting(false)
                    .transition(.scale(scale: 0.6).combined(with: .opacity))
            } else {
                Menu { menuItems } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 13, weight: .bold))
                        .frame(width: 30, height: 30)
                        .lightGlass(Circle(), steady: true)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel(card.menuAccessibilityLabel)
                .padding(4)
                .transition(.scale(scale: 0.6).combined(with: .opacity))
            }
        }
        .animation(.easeInOut(duration: 0.2), value: card.selected?.boolValue)
    }

    @ViewBuilder private var menuItems: some View {
        ForEach(card.menu, id: \.action) { item in
            Button(role: item.destructive ? .destructive : nil) {
                vm.onCardMenuAction(id: card.id, action: item.action)
            } label: {
                Label(item.label, systemImage: icon(item.action))
            }
            .disabled(!item.enabled)
        }
    }

    private func icon(_ action: ProjectAction) -> String {
        switch action {
        case .open: return "chevron.right"
        case .rename: return "pencil"
        case .duplicate: return "plus.square.on.square"
        case .share, .export_: return "square.and.arrow.up"
        case .delete_: return "trash"
        case .select: return "checkmark.circle"
        default: return "circle"
        }
    }
}

private struct SelectionCheck: View {
    let selected: Bool

    var body: some View {
        ZStack {
            Circle().fill(selected ? Theme.accentFill : Theme.row.opacity(0.7))
            Circle().strokeBorder(selected ? Theme.onAccent : Theme.secondary, lineWidth: 2)
            if selected {
                Image(systemName: "checkmark").font(.system(size: 13, weight: .bold)).foregroundStyle(Theme.onAccent)
                    .transition(.scale.combined(with: .opacity))
            }
        }
        .frame(width: 28, height: 28)
        .accessibilityHidden(true)
    }
}

private struct ProjectThumbnail: View {
    @Environment(\.windowLayout) private var windowLayout
    private var tablet: Bool { windowLayout != WindowLayout.compact }
    let path: String?
    /// The file is rewritten under the same path; a new version makes SwiftUI rebuild the image.
    let version: Int32

    var body: some View {
        // Phones: fixed 104 pt. Tablets (tablet-layout AC18): wider cards keep the phone card's framing (174 x 104) instead of
        // zooming into the centre of the snapshot. The frame is a fixed-shape box; the image fills it and is clipped.
        Group {
            if tablet {
                Color.clear.aspectRatio(174.0 / 104.0, contentMode: .fit)
            } else {
                Color.clear.frame(height: 104)
            }
        }
        .frame(maxWidth: .infinity)
        .overlay {
            ZStack {
                Theme.thumbnail
                if let path, let image = UIImage(contentsOfFile: path) {
                    Image(uiImage: image).resizable().scaledToFill()
                } else {
                    PlaceholderBed()
                }
            }
        }
        .clipped()
    }
}

/// Empty bed seen from a 3/4 angle.
private struct PlaceholderBed: View {
    var body: some View {
        Canvas { context, size in
            func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * size.width, y: y * size.height) }
            var side = Path()
            side.move(to: p(0.12, 0.5)); side.addLine(to: p(0.5, 0.78)); side.addLine(to: p(0.88, 0.5))
            side.addLine(to: p(0.88, 0.55)); side.addLine(to: p(0.5, 0.83)); side.addLine(to: p(0.12, 0.55)); side.closeSubpath()
            var top = Path()
            top.move(to: p(0.5, 0.22)); top.addLine(to: p(0.88, 0.5)); top.addLine(to: p(0.5, 0.78)); top.addLine(to: p(0.12, 0.5)); top.closeSubpath()
            context.fill(side, with: .color(Color(hex: 0x17181B)))
            context.fill(top, with: .color(Color(hex: 0x2C2E33)))
        }
    }
}

/// Toast (AC13): background fills left to right over `durationMs`, then it dismisses itself; restarts when the toast id changes.
struct ToastView: View {
    let toast: ToastState
    let onAction: () -> Void
    let onExpired: () -> Void
    /// False: the owner dismisses it (filament Undo toast: the view model's own 5 s timer).
    var expires: Bool = true

    var body: some View {
        HStack(spacing: 12) {
            Text(toast.message).font(.system(size: 14)).lineLimit(1)
            if let label = toast.actionLabel {
                Button(label, action: onAction).font(.system(size: 14, weight: .semibold)).foregroundStyle(Theme.accent)
            }
        }
        .padding(.leading, 16).padding(.trailing, toast.actionLabel != nil ? 8 : 16)
        .frame(height: 48)
        .lightGlass(Capsule(), steady: true)
        .overlay(alignment: .leading) { ToastFill(durationMs: toast.durationMs).id(toast.id).clipShape(Capsule()) }
        .task(id: toast.id) {
            if !expires { return }
            try? await Task.sleep(for: .milliseconds(toast.durationMs))
            if !Task.isCancelled { onExpired() }
        }
    }
}

/// Countdown tint growing left to right; recreated per toast (`.id`), so it always starts empty. Reduce Motion: no fill.
private struct ToastFill: View {
    let durationMs: Int64
    @State private var progress: CGFloat = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Rectangle().fill(Theme.tint(0.10))
            .scaleEffect(x: progress, anchor: .leading)
            .allowsHitTesting(false)
            .task {
                if reduceMotion { return }
                withAnimation(.linear(duration: Double(durationMs) / 1000)) { progress = 1 }
            }
    }
}

/// The X on every toast: dismisses it like its timer would.
struct ToastDismissButton: View {
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Image(systemName: "xmark").font(.system(size: 12, weight: .semibold)).frame(width: 32, height: 32).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Strings.shared.TOAST_DISMISS_A11Y)
    }
}

/// Blocking loader: light dim + centered message card. Always in the tree; `state == nil` hides it (fade, card also scales).
struct BlockingLoader: View {
    let state: BlockingLoaderState?

    var body: some View {
        ZStack {
            if let state {
                // Thin blur + dim over the app behind the card.
                Rectangle().fill(.ultraThinMaterial).opacity(0.6)
                    .overlay(Color.black.opacity(0.15))
                    .ignoresSafeArea()
                    .contentShape(Rectangle())
                    .onTapGesture {}
                    .transition(.opacity)
                HStack(spacing: 16) {
                    ProgressView().controlSize(.regular).tint(Theme.secondary)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(state.title)
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(Theme.text)
                            .lineLimit(1)
                            .truncationMode(.middle)
                        if let subtitle = state.subtitle {
                            Text(subtitle)
                                .font(.system(size: 13))
                                .foregroundStyle(Theme.secondary)
                                .lineLimit(1)
                        }
                    }
                    .id(state.title + "|" + (state.subtitle ?? ""))
                    .transition(.opacity)
                }
                .padding(.horizontal, 24)
                .padding(.vertical, 20)
                .frame(maxWidth: 280)
                .background(Theme.row, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
                .shadow(color: .black.opacity(0.2), radius: 16, y: 6)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel([state.title, state.subtitle].compactMap { $0 }.joined(separator: ", "))
                .transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
        }
        .animation(.easeOut(duration: 0.2), value: state != nil)
        .animation(.easeOut(duration: 0.2), value: (state?.title ?? "") + (state?.subtitle ?? ""))
    }
}

extension View {
    /// Rename dialog (AC10): field prefilled, Save disabled while blank. The text lives in Kotlin.
    func renameAlert(
        dialog: RenameDialogState?,
        onTextChanged: @escaping (String) -> Void,
        onConfirm: @escaping () -> Void,
        onDismiss: @escaping () -> Void
    ) -> some View {
        alert(
            dialog?.title ?? "",
            isPresented: Binding(get: { dialog != nil }, set: { if !$0 { onDismiss() } }),
            presenting: dialog,
            actions: { d in
                TextField("", text: Binding(get: { d.text }, set: onTextChanged))
                Button(d.saveLabel, action: onConfirm).disabled(!d.saveEnabled)
                Button(d.cancelLabel, role: .cancel, action: onDismiss)
            }
        )
    }
}

/// System search field (`.searchable`) shown only while there are projects to search.
private struct SystemSearch: ViewModifier {
    let visible: Bool
    let text: Binding<String>
    let prompt: String

    func body(content: Content) -> some View {
        if visible {
            content
                .searchable(text: text, placement: .navigationBarDrawer(displayMode: .always), prompt: prompt)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
        } else {
            content
        }
    }
}
