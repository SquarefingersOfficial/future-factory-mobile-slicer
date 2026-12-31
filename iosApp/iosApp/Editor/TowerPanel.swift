import SwiftUI
import Shared

/// The prime tower panel (multi-color AC17, AC18): takes the Slice button's place while the tower is selected.
/// Stateless: renders PrimeTowerState, forwards intents. Mirror: composeApp/.../ui/editor/TowerPanel.kt
struct TowerPanel: View {
    let state: PrimeTowerState
    let vm: EditorViewModel

    var body: some View {
        SheetCard(onDone: { vm.onTowerDone() }) {
                header
                if let text = state.errorText {
                  VStack(spacing: 10) {
                    HStack(alignment: .top, spacing: 8) {
                        Image(systemName: "exclamationmark.triangle").font(.system(size: 15, weight: .semibold))
                        Text(text).font(.system(size: 14)).frame(maxWidth: .infinity, alignment: .leading)
                    }
                    .foregroundStyle(Theme.destructive)
                    .accessibilityElement(children: .combine)
                    // White capsule with the error red text: reads on the red tint and stays a capsule like the other sheet buttons.
                    Button { vm.onTowerPlaceAutomatically() } label: {
                        Text(state.placeLabel).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.destructive)
                            .padding(.horizontal, 16).frame(height: 40)
                            .background(Theme.row, in: Capsule())
                    }
                    .frame(maxWidth: .infinity, alignment: .trailing)
                  }
                  .padding(12)
                  .background(Theme.errorFill(0xFEE4E2), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                  .transition(.move(edge: .top).combined(with: .opacity))
                }
                VStack(spacing: 0) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(state.title).font(.system(size: 15)).foregroundStyle(Theme.text)
                            Text(state.switchHint).font(.system(size: 12)).foregroundStyle(Theme.secondary)
                        }
                        Spacer()
                        Toggle(state.title, isOn: Binding(get: { state.on }, set: { _ in vm.onTowerSwitchToggled() }))
                            .labelsHidden()
                            .tint(Theme.accentFill)
                    }
                    .padding(.horizontal, 14).padding(.vertical, 8)
                    divider
                    TowerWallRow(state: state, onSelected: { vm.onTowerWallTypeSelected(id: $0) })
                    if state.widthShown {
                        VStack(spacing: 0) {
                            divider
                            stepper(title: state.widthTitle, value: state.widthValue, minus: state.narrowerA11y, plus: state.widerA11y,
                                    canMinus: state.canNarrower, canPlus: state.canWider,
                                    onMinus: { vm.onTowerWidthStepped(direction: -1) }, onPlus: { vm.onTowerWidthStepped(direction: 1) })
                        }
                        .transition(.move(edge: .top).combined(with: .opacity))
                    }
                    divider
                    stepper(title: state.brimTitle, value: state.brimValue, minus: state.smallerA11y, plus: state.biggerA11y,
                            canMinus: state.canSmaller, canPlus: state.canBigger,
                            onMinus: { vm.onTowerBrimStepped(direction: -1) }, onPlus: { vm.onTowerBrimStepped(direction: 1) })
                }
                .background(Theme.row, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .shadow(color: .black.opacity(0.12), radius: 1.5, y: 1)
                Button { vm.onTowerAllSettingsClicked() } label: {
                    HStack(spacing: 4) {
                        Text(state.allSettingsLabel).font(.system(size: 15, weight: .semibold))
                        Image(systemName: "chevron.right").font(.system(size: 12, weight: .bold))
                    }
                    .foregroundStyle(Theme.accent)
                    .padding(.horizontal, 16).frame(height: 40)
                    .background(Theme.accent.opacity(0.12), in: Capsule())
                }
                .frame(maxWidth: .infinity, alignment: .trailing)
        }
        .animation(.snappy(duration: 0.25), value: state.errorText)
        .animation(.snappy(duration: 0.25), value: state.widthShown)
        .animation(.snappy(duration: 0.25), value: state.error)
        .animation(.snappy(duration: 0.25), value: state.wallValue)
        .accessibilityElement(children: .contain)
        .accessibilityLabel(state.accessibilityLabel)
    }

    private var divider: some View {
        Rectangle().fill(Theme.divider).frame(height: 0.5).padding(.leading, 14)
    }

    private var header: some View {
        // Same header as the Arrange sheet (shared SheetHeader).
        SheetHeader(doneLabel: state.doneLabel, onDone: { vm.onTowerDone() }) {
            HStack(spacing: 8) {
                Image(systemName: "square.stack.3d.up")
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(state.error ? Theme.destructive : Theme.accent)
                VStack(alignment: .leading, spacing: 0) {
                    Text(state.title).font(.system(.body, weight: .semibold)).lineLimit(1)
                    Text(state.subtitle).font(.system(.footnote)).foregroundStyle(state.error ? Theme.destructive : Theme.secondary).lineLimit(1).contentTransition(.opacity)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        } trailing: {
            EmptyView()
        }
    }

    private func stepper(title: String, value: String, minus: String, plus: String, canMinus: Bool, canPlus: Bool,
                         onMinus: @escaping () -> Void, onPlus: @escaping () -> Void) -> some View {
        HStack(spacing: 8) {
            Text(title).font(.system(size: 15)).foregroundStyle(Theme.text)
            Spacer()
            round("minus", label: minus, enabled: canMinus, action: onMinus)
            Text(value).font(.system(size: 15, weight: .semibold).monospacedDigit()).foregroundStyle(Theme.text).contentTransition(.numericText())
                .frame(minWidth: 56)
            round("plus", label: plus, enabled: canPlus, action: onPlus)
        }
        .padding(.horizontal, 14).padding(.vertical, 6)
    }

    private func round(_ icon: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: 15, weight: .semibold))
                .foregroundStyle(Theme.text.opacity(enabled ? 1 : 0.35))
                .frame(width: 40, height: 40)
                .background(Theme.fill, in: Circle())
                .animation(.snappy(duration: 0.25), value: enabled)
        }
        .disabled(!enabled)
        .accessibilityLabel(label)
    }
}

/// "Wall type" row of the prime tower (Rib / Rectangle / Cone): a native menu. Shared with the Multi color settings tab.
struct TowerWallRow: View {
    let state: PrimeTowerState
    let onSelected: (String) -> Void

    var body: some View {
        HStack(spacing: 8) {
            Text(state.wallTitle).font(.system(size: 15)).foregroundStyle(Theme.text)
            Spacer()
            Menu {
                Picker(state.wallTitle, selection: Binding(
                    get: { state.wallOptions.first(where: { $0.selected })?.id ?? "" },
                    set: { onSelected($0) }
                )) {
                    ForEach(state.wallOptions, id: \.id) { option in
                        Text(option.label).tag(option.id)
                    }
                }
            } label: {
                HStack(spacing: 4) {
                    Text(state.wallValue).font(.system(size: 15, weight: .semibold)).contentTransition(.opacity)
                    Image(systemName: "chevron.up.chevron.down").font(.system(size: 12, weight: .semibold))
                }
                .foregroundStyle(Theme.secondary)
            }
            .accessibilityLabel(state.wallA11y)
        }
        .padding(.horizontal, 14).padding(.vertical, 8)
        .frame(minHeight: 44)
    }
}
