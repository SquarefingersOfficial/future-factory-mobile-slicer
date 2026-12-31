import SwiftUI
import Shared

/// Add flow (printers.md AC7 to AC11) on a real `NavigationStack` like the settings editor: step 1 (search + vendor chips + grouped list
/// + generic row) is the root, nozzle and plate are pushed pages. The path mirrors Kotlin's step; a pop (back button or swipe) calls
/// `onAddBack()`, and when Kotlin refuses the stack is rebuilt. Cancel is a leading toolbar button, the step label the subtitle.
/// Presented in its own `fullScreenCover` (PrintersHostView): a NavigationStack nested in the Projects stack resets the outer path.
/// Mirror: composeApp/.../ui/printers/PrinterAddScreen.kt
struct PrinterAddView: View {
    let add: PrinterAddState
    let viewModel: PrintersViewModel
    /// Bumped when Kotlin refuses a pop, so the stack is rebuilt on the current step.
    @State private var stackEpoch = 0
    /// Step 1 keeps its own title and step label while a pushed page shows those of the current step (a pop flips Kotlin's step first;
    /// reading the live values made the subtitle pop in late and shifted the layout).
    @State private var choose = ChooseSnapshot()
    /// Last state of each pushed page: a page keeps its own content while Kotlin's step moves on (otherwise the leaving nozzle page
    /// empties and re-titles itself in the middle of the push to the plate page, and a pop empties the leaving page).
    @State private var pages = PageSnapshots()
    /// System search of step 1; ended before a pick pushes the next step or Cancel closes the cover (AddSearchGate), so no later
    /// step closes the cover while the search controller is still presented.
    @State private var searchActive = false
    private var searchGate: AddSearchGate { AddSearchGate(isActive: $searchActive) }

    private static let nozzleStep = 1
    private static let plateStep = 2

    /// Path = the pushed steps (nozzle, plate); step 1 is the root.
    private var path: Binding<[Int]> {
        Binding(
            get: {
                switch add.step {
                case .choose: return []
                case .nozzle: return [Self.nozzleStep]
                default: return add.nozzles.count > 1 ? [Self.nozzleStep, Self.plateStep] : [Self.plateStep]
                }
            },
            set: { next in
                let popped = path.wrappedValue.count - next.count
                guard popped > 0 else { return }
                for _ in 0..<popped { viewModel.onAddBack() }
                DispatchQueue.main.async {
                    if Int((viewModel.state.value as? PrintersState)?.add?.step.ordinal ?? -1) > 0, next.count < path.wrappedValue.count { stackEpoch += 1 }
                }
            }
        )
    }

    var body: some View {
        let _ = choose.update(add)
        let _ = pages.update(add)
        NavigationStack(path: path) {
            CatalogAddListView(add: add.catalog(), actions: CatalogAddActions(
                onSearch: { viewModel.onSearchChanged(query: $0) },
                onVendor: { viewModel.onVendorPicked(vendorId: $0) },
                onScrolled: { viewModel.onAddScrolled() },
                onRowsInView: { viewModel.onRowsInView(rowIds: $0) },
                onCustom: { viewModel.onCustomClicked() },
                onRowPicked: { id in searchGate.run { viewModel.onModelPicked(modelId: id) } },
                onCustomPickerDismissed: { viewModel.onCustomPickerDismissed() }
            ))
                .background(Theme.page.ignoresSafeArea())
                // System search: on iPhone (iOS 26) it sits at the bottom. Edits the Kotlin query directly (no local copy).
                .searchable(
                    text: Binding(get: { add.query }, set: { viewModel.onSearchChanged(query: $0) }),
                    isPresented: $searchActive,
                    prompt: add.searchPlaceholder
                )
                .autocorrectionDisabled()
                .textInputAutocapitalization(.never)
                .navigationTitle(choose.title)
                .navigationSubtitle(choose.label)
                .navigationBarTitleDisplayMode(.large)
                // The chip bar's material also fills the whole nav bar region (one continuous background, no seam).
                .toolbarBackground(.hidden, for: .navigationBar)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) {
                        Button(add.cancelLabel) { searchGate.run { viewModel.onAddCancelled() } }
                    }
                }
                .navigationDestination(for: Int.self) { step in stepPage(step) }
        }
        .id(stackEpoch)
        .tint(Theme.accent)
        .foregroundStyle(Theme.text)
    }

    private func stepPage(_ step: Int) -> some View {
        let add = pages.state(for: step, fallback: self.add)
        return Group {
            if step == Self.nozzleStep {
                OptionsListView(
                    options: add.nozzles.map { OptionRow(id: $0.id, label: $0.label, hint: $0.detail ?? "", selected: $0.selected) },
                    onPick: { viewModel.onNozzlePicked(optionId: $0) }
                )
            } else {
                OptionsListView(
                    options: add.plates.map { OptionRow(id: $0.id, label: $0.label, hint: $0.hint ?? "", selected: $0.selected) },
                    onPick: { viewModel.onPlatePicked(optionId: $0) }
                )
            }
        }
        .background(Theme.page.ignoresSafeArea())
        .navigationTitle(add.title)
        .navigationSubtitle(add.stepLabel)
        .navigationBarTitleDisplayMode(.large)
        .navigationBarBackButtonHidden(!add.backVisible)
        .toolbar {
            if !add.backVisible {
                ToolbarItem(placement: .topBarLeading) {
                    Button(add.cancelLabel) { viewModel.onAddCancelled() }
                }
            }
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if let button = add.primaryButton {
                Button { viewModel.onAddNext() } label: {
                    Text(button.label).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent)
                        .frame(maxWidth: .infinity).frame(height: 52)
                        .background(Theme.accentFill.opacity(button.enabled && !add.creating ? 1 : 0.4), in: .capsule).accentGlow(button.enabled && !add.creating)
                }
                .disabled(!button.enabled || add.creating)
                .padding(.horizontal, 16).padding(.vertical, 12)
            }
        }
    }
}

/// The last state seen while a pushed step was current, per step id (nozzle, plate).
final class PageSnapshots {
    private var states: [Int: PrinterAddState] = [:]

    func update(_ add: PrinterAddState) {
        switch add.step {
        case .nozzle: states[1] = add
        case .plate: states[2] = add
        default: break
        }
    }

    func state(for step: Int, fallback: PrinterAddState) -> PrinterAddState { states[step] ?? fallback }
}

/// Title and step label of step 1, frozen while another step shows.
final class ChooseSnapshot {
    private(set) var title = ""
    private(set) var label = ""

    func update(_ add: PrinterAddState) {
        if add.step == .choose || title.isEmpty { title = add.title; label = add.stepLabel }
    }
}

private struct OptionRow {
    let id: String
    let label: String
    let hint: String
    let selected: Bool
}

private struct OptionsListView: View {
    let options: [OptionRow]
    let onPick: (String) -> Void

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                ForEach(Array(options.enumerated()), id: \.element.id) { index, option in
                    let shape = UnevenRoundedRectangle(
                        topLeadingRadius: index == 0 ? 16 : 0,
                        bottomLeadingRadius: index == options.count - 1 ? 16 : 0,
                        bottomTrailingRadius: index == options.count - 1 ? 16 : 0,
                        topTrailingRadius: index == 0 ? 16 : 0
                    )
                    Button { onPick(option.id) } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(option.label).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.text)
                                if !option.hint.isEmpty { Text(option.hint).font(.system(size: 14)).foregroundStyle(Theme.secondary) }
                            }
                            Spacer()
                            Image(systemName: option.selected ? "checkmark.circle.fill" : "circle")
                                .font(.system(size: 22)).foregroundStyle(option.selected ? Theme.accent : Theme.secondary.opacity(0.5))
                        }
                        .padding(.horizontal, 16).frame(minHeight: 60)
                        .background(Theme.row, in: shape)
                        .overlay(alignment: .bottom) { if index < options.count - 1 { Theme.separator.frame(height: 0.5) } }
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 16)
        }
    }
}
