import SwiftUI
import UniformTypeIdentifiers
import UserNotifications
import Shared

/// Editor (slice-loop spec). Stateless: renders EditorState, forwards intents.
/// Mirror: composeApp/.../ui/editor/EditorScreen.kt
struct EditorScreen: View {
    @ObservedObject var model: StateObserver<EditorViewModel, EditorState>
    let canvas: CanvasHolder
    @StateObject private var printersModel: FlowObserver<PrintersState>
    @StateObject private var filamentsModel: FlowObserver<FilamentsState>
    @StateObject private var printsModel: FlowObserver<PrintsState>
    /// The split view's sidebar width; follows a drag of its handle without the rest of the editor state changing.
    @StateObject private var sidebarSize: FlowObserver<SidebarWidthState>
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.windowSize) private var windowSize
    /// The "…" sheet is open (a transient UI fact; the content and actions come from `state.projectMenu`).
    @State private var showMore = false
    /// What was picked in the "…" popover, until it has closed.
    @State private var afterMore: (() -> Void)?
    @State private var sliderAreaHeight: CGFloat = 0
    @State private var sliderCardOther: CGFloat = 0
    /// Last open sheet, kept for the top bar while it fades out (chip-navigation AC6).
    @State private var lastSheet: SheetState?

    init(model: StateObserver<EditorViewModel, EditorState>, canvas: CanvasHolder) {
        _model = ObservedObject(wrappedValue: model)
        self.canvas = canvas
        _printersModel = StateObject(wrappedValue: FlowObserver(model.viewModel.printers.state))
        _filamentsModel = StateObject(wrappedValue: FlowObserver(model.viewModel.filaments.state))
        _printsModel = StateObject(wrappedValue: FlowObserver(model.viewModel.prints.state))
        _sidebarSize = StateObject(wrappedValue: FlowObserver(model.viewModel.sidebarSize.state))
    }

    @State private var keyboardHeight: CGFloat = 0
    /// The Objects sheet is on screen (until its dismissal animation ended). The file picker waits for it: SwiftUI drops a presentation
    /// that starts while another sheet is still up or going away, and "Opening file" then stays forever.
    @State private var objectsSheetUp = false
    /// The same for the add sheet: the file picker (File with its explanation hidden), the ZIP picker and the error alert wait until it is gone.
    @State private var addSheetUp = false
    /// tablet-layout AC23: sizes of the corner and of the cards, measured; nothing else reads them.
    @State private var cornerSize = CGSize.zero
    @State private var cardArea = CornerObstacle()
    /// The window's lower edge in global coordinates (`windowSize` leaves out the safe areas).
    @State private var windowBottom: CGFloat = 0
    /// tablet-layout AC31: the sidebar or the paint panel in its place; the same area as the bottom cards'.
    private var toastLeading: CGFloat {
        let panel = state.paint != nil ? state.layout == .expanded : state.sidebar?.visible == true && state.layOnFace == nil
        return panel ? sidebarFootprint - 16 : 0
    }
    private var sidebarFootprint: CGFloat { CGFloat(sidebarSize.state.footprint) }
    private var state: EditorState { model.state }
    /// Chip navigation AC5 / AC6: a sheet covers the screen (not in the split view): More / Undo, the views row, the layer slider and the bottom cards fade out.
    private var sheetCovers: Bool { state.sidebar == nil && state.sheet != nil }
    private var vm: EditorViewModel { model.viewModel }

    var body: some View {
        ZStack {
            Theme.background.ignoresSafeArea()
            PlateCanvas(
                holder: canvas, state: state.canvas, onEvent: { vm.onCanvasEvent(event: $0) },
                shortcuts: state.shortcuts, onShortcut: { _ = vm.onShortcut(action: $0) }
            )
                .ignoresSafeArea()
            ContextMenuAnchor(menu: state.contextMenu, onPicked: { vm.onContextMenuItemPicked(id: $0) }, onDismissed: { vm.onContextMenuDismissed() })
                .ignoresSafeArea()

            // Chip navigation AC5: canvas -> sheet panel -> top bar -> chip row.
            if state.sidebar == nil && state.layOnFace == nil && state.paint == nil {
                EditorSheet(
                    sheet: state.sheet,
                    printers: printersModel.state,
                    printersViewModel: vm.printers,
                    filaments: filamentsModel.state,
                    filamentsViewModel: vm.filaments,
                    prints: printsModel.state,
                    printsViewModel: vm.prints,
                    topInset: topGap + 44 + 12,
                    // 14 above the chip row (28 from the edge, 50 tall); with the keyboard up (filament search) the sheet ends at the keyboard.
                    bottomInset: keyboardHeight > 0 ? keyboardHeight : 28 + EditorNavBar.height + 14,
                    onSwipeBack: { vm.onBackClicked() }
                )
                .animation(.snappy, value: keyboardHeight > 0)
                .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillChangeFrameNotification)) { note in
                    guard let end = (note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? NSValue)?.cgRectValue else { return }
                    let screen = (UIApplication.shared.connectedScenes.first as? UIWindowScene)?.screen.bounds.height ?? 0
                    keyboardHeight = max(0, screen - end.minY)
                }
            }
            if state.layOnFace == nil && state.paint == nil { overlays }
            // Chip navigation AC14: sidebar hidden = an open chip's content in a card around the chips.
            if state.sidebar != nil && state.layOnFace == nil && state.paint == nil {
                ChipCard(sheet: state.sheetFloats ? state.sheet : nil, printers: printersModel.state, filaments: filamentsModel.state, prints: printsModel.state, vm: vm, topInset: topGap + 8 + 44 + 12)
                    .offset(x: -cornerFit.nav.shift)
            }
            // Chip navigation AC1, AC14: at the bottom of the screen unless the visible sidebar holds the chips.
            ZStack {
                if let bar = state.navBar, state.sidebar?.visible != true {
                    VStack {
                        Spacer()
                        EditorNavBar(bar: bar, layout: state.layout, onTap: { vm.onTabClicked(tab: $0) })
                    }
                    .padding(.bottom, 28)
                    .ignoresSafeArea(edges: .bottom)
                    .offset(x: -cornerFit.nav.shift) // tablet-layout AC23
                    .transition(.opacity)
                }
            }
            .animation(.easeInOut(duration: 0.25), value: state.sidebar?.visible)
            .animation(.spring(response: 0.4, dampingFraction: 0.85), value: cornerFit.nav.shift)
            // tablet-layout AC22: the split view's Slice button, hint, warning and progress card; 16 from the window's edges.
            ZStack(alignment: .bottomTrailing) {
                Color.clear.allowsHitTesting(false)
                if state.actionInCorner {
                    CornerActionView(state: state, vm: vm)
                        .onGeometryChange(for: CGSize.self, of: { $0.size }) { cornerSize = $0 }
                        .padding(.trailing, CornerLayout.shared.MARGIN)
                        .padding(.bottom, cornerFit.card.cornerBottom)
                        .transition(.opacity)
                }
            }
            .onGeometryChange(for: CGFloat.self, of: { $0.frame(in: .global).maxY.rounded() }) { windowBottom = $0 }
            .ignoresSafeArea(edges: .bottom)
            .animation(.spring(response: 0.4, dampingFraction: 0.85), value: cornerFit.card.cornerBottom)
            .animation(.easeInOut(duration: 0.25), value: state.actionInCorner)
            // Split view (tablet-layout AC6): the sidebar floats left, the canvas fills the window behind it.
            ZStack(alignment: .leading) {
                if let sidebar = state.sidebar, sidebar.visible, state.layOnFace == nil, state.paint == nil {
                    EditorSidebar(
                        state: state,
                        sidebar: sidebar,
                        vm: vm,
                        printers: printersModel.state,
                        filaments: filamentsModel.state,
                        prints: printsModel.state,
                        width: CGFloat(sidebarSize.state.width)
                    )
                    // tablet-layout AC25: the handle sits beside the right edge, outside the sidebar.
                    .overlay(alignment: .trailing) {
                        SidebarResizeHandle(state: sidebarSize.state, vm: vm.sidebarSize).offset(x: SidebarResizeHandle.width)
                    }
                    .padding(.leading, WindowLayoutConstants.sidebarInset)
                    .padding(.top, 8 + topGap)
                    .padding(.bottom, 8)
                    .transition(.move(edge: .leading).combined(with: .opacity))
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
            .animation(.spring(response: 0.38, dampingFraction: 0.86), value: state.sidebar?.visible)
            // Chip navigation AC13: swipe back from the left edge closes the content in the sidebar (the stack's own swipe is off meanwhile).
            if state.sidebar?.visible == true && state.sheet != nil {
                HStack {
                    Color.clear
                        .frame(width: 24)
                        .contentShape(Rectangle())
                        .gesture(DragGesture(minimumDistance: 8).onEnded { value in
                            if value.translation.width > 80 { vm.onBackClicked() }
                        })
                    Spacer()
                }
                .ignoresSafeArea()
            }
            if let layOnFace = state.layOnFace {
                LayOnFaceOverlay(state: layOnFace, vm: vm).transition(.opacity)
            }
            if let paint = state.paint {
                PaintOverlay(state: paint, layout: state.layout, sidebar: sidebarSize.state, vm: vm).transition(.opacity)
            }

            AddSourceSheet(
                state: state.addSourceSheet,
                onToggleDontShow: { vm.onAddSourceDontShowToggled() },
                onContinue: { vm.onAddSourceContinueClicked() },
                onDismiss: { vm.onAddSourceDismissed() }
            )

            NotificationExplainerSheet(
                state: state.notificationExplainer,
                onAllow: { vm.onNotificationExplainerAllowClicked() },
                onDismiss: { vm.onNotificationExplainerDismissed() }
            )

            PrintersHostView(state: printersModel.state, viewModel: vm.printers)
            FilamentsHostView(state: filamentsModel.state, viewModel: vm.filaments)
            PrintsHostView(state: printsModel.state, viewModel: vm.prints)
            ModelSettingsHostView(editor: state.modelSettings)
            // Plate settings (multi-plate AC34): the same full screen editor, driven by state.plateSettings.
            ModelSettingsHostView(editor: state.plateSettings)

            VStack {
                if let toast = state.toast {
                    ToastView(toast: toast, onAction: { vm.onToastActionClicked() }, onExpired: { vm.onToastExpired() })
                        .padding(.top, (state.sidebar != nil ? 60 : 114) + topGap) // below top bar + cube row (one row in the split view)
                        .besideSidebar()
                        .transition(.offset(y: -40).combined(with: .opacity))
                }
                Spacer()
            }
            .modifier(ToastAreaReport(leading: toastLeading))
            .zIndex(1)

            // The state also carries the "Opening file" card while the system picker is on its way (about a second on iOS).
            BlockingLoader(state: state.blockingLoader)
        }
        .animation(.spring(duration: 0.35, bounce: 0.1), value: state.toast?.id)
        .foregroundStyle(Theme.text)
        .sensoryFeedback(.success, trigger: state.successHaptic)
        // tablet-layout AC1: report the window layout on appear and on every change; the editor renders by state.layout.
        .onAppear { vm.onWindowSizeChanged(widthDp: Int32(windowSize.width), heightDp: Int32(windowSize.height)) }
        .onChange(of: windowSize) { _, size in vm.onWindowSizeChanged(widthDp: Int32(size.width), heightDp: Int32(size.height)) }
        .onChange(of: state.openUrl) { _, url in
            guard let url, let target = URL(string: url) else { return }
            UIApplication.shared.open(target)
            vm.onUrlOpened()
        }
        // Store review (AC7, AC8): the system asks Apple whether the sheet shows; Kotlin only needs to hear the request was handed over.
        .reviewRequest(state.requestReview) { vm.onReviewRequestHandled() }
        .modifier(ModelFilePicker(active: state.filePicker && !objectsSheetUp && !addSheetUp, vm: vm))
        .sheet(isPresented: Binding(get: { state.share != nil }, set: { if !$0 { vm.onShareDismissed() } })) {
            if let share = state.share {
                ShareSheet(url: URL(fileURLWithPath: share.path))
                    .presentationDetents([.medium, .large])
            }
        }
        .animation(.easeOut(duration: 0.2), value: state.toast?.id)
        .plateAlerts(state: state, vm: vm)
        .renameAlert(
            dialog: state.renameDialog,
            onTextChanged: { vm.onRenameTextChanged(text: $0) },
            onConfirm: { vm.onRenameConfirmed() },
            onDismiss: { vm.onRenameDismissed() }
        )
        .sheet(
            isPresented: Binding(get: { state.objects != nil }, set: { if !$0 { vm.onObjectsDismissed() } }),
            onDismiss: { objectsSheetUp = false }
        ) {
            if let objects = state.objects {
                ObjectsSheetView(state: objects, add: state.addButton, vm: vm)
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
                    .onAppear { objectsSheetUp = true }
            }
        }
        .sheet(isPresented: Binding(get: { state.cantSlice != nil }, set: { if !$0 { vm.onCantSliceDismissed() } })) {
            if let sheet = state.cantSlice {
                CantSliceSheet(state: sheet, vm: vm)
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
            }
        }
        .sheet(isPresented: Binding(get: { state.matchFilaments != nil && !addSheetUp }, set: { if !$0 { vm.onMatchCancelled() } })) {
            if let match = state.matchFilaments {
                MatchFilamentsSheet(state: match, vm: vm)
                    .presentationDetents([.large])
                    .presentationDragIndicator(.visible)
            }
        }
        .sheet(isPresented: Binding(get: { state.sliceGate != nil }, set: { if !$0 { vm.onSliceGateDismissed() } })) {
            if let gate = state.sliceGate {
                SliceGateSheet(state: gate, vm: vm)
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
            }
        }
        .sheet(isPresented: Binding(get: { state.preview?.detailsOpen == true }, set: { if !$0 { vm.onResultDetailsDismissed() } })) {
            if let details = state.preview?.details {
                ResultDetailsSheet(details: details, vm: vm)
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
            }
        }
        .sheet(isPresented: Binding(get: { state.preview?.layerItems?.sheet != nil }, set: { if !$0 { vm.onLayerItemDone() } })) {
            if let sheet = state.preview?.layerItems?.sheet {
                LayerItemSheet(state: sheet, vm: vm)
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
            }
        }
        .sheet(isPresented: Binding(get: { state.gcodeError != nil }, set: { if !$0 { vm.onGcodeErrorDismissed() } })) {
            if let error = state.gcodeError {
                GcodeErrorSheet(state: error, onEdit: { vm.onGcodeErrorEditClicked() }, onClose: { vm.onGcodeErrorDismissed() })
                    .presentationDetents([.medium, .large])
            }
        }
        // The split view shows the menu as a popover at its button instead.
        // What was picked runs once the sheet is gone: Select all opens another sheet.
        .sheet(isPresented: Binding(get: { showMore && state.projectMenu?.popover != true }, set: { showMore = $0 }), onDismiss: {
            afterMore?()
            afterMore = nil
        }) {
            if let menu = state.projectMenu {
                MoreMenuSheet(menu: menu, onProject: { action in afterMore = { vm.onProjectMenuAction(action: action) } },
                              onTool: { tool in afterMore = { vm.onMoreToolPicked(tool: tool) } }, dismiss: { showMore = false })
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
            }
        }
        .arrangeFieldAlert(
            dialog: state.arrange?.fieldDialog,
            onTextChanged: { vm.onFieldTextChanged(text: $0) },
            onConfirm: { vm.onFieldConfirmed() },
            onDismiss: { vm.onFieldDismissed() }
        )
        .outsideBedAlert(dialog: state.outsideBedDialog, vm: vm)
        .changesSheet(prompt: state.changesPrompt, onPicked: { vm.onChangesPromptPicked(action: $0) })
        // The add sheet waits for the Objects sheet its button may sit in (see objectsSheetUp).
        .addModelSheet(
            state: objectsSheetUp ? nil : state.addSheet,
            onSourcePicked: { vm.onAddSourcePicked(source: $0) },
            onModelPicked: { vm.onHandyModelPicked(model: $0) },
            onDismiss: { vm.onAddSheetDismissed() },
            onAppear: { addSheetUp = true },
            onGone: { addSheetUp = false }
        )
        .zipPickerSheet(
            state: addSheetUp ? nil : state.zipPicker,
            onEntryToggled: { vm.onZipEntryToggled(id: $0) },
            onFolderExpandToggled: { vm.onZipFolderExpandToggled(id: $0) },
            onSelectAllToggled: { vm.onZipSelectAllToggled() },
            onImport: { vm.onZipImportClicked() },
            onDismiss: { vm.onZipPickerDismissed() }
        )
        .alert(
            state.dialog?.title ?? "",
            isPresented: Binding(get: { state.dialog != nil && !addSheetUp }, set: { if !$0 { vm.onDialogDismissed() } }),
            presenting: state.dialog,
            actions: { dialog in Button(dialog.button) { vm.onDialogDismissed() } },
            message: { dialog in Text(dialog.message) }
        )
        .onChange(of: state.notificationPermissionRequest) { _, request in
            guard request else { return }
            UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { granted, _ in
                DispatchQueue.main.async { vm.onNotificationPermissionResult(granted: granted) }
            }
        }
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            case .background: vm.onAppBackgrounded()
            case .active: vm.onAppForegrounded()
            default: break
            }
        }
    }

    // MARK: - Overlays

    /// Back / sidebar toggle left, project menu, undo and add right; [inlineViews] puts the cube row between them (split view).
    private func topButtons(inlineViews: Bool) -> some View {
        let hasLeading = state.backButton != nil || state.sidebar?.visible == false
        return HStack(spacing: 0) {
        if hasLeading {
        GlassEffectContainer(spacing: 12) {
        HStack {
            if let back = state.backButton {
                Button { vm.onBackClicked() } label: {
                    Image(systemName: "chevron.left").font(.system(size: 18, weight: .medium)).frame(width: 44, height: 44)
                }
                .floatingGlass(Circle(), interactive: true)
                .accessibilityLabel(back.accessibilityLabel)
                .transition(.scale(scale: 0.6).combined(with: .opacity))
                // Multi-plate AC1: the plate dropdown right of Back (phone); the split view has it below, outside this glass container.
                // Chip navigation AC6: with a sheet open its title takes the dropdown's place (cross-fade).
                if state.sidebar == nil, state.plateSwitcher != nil || sheetCovers {
                    ZStack(alignment: .leading) {
                        // Glass ignores opacity: the dropdown leaves the tree with an opacity transition instead.
                        if state.plateSwitcher != nil, !sheetCovers {
                            PlateDropdown(state: state, vm: vm) // grows into the free width (long names)
                                .transition(.opacity)
                        }
                        if sheetCovers, let sheet = state.sheet {
                            Text(sheetTitle(sheet.tab))
                                .font(Theme.title(26)).foregroundStyle(Theme.text).lineLimit(1)
                                .frame(height: 44)
                                .padding(.leading, 4)
                                .transition(.opacity)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            if let sidebar = state.sidebar, !sidebar.visible {
                Button { vm.onSidebarToggleClicked() } label: {
                    Image(systemName: "sidebar.left").font(.system(size: 18, weight: .medium)).frame(width: 44, height: 44)
                }
                .floatingGlass(Circle(), interactive: true)
                .accessibilityLabel(sidebar.toggleAccessibilityLabel)
                .transition(.scale(scale: 0.6).combined(with: .opacity))
            }
        }
        }
        .padding(.leading, 16)
        // The plate dropdown takes the free width before the Spacer does (long names).
        .layoutPriority(state.sidebar == nil && state.plateSwitcher != nil ? 1 : 0)
        }
        // Multi-plate AC1: the split view's plate dropdown, first in the row. Outside the containers: its glass stays its own.
        if inlineViews, state.plateSwitcher != nil {
            CappedWidth(max: state.views.open ? 160 : 280) { PlateDropdown(state: state, vm: vm) } // open camera views need the room
                .padding(.leading, hasLeading ? 8 : 16)
                .layoutPriority(1) // long names get the width before the views row does; its minimum keeps the cube button whole
        }
        // Own containers left and right: the views between them must not melt into the buttons' glass.
        if inlineViews { viewsRow.frame(minWidth: 76) } else { Spacer() }
        ZStack(alignment: .trailing) {
        GlassEffectContainer(spacing: 12) {
        HStack {
            if let menu = state.projectMenu {
                Button { showMore = true } label: {
                    Image(systemName: "ellipsis").font(.system(size: 18, weight: .medium)).frame(width: 44, height: 44)
                }
                .floatingGlass(Circle(), interactive: true)
                .accessibilityLabel(menu.accessibilityLabel)
                // tablet-layout AC27: split view = a popover whose arrow points at the button.
                .popover(isPresented: Binding(get: { showMore && menu.popover }, set: { showMore = $0 }), arrowEdge: .top) {
                    // What was picked runs once the popover is gone: a dialog or share sheet cannot open while it closes.
                    MoreMenuSheet(
                        menu: menu,
                        onProject: { action in afterMore = { vm.onProjectMenuAction(action: action) } },
                        onTool: { tool in afterMore = { vm.onMoreToolPicked(tool: tool) } },
                        dismiss: { showMore = false }
                    )
                    .presentationCompactAdaptation(.popover)
                    .onDisappear {
                        afterMore?()
                        afterMore = nil
                    }
                }
            }
            // tablet-layout AC30
            if state.arrangeAll.inTopBar {
                Button { vm.onArrangeAll() } label: {
                    Image(systemName: "square.grid.2x2").font(.system(size: 18, weight: .medium)).frame(width: 44, height: 44)
                }
                .floatingGlass(Circle(), interactive: true)
                .disabled(!state.arrangeAll.canArrange)
                .accessibilityLabel(state.arrangeAll.accessibilityLabel)
            }
            if state.undo.visible {
                Button { vm.onUndo() } label: {
                    Image(systemName: "arrow.uturn.backward").font(.system(size: 18, weight: .medium)).frame(width: 44, height: 44)
                }
                .floatingGlass(Circle(), interactive: true)
                .disabled(!state.undo.enabled)
                .accessibilityLabel(state.undo.accessibilityLabel)
            }
        }
        }
        .opacity(sheetCovers ? 0 : 1)
        .allowsHitTesting(!sheetCovers)
        // Chip navigation AC6: the open sheet's own buttons in place of More / Undo (cross-fade).
        if let sheet = shownSheet {
            sheetTopButtons(sheet.tab)
                .opacity(sheetCovers ? 1 : 0)
                .allowsHitTesting(sheetCovers)
        }
        }
        .padding(.leading, inlineViews ? 0 : 16)
        .padding(.trailing, 16)
        }
        .onChange(of: state.sheet) { _, sheet in if let sheet { lastSheet = sheet } }
        .animation(.easeInOut(duration: 0.25), value: sheetCovers)
        .animation(.spring(response: 0.35, dampingFraction: 0.8), value: state.backButton != nil)
        .animation(.spring(response: 0.35, dampingFraction: 0.8), value: state.sidebar?.visible)
    }

    /// The sheet kept while it fades out of the top bar.
    private var shownSheet: SheetState? { state.sheet ?? lastSheet }

    /// Chip navigation AC6: the title the sheet showed itself.
    private func sheetTitle(_ tab: Shared.Tab) -> String {
        switch tab {
        case .printer: return printersModel.state.title
        case .filaments: return filamentsModel.state.title
        default: return printsModel.state.title
        }
    }

    /// Chip navigation AC6: the sheet's header buttons (Filaments: search + add menu), same visibility as the sheet had.
    @ViewBuilder private func sheetTopButtons(_ tab: Shared.Tab) -> some View {
        let printers = printersModel.state, filaments = filamentsModel.state, prints = printsModel.state
        GlassEffectContainer(spacing: 12) {
            HStack {
                switch tab {
                case .printer:
                    AddMenuButton(menu: printers.addMenu, description: printers.addA11y, onAdd: { vm.printers.onAddClicked() }, onImport: { vm.printers.onImportClicked() }, inTopBar: true)
                case .filaments:
                    if filaments.loaded && filaments.empty == nil && filaments.settings == nil {
                        SheetIconButton(systemName: "magnifyingglass", selected: filaments.searchOpen, description: filaments.searchA11y, action: { vm.filaments.onSearchClicked() }, inTopBar: true)
                    }
                    AddMenuButton(menu: filaments.addMenu, description: filaments.addA11y, onAdd: { vm.filaments.onAddClicked() }, onImport: { vm.filaments.onImportClicked() }, inTopBar: true)
                default:
                    AddMenuButton(menu: prints.addMenu, description: prints.addA11y, onAdd: { vm.prints.onAddClicked() }, onImport: { vm.prints.onImportClicked() }, inTopBar: true)
                }
            }
        }
    }

    /// Cube button + views menu; scrolls horizontally when the views are open.
    private var viewsRow: some View {
        ScrollViewReader { proxy in
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                viewsMenu
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
            .id("viewsRow") // scroll target incl. leading padding
        }
        .scrollClipDisabled()
        // Next to the buttons (split view) the row fades out left and right, so views never slide under the sidebar or the buttons.
        // Only horizontally: a plain clip would cut the glass shadows into a visible band.
        .mask {
            if state.sidebar != nil {
                HStack(spacing: 0) {
                    LinearGradient(colors: [.clear, .black], startPoint: .leading, endPoint: .trailing).frame(width: 16)
                    Rectangle()
                    LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: 16)
                }
                .padding(.vertical, -100) // room for the glass shadows
            } else {
                Rectangle().padding(-400)
            }
        }
        .animation(.easeOut(duration: 0.22), value: state.views.open)
        // Views closed (e.g. one picked while scrolled right): back to the start of the row.
        .onChange(of: state.views.open) { _, open in
            if !open { withAnimation(.easeOut(duration: 0.3)) { proxy.scrollTo("viewsRow", anchor: .leading) } }
        }
        }
    }

    private var overlays: some View {
        ZStack {
            VStack(alignment: .leading, spacing: 0) {
                // Split view: the cube button sits in the top row between the leading and trailing buttons, one row less over the canvas.
                if state.sidebar != nil {
                    topButtons(inlineViews: true)
                } else {
                    topButtons(inlineViews: false)
                    viewsRow.opacity(sheetCovers ? 0 : 1).allowsHitTesting(!sheetCovers)
                }

                // Free space between the cube row and the bottom cards: the layer slider is centred in it.
                ZStack(alignment: .trailing) {
                    Color.clear
                    if let preview = state.preview, !preview.loading, preview.layerCount > 1 {
                        layerSlider(preview, track: sliderTrack)
                            .onGeometryChange(for: CGFloat.self, of: { $0.size.height - sliderTrack }) { sliderCardOther = $0 }
                            .padding(.trailing, 15)
                            .transition(.move(edge: .trailing).combined(with: .opacity))
                    }
                }
                // Split view: the box takes the free height also when the slider in it is taller, so its height can be measured.
                .frame(minHeight: state.sidebar != nil ? 0 : nil, maxHeight: .infinity)
                .onGeometryChange(for: CGFloat.self, of: { $0.size.height }) { sliderAreaHeight = $0 }
                .opacity(sheetCovers ? 0 : 1)
                .allowsHitTesting(!sheetCovers)
                // Purely horizontal, after the bottom cards settled.
                .animation(.easeOut(duration: 0.38).delay(0.25), value: sliderVisible)

                bottomStack
                    .opacity(sheetCovers || state.sheetFloats ? 0 : 1)
                    .allowsHitTesting(!sheetCovers && !state.sheetFloats)
            }
            .animation(.easeInOut(duration: 0.25), value: sheetCovers || state.sheetFloats)
            .padding(.top, topGap)
            // Split view: everything starts right of the sidebar (footprint minus the 16 these rows already pad), or at the left edge when hidden.
            .padding(.leading, state.sidebar?.visible == true ? sidebarFootprint - 16 : 0)
            .animation(.spring(response: 0.38, dampingFraction: 0.86), value: state.sidebar?.visible)
        }
    }

    /// Which bottom element is shown (animation key only).
    private var bottomStage: Int { state.arrange != nil ? 3 : (state.tower != nil ? 4 : (state.preview != nil ? 2 : (state.progress != nil ? 1 : 0))) }
    private var sliderVisible: Bool { (state.preview.map { !$0.loading && $0.layerCount > 1 }) ?? false }
    private var stageTransition: AnyTransition {
        .asymmetric(
            insertion: .scale(scale: 0.9, anchor: .bottom).combined(with: .opacity).combined(with: .offset(y: 20)),
            removal: .scale(scale: 0.92, anchor: .bottom).combined(with: .opacity)
        )
    }

    /// Bottom safe area of the window (device dependent), for the gap above the floating tab bar. Read from the window, not
    /// from a GeometryReader in the view: a state write from layout during the NavigationStack push cancelled the push.
    private var bottomSafeArea: CGFloat {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        return scene?.keyWindow?.safeAreaInsets.bottom ?? 34
    }

    /// Extra space above the top buttons when the window has (almost) no top safe area, so they don't touch the screen edge.
    /// iPhone Duo cover screen: the status bar is a column at the top right, the top inset is close to 0.
    private var topGap: CGFloat {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        let top = scene?.keyWindow?.safeAreaInsets.top ?? 59
        return max(0, Self.minTopInset - top)
    }
    private static let minTopInset: CGFloat = 16

    private var bottomStack: some View {
            VStack(spacing: 12) {
                if let hint = state.hint, state.sidebar == nil {
                    Text(hint)
                        .font(.system(size: 13, weight: .medium))
                        .multilineTextAlignment(.center)
                        .foregroundStyle(Theme.destructive)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .lightGlass(Capsule(), steady: true)
                }
                if let warning = state.warning, state.sidebar == nil {
                    PlateWarningView(state: state, warning: warning, vm: vm)
                }
                if let arrange = state.arrange {
                    ArrangeSheet(state: arrange, vm: vm)
                        .transition(stageTransition)
                }
                // Multi-color AC17: the prime tower panel takes the Slice button's place while the tower is selected.
                if let tower = state.tower {
                    TowerPanel(state: tower, vm: vm).transition(stageTransition)
                }
                // Empty plate (empty-plate AC1): the card sits where the Slice button sits; Kotlin hides the button meanwhile.
                if let empty = state.emptyPlate {
                    // Slides up / down like the editor sheets (same spring as EditorSheet).
                    emptyPlateCard(empty).transition(.move(edge: .bottom).combined(with: .opacity))
                }
                // Multi-color AC10: on phones the Objects bar takes the Slice button's place and carries Slice itself.
                if let bar = state.objectsBar, state.sidebar?.visible != true {
                    ObjectsBarView(bar: bar, slice: state.sliceButton, vm: vm).transition(stageTransition)
                }
                if let button = state.sliceButton, button.split, state.arrange == nil, state.objectsBar == nil, state.tower == nil, state.sidebar == nil {
                    SplitSliceButton(button: button, vm: vm, fullWidth: false).transition(stageTransition)
                }
                if let button = state.sliceButton, !button.split, state.arrange == nil, state.objectsBar == nil, state.tower == nil, state.sidebar == nil {
                    Button { vm.onSliceClicked() } label: {
                        Text(button.label)
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundStyle(Theme.onAccent)
                            .padding(.horizontal, 32)
                            .frame(height: 52)
                            .background(Theme.accentFill.opacity(button.enabled ? 1 : 0.4), in: .capsule)
                            .accentGlow(button.enabled)
                    }
                    .disabled(!button.enabled)
                    .transition(stageTransition)
                }
                if let progress = state.progress, state.sidebar == nil { progressCard(progress).transition(stageTransition) }
                if let preview = state.preview {
                    // Always takes its height in preview so it never moves the layout (layer slider stays put);
                    // invisible while loading and while a sheet is open (would peek beside the sheet).
                    legend(preview)
                        .frame(height: 32)
                        .opacity(!preview.legend.isEmpty && (state.sheet == nil || state.sidebar?.visible == false) ? 1 : 0)
                        .transition(stageTransition)
                }
                // Hidden sidebar: the phone card with time, filament and Print (AC16).
                if let preview = state.preview { previewCard(preview, showSummary: state.sidebar?.visible != true).transition(stageTransition) }
            }
            // Slice button → progress card → legend + preview card morph into each other.
            .animation(.spring(response: 0.4, dampingFraction: 0.85), value: bottomStage)
            .animation(.spring(response: 0.35, dampingFraction: 0.85), value: state.emptyPlate != nil)
            // Arrange tools <-> panels: animate here (where the sheet is positioned), so its top edge and height move together
            // (animating inside ArrangeSheet made the sheet jump and only the bottom animate).
            .animation(.spring(response: 0.4, dampingFraction: 0.9), value: state.arrange?.panel)
            // instances.md AC5 / AC6: the note under the tools grows / shrinks the sheet smoothly.
            .animation(.spring(response: 0.4, dampingFraction: 0.9), value: state.arrange?.toolNote?.text)
            .animation(.easeOut(duration: 0.25), value: state.preview?.legend.isEmpty == false && (state.sheet == nil || state.sidebar?.visible == false))
            .onGeometryChange(for: CornerObstacle.self, of: { CornerObstacle.of($0) }) { cardArea = $0 }
            // cards are as wide as the tab bar on tablets (split view: the Arrange card is 480 wide)
            .frame(maxWidth: cardsMaxWidth)
            .frame(maxWidth: .infinity) // centred (the overlay column is leading-aligned)
            .padding(.horizontal, 12)
            // chip-navigation AC7: 12 above the chip row, which sits 28 + 50 from the screen edge; this view is inside the bottom safe area,
            // which differs per device (iPhone 34, iPad 20), so it is subtracted.
            .padding(.bottom, state.sidebar?.visible == true ? 12 : max(0, EditorNavBar.height + 28 + 12 - bottomSafeArea))
            // tablet-layout AC23: the Arrange card makes room for the Slice button in the corner.
            .offset(x: -cornerFit.card.shift)
            .animation(.spring(response: 0.4, dampingFraction: 0.85), value: cornerFit.card.shift)
    }

    /// tablet-layout AC29: in the split view the progress slider's card grows with the window.
    private var cardsMaxWidth: CGFloat {
        if state.sidebar != nil, state.preview != nil || state.sidebar?.visible == true {
            return CGFloat(LayerSliderLayout.shared.cardsMaxWidth(preview: state.preview != nil))
        }
        return state.layout != .compact ? CGFloat(TabletLayout.shared.barMaxWidth) : .infinity
    }

    /// tablet-layout AC23: how the chip row and the cards keep clear of the corner; the arithmetic is Kotlin's (`CornerLayout`).
    private var cornerFit: (nav: CornerFit, card: CornerFit) {
        let none = CornerFit(shift: 0, cornerBottom: CornerLayout.shared.MARGIN)
        guard state.actionInCorner else { return (none, none) }
        let width = Double(windowSize.width)
        let sidebarShown = state.sidebar?.visible == true
        let nav = !sidebarShown && state.navBar != nil
            ? CornerLayout.shared.fit(
                areaStart: 0, areaEnd: width,
                itemWidth: Double(state.sheetFloats ? ChipCardLayout.shared.WIDTH : TabletLayout.shared.barMaxWidth), itemBottom: 28, itemHeight: Double(EditorNavBar.height),
                cornerWidth: Double(cornerSize.width), cornerHeight: Double(cornerSize.height), cornerBottom: none.cornerBottom
            )
            : none
        let card = CornerLayout.shared.fit(
            // The overlay column starts 16 before the sidebar's footprint ends.
            areaStart: sidebarShown ? Double(sidebarFootprint) - 16 : 0, areaEnd: width,
            itemWidth: Double(cardArea.size.width), itemBottom: Double(windowBottom - cardArea.maxY), itemHeight: Double(cardArea.size.height),
            cornerWidth: Double(cornerSize.width), cornerHeight: Double(cornerSize.height), cornerBottom: nav.cornerBottom
        )
        return (nav, card)
    }

    /// Cube button + camera view chips that slide in one after another.
    @ViewBuilder
    private var viewsMenu: some View {
        let views = state.views
        Button { vm.onViewsToggled() } label: {
            CubeIcon(face: nil, color: views.open ? Theme.accent : Theme.text)
                .frame(width: 40, height: 36)
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .background(views.open ? Theme.accent.opacity(0.16) : .clear, in: Capsule())
        .floatingGlass(Capsule(), interactive: true)
        .accessibilityLabel(views.accessibilityLabel)
        ForEach(Array(views.options.enumerated()), id: \.element.label) { index, option in
            Button { vm.onViewPicked(view: option.view) } label: {
                HStack(spacing: 5) {
                    CubeIcon(face: option.face, hidden: option.hiddenFace, size: 16)
                    Text(option.label).font(.system(size: 12, weight: .medium))
                }
                .padding(.leading, 8)
                .padding(.trailing, 10)
                .frame(height: 28)
                .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .lightGlass(Capsule(), steady: true)
            .transition(
                .asymmetric(
                    insertion: .opacity.combined(with: .offset(x: -10)).combined(with: .scale(scale: 0.9))
                        .animation(.easeOut(duration: 0.22).delay(Double(index) * 0.035)),
                    removal: .opacity.animation(.easeOut(duration: 0.12))
                )
            )
        }
    }

    /// Feature types in the preview: horizontally scrolling glass chips above the preview card.
    private func legend(_ preview: PreviewState) -> some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                // Multi-color AC29: the colour mode dropdown leads the row (only for results that used more than one filament).
                if let mode = preview.layerItems?.colorMode { ColorModeDropdown(state: mode, vm: vm) }
                // Offset identity: by-filament chips can share a label (same filament in two slots) and then showed the first chip's colour twice.
                ForEach(Array(preview.legend.enumerated()), id: \.offset) { _, item in
                    HStack(spacing: 6) {
                        Circle().fill(Color(argb: item.color)).frame(width: 10, height: 10)
                            .overlay(Circle().strokeBorder(Theme.separator, lineWidth: 1))
                        Text(item.label).font(.system(size: 13, weight: .medium))
                    }
                    .padding(.horizontal, 12)
                    .frame(height: 32)
                    .lightGlass(Capsule(), steady: true)
                }
            }
            .padding(.horizontal, 12)
        }
        .scrollClipDisabled()
        .padding(.horizontal, -12)
    }

    /// tablet-layout AC28: Kotlin's track for the free height; the card's other parts are what it measures beyond the track.
    private var sliderTrack: CGFloat {
        CGFloat(LayerSliderLayout.shared.track(split: state.sidebar != nil, freeHeight: Double(sliderAreaHeight), otherHeight: Double(sliderCardOther)))
    }

    private func layerSlider(_ preview: PreviewState, track: CGFloat) -> some View {
        VStack(spacing: 6) {
            StepButton(systemImage: "chevron.up", state: preview.layerUp, size: 40) { vm.onLayerStepped(delta: 1) }
            Text(preview.layerLabel).font(.system(size: 12, weight: .semibold)).monospacedDigit()
            Slider(
                value: Binding(
                    get: { Double(preview.layer) },
                    set: { vm.onLayerChanged(layer: Int32($0.rounded())) }
                ),
                in: 1...Double(preview.layerCount)
            )
            .tint(Theme.accent)
            .frame(width: track)
            .rotationEffect(.degrees(-90))
            .frame(width: 44, height: track)
            .overlay(alignment: .topLeading) {
                // Multi-color AC34: markers on the track (the thumb's centre stays 14 pt inside each end), AC30: "+" left of the card.
                if let items = preview.layerItems {
                    ZStack(alignment: .topLeading) {
                        ForEach(Array(items.markers), id: \.id) { marker in
                            LayerMarkerView(marker: marker, vm: vm).offset(x: 11, y: thumbY(layer: Int(marker.layer), count: Int(preview.layerCount), track: track) - 11)
                        }
                        LayerAddButton(items: items, vm: vm).offset(x: -50, y: thumbY(layer: Int(preview.layer), count: Int(preview.layerCount), track: track) - 18)
                    }
                }
            }
            Text(preview.layerCountLabel).font(.system(size: 11)).foregroundStyle(Theme.secondary)
            StepButton(systemImage: "chevron.down", state: preview.layerDown, size: 40) { vm.onLayerStepped(delta: -1) }
        }
        .padding(.vertical, 8)
        .frame(width: 56)
        .floatingGlass(Capsule())
    }

    /// Thumb centre of a layer on the track.
    private func thumbY(layer: Int, count: Int, track: CGFloat) -> CGFloat {
        let fraction = count > 1 ? CGFloat(layer - 1) / CGFloat(count - 1) : 0
        return 14 + (track - 28) * (1 - fraction)
    }

    private func emptyPlateCard(_ empty: EmptyPlateState) -> some View {
        VStack(spacing: 12) {
            VStack(spacing: 2) {
                Text(empty.title).font(.system(size: 17, weight: .semibold))
                Text(empty.message).font(.system(size: 14)).foregroundStyle(Theme.secondary)
            }
            .multilineTextAlignment(.center)
            AddModelButton(add: state.addButton, vm: vm)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 16)
        .lightGlass(RoundedRectangle(cornerRadius: 28, style: .continuous), steady: true)
    }

    private func progressCard(_ progress: ProgressState) -> some View {
        ProgressCardView(progress: progress, onCancel: { vm.onCancelClicked() }, glass: true)
    }

    private func previewCard(_ preview: PreviewState, showSummary: Bool = true) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            // Printers AC24: the printer changed after slicing; dimmed toolpaths, export off until sliced again.
            if showSummary, let stale = preview.stale { StaleBannerView(stale: stale, onSliceAgain: { vm.onSliceAgainClicked() }) }
            // Multi-color AC23a, AC26: warnings of the result.
            if showSummary {
                ForEach(preview.warnings, id: \.id) { warning in
                    ResultWarningView(warning: warning, onClick: { vm.onResultWarningClicked(id: warning.id) }, supportChoice: state.enableSupportChoice, vm: vm)
                }
            }
            if preview.loading {
                HStack(spacing: 10) {
                    ProgressView()
                    Text(preview.loadingLabel).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                }
                .frame(height: 44)
            } else {
                HStack(spacing: 8) {
                    StepButton(systemImage: "chevron.left", state: preview.movePrevious, size: 36) { vm.onMoveStepped(delta: -1) }
                    Slider(
                        value: Binding(
                            get: { Double(preview.move) },
                            set: { vm.onMoveChanged(move: Int32($0.rounded())) }
                        ),
                        in: 0...Double(max(preview.moveCount, 1))
                    )
                    .tint(Theme.accent)
                    .disabled(preview.moveCount == 0)
                    StepButton(systemImage: "chevron.right", state: preview.moveNext, size: 36) { vm.onMoveStepped(delta: 1) }
                    Text(preview.moveLabel)
                        .font(.system(size: 12, weight: .semibold))
                        .monospacedDigit()
                        .frame(minWidth: 54, alignment: .trailing)
                }
            }
            if showSummary { HStack(spacing: 8) {
                // Multi-color AC25: the stats open the per slot sheet.
                VStack(alignment: .leading, spacing: 1) {
                    Button { vm.onResultDetailsClicked() } label: {
                        HStack(spacing: 6) {
                            VStack(alignment: .leading, spacing: 1) {
                                Text(preview.time).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.text)
                                Text(preview.material).font(.system(size: 12)).foregroundStyle(Theme.secondary).lineLimit(1)
                            }
                            if preview.details != nil { Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(Theme.secondary) }
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    // Not .disabled: that faded the stats (and an "All plates" link inside could not be tapped).
                    .allowsHitTesting(preview.details != nil)
                    // Outside the stats button so it stays tappable for one-filament results (AC27).
                    if let link = preview.allPlatesLink { AllPlatesLinkView(text: link, action: { vm.onPlatesOverviewClicked() }) }
                }
                Spacer()
                Button { vm.onPrintClicked() } label: {
                    Label(preview.printLabel, systemImage: "square.and.arrow.up")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Theme.onAccent)
                        .padding(.horizontal, 26)
                        .frame(height: 48)
                        .background(Theme.accentFill.opacity(preview.printEnabled ? 1 : 0.4), in: .capsule).accentGlow(preview.printEnabled)
                }
                .disabled(!preview.printEnabled)
            } }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .lightGlass(RoundedRectangle(cornerRadius: 28, style: .continuous), steady: true)
    }
}

/// Slicing progress: eases between Orca's (jumpy) percentages and keeps a highlight sweeping over the filled part
/// so it visibly works while Orca sits on one value. nil = indeterminate (sweep over the whole track).
/// Mirror: SliceProgressBar in EditorScreen.kt
struct SliceProgressBar: View {
    let fraction: Double?

    var body: some View {
        TimelineView(.animation) { context in
            let phase = context.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 1.4) / 1.4
            GeometryReader { geometry in
                let width = geometry.size.width * min(max(fraction ?? 1, 0), 1)
                ZStack(alignment: .leading) {
                    Capsule().fill(Theme.accent.opacity(0.18))
                    Capsule()
                        .fill(Theme.accent)
                        .overlay {
                            LinearGradient(colors: [.white.opacity(0), .white.opacity(0.45), .white.opacity(0)], startPoint: .leading, endPoint: .trailing)
                                .frame(width: geometry.size.width * 0.3)
                                .offset(x: (phase * 1.6 - 0.3) * width - width / 2)
                        }
                        .clipShape(Capsule())
                        .frame(width: width)
                        .animation(.easeOut(duration: 0.6), value: fraction)
                }
            }
        }
        .frame(height: 6)
    }
}

/// The system picker of Open file (add-model AC4). It sits on its own (background) view: on the editor root, next to the `.sheet`s, it never
/// opened again once the Match filaments sheet had been shown (a multi-filament 3MF), and "Opening file" stayed forever.
/// Mirror: composeApp/.../ui/editor/AddModel.kt.
private struct ModelFilePicker: ViewModifier {
    let active: Bool
    let vm: EditorViewModel

    func body(content: Content) -> some View {
        content.background { Color.clear.fileImporter(
            isPresented: Binding(get: { active }, set: { _ in }),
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
        ) }
    }
}

/// Its child at its own width, at most [max] (and never more than offered), so long texts truncate. `frame(maxWidth:)` would take
/// the whole width instead of hugging.
private struct CappedWidth: Layout {
    let max: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        subviews.first?.sizeThatFits(capped(proposal)) ?? .zero
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
    }

    private func capped(_ proposal: ProposedViewSize) -> ProposedViewSize {
        ProposedViewSize(width: min(proposal.width ?? max, max), height: proposal.height)
    }
}
