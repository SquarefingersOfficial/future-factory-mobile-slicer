import SwiftUI
import Shared

/// Print profile add flow (print-settings.md AC4): one step, the shared catalog list (library print profiles compatible with the printer by layer height,
/// top "Custom" row, Custom section last) in a `NavigationStack` with Cancel, bottom `.searchable` and the layer height chip bar. Presented in its
/// own `fullScreenCover` (PrintsHostView). Mirror: composeApp/.../ui/prints/PrintAddScreen.kt, same look as PrinterAddView step 1.
struct PrintAddView: View {
    let add: CatalogAddState
    let viewModel: PrintsViewModel

    /// Ended before a pick or Cancel closes the cover (AddSearchGate).
    @State private var searchActive = false
    private var searchGate: AddSearchGate { AddSearchGate(isActive: $searchActive) }

    var body: some View {
        NavigationStack {
            CatalogAddListView(add: add, actions: CatalogAddActions(
                onSearch: { viewModel.onSearchChanged(query: $0) },
                onVendor: { viewModel.onLayerHeightPicked(groupId: $0) },
                onScrolled: { viewModel.onAddScrolled() },
                onRowsInView: { viewModel.onRowsInView(rowIds: $0) },
                onCustom: { viewModel.onCustomClicked() },
                onRowPicked: { id in searchGate.run { viewModel.onAddRowPicked(rowId: id) } }
            ))
            .background(Theme.page.ignoresSafeArea())
            .searchable(
                text: Binding(get: { add.query }, set: { viewModel.onSearchChanged(query: $0) }),
                isPresented: $searchActive,
                prompt: add.searchPlaceholder
            )
            .autocorrectionDisabled()
            .textInputAutocapitalization(.never)
            .navigationTitle(add.title)
            .navigationBarTitleDisplayMode(.large)
            .toolbarBackground(.hidden, for: .navigationBar)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button(add.cancelLabel) { searchGate.run { viewModel.onAddCancelled() } }
                }
            }
        }
        .tint(Theme.accent)
        .foregroundStyle(Theme.text)
    }
}

/// The last add flow state (nil in Kotlin while the cover is still dismissing).
final class PrintAddSnapshot { var last: CatalogAddState? }
