import SwiftUI
import Shared

/// Intents of the catalog list; both add flows wire them to their view model.
struct CatalogAddActions {
    let onSearch: (String) -> Void
    let onVendor: (String) -> Void
    let onScrolled: () -> Void
    let onRowsInView: ([String]) -> Void
    let onCustom: () -> Void
    let onRowPicked: (String) -> Void
    var onCustomPickerDismissed: () -> Void = {}
}

/// Ends the add flow's system search before an intent that can close the cover (row pick, Cancel). UIKit throws
/// (NSGenericException, keyboard layout guide "no common ancestor") when the cover is dismissed while its search controller is still
/// presented, so the intent waits for the search to finish dismissing. Kotlin ignores repeated picks meanwhile.
struct AddSearchGate {
    let isActive: Binding<Bool>

    func run(_ intent: @escaping () -> Void) {
        guard isActive.wrappedValue else { intent(); return }
        isActive.wrappedValue = false
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4, execute: intent)
    }
}

/// The catalog add list (printer add step 1, filament add flow): one scrolling list (top "Custom" row, one section per vendor, Custom section last) under a vendor jump-bar. Search is the caller's `.searchable`. Mirror: composeApp/.../ui/catalog/CatalogAddList.kt
struct CatalogAddListView: View {
    let add: CatalogAddState
    let actions: CatalogAddActions

    /// A standard `List` (`.insetGrouped`, one `Section` per vendor, rounded groups, system separators): the generic printer is its first
    /// section, then the vendor groups. The vendor chips are a jump bar in the top bar (`safeAreaInset`): the list scrolls underneath them.
    /// The selected chip follows the list (Kotlin decides from the ids of the rows that appeared / disappeared), a tap asks Kotlin for a jump
    /// (`scrollToRowId`), answered with `onAddScrolled()`.
    @State private var visible = Set<String>()

    var body: some View {
        ScrollViewReader { proxy in
            List {
                // Top anchor ("All" chip, scroll-to-top); a visible row only when the flow has a top Custom row.
                Section {
                    if add.showCustomRow {
                        genericRow
                            .onAppear { seen(CatalogAddKt.GENERIC_ROW_ID, true) }
                            .onDisappear { seen(CatalogAddKt.GENERIC_ROW_ID, false) }
                    } else {
                        Color.clear.frame(height: 0)
                            .listRowInsets(EdgeInsets()).listRowBackground(Color.clear).listRowSeparator(.hidden)
                            .onAppear { seen(CatalogAddKt.GENERIC_ROW_ID, true) }
                            .onDisappear { seen(CatalogAddKt.GENERIC_ROW_ID, false) }
                    }
                }
                .id(CatalogAddKt.GENERIC_ROW_ID)
                .listSectionSpacing(add.showCustomRow ? ListSectionSpacing.default : ListSectionSpacing.custom(0))
                if add.loading {
                    Section {
                        ForEach(0..<6, id: \.self) { _ in RoundedRectangle(cornerRadius: 8).fill(Theme.fill).frame(height: 36) }
                    }
                } else if let error = add.error {
                    Section { Text(error).foregroundStyle(Theme.secondary).multilineTextAlignment(.center).frame(maxWidth: .infinity) }
                } else if let none = add.noResults {
                    Section {
                        VStack(spacing: 8) {
                            Text(none).foregroundStyle(Theme.secondary)
                            Button(add.clearSearchLabel) { actions.onSearch("") }.foregroundStyle(Theme.accent).buttonStyle(.borderless)
                        }
                        .frame(maxWidth: .infinity)
                    }
                } else {
                    ForEach(add.groups, id: \.id) { group in
                        Section {
                            ForEach(group.models, id: \.id) { model in
                                Button { actions.onRowPicked(model.id) } label: {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(model.title).font(.system(size: 17)).foregroundStyle(Theme.text).lineLimit(1)
                                        if !model.subtitle.isEmpty {
                                            Text(model.subtitle).font(.system(size: 14)).foregroundStyle(Theme.secondary).lineLimit(1)
                                        }
                                    }
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                    .contentShape(Rectangle())
                                }
                                .buttonStyle(.plain)
                                .onAppear { seen(model.id, true) }
                                .onDisappear { seen(model.id, false) }
                            }
                        } header: {
                            Text(group.header)
                                .onAppear { seen(group.headerId, true) }
                                .onDisappear { seen(group.headerId, false) }
                        }
                        .id(group.headerId)
                    }
                }
            }
            .listStyle(.insetGrouped)
            .contentMargins(.top, add.showCustomRow ? 16 : 0, for: .scrollContent)
            .scrollContentBackground(.hidden)
            .onChange(of: add.scrollToRowId, initial: true) { _, target in
                guard let target else { return }
                withAnimation(.easeInOut(duration: 0.45)) { proxy.scrollTo(target, anchor: .top) }
                // The animation is not awaitable: acknowledge once it is over (reports are ignored until then).
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { actions.onScrolled() }
            }
        }
        .scrollEdgeEffectStyle(.soft, for: .top)
        .sheet(isPresented: Binding(get: { add.customPicker != nil }, set: { if !$0 { actions.onCustomPickerDismissed() } })) {
            if let picker = add.customPicker {
                CustomPickerSheet(picker: picker, onPick: actions.onRowPicked)
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
            }
        }
        .safeAreaInset(edge: .top, spacing: 0) {
            if !add.vendorChips.isEmpty {
                ChipBar(chips: add.vendorChips, onPick: { actions.onVendor($0) })
            }
        }
    }

    private func seen(_ id: String, _ appeared: Bool) {
        if appeared { visible.insert(id) } else { visible.remove(id) }
        actions.onRowsInView(Array(visible))
    }

    private var genericRow: some View {
        Button { actions.onCustom() } label: {
            HStack(spacing: 12) {
                RoundedRectangle(cornerRadius: 10).fill(Theme.accentFill).frame(width: 36, height: 36)
                    .overlay(Image(systemName: "plus").font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.onAccent))
                VStack(alignment: .leading, spacing: 2) {
                    Text(add.customTitle).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.text)
                    Text(add.customSubtitle).font(.system(size: 14)).foregroundStyle(Theme.secondary)
                }
                Spacer()
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// The Custom sheet (top "Custom" row with several options): a standard insetGrouped list of the options; a tap answers with the normal
/// row-pick intent. Mirror: composeApp/.../ui/catalog/CatalogAddList.kt `CustomPickerSheet`.
private struct CustomPickerSheet: View {
    let picker: CustomPickerState
    let onPick: (String) -> Void

    var body: some View {
        VStack(spacing: 0) {
            Text(picker.title).font(Theme.title(24)).foregroundStyle(Theme.text)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, 24).padding(.top, 28).padding(.bottom, 8)
            List {
                ForEach(picker.rows, id: \.id) { row in
                    Button { onPick(row.id) } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(row.title).font(.system(size: 17)).foregroundStyle(Theme.text).lineLimit(1)
                            if !row.subtitle.isEmpty {
                                Text(row.subtitle).font(.system(size: 14)).foregroundStyle(Theme.secondary).lineLimit(1)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .listStyle(.insetGrouped)
            .scrollContentBackground(.hidden)
        }
        .tabletBarWidth()
        .frame(maxWidth: .infinity)
        .background(Theme.page)
    }
}

/// Vendor jump bar: the selected chip crossfades its colour and the row scrolls (animated) to keep it centred.
struct ChipBar: View {
    let chips: [AddChip]
    let onPick: (String) -> Void

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(chips, id: \.id) { chip in
                        Button { onPick(chip.id) } label: {
                            Text(chip.label).font(.system(size: 14, weight: .medium))
                                .foregroundStyle(chip.selected ? Theme.onAccent : Theme.text)
                                .padding(.horizontal, 14).frame(height: 34)
                                .background(chip.selected ? Theme.accentFill : Theme.row, in: Capsule())
                        }
                        .id(chip.id)
                    }
                }
                .padding(.horizontal, 16)
                .animation(.easeInOut(duration: 0.25), value: chips.first(where: { $0.selected })?.id)
            }
            .padding(.vertical, 6)
            // Stands in for the system top-bar glass (safeAreaBar washed the large title out at rest): material that fades out
            // below the chips, so rows scroll underneath nav bar and chips alike and the glass is invisible at rest.
            .background {
                Rectangle().fill(.regularMaterial)
                    .mask(LinearGradient(stops: [.init(color: .clear, location: 0), .init(color: .black, location: 0.3), .init(color: .black, location: 0.8), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom))
                    .padding(.top, -24).padding(.bottom, -14)
                    .allowsHitTesting(false)
            }
            .onChange(of: chips.first(where: { $0.selected })?.id) { _, id in
                guard let id else { return }
                withAnimation(.easeInOut(duration: 0.3)) { proxy.scrollTo(id, anchor: .center) }
            }
        }
    }
}

