import SwiftUI
import Shared

/// Full-screen panel behind the top bar and the chip row (chip-navigation AC5): the standard sheet background, no grabber, no
/// detents, no drag; lists scroll. Opens / closes with a fade and a slight rise; switching chips cross-fades the content only.
/// Mirror: composeApp/.../ui/editor/EditorSheet.kt
struct EditorSheet: View {
    let sheet: SheetState?
    let printers: PrintersState
    let printersViewModel: PrintersViewModel
    let filaments: FilamentsState
    let filamentsViewModel: FilamentsViewModel
    let prints: PrintsState
    let printsViewModel: PrintsViewModel
    /// Content top, below the safe area (the top bar and its gap).
    let topInset: CGFloat
    /// Content bottom: distance from the screen edge (chip row + gap, or the keyboard).
    let bottomInset: CGFloat
    /// Edge swipe from the left closed the sheet (the system swipe-back is off while a sheet is open, it would leave the editor).
    let onSwipeBack: () -> Void

    /// Horizontal offset while the edge swipe drags the panel (0 = in place).
    @State private var swipe: CGFloat = 0
    /// The sheet on screen; lags behind `sheet` while the panel fades out.
    @State private var last: SheetState?
    @State private var open = false
    /// Latest `sheet`, read when the fade-out has finished.
    @State private var latest: SheetState?
    private let spring = Animation.spring(response: 0.3, dampingFraction: 0.9)
    /// The standard iOS sheet background (chip-navigation AC5).
    static let background = Theme.page

    var body: some View {
        ZStack {
            if let current = last {
                Self.background.ignoresSafeArea()
                ZStack {
                    SheetBody(
                        sheet: current,
                        printers: printers,
                        printersViewModel: printersViewModel,
                        filaments: filaments,
                        filamentsViewModel: filamentsViewModel,
                        prints: prints,
                        printsViewModel: printsViewModel,
                        expanded: true,
                        onHeight: { _ in },
                        onPulledDown: {},
                        onScrolledBack: {},
                        drag: DragGesture(minimumDistance: 8),
                        showHeader: false
                    )
                    .id(current.tab)
                    .transition(.opacity)
                }
                .animation(.easeInOut(duration: 0.2), value: current.tab)
                // The lists run under the top bar (soft scroll edge effect) and end above the chip row with a short fade.
                .environment(\.editorPanel, EditorPanelInsets(top: topInset, bottom: bottomInset))
                .tabletBarWidth()
                .padding(.horizontal, 8)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .offset(y: open ? 0 : 24) // only the content rises; the background just fades in
            }
        }
        .ignoresSafeArea(edges: .bottom)
        .offset(x: swipe)
        // Swipe back (chip-navigation AC6): the panel follows the finger from the left edge and closes past a threshold.
        .overlay(alignment: .leading) {
            if open {
                Color.clear.frame(width: 24).contentShape(Rectangle())
                    .gesture(
                        DragGesture(minimumDistance: 8, coordinateSpace: .global)
                            .onChanged { swipe = max(0, $0.translation.width) }
                            .onEnded { value in
                                if value.translation.width > 120 || value.predictedEndTranslation.width > 300 {
                                    withAnimation(.easeOut(duration: 0.25)) { swipe = max(swipe, 420) }
                                    onSwipeBack()
                                } else {
                                    withAnimation(spring) { swipe = 0 }
                                }
                            }
                    )
            }
        }
        .opacity(open ? 1 : 0)
        .allowsHitTesting(open)
        .onAppear { if let sheet { latest = sheet; last = sheet; open = true } }
        .onChange(of: sheet) { _, new in
            latest = new
            guard let new else {
                withAnimation(spring) { open = false }
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { if latest == nil { last = nil; swipe = 0 } }
                return
            }
            let wasOpen = open
            swipe = 0
            last = new
            if !wasOpen {
                // Insert closed first so the open animates as motion.
                DispatchQueue.main.async { withAnimation(spring) { open = true } }
            }
        }
    }
}

struct SheetBody<G: Gesture>: View {
    let sheet: SheetState
    let printers: PrintersState
    let printersViewModel: PrintersViewModel
    let filaments: FilamentsState
    let filamentsViewModel: FilamentsViewModel
    let prints: PrintsState
    let printsViewModel: PrintsViewModel
    let expanded: Bool
    let onHeight: (CGFloat) -> Void
    let onPulledDown: () -> Void
    let onScrolledBack: () -> Void
    let drag: G
    /// False: the title and the add / search buttons live in the editor's top bar (chip-navigation AC6); what was under them stays.
    var showHeader: Bool = true
    /// Sidebar: height of the back row above the title; the band then reaches its top, the sidebar's edge, and no further.
    var headerTop: CGFloat = 0

    @State private var titleHeight: CGFloat = 0
    @State private var rowsHeight: CGFloat = 0
    @Environment(\.editorPanel) private var panel

    var body: some View {
        // The list scrolls under the title (content margin = title height); the title sits on a glassy material that fades out below it,
        // so rows are not cut off hard at the title's bottom edge.
        if let panel {
            // Editor panel (chip-navigation AC5): the header is a safe area bar of the lists, so the system's soft scroll edge effect
            // runs from the status bar over the top bar and the header (no solid band); the rows scroll under it.
            // The bottom bar is the chip row's area: the rows scroll under the chips behind the same soft edge effect (glass).
            lists
                .safeAreaBar(edge: .top, spacing: 0) {
                    // Printer has nothing under its title: the band reaches a bit further down, so rows fade out below the top bar.
                    titleBar.padding(.top, panel.top).padding(.bottom, sheet.tab == .printer ? Self.printerBandExtra : 0)
                }
                .safeAreaBar(edge: .bottom, spacing: 0) { Color.clear.frame(height: panel.bottom) }
                .scrollEdgeEffectStyle(.soft, for: .all)
        } else {
            ZStack(alignment: .top) {
                lists
                    // The tinted filament card starts right under the title and clips its own rows: it must not be faded.
                    .fadedUnderTitle(height: headerTop > 0 ? titleHeight : 0, below: sheet.tab == .filaments && filaments.tray?.listTint != nil ? 0 : 8)
                titleBar
                    .padding(.top, headerTop)
                    .onGeometryChange(for: CGFloat.self, of: { $0.size.height }) { titleHeight = $0; report() }
                    // Sidebar: no band; the lists fade out under the title themselves.
                    .sheetTitleBand(shown: headerTop == 0)
            }
        }
    }

    /// Printer has nothing under its title: its safe area bar reaches this far below the title, so the soft edge effect starts lower;
    /// the list moves back up by the part beyond the old 32 pt, so it rests where it did.
    private static var printerBandExtra: CGFloat { 64 }

    /// Lists' top content margin: below the floating title of a classic sheet; 0 in the editor panel (the safe area bar insets them).
    private var listTop: CGFloat { panel == nil ? titleHeight : 0 }

    private var titleBar: some View {
        VStack(alignment: .leading, spacing: 0) {
            if showHeader {
            HStack {
                Text(sheet.tab == .printer ? printers.title : (sheet.tab == .filaments ? filaments.title : (sheet.tab == .settings ? prints.title : sheet.title)))
                    .font(Theme.title(26))
                    .foregroundStyle(Theme.text)
                Spacer()
                if sheet.tab == .printer {
                    AddMenuButton(menu: printers.addMenu, description: printers.addA11y, onAdd: { printersViewModel.onAddClicked() }, onImport: { printersViewModel.onImportClicked() })
                }
                if sheet.tab == .filaments {
                    if filaments.loaded && filaments.empty == nil && filaments.settings == nil {
                        SheetIconButton(systemName: "magnifyingglass", selected: filaments.searchOpen, description: filaments.searchA11y) {
                            filamentsViewModel.onSearchClicked()
                        }
                    }
                    AddMenuButton(menu: filaments.addMenu, description: filaments.addA11y, onAdd: { filamentsViewModel.onAddClicked() }, onImport: { filamentsViewModel.onImportClicked() })
                }
                if sheet.tab == .settings {
                    AddMenuButton(menu: prints.addMenu, description: prints.addA11y, onAdd: { printsViewModel.onAddClicked() }, onImport: { printsViewModel.onImportClicked() })
                }
            }
                .padding(.horizontal, 20)
                .padding(.top, 6)
                .padding(.bottom, sheet.tab == .printer || sheet.tab == .filaments || sheet.tab == .settings ? 6 : 14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
                .gesture(drag)
            }
            // Process (nozzle-and-plate AC1): the project printer's Nozzle and Bed surface cards under the title, as on the Printer tab.
            if sheet.tab == .settings, let cards = prints.cards {
                PrinterCardsView(
                    cards: cards,
                    onNozzle: { printsViewModel.onNozzleCardPicked(sizeId: $0) },
                    onPlate: { printsViewModel.onPlateCardPicked(plateId: $0) },
                    horizontalPadding: 20,
                    bottomPadding: 10
                )
            }
            // Filaments (AC1b): material type chips under the title (the search field is at the bottom of the list panel, FilamentListView), fixed above the list.
            if sheet.tab == .filaments {
                if !filaments.typeChips.isEmpty {
                    FilamentTypeChipsView(chips: filaments.typeChips, onPicked: { filamentsViewModel.onTypeChipPicked(id: $0) })
                        .padding(.bottom, 8)
                }
                if filaments.loaded, let tray = filaments.tray {
                    SlotTrayView(tray: tray, viewModel: filamentsViewModel)
                        .padding(.bottom, tray.tabs ? 0 : 8)
                }
            }
        }

    }

    private var lists: some View {
        VStack(alignment: .leading, spacing: 0) {
            if sheet.tab == .filaments {
                // A lazy list; scrolling and dragging as the Printer list (`sheetScrolling`).
                FilamentListView(state: filaments, viewModel: filamentsViewModel, topInset: listTop, expanded: expanded, drag: drag, onPulledDown: onPulledDown, onScrolledBack: onScrolledBack, onContentHeight: { rowsHeight = $0; report() })
            } else if sheet.tab == .settings {
                PrintListView(state: prints, viewModel: printsViewModel, topInset: listTop, expanded: expanded, drag: drag, onPulledDown: onPulledDown, onScrolledBack: onScrolledBack, onContentHeight: { rowsHeight = $0; report() })
            } else {
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    if let section = sheet.sectionTitle {
                        Text(section.uppercased())
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(Theme.secondary)
                            .padding(.horizontal, 16)
                    }
                    if sheet.tab == .printer {
                        PrinterRowsView(state: printers, viewModel: printersViewModel)
                    } else {
                        VStack(spacing: 0) {
                            ForEach(Array(sheet.rows.enumerated()), id: \.element.id) { index, row in
                                SheetRowView(row: row, first: index == 0, last: index == sheet.rows.count - 1)
                            }
                        }
                    }
                }
                .padding(.horizontal, 16)
                .onGeometryChange(for: CGFloat.self, of: { $0.size.height }) { rowsHeight = $0; report() }
            }
            .contentMargins(.top, panel == nil ? listTop : -(Self.printerBandExtra - 32), for: .scrollContent)
            .contentMargins(.bottom, printers.empty != nil ? 16 : 24, for: .scrollContent)
            // A classic sheet's bottom corners are rounded (38); the scroll view would draw square rows over them.
            .sheetBottomClip(panel)
            .sheetScrolling(expanded: expanded, drag: drag, onPulledDown: onPulledDown, onScrolledBack: onScrolledBack)
            }
        }
    }

    private func report() {
        if titleHeight > 0 && rowsHeight > 0 { onHeight(titleHeight + rowsHeight) }
    }
}

private struct SheetRowView: View {
    let row: SheetRow
    let first: Bool
    let last: Bool

    var body: some View {
        let shape = UnevenRoundedRectangle(
            topLeadingRadius: first ? 16 : 0,
            bottomLeadingRadius: last ? 16 : 0,
            bottomTrailingRadius: last ? 16 : 0,
            topTrailingRadius: first ? 16 : 0
        )
        HStack(spacing: 12) {
            switch row.icon {
            case .printer:
                RoundedRectangle(cornerRadius: 10)
                    .fill(row.selected ? Theme.accentFill : Theme.fill)
                    .frame(width: 36, height: 36)
                    .overlay(
                        Image(systemName: row.selected ? "checkmark" : "printer")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(row.selected ? Theme.onAccent : Theme.text)
                    )
            case .color:
                // Selected: accent ring with a gap to the swatch.
                Circle()
                    .fill(Color(argb: row.color?.int64Value ?? 0xFF888888))
                    .overlay(Circle().strokeBorder(Theme.hairlineStrong, lineWidth: 1))
                    .padding(row.selected ? 5 : 1)
                    .overlay {
                        if row.selected {
                            Circle().strokeBorder(Theme.accent, lineWidth: 2)
                            Image(systemName: "checkmark").font(.system(size: 13, weight: .bold)).foregroundStyle(.black.opacity(0.75))
                        }
                    }
                    .frame(width: 36, height: 36)
            default:
                EmptyView()
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(row.title)
                    .font(.system(size: 17, weight: row.icon == .none ? .regular : .semibold))
                    .foregroundStyle(Theme.text)
                if let subtitle = row.subtitle {
                    Text(subtitle).font(.system(size: 14)).foregroundStyle(Theme.secondary)
                }
            }
            Spacer(minLength: 8)
            if let value = row.value {
                Text(value).font(.system(size: 16)).foregroundStyle(Theme.secondary)
            }
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 60)
        .background(row.selected ? Theme.rowSelected : .clear, in: shape)
        .background(Theme.row, in: shape)
        .overlay(alignment: .bottom) {
            if !last { Theme.separator.frame(height: 0.5) }
        }
    }
}

extension View {
    /// Sheet scrolling shared by the Printer, Filament and Settings lists (slice-loop AC18b): at the half detent the list does not scroll and a drag
    /// on it moves the sheet (up = expand); expanded, it scrolls, and a pull down at its top collapses the sheet.
    func sheetScrolling<G: Gesture>(expanded: Bool, drag: G, onPulledDown: @escaping () -> Void, onScrolledBack: @escaping () -> Void) -> some View {
        self
            .scrollDisabled(!expanded)
            .gesture(drag, isEnabled: !expanded)
            .onScrollGeometryChange(for: CGFloat.self, of: { $0.contentOffset.y + $0.contentInsets.top }) { _, offset in
                if expanded && offset < -70 {
                    onPulledDown()
                } else if offset >= 0 {
                    onScrolledBack()
                }
            }
    }
}

extension View {
    /// Frosted band behind a sheet title: reaches up to the top of the sheet (over the grabber zone, rounded like the sheet) and
    /// fades out below the title.
    /// [opaque]: the editor's full-screen panel (chip-navigation AC5), the band is the panel's own background, so rows fade out under the title.
    func sheetTitleBand(opaque: Bool = false, shown: Bool = true) -> some View {
        background {
            if shown {
                Group {
                    if opaque {
                        Rectangle().fill(Theme.page)
                    } else {
                        UnevenRoundedRectangle(topLeadingRadius: 38, topTrailingRadius: 38).fill(.ultraThinMaterial).opacity(0.8)
                    }
                }
                .mask {
                    LinearGradient(stops: [.init(color: .black, location: 0), .init(color: .black, location: 0.75), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom)
                }
                .padding(.top, -24).padding(.bottom, -14)
                .allowsHitTesting(false)
            }
        }
    }

    /// The sidebar's scrolled content, faded out under the back row and the title ([height] from the top; 0 = none) by a mask on the
    /// content itself: a band there would have to match the sidebar's glass, which changes when the window is not the active one.
    /// Nothing shows above 6 pt over the title bar's lower end (the Objects subtitle stays clear); the fade ends [below] it.
    func fadedUnderTitle(height: CGFloat, below: CGFloat = 8) -> some View {
        mask {
            VStack(spacing: 0) {
                if height > 0 {
                    Color.clear.frame(height: max(0, height - 6))
                    LinearGradient(colors: [.clear, .black], startPoint: .top, endPoint: .bottom).frame(height: 6 + below)
                }
                Color.black
            }
        }
    }
}
