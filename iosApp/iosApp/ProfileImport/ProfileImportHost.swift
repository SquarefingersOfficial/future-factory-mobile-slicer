import SwiftUI
import UniformTypeIdentifiers
import Shared

/// App-level host of the profile import flow: the system file picker and the import screens in a full-screen cover (a page-sized sheet at
/// regular width, like the add flows). Only Kotlin closes it. Mirror: composeApp/.../ui/profileimport/ProfileImportScreen.kt
private struct ProfileImportHost: ViewModifier {
    @ObservedObject var model: StateObserver<ProfileImportViewModel, ProfileImportState>
    /// The last state stays on screen while the cover slides away (Kotlin state is already closed then).
    @State private var last: ProfileImportState?

    private var state: ProfileImportState { model.state }

    func body(content: Content) -> some View {
        content
            // The picker is presented by the root while no import screen is up, otherwise by the screen on top (one presenter at a time).
            .modifier(ImportFilePicker(model: model, active: state.filePicker && !state.visible))
            .addFlowCover(isPresented: state.visible) {
                if let shown = state.visible ? state : last {
                    ProfileImportScreen(state: shown, viewModel: model.viewModel)
                        .modifier(ImportFilePicker(model: model, active: state.filePicker && state.visible))
                        .onAppear { last = shown }
                }
            }
            .onChange(of: state.visible) { _, visible in if visible { last = state } }
    }
}

private struct ImportFilePicker: ViewModifier {
    let model: StateObserver<ProfileImportViewModel, ProfileImportState>
    let active: Bool

    func body(content: Content) -> some View {
        content.fileImporter(
            isPresented: Binding(get: { active }, set: { _ in }),
            allowedContentTypes: [.item],
            allowsMultipleSelection: true,
            onCompletion: { result in
                if case .success(let urls) = result, !urls.isEmpty {
                    model.viewModel.onFilesPicked(sources: urls.map { $0.absoluteString }, names: urls.map { $0.lastPathComponent })
                } else {
                    if case .failure(let error) = result {
                        NapierProxy.shared.w(tag: "FilePicker", message: "File picker failed: \(error.localizedDescription)")
                    }
                    model.viewModel.onFilePickCancelled()
                }
            },
            onCancellation: { model.viewModel.onFilePickCancelled() }
        )
    }
}

extension View {
    func profileImportHost(_ model: StateObserver<ProfileImportViewModel, ProfileImportState>) -> some View {
        modifier(ProfileImportHost(model: model))
    }
}

/// The "+" of the Printers / Filaments / Print settings lists (AC10): a menu, the list's add action first, then the import.
struct AddMenuButton: View {
    let menu: AddMenuState
    let description: String
    let onAdd: () -> Void
    let onImport: () -> Void
    /// The editor's top bar style (chip-navigation AC6): a glass circle like the other top bar buttons.
    var inTopBar = false

    var body: some View {
        Menu {
            menuItem(menu.addLabel, badge: menu.addBadge, action: onAdd)
            menuItem(menu.importLabel, badge: menu.importBadge, action: onImport)
        } label: {
            if inTopBar {
                Image(systemName: "plus").font(.system(size: 18, weight: .medium)).foregroundStyle(Theme.text)
                    .frame(width: 44, height: 44).lightGlass(Circle(), interactive: true, steady: true)
            } else {
                Image(systemName: "plus").font(.system(size: 17, weight: .medium)).foregroundStyle(Theme.text)
                    .frame(width: 44, height: 44).background(Theme.fill, in: Circle())
            }
        }
        // iOS 26 draws its own glass circle behind a Menu label; keep the plain look of the other sheet buttons.
        .menuStyle(.button)
        .buttonStyle(.plain)
        .accessibilityLabel(description)
    }

    /// A native menu item can't hold a custom view: the Pro badge (AC5) is rendered to an image and used as the item's icon.
    @ViewBuilder private func menuItem(_ title: String, badge: String?, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            if let badge {
                Label { Text(title) } icon: { Image(uiImage: ProBadge.menuImage(label: badge)) }
            } else {
                Text(title)
            }
        }
    }
}
