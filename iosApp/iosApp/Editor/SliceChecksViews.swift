import SwiftUI
import Shared

/// "Can't slice this plate" (multi-color AC19 to AC23): problems as red cards with their action; "Ready to slice" + Slice once all are fixed.
/// Mirror: composeApp/.../ui/editor/SliceChecksUi.kt
struct CantSliceSheet: View {
    let state: CantSliceState
    let vm: EditorViewModel

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Text(state.lead).font(.system(size: 15)).foregroundStyle(Theme.secondary)
                    ForEach(state.cards, id: \.id) { card in
                        VStack(alignment: .leading, spacing: 8) {
                            Text(card.text).font(.system(size: 14)).foregroundStyle(Theme.errorInk)
                                .fixedSize(horizontal: false, vertical: true)
                            if let hint = card.hint {
                                Text(hint).font(.system(size: 13)).foregroundStyle(Theme.destructive)
                            }
                            if let action = card.actionLabel {
                                Button { vm.onCantSliceActionClicked(id: card.id) } label: {
                                    Text(action).font(.system(size: 14, weight: .bold)).foregroundStyle(Theme.errorInk)
                                        .padding(.horizontal, 14).frame(minHeight: 36)
                                        .background(Theme.dynamic(0xFFFFFF, 0xFFFFFF, lightAlpha: 0.6, darkAlpha: 0.1), in: .capsule)
                                }
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(14)
                        .background(Theme.errorFill(0xFEE4E2), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                }
                .padding(.horizontal, 16).padding(.top, 8).padding(.bottom, 12)
            }
            .background(Theme.page)
            .safeAreaInset(edge: .bottom) {
                if let slice = state.sliceLabel {
                    Button { vm.onCantSliceSliceClicked() } label: {
                        Text(slice).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent)
                            .frame(maxWidth: .infinity).frame(height: 52)
                            .background(Theme.accentFill, in: .capsule).accentGlow()
                    }
                    .padding(.horizontal, 16).padding(.vertical, 8)
                }
            }
            .navigationTitle(state.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(state.doneLabel) { vm.onCantSliceDismissed() }.fontWeight(.semibold)
                }
            }
        }
    }
}

/// "Slice in one color?" (multi-color AC44) for free users: the used slots, the trial and the one-color slice.
struct SliceGateSheet: View {
    let state: SliceGateState
    let vm: EditorViewModel

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Text(state.text).font(.system(size: 15)).foregroundStyle(Theme.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                    VStack(spacing: 0) {
                        ForEach(Array(state.rows.enumerated()), id: \.offset) { index, row in
                            HStack(spacing: 12) {
                                SlotSwatchView(colors: [row.color], number: row.number, size: 28)
                                Text(row.name).font(.system(size: 15)).foregroundStyle(Theme.text).lineLimit(1)
                                Spacer(minLength: 8)
                                Text(row.note).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                            }
                            .padding(.horizontal, 14).frame(minHeight: 52)
                            if index != state.rows.count - 1 { Divider().padding(.leading, 14) }
                        }
                    }
                    .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .padding(.horizontal, 16).padding(.top, 8).padding(.bottom, 12)
            }
            .background(Theme.page)
            .safeAreaInset(edge: .bottom) {
                VStack(spacing: 4) {
                    Button { vm.onSliceGateTrialClicked() } label: {
                        Text(state.trialLabel).font(.system(size: 17, weight: .semibold)).foregroundStyle(Theme.onAccent)
                            .frame(maxWidth: .infinity).frame(height: 52)
                            .background(Theme.accentFill, in: .capsule).accentGlow()
                    }
                    Button { vm.onSliceGateOneColorClicked() } label: {
                        Text(state.oneColorLabel).font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.accent)
                            .frame(maxWidth: .infinity).frame(height: 44)
                    }
                }
                .padding(.horizontal, 16).padding(.vertical, 8)
            }
            .navigationTitle(state.title)
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

/// Amber warning of the result with its action (AC23a, AC26).
struct ResultWarningView: View {
    let warning: ResultWarningState
    let onClick: () -> Void
    /// Painting AC28: the Enable support choice opens from the "support" warning's button.
    var supportChoice: EnableSupportChoiceState? = nil
    var vm: EditorViewModel? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(warning.text).font(.system(size: 13)).foregroundStyle(Theme.warningInk(0x8A5A00))
                .fixedSize(horizontal: false, vertical: true)
            if let action = warning.actionLabel {
                HStack {
                    Spacer(minLength: 0)
                    Button { onClick() } label: {
                        Text(action).font(.system(size: 13, weight: .bold)).foregroundStyle(Theme.warningInk(0x8A5A00))
                            .padding(.horizontal, 10).frame(minHeight: 36)
                    }
                    .modifier(SupportDialogIf(active: warning.id == "support", choice: supportChoice, vm: vm))
                }
            }
        }
        .padding(.leading, 14).padding(.trailing, 6).padding(.top, 10).padding(.bottom, 2)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.warningFill(0xFFF0C2), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

/// The per slot rows and the waste row of a multi-color result (AC25): the phone's sheet and the tablet's sidebar.
struct ResultRowsView: View {
    let details: ResultDetailsState

    var body: some View {
        VStack(spacing: 0) {
            ForEach(Array(details.rows.enumerated()), id: \.offset) { index, row in
                HStack(spacing: 12) {
                    SlotSwatchView(colors: [row.color], number: row.number, size: 30)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(row.name).font(.system(size: 15, weight: .medium)).foregroundStyle(Theme.text).lineLimit(1)
                        Text(row.length).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                    }
                    Spacer(minLength: 8)
                    Text(row.grams).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.text)
                }
                .padding(.horizontal, 14).padding(.vertical, 6).frame(minHeight: 54)
                if index != details.rows.count - 1 || details.waste != nil { Divider().padding(.leading, 14) }
            }
            if let waste = details.waste {
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 1) {
                        Text(waste.title).font(.system(size: 15, weight: .medium)).foregroundStyle(Theme.text)
                        Text(waste.detail).font(.system(size: 13)).foregroundStyle(Theme.secondary)
                    }
                    Spacer(minLength: 8)
                    Text(waste.total).font(.system(size: 15, weight: .semibold)).foregroundStyle(Theme.text)
                }
                .padding(.horizontal, 14).padding(.vertical, 6).frame(minHeight: 54)
            }
        }
        .background(Theme.row, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
    }
}

/// Phone: the filaments of the result in a sheet (opened by the stats of the preview card).
struct ResultDetailsSheet: View {
    let details: ResultDetailsState
    let vm: EditorViewModel

    var body: some View {
        NavigationStack {
            ScrollView {
                ResultRowsView(details: details).padding(.horizontal, 16).padding(.top, 4).padding(.bottom, 12)
            }
            .background(Theme.page)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    VStack(spacing: 0) {
                        Text(details.title).font(.system(size: 17, weight: .semibold))
                        Text(details.changes).font(.system(size: 12)).foregroundStyle(Theme.secondary)
                    }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button(details.doneLabel) { vm.onResultDetailsDismissed() }.fontWeight(.semibold)
                }
            }
        }
    }
}

/// Attaches the Enable support dialog to the button of the result warning with id "support" only.
private struct SupportDialogIf: ViewModifier {
    let active: Bool
    let choice: EnableSupportChoiceState?
    let vm: EditorViewModel?

    func body(content: Content) -> some View {
        if active, let vm { content.enableSupportDialog(choice: choice, vm: vm) } else { content }
    }
}
