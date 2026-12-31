import SwiftUI
import Shared

@main
struct PocketKnifeApp: App {
    private let graph: AppGraph
    /// Debug builds with PK_DEBUG=settingsDemo[Large]: the demo settings editor instead of the app.
    private let demo: DemoEditorViewModel?

    init() {
        // Napier first (console = os.Logger in debug builds, log file in caches/logs/app.log), then the graph that starts the file.
        AppLogging.install()
        // StoreKit 2 adapter for Pro purchases; Kotlin owns every rule (feature/pro), Swift only maps StoreKit to the store interface.
        graph = IosPlatformKt.createAppGraph(purchaseStore: StoreKitPurchaseStore())
        // Sentry (release builds, Crash reporting on at this start) + last-crash.txt hook; needs the graph for the toggle.
        CrashReporting.start(graph: graph)
        demo = DemoEditorEntryKt.createDemoEditorViewModel()
    }

    var body: some Scene {
        WindowGroup {
            Group {
                if let demo {
                    DemoEditorHost(viewModel: demo)
                } else {
                    RootView(graph: graph)
                        // Files from other apps: shared Kotlin copies the file (security scoped access included) and routes it.
                        .onOpenURL { url in
                            NapierProxy.shared.i(tag: "PocketKnifeApp", message: "onOpenURL (file=\(url.isFileURL), scheme=\(url.scheme ?? "none"))")
                            if url.isFileURL {
                                graph.incoming.onFileOffered(source: url.absoluteString, displayName: url.lastPathComponent)
                            } else {
                                // pocketknife://print-result?... from OctoApp (handoff contract section 5).
                                _ = graph.incoming.onLinkOpened(url: url.absoluteString)
                            }
                        }
                }
            }
            .windowLayoutProvider()
        }
    }
}

/// Renders the Kotlin navigation state (AppViewModel): Projects always underneath, the editor on top while open.
struct RootView: View {
    let graph: AppGraph
    @Environment(\.scenePhase) private var scenePhase
    /// The appearance as resolved for the window (the override below included).
    @Environment(\.colorScheme) private var colorScheme
    @StateObject private var app: StateObserver<AppViewModel, AppState>
    @StateObject private var projects: StateObserver<ProjectsViewModel, ProjectsState>
    /// The OS hand-off (Kotlin IncomingContentRouter, a process singleton; closing it is a no-op).
    @StateObject private var incoming: StateObserver<IncomingContentRouter, IncomingState>
    /// The profile import flow (Kotlin ProfileImportViewModel, a process singleton; closing it is a no-op), presented above everything.
    @StateObject private var profileImport: StateObserver<ProfileImportViewModel, ProfileImportState>
    /// The Print sheet and OctoApp hand-off (Kotlin PrintSheetViewModel, a process singleton), presented above the editor.
    @StateObject private var printSheet: StateObserver<PrintSheetViewModel, PrintSheetState>
    /// The paywall (Kotlin PaywallViewModel, a process singleton), presented as a native sheet from the topmost controller.
    @StateObject private var paywall: StateObserver<PaywallViewModel, PaywallState>

    init(graph: AppGraph) {
        self.graph = graph
        _app = StateObject(wrappedValue: StateObserver(graph.appViewModel(), state: { $0.state }))
        _projects = StateObject(wrappedValue: StateObserver(graph.projectsViewModel(), state: { $0.state }))
        _incoming = StateObject(wrappedValue: StateObserver(graph.incoming, state: { $0.state }))
        _profileImport = StateObject(wrappedValue: StateObserver(graph.profileImport, state: { $0.state }))
        _printSheet = StateObject(wrappedValue: StateObserver(graph.printSheet, state: { $0.state }))
        _paywall = StateObject(wrappedValue: StateObserver(graph.paywall, state: { $0.state }))
    }

    /// Files dropped on the window; the interaction holds its delegate weakly.
    @State private var fileDrop: FileDrop?

    /// App settings (Kotlin AppSettingsViewModel), created per open, pushed in the Projects stack; kept for the pop after closing.
    @State private var settings: StateObserver<AppSettingsViewModel, AppSettingsState>?
    /// Settings pages on the stack (AppSettingsState.stackTitles count), 0 = settings closed.
    @State private var settingsDepth = 0

    /// The editor lives here while it is open (and during its pop); its canvas loads in `CanvasPreload` until the page is pushed.
    @State private var editor: StateObserver<EditorViewModel, EditorState>?
    @State private var canvas: CanvasHolder?
    /// Set when a swipe-back popped the page but Kotlin did not close the editor (it refused, or is still saving the thumbnail).
    @State private var popped = false

    /// Pushed once the editor reports `loaded` (Kotlin: `editorLoaded`), so no half-loaded plate is shown.
    private var pushed: Bool { app.state.editorOpen && app.state.editorLoaded && editor != nil && !popped }

    /// Path = the editor page, the settings pages or empty. Only pops come through the setter; Kotlin decides whether it really leaves.
    private var path: Binding<[AppRoute]> {
        Binding(
            get: {
                if pushed { return [.editor] }
                return (0..<settingsDepth).map { AppRoute.settings($0) }
            },
            set: { next in
                if !pushed, let settings, next.count < settingsDepth {
                    // Back button / swipe: one settings page up per popped page (on the main page Kotlin closes settings).
                    let popped = settingsDepth - next.count
                    settingsDepth = next.count // the stack already popped; don't push it back before Kotlin's state arrives
                    for _ in 0..<popped { settings.viewModel.onBackClicked() }
                    return
                }
                guard next.isEmpty, pushed, let editor else { return }
                popped = true // the stack is already popped (swipe)
                editor.viewModel.onBackClicked()
                DispatchQueue.main.async {
                    // Kotlin refused (or is saving first): push the page again until it closes.
                    if app.state.editorOpen {
                        withTransaction(Transaction(animation: nil)) { popped = false }
                    }
                }
            }
        )
    }

    /// Follows the settings page depth (Licenses / License push and pop with the Kotlin page).
    @ViewBuilder private var settingsDepthTracker: some View {
        if let settings, app.state.settingsOpen {
            SettingsDepthTracker(model: settings, depth: $settingsDepth)
        }
    }

    var body: some View {
        ZStack {
            NavigationStack(path: path) {
                ProjectsScreen(model: projects, openingId: app.state.openingProjectId)
                    .navigationDestination(for: AppRoute.self) { route in
                        switch route {
                        case .editor:
                            if let editor, let canvas {
                                EditorPage(model: editor, canvas: canvas)
                                    .id(ObjectIdentifier(editor)) // a re-opened editor must not keep the old printer observer
                            }
                        case .settings(let index):
                            if let settings {
                                AppSettingsPageView(model: settings, index: index)
                            }
                        }
                    }
            }
            if let editor, let canvas, !pushed {
                CanvasPreload(model: editor, canvas: canvas)
            }
            settingsDepthTracker
            // The Projects loader covers the whole stack: inside ProjectsScreen the system search and title bar stayed above it.
            ProjectsLoaderOverlay(model: projects).zIndex(3)
            VStack {
                Spacer()
                if let toast = incoming.state.toast {
                    ToastView(toast: toast, onAction: {}, onExpired: { incoming.viewModel.onToastExpired() })
                        .padding(.horizontal, 16)
                        .padding(.bottom, 28 + 52 + 12)
                        .transition(.offset(y: 40).combined(with: .opacity))
                }
            }
            .zIndex(2)
        }
        .animation(.default, value: incoming.state.toast?.id)
        // Theme (dark-mode spec AC3, AC5): set on the windows, so open sheets, alerts, menus and the keyboard follow too. Kotlin gets the
        // resolved flag for the canvas.
        .onChange(of: app.state.appearance, initial: true) { _, appearance in AppearanceOverride.apply(appearance) }
        .onChange(of: colorScheme, initial: true) { _, scheme in app.viewModel.onAppearanceResolved(dark: scheme == .dark) }
        // Pro (AC3): the store and the trial clock are checked again when the app comes back.
        .onChange(of: scenePhase) { _, phase in
            if phase == .active {
                projects.viewModel.onAppForegrounded()
                graph.onAppForegrounded()
            } else if phase == .background {
                projects.viewModel.onAppBackgrounded()
                graph.onAppBackgrounded()
            }
        }
        .tutorialFirstLaunch()
        .profileImportHost(profileImport)
        .printHandoffHost(printSheet)
        .paywallHost(paywall)
        .alert(
            incoming.state.dialog?.title ?? "",
            isPresented: Binding(get: { incoming.state.dialog != nil }, set: { _ in }),
            presenting: incoming.state.dialog,
            actions: { dialog in
                Button(dialog.addLabel) { incoming.viewModel.onDialogAddClicked() }
                Button(dialog.newProjectLabel) { incoming.viewModel.onDialogNewProjectClicked() }
                Button(dialog.cancelLabel, role: .cancel) { incoming.viewModel.onDialogCancelled() }
            },
            message: { dialog in Text(dialog.message) }
        )
        .onAppear {
            AppearanceOverride.apply(app.state.appearance) // the window exists for sure now
            // Offers that arrived before this point (cold start) wait in the router until it is bound.
            graph.incoming.bind(app: app.viewModel, projects: projects.viewModel)
            let drop = fileDrop ?? FileDrop(router: graph.incoming)
            fileDrop = drop
            UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows).forEach { drop.attach(to: $0) }
            // Debug builds, PK_DEBUG containing `newProject`: open a new project at once (no tap injection on the simulator).
            #if DEBUG
            if (ProcessInfo.processInfo.environment["PK_DEBUG"] ?? "").contains("newProject") { projects.viewModel.onNewProjectClicked() }
            if (ProcessInfo.processInfo.environment["PK_DEBUG"] ?? "").contains("openLast") { projects.viewModel.debugOpenLastProject() }
            DebugRotation.start()
            // PK_DROP=<path>|<path>...: the files as if dropped on the window, 12 s after start.
            if let paths = ProcessInfo.processInfo.environment["PK_DROP"] {
                DispatchQueue.main.asyncAfter(deadline: .now() + 12) {
                    drop.receive(paths.split(separator: "|").compactMap { NSItemProvider(contentsOf: URL(fileURLWithPath: String($0))) })
                }
            }
            // PK_INCOMING=<file URL>: hand a file over like the share sheet does, 6 s after start; PK_INCOMING_NEW=1 answers the dialog with New project.
            if let incomingUrl = ProcessInfo.processInfo.environment["PK_INCOMING"], let url = URL(string: incomingUrl) {
                DispatchQueue.main.asyncAfter(deadline: .now() + 6) {
                    graph.incoming.onFileOffered(source: url.absoluteString, displayName: url.lastPathComponent)
                    if ProcessInfo.processInfo.environment["PK_INCOMING_NEW"] != nil {
                        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { graph.incoming.onDialogNewProjectClicked() }
                    }
                }
            }
            DebugSettings.run(graph: graph, projects: projects, settings: { settings })
            #endif
        }
        .onChange(of: app.state.editorOpen) { _, open in
            if open {
                popped = false
                canvas = CanvasHolder()
                let created: StateObserver<EditorViewModel, EditorState> = StateObserver(
                    IosPlatformKt.createEditorViewModel(
                        graph: graph,
                        projectId: app.state.editorProjectId,
                        onClose: { [weak app] in app?.viewModel.onEditorClosed() },
                        onLoaded: { [weak app] in app?.viewModel.onEditorLoaded() },
                        onOpenSettings: { [weak app] in app?.viewModel.onOpenSettingsFromEditor() }
                    ),
                    state: { $0.state }
                )
                editor = created
                graph.incoming.bindEditor(editor: created.viewModel)
            } else {
                graph.incoming.bindEditor(editor: nil)
                // Keep it mounted for the slide-out, then drop it (closes the view model).
                Task {
                    try? await Task.sleep(nanoseconds: 450_000_000)
                    if !app.state.editorOpen {
                        editor = nil
                        canvas = nil
                    }
                }
            }
        }
        .modifier(SettingsNavigation(graph: graph, app: app, projects: projects, settings: $settings, depth: $settingsDepth))
        // One-shot navigation from Projects (ProjectsState.openEditor).
        .onChange(of: projects.state.openEditor?.counter) { _, _ in
            guard let event = projects.state.openEditor else { return }
            if let id = event.projectId {
                app.viewModel.onOpenProject(id: id)
            } else {
                app.viewModel.onNewProject()
            }
            projects.viewModel.onEditorOpened()
        }
    }
}

/// Applies the Theme choice to every window; System leaves them to the phone.
@MainActor
enum AppearanceOverride {
    static func apply(_ appearance: Appearance) {
        let style: UIUserInterfaceStyle = appearance == .light ? .light : (appearance == .dark ? .dark : .unspecified)
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            for window in scene.windows { window.overrideUserInterfaceStyle = style }
        }
    }
}

/// Opens / closes App settings with the navigation state and forwards the Projects gear tap (ProjectsState.openSettings).
struct SettingsNavigation: ViewModifier {
    let graph: AppGraph
    @ObservedObject var app: StateObserver<AppViewModel, AppState>
    @ObservedObject var projects: StateObserver<ProjectsViewModel, ProjectsState>
    @Binding var settings: StateObserver<AppSettingsViewModel, AppSettingsState>?
    @Binding var depth: Int

    func body(content: Content) -> some View {
        content
            .onChange(of: app.state.settingsOpen) { _, open in
                if open {
                    let created: StateObserver<AppSettingsViewModel, AppSettingsState> = StateObserver(
                        IosPlatformKt.createAppSettingsViewModel(graph: graph, onClose: { [weak app] in app?.viewModel.onSettingsClosed() }),
                        state: { $0.state }
                    )
                    settings = created
                    // Next runloop: a path change in the same update as the gear tap's state chain is dropped by the NavigationStack.
                    DispatchQueue.main.async { depth = max(1, created.state.stackTitles.count) }
                } else {
                    depth = 0
                    // Keep it mounted for the pop, then drop it (closes the view model).
                    Task {
                        try? await Task.sleep(nanoseconds: 450_000_000)
                        if !app.state.settingsOpen { settings = nil }
                    }
                }
            }
            .onChange(of: projects.state.openSettings) { _, value in
                guard value > 0 else { return }
                app.viewModel.onOpenSettings()
                projects.viewModel.onSettingsOpened()
            }
    }
}

enum AppRoute: Hashable {
    case editor
    /// App settings page: 0 = main, 1 = licenses, 2 = license detail.
    case settings(Int)
}

/// Mirrors the settings view model's page depth into the NavigationStack path.
struct SettingsDepthTracker: View {
    @ObservedObject var model: StateObserver<AppSettingsViewModel, AppSettingsState>
    @Binding var depth: Int

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .allowsHitTesting(false)
            .onChange(of: model.state.stackTitles.count) { _, count in depth = max(1, count) }
    }
}

/// Loads the canvas behind the Projects screen while the editor opens; invisible and untouchable.
struct CanvasPreload: View {
    @ObservedObject var model: StateObserver<EditorViewModel, EditorState>
    let canvas: CanvasHolder

    var body: some View {
        PlateCanvas(holder: canvas, state: model.state.canvas, onEvent: { model.viewModel.onCanvasEvent(event: $0) })
            .ignoresSafeArea()
            .opacity(0.001)
            .allowsHitTesting(false)
    }
}

/// The pushed editor: full-bleed (own floating back button), native swipe-back except while a slice preview is shown.
struct EditorPage: View {
    @ObservedObject var model: StateObserver<EditorViewModel, EditorState>
    let canvas: CanvasHolder

    var body: some View {
        EditorScreen(model: model, canvas: canvas)
            .toolbar(.hidden, for: .navigationBar)
            // Off while a sheet covers the editor too: its own edge swipe closes the sheet (chip-navigation AC6) instead of leaving.
            .background(SwipeBackControl(enabled: model.state.preview == nil && (model.state.sheet == nil || model.state.sidebar?.visible == false)))
            .onAppear { model.viewModel.onEditorShown() } // the canvas fades in now, not while it preloads hidden
    }
}

/// Enables or disables the navigation controller's interactive swipe-back (SwiftUI has no API that keeps a hidden bar).
private struct SwipeBackControl: UIViewControllerRepresentable {
    let enabled: Bool

    final class Controller: UIViewController {
        var enabled = true
        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            apply()
        }
        func apply() { navigationController?.interactivePopGestureRecognizer?.isEnabled = enabled }
    }

    func makeUIViewController(context: Context) -> Controller { Controller() }

    func updateUIViewController(_ controller: Controller, context: Context) {
        controller.enabled = enabled
        controller.apply()
    }
}

#if DEBUG
/// Debug builds, iPad: `PK_ROTATE=landscape,portrait,...` applies the first orientation at launch and the next ones every 6 s
/// (the simulator window cannot be rotated by script). Values: portrait, portraitUpsideDown, landscape (= landscapeLeft), landscapeRight.
enum DebugRotation {
    static func start() {
        if ProcessInfo.processInfo.environment["PK_ORIENTATION_LOG"] != nil {
            Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { _ in
                let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
                NapierProxy.shared.i(tag: "PocketKnifeApp", message: "PK_ORIENTATION \(scene?.interfaceOrientation.rawValue ?? -1) bounds \(scene?.coordinateSpace.bounds ?? .zero)")
            }
        }
        guard let value = ProcessInfo.processInfo.environment["PK_ROTATE"] else { return }
        for (index, name) in value.split(separator: ",").enumerated() {
            DispatchQueue.main.asyncAfter(deadline: .now() + Double(index) * 6) { apply(String(name)) }
        }
    }

    private static func apply(_ name: String) {
        let mask: UIInterfaceOrientationMask
        switch name {
        case "portrait": mask = .portrait
        case "portraitUpsideDown": mask = .portraitUpsideDown
        case "landscapeRight": mask = .landscapeRight
        default: mask = .landscapeLeft
        }
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        scene?.requestGeometryUpdate(.iOS(interfaceOrientations: mask)) { NapierProxy.shared.w(tag: "PocketKnifeApp", message: "PK_ROTATE \(name) error \($0)") }
    }
}
#endif

#if DEBUG
/// Debug builds, PK_DEBUG tokens `settings`, `settingsExport`, `settingsDelete`, `settingsLicenses`, `settingsLicense:<id>`, `settingsFooter`, `settingsPrivacy`, `settingsTerms`, `settingsToast`
/// (the simulator has no touch injection): opens App settings from Projects and drives it, one step per 1.5 s.
enum DebugSettings {
    @MainActor
    static func run(
        graph: AppGraph,
        projects: StateObserver<ProjectsViewModel, ProjectsState>,
        settings: @escaping () -> StateObserver<AppSettingsViewModel, AppSettingsState>?
    ) {
        let tokens = (ProcessInfo.processInfo.environment["PK_DEBUG"] ?? "").split(separator: ",").map(String.init).filter { $0.hasPrefix("settings") }
        guard !tokens.isEmpty else { return }
        if tokens.contains("settingsSeed") { IosPlatformKt.debugSeedProfiles(graph: graph) }
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            projects.viewModel.onSettingsClicked()
            for token in tokens {
                try? await Task.sleep(nanoseconds: 1_500_000_000)
                guard let vm = settings()?.viewModel else { continue }
                switch token {
                case "settingsExport": vm.onExportClicked()
                case "settingsDelete": vm.onDeleteAllClicked()
                case "settingsLicenses": vm.onLicensesClicked()
                case "settingsPrivacy": vm.onPrivacyClicked()
                case "settingsTerms": vm.onTermsClicked()
                case "settingsToast": vm.onFaqClicked()
                case "settingsBug": vm.onBugReportClicked()
                case "settingsFeedback": vm.onFeedbackClicked()
                case "settingsReportText": vm.reportSheet?.onTextChanged(text: "Slicing stops at 60% (debug driver text)")
                case "settingsReportLogs": vm.reportSheet?.onAttachToggled(kind: .logs, on: true)
                case "settingsReportSend": vm.reportSheet?.onSendClicked()
                case "settingsReportLong": vm.reportSheet?.onSendLongPressed()
                case "settingsFooter": NotificationCenter.default.post(name: .pkSettingsScrollEnd, object: nil)
                default:
                    if token.hasPrefix("settingsLicense:") { vm.onLicenseClicked(id: String(token.dropFirst("settingsLicense:".count))) }
                    if token.hasPrefix("settingsPreview:") { vm.onPreviewDetailSelected(index: Int32(token.dropFirst("settingsPreview:".count)) ?? 0) }
                }
            }
        }
    }
}

extension Notification.Name { static let pkSettingsScrollEnd = Notification.Name("pkSettingsScrollEnd") }
#endif

/// The Projects screen's blocking loader over the NavigationStack (title bar and system search included).
private struct ProjectsLoaderOverlay: View {
    @ObservedObject var model: StateObserver<ProjectsViewModel, ProjectsState>
    var body: some View { BlockingLoader(state: model.state.blockingLoader) }
}
