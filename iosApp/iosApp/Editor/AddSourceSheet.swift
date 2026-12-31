import SwiftUI
import Shared

/// Explanation sheet of an add source (spec add-model AC3 to AC6). Floating sheet over the tab bar.
/// Main button → onContinue; Not now, swipe down and tap outside → onDismiss.
/// Mirror: composeApp/.../ui/editor/AddModel.kt. Stateless.
struct AddSourceSheet: View {
    let state: AddSourceSheetState?
    let onToggleDontShow: () -> Void
    let onContinue: () -> Void
    let onDismiss: () -> Void

    @State private var dragOffset: CGFloat = 0

    var body: some View {
        ZStack(alignment: .bottom) {
            if state != nil {
                Color.black.opacity(0.3)
                    .ignoresSafeArea()
                    .contentShape(Rectangle())
                    .onTapGesture(perform: onDismiss)
                    .transition(.opacity)
            }
            if let state {
                content(state)
                    .offset(y: dragOffset)
                    .gesture(
                        DragGesture()
                            .onChanged { dragOffset = max(0, $0.translation.height) }
                            .onEnded { value in
                                if value.translation.height > 120 || value.predictedEndTranslation.height > 300 {
                                    onDismiss()
                                } else {
                                    withAnimation(.spring(duration: 0.3)) { dragOffset = 0 }
                                }
                            }
                    )
                    .transition(.move(edge: .bottom))
                    .onAppear { dragOffset = 0 }
            }
        }
        .ignoresSafeArea(edges: .bottom)
        .animation(.spring(duration: 0.32, bounce: 0.1), value: state != nil)
    }

    private func content(_ state: AddSourceSheetState) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            Capsule()
                .fill(Theme.control)
                .frame(width: 36, height: 5)
                .frame(maxWidth: .infinity, minHeight: 20)
            HStack(spacing: 14) {
                Image(systemName: state.source.symbol)
                    .font(.system(size: 22, weight: .medium))
                    .foregroundStyle(Theme.accent)
                    .frame(width: 48, height: 48)
                    .background(Theme.accent.opacity(0.12), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                Text(state.title).font(.system(size: 22, weight: .bold))
            }
            .accessibilityElement(children: .combine)
            Text(state.message)
                .font(.system(size: 15))
                .foregroundStyle(Theme.secondary)
                .fixedSize(horizontal: false, vertical: true)
            VStack(spacing: 0) {
                ForEach(Array(state.steps.enumerated()), id: \.offset) { index, step in
                    if index > 0 { Divider().padding(.leading, 58) }
                    HStack(alignment: .top, spacing: 14) {
                        Text(step.number)
                            .font(.system(size: 14, weight: .bold))
                            .foregroundStyle(Theme.accent)
                            .frame(width: 28, height: 28)
                            .background(Theme.accent.opacity(0.12), in: Circle())
                        VStack(alignment: .leading, spacing: 2) {
                            Text(step.title).font(.system(size: 15, weight: .medium))
                            Text(step.detail)
                                .font(.system(size: 13))
                                .foregroundStyle(Theme.secondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 14)
                }
            }
            .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            Button(action: onToggleDontShow) {
                HStack(spacing: 12) {
                    Image(systemName: state.dontShowChecked ? "checkmark.circle.fill" : "circle")
                        .font(.system(size: 22))
                        .foregroundStyle(state.dontShowChecked ? Theme.accent : Theme.control)
                    Text(state.dontShowLabel).font(.system(size: 15)).foregroundStyle(Theme.text)
                    Spacer(minLength: 0)
                }
                .frame(minHeight: 44)
                .padding(.horizontal, 4)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(state.dontShowChecked ? [.isSelected] : [])
            VStack(spacing: 6) {
                Button(action: onContinue) {
                    Text(state.continueLabel)
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Theme.onAccent)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(Theme.accentFill, in: Capsule()).accentGlow()
                }
                Button(action: onDismiss) {
                    Text(state.notNowLabel)
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(Theme.accent)
                        .frame(maxWidth: .infinity, minHeight: 44)
                }
            }
        }
        .padding(EdgeInsets(top: 0, leading: 20, bottom: 24, trailing: 20))
        .background(Theme.page, in: RoundedRectangle(cornerRadius: 34, style: .continuous))
        .shadow(color: .black.opacity(0.18), radius: 20, y: 12)
        .frame(maxWidth: 560)
        .padding(8)
    }
}

/// The filled "Add model" button (multi-plate AC32: bottom of the Objects sheet / card and the empty-plate card); opens the add sheet.
/// Mirror: composeApp/.../ui/editor/AddModel.kt (AddModelButton).
struct AddModelButton: View {
    let add: AddButtonState
    let vm: EditorViewModel

    var body: some View {
        Button { vm.onAddClicked() } label: {
            Label(add.label, systemImage: "plus")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(Theme.onAccent)
                .padding(.horizontal, 32)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(Theme.accentFill.opacity(add.enabled ? 1 : 0.4), in: .capsule)
                .accentGlow(add.enabled)
        }
        .buttonStyle(.plain)
        .disabled(!add.enabled)
        .accessibilityLabel(add.accessibilityLabel)
    }
}

extension AddSource {
    var symbol: String {
        switch self {
        case .file: return "folder"
        case .paste: return "doc.on.clipboard"
        default: return "globe"
        }
    }
}
