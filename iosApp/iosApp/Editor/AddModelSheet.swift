import SwiftUI
import Shared

/// The sheet of the "+" button (built-in models spec AC1 to AC3): the sources as rows, then the built-in test models and shapes as
/// grids of tiles (NavigationStack, Cancel leading, medium and large detents). Stateless; swipe down = dismiss.
/// Mirror: composeApp/.../ui/editor/AddModelSheet.kt
extension View {
    func addModelSheet(
        state: AddSheetState?,
        onSourcePicked: @escaping (AddSource) -> Void,
        onModelPicked: @escaping (HandyModel) -> Void,
        onDismiss: @escaping () -> Void,
        onAppear: @escaping () -> Void,
        onGone: @escaping () -> Void
    ) -> some View {
        sheet(isPresented: Binding(get: { state != nil }, set: { if !$0 { onDismiss() } }), onDismiss: onGone) {
            if let state {
                AddModelSheet(state: state, onSourcePicked: onSourcePicked, onModelPicked: onModelPicked, onDismiss: onDismiss)
                    .presentationDetents([.medium, .large])
                    .presentationDragIndicator(.visible)
                    .onAppear(perform: onAppear)
            }
        }
    }
}

struct AddModelSheet: View {
    let state: AddSheetState
    let onSourcePicked: (AddSource) -> Void
    let onModelPicked: (HandyModel) -> Void
    let onDismiss: () -> Void

    private let columns = [GridItem(.adaptive(minimum: 104), spacing: 8, alignment: .top)]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 0) {
                    ForEach(Array(state.sources.enumerated()), id: \.offset) { index, item in
                        if index > 0 { Divider().padding(.leading, 56) }
                        Button { onSourcePicked(item.source) } label: {
                            HStack(spacing: 14) {
                                Image(systemName: item.source.symbol)
                                    .font(.system(size: 18))
                                    .foregroundStyle(Theme.accent)
                                    .frame(width: 26)
                                Text(item.label).font(.body).foregroundStyle(Theme.text)
                                Spacer(minLength: 0)
                            }
                            .padding(.horizontal, 16)
                            .frame(minHeight: 48)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .background(Theme.fill, in: RoundedRectangle(cornerRadius: 16))
                .padding(.horizontal, 16)
                LazyVGrid(columns: columns, alignment: .leading, spacing: 8) {
                    ForEach(state.sections, id: \.title) { section in
                        Section {
                            ForEach(section.items, id: \.model) { item in
                                ModelTile(item: item) { onModelPicked(item.model) }
                            }
                        } header: {
                            Text(section.title)
                                .font(.system(size: 15, weight: .semibold))
                                .foregroundStyle(Theme.secondary)
                                .padding(.horizontal, 4)
                                .padding(.top, 12)
                                .accessibilityAddTraits(.isHeader)
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 16)
            }
            .navigationTitle(state.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(state.cancelLabel, role: .cancel, action: onDismiss)
                }
            }
        }
        .tint(Theme.accent)
    }
}

private struct ModelTile: View {
    let item: AddModelItemState
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Image(image)
                    .resizable()
                    .scaledToFit()
                if let size = item.size {
                    name
                    Text(size)
                        .font(.caption)
                        .foregroundStyle(Theme.secondary)
                } else {
                    // Room for two lines, so the tiles of a row are equally tall.
                    ZStack {
                        Text(verbatim: " \n ").font(.subheadline.weight(.semibold)).hidden()
                        name
                    }
                }
            }
            .multilineTextAlignment(.center)
            .padding(8)
            .frame(maxWidth: .infinity)
            .background(Theme.fill, in: RoundedRectangle(cornerRadius: 16))
            .contentShape(RoundedRectangle(cornerRadius: 16))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(item.accessibilityLabel)
    }

    private var name: some View {
        Text(item.label)
            .font(.subheadline.weight(.semibold))
            .foregroundStyle(Theme.text)
            .lineLimit(2)
    }

    private var image: String {
        switch item.model {
        case .benchy: return "handy_benchy"
        case .voroncube: return "handy_voron_cube"
        case .fdmtest: return "handy_fdm_test"
        case .orcacube: return "handy_orca_cube"
        case .tolerancetest: return "handy_tolerance_test"
        case .stringhell: return "handy_string_hell"
        case .cube: return "handy_cube"
        case .cylinder: return "handy_cylinder"
        case .cone: return "handy_cone"
        case .disc: return "handy_disc"
        default: return "handy_torus"
        }
    }
}
