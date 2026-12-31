import SwiftUI
import Shared

/// Filament add flow (filaments.md AC2, AC4): one step, the shared catalog list (library filaments compatible with the printer by vendor,
/// top "Custom" row, Custom section last) in a `NavigationStack` with Cancel, bottom `.searchable` and the vendor chip bar. Presented in its
/// own `fullScreenCover` (FilamentsHostView). Mirror: composeApp/.../ui/filaments/FilamentAddScreen.kt, same look as PrinterAddView step 1.
struct FilamentAddView: View {
    let add: CatalogAddState
    let viewModel: FilamentsViewModel

    /// Ended before a pick or Cancel closes the cover (AddSearchGate).
    @State private var searchActive = false
    private var searchGate: AddSearchGate { AddSearchGate(isActive: $searchActive) }

    var body: some View {
        NavigationStack {
            CatalogAddListView(add: add, actions: CatalogAddActions(
                onSearch: { viewModel.onSearchChanged(query: $0) },
                onVendor: { viewModel.onVendorPicked(vendorId: $0) },
                onScrolled: { viewModel.onAddScrolled() },
                onRowsInView: { viewModel.onRowsInView(rowIds: $0) },
                onCustom: { viewModel.onCustomClicked() },
                onRowPicked: { id in searchGate.run { viewModel.onAddRowPicked(rowId: id) } },
                onCustomPickerDismissed: { viewModel.onCustomPickerDismissed() }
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
final class FilamentAddSnapshot { var last: CatalogAddState? }
