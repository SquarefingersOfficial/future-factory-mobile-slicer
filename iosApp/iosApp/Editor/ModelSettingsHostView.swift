import SwiftUI
import Shared

/// Model settings (arrange-objects AC24): the settings editor over the per-object print rows, full screen like the other editors.
/// Own presentation context (a cover attached to an empty view), see PrintersHostView.
/// Mirror: the modelSettings host in composeApp/.../ui/editor/EditorScreen.kt
struct ModelSettingsHostView: View {
    let editor: SettingsEditor?

    var body: some View {
        Color.clear
            .allowsHitTesting(false)
            .fullScreenCover(
                item: Binding(get: { editor.map { SettingsEditorItem(editor: $0) } }, set: { _ in })
            ) { item in
                SettingsEditorHost(editor: item.editor)
                    .presentationBackground(.clear)
            }
    }
}
