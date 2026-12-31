import SwiftUI
import Shared

/// Renders one `EditState` and forwards user intents to `editor`. No state or logic
/// beyond the text input contract (focused fields keep local text) and scroll positions.
/// Phone: a real `NavigationStack` (menu page, section page) whose path mirrors Kotlin's `openSectionId`; a pop (back button or
/// swipe) calls `onBackToMenu()`. Cancel / Save / reset are toolbar items, the title comes from the navigation bar.
/// Mirror: SettingsEditorScreen.kt
struct SettingsEditorView: View {
    let state: EditState
    let editor: SettingsEditor
    @State private var cache = EditorListCache()
    @State private var snapshot = SectionSnapshot()
    @State private var stackEpoch = 0
    @State private var listScrolls = false
    @State private var keyboardShown = false

    private var pages: Bool { state.navigation == .pages }

    var body: some View {
        // The section page keeps rendering the last open section while it is popped (Kotlin has already left it).
        let _ = snapshot.remember(state)
        GeometryReader { geo in
            let wide = geo.size.width >= 700
            Group {
                if pages && wide && !state.direct {
                    TwoPaneView(state: state, editor: editor, model: cache.model(for: state))
                } else {
                    phoneStack
                }
            }
            .onAppear { editor.onLayoutChanged(wide: wide) }
            .onChange(of: wide) { _, next in editor.onLayoutChanged(wide: next) }
        }
        // Under the keyboard too: its rounded top otherwise shows the black window behind the editor.
        .background(SettingsStyle.page.ignoresSafeArea(.all))
        .overlay {
            if let gcode = state.gcode {
                GcodeEditorView(gcode: gcode, labels: state.labels, editor: editor)
                    .transition(.move(edge: .bottom))
            }
        }
        .animation(.easeInOut(duration: 0.3), value: state.gcode != nil)
        // Done bar docked above the keyboard (replaces the floating system keyboard toolbar button, hard to see). Not in search / G-code.
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if keyboardShown && state.search == nil && state.gcode == nil { KeyboardDoneBar(label: state.labels.done) }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in keyboardShown = true }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in keyboardShown = false }
        .modifier(PromptModifier(state: state, editor: editor))
    }

    // ---- phone: NavigationStack ----

    /// Path = the open section (Pages) or empty. Only pops come through the setter (sections are opened by `onSectionOpened`).
    private var path: Binding<[String]> {
        Binding(
            get: { state.direct ? [] : (state.openSectionId.map { [$0] } ?? []) },
            set: { next in
                guard next.isEmpty, state.openSectionId != nil else { return }
                editor.onBackToMenu()
                // Kotlin may refuse (invalid input asks Fix or Discard): then the stack is rebuilt on the section again.
                DispatchQueue.main.async {
                    if (editor.state.value as? EditState)?.openSectionId != nil { stackEpoch += 1 }
                }
            }
        )
    }

    private var phoneStack: some View {
        ZStack {
            NavigationStack(path: path) {
                // Direct-section launch: the section is the stack's root (nothing to pop back to), Cancel / Done in its bar.
                Group {
                    if state.direct, let id = state.openSectionId { sectionPage(state, id: id) } else { rootPage }
                }
                .navigationDestination(for: String.self) { id in sectionPage(snapshot.section(current: state), id: id) }
            }
            .id(stackEpoch)
            .tint(Theme.accent)
            if let search = state.search {
                SearchPageView(search: search, state: state, editor: editor, showHeader: true)
                    .background(SettingsStyle.page.ignoresSafeArea())
                    .transition(.opacity) // search is a state change of the same screen: crossfade, no slide
                    .zIndex(1)
            }
        }
        .animation(.easeInOut(duration: 0.22), value: state.search != nil)
    }

    /// Menu page (Pages) or the whole scrolling editor.
    private var rootPage: some View {
        Group {
            if pages {
                MenuPageView(state: state, editor: editor)
            } else {
                pageBody(state)
            }
        }
        .background(SettingsStyle.page.ignoresSafeArea())
        .navigationTitle(state.title)
        .navigationSubtitle(state.caption)
        // Scrolling editors (Model settings): the list sits under the top bar's scroll-edge glass, which washed out a large title; inline stays legible.
        .navigationBarTitleDisplayMode(pages ? .large : .inline)
        .toolbar { toolbarItems(state, leadingCancel: true, resetSection: nil) }
    }

    /// The title comes from the menu entry of the path id (always in state), so it is right in the first frame of the push and
    /// stays while the stack pops the page back to the menu.
    private func sectionPage(_ s: EditState, id: String) -> some View {
        pageBody(s)
            .background(SettingsStyle.page.ignoresSafeArea())
            .navigationTitle(state.menu.first(where: { $0.id == id })?.title ?? s.sections.first?.title ?? s.title)
            .navigationSubtitle(s.title)
            // Inline on section pages (as iOS Settings sub-pages): with the bar in the list's top inset a large title would collapse anyway.
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { toolbarItems(s, leadingCancel: s.direct, resetSection: s.sections.first) }
    }

    /// Toolbar (jump / search / mode) above the list.
    private func pageBody(_ s: EditState) -> some View {
        let showBar = s.showToolbar && (pages || !s.jumpItems.isEmpty || s.showModeToggle)
        // The list is the page's root and the bar sits in its top inset: a pushed page whose root is not the scroll view gets its
        // large title only after the push animation (title popped in about 1 s late).
        return EditorListView(state: s, editor: editor, model: cache.model(for: s), listScrolls: $listScrolls)
            // safeAreaBar (iOS 26): the bar joins the system top bar and gets the same scroll-edge glass as the title area.
            .safeAreaBar(edge: .top, spacing: 0) {
                // Search lives in the nav bar next to Save, so the bar keeps jump + mode only.
                VStack(spacing: 0) {
                    if showBar { StickyBarView(state: s, editor: editor, listScrolls: listScrolls, searchButton: false, hairline: false) }
                }
            }
    }

    @ToolbarContentBuilder
    private func toolbarItems(_ s: EditState, leadingCancel: Bool, resetSection: EditSection?) -> some ToolbarContent {
        if leadingCancel {
            ToolbarItem(placement: .topBarLeading) {
                Button(s.labels.cancel) { editor.onCancel() }
            }
        }
        if let section = resetSection, section.canReset {
            ToolbarItem(placement: .topBarTrailing) {
                Button { editor.onResetSection(sectionId: section.id) } label: { Image(systemName: "arrow.counterclockwise") }
                    .accessibilityLabel(s.labels.resetSection)
            }
        }
        // Section pages: search next to Save (the menu page has its own search field at the bottom; plain pages have none).
        if !s.direct && !leadingCancel && s.showToolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { editor.onSearchOpened() } label: { Image(systemName: "magnifyingglass") }
                    .accessibilityLabel(s.labels.searchOpenA11y)
            }
            // Own glass button, not one pill with Save.
            ToolbarSpacer(.fixed, placement: .topBarTrailing)
        }
        ToolbarItem(placement: .topBarTrailing) {
            Button(s.saving ? s.labels.saving : s.primaryLabel) { editor.onSave() }
                .fontWeight(.semibold)
                .disabled(!s.canSave)
        }
    }
}

/// The last state with an open section: the section page keeps showing it while the stack pops it (Kotlin state is back on the menu).
final class SectionSnapshot {
    private var last: EditState?

    func remember(_ state: EditState) -> Bool {
        if state.openSectionId != nil { last = state }
        return true
    }

    func section(current: EditState) -> EditState { current.openSectionId != nil ? current : (last ?? current) }
}

/// Bar with the Done button above the keyboard: material background and a hairline on top, so the button never floats on the list.
private struct KeyboardDoneBar: View {
    let label: String

    var body: some View {
        HStack {
            Spacer()
            Button(label) { UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil) }
                .font(.scaled(17, weight: .semibold)).foregroundStyle(Theme.accent)
                .padding(.horizontal, 12).frame(minHeight: 44)
        }
        .padding(.horizontal, 8)
        // The material runs down behind the whole keyboard (its rounded top corners would show the list otherwise).
        .background { Rectangle().fill(.regularMaterial).ignoresSafeArea(.all, edges: .bottom) }
        .overlay(alignment: .top) { Rectangle().fill(SettingsStyle.toolbarHairline).frame(height: 0.5) }
    }
}

/// Tablet (Pages editors): top bar, 320 pt left pane (search, section list, Reset whole profile), right pane = open section or results.
private struct TwoPaneView: View {
    let state: EditState
    let editor: SettingsEditor
    let model: EditList
    @State private var listScrolls = false

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button { editor.onCancel() } label: { Text(state.labels.cancel).font(.scaled(17)).foregroundStyle(Theme.accent) }
                Spacer()
                Text(state.title).font(.scaled(17, weight: .semibold)).foregroundStyle(Theme.text).lineLimit(1)
                Spacer()
                Button { editor.onSave() } label: {
                    Text(state.saving ? state.labels.saving : state.primaryLabel).font(.scaled(17, weight: .semibold))
                }
                .disabled(!state.canSave)
                .foregroundStyle(state.canSave || state.saving ? Theme.accent : Theme.secondary.opacity(0.6))
            }
            .padding(.horizontal, 16).frame(height: 52)
            HStack(spacing: 0) {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        // Tablet: the field is always a field; search mode starts with the first letter.
                        SearchFieldView(
                            search: state.search ?? SearchState(query: "", results: [], count: "", hint: "", emptyText: ""),
                            labels: state.labels,
                            editor: editor,
                            closeButton: false,
                            autoFocus: false
                        )
                        .padding(.horizontal, 16).padding(.vertical, 12)
                        MenuCardView(state: state, editor: editor, selectedId: state.openSectionId)
                        if state.canResetAll {
                            Button { editor.onResetAll() } label: {
                                Text(state.labels.resetAll).font(.scaled(15)).foregroundStyle(Theme.accent)
                            }
                            .padding(.horizontal, 28).padding(.top, 16)
                        }
                    }
                    .padding(.bottom, 24)
                }
                .frame(width: 320)
                .background(Theme.tint(0.03))
                Divider()
                VStack(spacing: 0) {
                    if let search = state.search {
                        SearchResultsView(search: search, labels: state.labels, editor: editor)
                    } else {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(state.sections.first?.title ?? state.title).font(Font.scaledTitle(34)).foregroundStyle(Theme.text)
                            Text(state.caption).font(.scaled(13)).foregroundStyle(Theme.secondary).lineLimit(1)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .overlay(alignment: .trailing) {
                            if let section = state.sections.first, section.canReset {
                                ResetIconButton(label: state.labels.resetSection) { editor.onResetSection(sectionId: section.id) }
                            }
                        }
                        .padding(.horizontal, 16).padding(.top, 8).padding(.bottom, 12)
                        if state.showToolbar && (!state.jumpItems.isEmpty || state.showModeToggle) { StickyBarView(state: state, editor: editor, listScrolls: listScrolls, searchButton: false) }
                        EditorListView(state: state, editor: editor, model: model, listScrolls: $listScrolls)
                    }
                }
            }
        }
    }
}

private struct ModeToggleView: View {
    let state: EditState
    let editor: SettingsEditor

    var body: some View {
        SegmentedControl(
            options: [state.labels.simple, state.labels.advanced],
            selected: state.mode == .simple ? 0 : 1,
            capsule: false,
            badges: [nil, state.advancedBadge]
        ) { editor.onModeChanged(simple: $0 == 0) }
    }
}

/// Jump menu + mode switch above the list (print-settings AC10).
private struct StickyBarView: View {
    let state: EditState
    let editor: SettingsEditor
    /// Layout fact from the list: content taller than the viewport.
    let listScrolls: Bool
    var searchButton: Bool = true
    /// Off inside the system top bar (safeAreaBar): the scroll-edge effect is the separator there.
    var hairline: Bool = true
    @Environment(\.dynamicTypeSize) private var typeSize
    /// Label on screen and the roll direction of its last change (animation state only).
    @State private var shownLabel: String?
    @State private var rollDown = true

    var body: some View {
        // Large text: the mode switch gets its own row so the jump label keeps its width.
        let stacked = typeSize.isAccessibilitySize
        // Jump dropdown only with >= 2 targets (state) and while the list scrolls.
        let showJump = state.showJumpMenu && listScrolls
        VStack(spacing: 0) {
            HStack(spacing: 8) {
                if showJump { Menu {
                    Section(state.labels.jumpHeader) {
                        ForEach(state.jumpItems, id: \.id) { item in
                            Button {
                                editor.onJump(id: item.id)
                            } label: {
                                if item.title == state.jumpLabel { Label(item.title, systemImage: "checkmark") } else { Text(item.title) }
                                Text(item.detail)
                            }
                        }
                    }
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "line.3.horizontal.decrease").font(.scaled(13, weight: .semibold))
                        // Label and chevron roll together with the scroll direction when the group in view changes:
                        // a later group comes in from below, an earlier one from above.
                        let label = shownLabel ?? state.jumpLabel ?? state.labels.jumpHeader
                        HStack(spacing: 8) {
                            Text(label).font(.scaled(15, weight: .semibold)).lineLimit(1)
                            Image(systemName: "chevron.down").font(.scaled(10, weight: .bold))
                        }
                        .id(label)
                        .transition(.push(from: rollDown ? .bottom : .top))
                        Spacer(minLength: 0)
                    }
                    .clipped()
                    .onChange(of: state.jumpLabel) { old, new in
                        let order = state.jumpItems.map(\.title)
                        // Direction first, then the label on the next turn, so the outgoing label also uses the new direction.
                        rollDown = (order.firstIndex(of: new ?? "") ?? 0) >= (order.firstIndex(of: old ?? "") ?? 0)
                        DispatchQueue.main.async { withAnimation(.easeInOut(duration: 0.25)) { shownLabel = new } }
                    }
                    .foregroundStyle(Theme.text)
                    .padding(.horizontal, 14)
                    .frame(minHeight: 40)
                    .background(Theme.row, in: Capsule())
                } }
                // Simple | Advanced always on the right, with or without the jump dropdown.
                if !showJump { Spacer(minLength: 0) }
                if state.showModeToggle && !stacked { ModeToggleView(state: state, editor: editor) }
                if searchButton && state.navigation == .pages {
                    Button { editor.onSearchOpened() } label: {
                        Image(systemName: "magnifyingglass").font(.scaled(15, weight: .semibold)).foregroundStyle(Theme.text)
                            .frame(width: 40, height: 40).background(Theme.row, in: Circle())
                    }
                    .accessibilityLabel(state.labels.searchOpenA11y)
                }
            }
            // Fixed height = the jump dropdown's, so the row (and the list below) does not move when the dropdown appears.
            .frame(minHeight: 40)
            .padding(.horizontal, 16).padding(.top, 8).padding(.bottom, stacked && state.showModeToggle ? 0 : 8)
            if state.showModeToggle && stacked {
                HStack { ModeToggleView(state: state, editor: editor); Spacer() }.padding(.horizontal, 16).padding(.vertical, 8)
            }
            if hairline { Rectangle().fill(SettingsStyle.toolbarHairline).frame(height: 0.5) }
        }
        // Two lines (large text): the background must cover both, else the second line floats over the rows.
        .background { if stacked && state.showModeToggle { SettingsStyle.page } }
    }
}

private struct EditorListView: View {
    let state: EditState
    let editor: SettingsEditor
    let model: EditList
    @Binding var listScrolls: Bool
    @State private var tracker = GroupTracker()
    @State private var viewportHeight: CGFloat = 0
    @State private var revealed = true
    /// Top bar height over the list: jump targets land just below it, not behind it.
    @State private var listTopInset: CGFloat = 0
    /// Debug performance run (`editorAutoScroll`): programmatic scroll position, the furthest offset and the stepping driver.
    @State private var scrollPosition = ScrollPosition()
    @State private var maxOffset: CGFloat = 0
    @State private var autoScroller = AutoScroller()

    var body: some View {
        let _ = tracker.bind(model: model, editor: editor)
        ScrollViewReader { proxy in
            ScrollView {
                // Group headers scroll away with the rows (no sticky header): the jump dropdown shows the group in
                // view, and rows pass under the top bar's glass instead of an opaque pinned header.
                LazyVStack(spacing: 0) {
                    // Model settings: "Changes here override the plate settings for this model only." Scrolls with the rows: in the top bar it
                    // made the large title sit under the bar's scroll-edge blur (faded).
                    if let note = state.note {
                        Text(note).font(.scaled(13)).foregroundStyle(Theme.secondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 16).padding(.vertical, 6)
                    }
                    ForEach(model.blocks, id: \.key) { block in
                        Section {
                            ForEach(block.items, id: \.key) { entry in
                                EntryView(entry: entry, labels: state.labels, editor: editor).equatable()
                                    .transition(.opacity)
                            }
                        } header: {
                            if let header = block.header {
                                SectionHeaderView(
                                    title: header.title,
                                    resetLabel: state.labels.resetSection,
                                    onReset: header.resetGroupId.map { id in { editor.onResetGroup(groupId: id) } }
                                )
                                .id(header.key)
                                .onGeometryChange(for: CGFloat.self) { $0.frame(in: .named("editorScroll")).minY } action: { y in
                                    tracker.update(key: header.key, y: y)
                                }
                            }
                        }
                    }
                }
                .padding(.top, 8)
                .padding(.bottom, 24)
                .animation(.easeInOut(duration: 0.25), value: state.mode)
                // Rows a dependency shows or hides (scarf joint, ...) fade in and out while the rows below move.
                .animation(.easeInOut(duration: 0.25), value: model.blocks.map { $0.items.count })
            }
            .coordinateSpace(name: "editorScroll")
            .scrollPosition($scrollPosition)
            .onScrollGeometryChange(for: CGFloat.self) { geo in
                max(0, geo.contentSize.height + geo.contentInsets.bottom - geo.containerSize.height)
            } action: { _, max in maxOffset = max }
            .onChange(of: state.debugAutoScroll, initial: true) { _, on in
                guard on else { return }
                autoScroller.start(
                    maxOffset: { maxOffset },
                    scrollTo: { y in scrollPosition.scrollTo(y: y) },
                    finished: { editor.onDebugScrollFinished() }
                )
            }
            .onScrollGeometryChange(for: Bool.self) { geo in
                geo.contentSize.height > geo.containerSize.height + 1
            } action: { _, scrolls in
                if scrolls != listScrolls { listScrolls = scrolls }
            }
            .onScrollGeometryChange(for: [CGFloat].self) { geo in
                // Distance to the end of the list (<= 1: at the bottom) and the top bar's inset.
                [geo.contentSize.height + geo.contentInsets.bottom - geo.contentOffset.y - geo.containerSize.height, geo.contentInsets.top]
            } action: { _, v in
                listTopInset = v[1]
                tracker.scrolled(atBottom: v[0] <= 1 && listScrolls, viewport: viewportHeight, topInset: v[1])
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { viewportHeight = $0 }
            .scrollDismissesKeyboard(.interactively)
            // A page that opens with a scroll target (search result) is hidden until it has jumped there, then fades in: no visible
            // build-up and scroll. initial: the pushed page already has the target when it appears.
            .opacity(revealed ? 1 : 0)
            .onChange(of: state.scrollToRowId, initial: true) { old, id in
                guard let id else { return }
                let arriving = old == id // initial call: this page was created with the target
                if arriving { revealed = false }
                // Next run loop turn: a menu that is still dismissing swallows an immediate scroll.
                Task { @MainActor in
                    try? await Task.sleep(for: .milliseconds(arriving ? 60 : 150))
                    if let anchor = model.anchorOf(id: id) {
                        let below = UnitPoint(x: 0.5, y: viewportHeight > 0 ? min(0.5, listTopInset / viewportHeight) : 0)
                        if arriving {
                            proxy.scrollTo(anchor, anchor: below)
                        } else {
                            withAnimation(.easeInOut(duration: 0.4)) { proxy.scrollTo(anchor, anchor: below) }
                        }
                        tracker.jumped(toKey: anchor)
                    }
                    if arriving { withAnimation(.easeOut(duration: 0.22)) { revealed = true } }
                    // Let the target row render with its flash flag before the state clears it (lazy rows appear after the scroll).
                    try? await Task.sleep(for: .milliseconds(400))
                    editor.onScrolled()
                }
            }
            // Pages: a new section page starts at the top.
            .id(state.navigation == .pages ? state.sections.first?.id ?? "" : "scroll")
        }
    }
}

/// Debug performance run (`editorAutoScroll`): scrolls the list down and back up at a steady
/// speed from a `CADisplayLink` and counts hitches (a frame that arrived later than 1.5 display intervals after the previous one).
/// Logs `PK_TIMING editorScroll frames=<n> hitches=<n> worstMs=<ms>`. The simulator Debug build is a pessimistic bound; real
/// numbers come from the iPhone.
@MainActor
final class AutoScroller: NSObject {
    private var link: CADisplayLink?
    private var maxOffset: () -> CGFloat = { 0 }
    private var scrollTo: (CGFloat) -> Void = { _ in }
    private var finished: () -> Void = {}
    private var y: CGFloat = 0
    private var direction: CGFloat = 1
    private var lastTimestamp: CFTimeInterval = 0
    private var frames = 0
    private var hitches = 0
    private var worst: Double = 0
    private let pointsPerSecond: CGFloat = 1800

    func start(maxOffset: @escaping () -> CGFloat, scrollTo: @escaping (CGFloat) -> Void, finished: @escaping () -> Void) {
        guard link == nil else { return }
        self.maxOffset = maxOffset
        self.scrollTo = scrollTo
        self.finished = finished
        y = 0
        direction = 1
        lastTimestamp = 0
        frames = 0
        hitches = 0
        worst = 0
        // Let the list lay out first.
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(500))
            let link = CADisplayLink(target: self, selector: #selector(tick(_:)))
            link.add(to: .main, forMode: .common)
            self.link = link
        }
    }

    @objc private func tick(_ link: CADisplayLink) {
        if lastTimestamp > 0 {
            let delta = link.timestamp - lastTimestamp
            frames += 1
            worst = max(worst, delta * 1000)
            if delta > link.duration * 1.5 { hitches += 1 }
            y += direction * pointsPerSecond * CGFloat(delta)
        }
        lastTimestamp = link.timestamp
        let limit = maxOffset()
        if y >= limit { y = limit; direction = -1 }
        if y <= 0 && direction < 0 {
            y = 0
            link.invalidate()
            self.link = nil
            NapierProxy.shared.i(tag: "SettingsEditorView", message: "PK_TIMING editorScroll frames=\(frames) hitches=\(hitches) worstMs=\(String(format: "%.1f", worst))")
            finished()
            return
        }
        scrollTo(y)
    }
}

/// Finds the group in view from the header positions (header at or just above the top edge) and reports it to the editor only
/// when it changes. A reference type outside the view state: positions change every frame, nothing re-renders.
final class GroupTracker {
    private var offsets: [String: CGFloat] = [:]
    private var reported: String?
    private var model: EditList?
    private var editor: SettingsEditor?

    /// Header key -> position in the list (layout order).
    private var order: [String: Int] = [:]

    func bind(model: EditList, editor: SettingsEditor) -> Bool {
        if self.model !== model {
            order = Dictionary(uniqueKeysWithValues: model.blocks.enumerated().compactMap { i, b in b.header.map { ($0.key, i) } })
            offsets = offsets.filter { order[$0.key] != nil }
        }
        self.model = model
        self.editor = editor
        return true
    }

    /// The group in view is the LAST header in list order at or above the top. Picking the largest y instead let headers that
    /// left the lazy stack win with their stale last offset, so the jump label flipped between groups.
    /// At the end of the list the last groups can never reach the top: then the last header that is on screen counts.
    private var atBottom = false
    private var viewport: CGFloat = 0

    /// Height of the top bar over the list (safeAreaBar): rows under it are not "in view".
    private var topInset: CGFloat = 0

    func scrolled(atBottom: Bool, viewport: CGFloat, topInset: CGFloat) {
        guard atBottom != self.atBottom || viewport != self.viewport || topInset != self.topInset else { return }
        self.atBottom = atBottom
        self.viewport = viewport
        self.topInset = topInset
        evaluate()
    }

    func update(key: String, y: CGFloat) {
        offsets[key] = y
        evaluate()
    }

    /// After a programmatic jump: positions of headers that are no longer laid out are stale (the lazy stack skipped them),
    /// so start over and report the target's own group.
    func jumped(toKey key: String) {
        offsets.removeAll()
        guard let group = model?.groupOfKey(key: key), group != reported else { return }
        reported = group
        editor?.onGroupInView(id: group)
    }

    private func evaluate() {
        let limit: CGFloat = atBottom && viewport > 0 ? viewport - 1 : topInset + 1
        guard let top = offsets.filter({ $0.value <= limit }).max(by: { (order[$0.key] ?? -1) < (order[$1.key] ?? -1) })?.key,
              let group = model?.groupOfKey(key: top), group != reported else { return }
        reported = group
        editor?.onGroupInView(id: group)
    }
}

private struct SectionHeaderView: View {
    let title: String
    let resetLabel: String
    let onReset: (() -> Void)?

    var body: some View {
        HStack(spacing: 0) {
            Text(title.uppercased())
                .font(.scaled(13, weight: .semibold))
                .foregroundStyle(Theme.secondary)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let onReset { ResetIconButton(label: resetLabel, action: onReset) }
        }
        // Min height before the padding: the 40 pt reset button then never makes the header taller than a text-only one.
        .frame(minHeight: 40)
        .padding(.leading, 32).padding(.trailing, 20).padding(.top, 6).padding(.bottom, 0)
        .background(SettingsStyle.page)
    }
}

/// Reload icon button that resets a section to the library values (asks first).
struct ResetIconButton: View {
    let label: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: "arrow.counterclockwise").font(.scaled(15, weight: .semibold)).foregroundStyle(Theme.accent)
                .frame(width: 40, height: 40).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
    }
}

private struct EntryView: View, Equatable {
    let entry: EditListItem
    let labels: EditLabels
    let editor: SettingsEditor

    static func == (lhs: EntryView, rhs: EntryView) -> Bool { lhs.entry.isEqual(rhs.entry) }

    var body: some View {
        switch entry.kind {
        case .line:
            if let row = entry.row {
                SettingsRowView(row: row, first: entry.first, last: entry.last, flash: entry.flash, labels: labels, editor: editor)
            }
        case .banner:
            Text(entry.text).font(.scaled(15)).foregroundStyle(SettingsStyle.amber)
                .padding(16).frame(maxWidth: .infinity, alignment: .leading)
                .background(SettingsStyle.amberFill, in: RoundedRectangle(cornerRadius: 14))
                .padding(.horizontal, 16).padding(.vertical, 8)
        case .note:
            Text(entry.text).font(.scaled(15)).foregroundStyle(Theme.secondary)
                .padding(.horizontal, 20).padding(.vertical, 16).frame(maxWidth: .infinity, alignment: .leading)
        default:
            EmptyView()
        }
    }
}

/// Pages navigation, menu page: search field, one card with a row per section, then "Reset whole profile".
private struct MenuPageView: View {
    let state: EditState
    let editor: SettingsEditor

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                MenuCardView(state: state, editor: editor, selectedId: nil)
                if state.canResetAll {
                    Button { editor.onResetAll() } label: {
                        Text(state.labels.resetAll).font(.scaled(15)).foregroundStyle(Theme.accent)
                    }
                    .padding(.horizontal, 32).padding(.top, 16)
                }
            }
        }
        // The search field sits at the bottom on iOS, like system apps.
        .safeAreaInset(edge: .bottom) {
            SearchPillView(labels: state.labels, editor: editor, glass: true)
                .padding(.horizontal, 16).padding(.bottom, 8)
        }
    }
}

private struct MenuCardView: View {
    let state: EditState
    let editor: SettingsEditor
    let selectedId: String?

    var body: some View {
        VStack(spacing: 0) {
            ForEach(Array(state.menu.enumerated()), id: \.element.id) { index, summary in
                Button { editor.onSectionOpened(id: summary.id) } label: {
                    MenuRowView(summary: summary)
                        .background { Rectangle().fill(summary.id == selectedId ? SettingsStyle.accentFill : Color.clear) }
                }
                .buttonStyle(.plain)
                if index != state.menu.count - 1 { Divider().padding(.leading, 64) }
            }
        }
        .background(Theme.row, in: RoundedRectangle(cornerRadius: 22))
        .clipShape(RoundedRectangle(cornerRadius: 22))
        .padding(.horizontal, 16)
    }
}

private struct MenuRowView: View {
    let summary: SectionSummary

    var body: some View {
        HStack(spacing: 12) {
            Group {
                if let path = summary.iconPath {
                    SvgIcon(path: path, size: 20).foregroundStyle(Theme.accent)
                } else {
                    Image(systemName: Self.symbol(summary.icon)).font(.scaled(16)).foregroundStyle(Theme.accent)
                }
            }
                .frame(width: 36, height: 36)
                .background(SettingsStyle.accentFill, in: RoundedRectangle(cornerRadius: 10))
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(summary.title).font(.scaled(17)).foregroundStyle(Theme.text)
                    if let badge = summary.warningBadge { Badge(text: badge, fill: SettingsStyle.amberFill, content: SettingsStyle.amber) }
                    if let badge = summary.changedBadge { Badge(text: badge, fill: SettingsStyle.accentFill, content: Theme.accent) }
                }
                Text(summary.summary).font(.scaled(13)).foregroundStyle(Theme.secondary)
            }
            Spacer()
            Image(systemName: "chevron.right").font(.scaled(13, weight: .semibold)).foregroundStyle(Theme.secondary.opacity(0.6))
        }
        .padding(.horizontal, 16).padding(.vertical, 12)
        .contentShape(Rectangle())
    }

    static func symbol(_ icon: String?) -> String {
        switch icon {
        case "Bed": return "rectangle.topthird.inset.filled"
        case "Motion": return "arrow.right.to.line"
        case "Extruder": return "mappin"
        case "Temperature": return "thermometer.medium"
        case "Quality": return "line.3.horizontal"
        case "Strength": return "square.grid.2x2"
        case "Support": return "square.stack.3d.up"
        case "Speed": return "gauge.with.dots.needle.33percent"
        case "Gcode": return "chevron.left.forwardslash.chevron.right"
        case "Notes": return "note.text"
        case "Info": return "info.circle"
        default: return "ellipsis"
        }
    }
}

private struct Badge: View {
    let text: String
    let fill: Color
    let content: Color

    var body: some View {
        Text(text).font(.scaled(11, weight: .bold)).foregroundStyle(content)
            .padding(.horizontal, 7).padding(.vertical, 2)
            .background(fill, in: Capsule())
    }
}

/// Prompt (one alert for all kinds; an alert shows both buttons), option picker and basic help text.
private struct PromptModifier: ViewModifier {
    let state: EditState
    let editor: SettingsEditor

    private var alertShown: Binding<Bool> {
        Binding(get: { state.prompt != nil && state.prompt?.sheet == nil }, set: { if !$0 { editor.onPromptDismissed() } })
    }
    private var pickerShown: Binding<Bool> {
        Binding(get: { state.picker != nil }, set: { if !$0 { editor.onPickerDismissed() } })
    }
    private var helpShown: Binding<Bool> {
        Binding(get: { state.help != nil }, set: { if !$0 { editor.onHelpDismissed() } })
    }

    func body(content: Content) -> some View {
        content
            // Multi-value resets list what resets in the changes sheet (Reset / Cancel); the other prompts are alerts.
            .changesSheet(prompt: state.prompt?.sheet) { action in
                if action == .discard { editor.onPromptConfirmed() } else { editor.onPromptDismissed() }
            }
            .alert(state.prompt?.title ?? "", isPresented: alertShown, presenting: state.prompt) { prompt in
                Button(prompt.cancel, role: .cancel) { editor.onPromptDismissed() }
                Button(prompt.confirm, role: prompt.destructive ? .destructive : nil) { editor.onPromptConfirmed() }
            } message: { prompt in
                Text(prompt.message)
            }
            .modifier(PickerHelpModifier(state: state, editor: editor, pickerShown: pickerShown, helpShown: helpShown))
    }
}

private struct PickerHelpModifier: ViewModifier {
    let state: EditState
    let editor: SettingsEditor
    let pickerShown: Binding<Bool>
    let helpShown: Binding<Bool>

    func body(content: Content) -> some View {
        content
            .sheet(isPresented: pickerShown) {
                if let picker = state.picker {
                    PickerSheet(picker: picker, labels: state.labels, editor: editor)
                        .presentationDetents(picker.searchable ? [.large] : [.medium, .large])
                }
            }
            .sheet(isPresented: helpShown) {
                if let help = state.help {
                    HelpSheet(help: help, labels: state.labels, editor: editor)
                        .presentationDetents([.fraction(0.4), .large])
                        .presentationDragIndicator(.visible)
                }
            }
    }
}
