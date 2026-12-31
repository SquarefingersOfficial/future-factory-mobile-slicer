import SwiftUI
import Shared

/// "Printer G-code has an error" (printers AC26): the engine message, "Edit <field>" (opens that G-code field of the printer) and Close.
/// Mirror: composeApp/.../ui/editor/GcodeErrorSheet.kt
struct GcodeErrorSheet: View {
    let state: GcodeErrorState
    let onEdit: () -> Void
    let onClose: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(state.title).font(Theme.title(24)).foregroundStyle(Theme.text)
            Text(state.message)
                .font(.system(size: 13, design: .monospaced))
                .foregroundStyle(Theme.text)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(12)
                .background(Theme.fill, in: RoundedRectangle(cornerRadius: 12))
            Spacer(minLength: 0)
            Button { onEdit() } label: {
                Text(state.editLabel).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent)
                    .frame(maxWidth: .infinity).frame(height: 52).background(Theme.accentFill, in: .capsule).accentGlow()
            }
            Button { onClose() } label: {
                Text(state.closeLabel).font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.accent)
                    .frame(maxWidth: .infinity).frame(height: 44)
            }
        }
        .padding(.horizontal, 24).padding(.top, 28).padding(.bottom, 12)
        .background(Theme.page)
    }
}
