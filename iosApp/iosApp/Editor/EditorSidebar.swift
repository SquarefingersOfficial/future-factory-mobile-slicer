import SwiftUI
import Shared

/// Sidebar of the split view (tablet-layout AC6 to AC12, Expanded only): back row + hide button, tab content or Models list,
/// Print in the preview, and the setup chips. Stateless: renders EditorState, forwards intents.
/// Mirror: composeApp/.../ui/editor/EditorSidebar.kt
struct EditorSidebar: View {
    let state: EditorState
    let sidebar: SidebarState
    let vm: EditorViewModel
    let printers: PrintersState
    let filaments: FilamentsState
    let prints: PrintsState
    let width: CGFloat

    /// Height of the back row, which floats over the content: each section keeps its title below it and draws its band up to the top.
    @State private var backRowHeight: CGFloat = 52
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ZStack(alignment: .top) {
            ZStack(alignment: .top) {
            Group {
                if let objects = sidebar.objects {
                    SidebarObjectsView(objects: objects, add: state.addButton, vm: vm, headerTop: backRowHeight)
                        .transition(.opacity)
                } else if let preview = state.preview {
                    PreviewStatsView(title: sidebar.previewTitle, headerTop: backRowHeight, preview: preview, onSliceAgain: { vm.onSliceAgainClicked() }, supportChoice: state.enableSupportChoice, vm: vm, onWarning: { vm.onResultWarningClicked(id: $0) }, onAllPlates: { vm.onPlatesOverviewClicked() })
                        .transition(.opacity)
                } else {
                    Color.clear
                }
            }
            // Edit -> preview cross-fades (updates within one phase render in place).
            .animation(.easeInOut(duration: 0.28), value: contentKind)
            .accessibilityHidden(state.sheet != nil)

            // Chip navigation AC19: a chip's content is a panel that rises from the chips over what was there.
            if let sheet = state.sheet {
                ZStack {
                    chipPanel(sheet)
                        .geometryGroup() // else the filament slots' glass jumps ahead to its final place
                        .id(sheet.tab)
                        // Another chip: the panel stays where it is, the new content fades in over the old.
                        .transition(reduceMotion ? .opacity : .asymmetric(insertion: .opacity, removal: .stay))
                }
                .transition(reduceMotion ? .opacity : .move(edge: .bottom))
                .zIndex(1)
            }
            }
            .animation(reduceMotion ? .easeInOut(duration: 0.2) : .spring(response: 0.42, dampingFraction: 0.9), value: state.sheet?.tab.name)
            .frame(maxHeight: .infinity)
            // Rows scrolled under the title band reach the sidebar's top edge: keep them inside its rounded corners.
            .clipShape(UnevenRoundedRectangle(topLeadingRadius: 38, topTrailingRadius: 38, style: .continuous))

            backRow
                .onGeometryChange(for: CGFloat.self, of: { $0.size.height }) { backRowHeight = $0 }
                .accessibilitySortPriority(1)
            }

            VStack(spacing: 0) {
            // tablet-layout AC24: Print / Export stay with the stats; the Slice button is in the canvas' corner (AC22).
            if let preview = state.preview {
                SidebarPrintButton(preview: preview, onPrint: { vm.onPrintClicked() })
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
            }

            // Chip navigation AC11: the setup chips, 12 from the sidebar's sides and bottom.
            if let bar = state.navBar {
                EditorNavBar(bar: bar, layout: state.layout, inSidebar: true, onTap: { vm.onTabClicked(tab: $0) })
                    .padding(.top, 4)
                    .padding(.bottom, 12)
            }
            }
            // The panel reaches down behind the chips.
            .background {
                UnevenRoundedRectangle(bottomLeadingRadius: 38, bottomTrailingRadius: 38, style: .continuous)
                    .fill(Theme.sidebarPanel)
                    .opacity(state.sheet != nil ? 1 : 0)
                    .animation(.easeOut(duration: 0.2), value: state.sheet != nil)
            }
        }
        .frame(width: width)
        .cardGlass(RoundedRectangle(cornerRadius: 38, style: .continuous)) // as the object sheet and the card around the chips
        .shadow(color: .black.opacity(0.12), radius: 20, y: 8)
    }

    private func chipPanel(_ sheet: SheetState) -> some View {
        ChipContent(sheet: sheet, printers: printers, filaments: filaments, prints: prints, vm: vm, headerTop: backRowHeight + 10)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background {
            UnevenRoundedRectangle(topLeadingRadius: 26, topTrailingRadius: 26, style: .continuous)
                .fill(Theme.sidebarPanel)
                .shadow(color: .black.opacity(0.10), radius: 8, y: -2)
                .padding(.top, backRowHeight + 4)
        }
    }

    private var backRow: some View {
        HStack {
            Button { vm.onBackClicked() } label: {
                HStack(spacing: 4) {
                    Image(systemName: "chevron.left").font(.system(size: 16, weight: .semibold))
                    Text(sidebar.backLabel).font(.system(size: 17, weight: .medium)).lineLimit(1)
                }
                .foregroundStyle(Theme.accent)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Spacer()
            Button { vm.onSidebarToggleClicked() } label: {
                Image(systemName: "sidebar.left")
                    .font(.system(size: 16, weight: .medium))
                    .frame(width: 36, height: 36)
                    .background(Theme.fill, in: Circle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel(sidebar.toggleAccessibilityLabel)
        }
        .padding(.horizontal, 18)
        .padding(.top, 8)
        .contentShape(Rectangle()) // no taps through to rows hidden under the band
    }

    /// Animation keys only.
    private var contentKind: String {
        sidebar.objects != nil ? "models" : (state.preview != nil ? "preview" : "none")
    }

}

enum WindowLayoutConstants {
    static let sidebarInset = CGFloat(WindowLayout.companion.SIDEBAR_INSET)
}

private struct SidebarPrintButton: View {
    let preview: PreviewState
    let onPrint: () -> Void

    var body: some View {
        Button(action: onPrint) {
            Label(preview.printLabel, systemImage: "square.and.arrow.up")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(Theme.onAccent)
                .padding(.horizontal, 26)
                .frame(maxWidth: .infinity)
                .frame(height: 52)
                .background(Theme.accentFill.opacity(preview.printEnabled ? 1 : 0.4), in: .capsule)
                .accentGlow(preview.printEnabled)
        }
        .disabled(!preview.printEnabled)
    }
}

/// Title in the tab-title style, placed like those of the Printer / Filaments / Process tabs (Preview).
private struct SidebarSectionTitle: View {
    let text: String
    let headerTop: CGFloat

    var body: some View {
        Text(text)
            .font(Theme.title(26))
            .foregroundStyle(Theme.text)
            .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
            .padding(.horizontal, 20)
            .padding(.top, 6)
            .padding(.bottom, 6)
            .padding(.top, headerTop)
    }
}

/// Slicing progress card (title, stage, Cancel, bar); glass on the canvas (phone), tinted inside the sidebar so it stands apart from the list.
struct ProgressCardView: View {
    let progress: ProgressState
    let onCancel: () -> Void
    let glass: Bool

    var body: some View {
        let card = VStack(alignment: .leading, spacing: 10) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(progress.title).font(.system(size: 16, weight: .semibold))
                    Text(progress.stage).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1)
                }
                Spacer()
                Button { onCancel() } label: {
                    Text(progress.cancelLabel)
                        .font(.system(size: 15, weight: .semibold))
                        .padding(.horizontal, 14)
                        .frame(minHeight: 44)
                        .background(glass ? Theme.fill : Theme.row, in: .capsule)
                }
            }
            SliceProgressBar(fraction: progress.fraction?.doubleValue)
            if !progress.rows.isEmpty { SliceAllRowsView(rows: progress.rows) }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        if glass {
            card.lightGlass(RoundedRectangle(cornerRadius: 28, style: .continuous), steady: true)
        } else {
            card.background(Theme.accent.opacity(0.1), in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        }
    }
}

/// Stale banner (printers AC24) with its Slice again action.
struct StaleBannerView: View {
    let stale: StaleState
    let onSliceAgain: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Text(stale.message).font(.system(size: 13)).foregroundStyle(Theme.warningInk(0x8A5A00))
            Spacer(minLength: 4)
            Button { onSliceAgain() } label: {
                Text(stale.actionLabel).font(.system(size: 14, weight: .bold)).foregroundStyle(Theme.warningInk(0x8A5A00))
                    .padding(.horizontal, 10).frame(minHeight: 36)
            }
        }
        .padding(.leading, 14).padding(.trailing, 4).padding(.vertical, 4)
        .background(Theme.warningFill(0xFFF0C2), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

/// AC14: stale banner above the two stats tiles (print time, filament).
private struct PreviewStatsView: View {
    let title: String?
    let headerTop: CGFloat
    let preview: PreviewState
    let onSliceAgain: () -> Void
    let supportChoice: EnableSupportChoiceState?
    let vm: EditorViewModel
    let onWarning: (String) -> Void
    let onAllPlates: () -> Void

    var body: some View {
        VStack(spacing: 0) {
        if let title { SidebarSectionTitle(text: title, headerTop: headerTop) }
        VStack(spacing: 12) {
            if let stale = preview.stale { StaleBannerView(stale: stale, onSliceAgain: onSliceAgain) }
            ForEach(preview.warnings, id: \.id) { warning in
                ResultWarningView(warning: warning, onClick: { onWarning(warning.id) }, supportChoice: supportChoice, vm: vm)
            }
            if !preview.loading {
                HStack(spacing: 12) {
                    tile(caption: preview.timeCaption, value: preview.time)
                    tile(caption: preview.materialCaption, value: preview.material)
                }
                .fixedSize(horizontal: false, vertical: true) // both tiles as tall as the taller one
            }
            if let link = preview.allPlatesLink {
                AllPlatesLinkView(text: link, action: onAllPlates).frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 4)
            }
            // Multi-color AC25: rows per slot, waste and changes.
            if let details = preview.details {
                HStack {
                    Text(details.title).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.text)
                    Spacer()
                    Text(details.changes).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                }
                .padding(.horizontal, 4)
                ScrollView { ResultRowsView(details: details) }
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 16)
        .padding(.top, 14) // where the title band ends
        .padding(.bottom, 8)
        }
    }

    private func tile(caption: String, value: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(caption).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1)
            Text(value).font(.system(size: 17, weight: .semibold)).lineLimit(2)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 14)
        .frame(maxWidth: .infinity, minHeight: 92, alignment: .topLeading)
        .background(Theme.row, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

/// Multi-color AC10: the object card in the sidebar (replaces the Models list): title + Select, rows, footer in select mode.
private struct SidebarObjectsView: View {
    let objects: ObjectListState
    let add: AddButtonState
    let vm: EditorViewModel
    let headerTop: CGFloat

    @State private var titleHeight: CGFloat = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ZStack(alignment: .top) {
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    if let empty = objects.emptyLabel {
                        Text(empty).font(.system(size: 15)).foregroundStyle(Theme.secondary).padding(.horizontal, 6)
                    }
                    if !objects.rows.isEmpty {
                        ObjectRowsView(state: objects, vm: vm, background: Theme.row)
                        Text(objects.note).font(.system(size: 13)).foregroundStyle(Theme.secondary).padding(.horizontal, 6)
                    }
                }
                .padding(.horizontal, 16).padding(.vertical, 8)
            }
            .contentMargins(.top, titleHeight, for: .scrollContent)
            .fadedUnderTitle(height: titleHeight)

            header
                .padding(.top, headerTop)
                .onGeometryChange(for: CGFloat.self, of: { $0.size.height }) { titleHeight = $0 }
            }
            if objects.footer != nil {
                ObjectsFooterView(state: objects, vm: vm).padding(.horizontal, 16).padding(.vertical, 8)
            } else {
                // Multi-plate AC32: Add model at the bottom of the card (select mode has its own footer).
                AddModelButton(add: add, vm: vm).padding(.horizontal, 16).padding(.vertical, 8)
            }
        }
    }

    /// The title sits where the other sections have theirs; the subtitle hangs below it.
    private var header: some View {
        HStack(alignment: .top) {
            VStack(alignment: .leading, spacing: 0) {
                Text(objects.title).font(Theme.title(26)).foregroundStyle(Theme.text).frame(minHeight: 44)
                Text(objects.subtitle).font(.system(size: 13)).foregroundStyle(Theme.secondary).lineLimit(1).padding(.top, -6)
            }
            Spacer(minLength: 8)
            Button(objects.selectLabel) { vm.onObjectSelectModeToggled() }.font(.system(size: 17, weight: .medium)).frame(minHeight: 44)
        }
        .padding(.horizontal, 20).padding(.top, 6).padding(.bottom, 6)
        .contentShape(Rectangle())
    }
}

private extension AnyTransition {
    /// Leaves the view in place until the animation has ended.
    static var stay: AnyTransition { .modifier(active: Stay(opacity: 0.99), identity: Stay(opacity: 1)) }
}

private struct Stay: ViewModifier {
    let opacity: Double

    func body(content: Content) -> some View { content.opacity(opacity) }
}
