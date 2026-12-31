import SwiftUI
import Shared

/// Mirrors a Kotlin view model's `state: StateFlow<S>` into SwiftUI.
/// Owns the view model: closes it when the screen goes away. No logic belongs here.
@MainActor
final class StateObserver<VM: Shared.ViewModel, S: AnyObject>: ObservableObject {
    let viewModel: VM
    @Published private(set) var state: S
    private var observation: StateObservation<S>?

    init(_ viewModel: VM, state flow: (VM) -> any Kotlinx_coroutines_coreStateFlow) {
        self.viewModel = viewModel
        let stateFlow = flow(viewModel)
        // swiftlint:disable:next force_cast
        self.state = stateFlow.value as! S
        self.observation = StateObservation<S>(flow: stateFlow) { [weak self] value in
            self?.state = value
        }
    }

    deinit {
        observation?.cancel()
        viewModel.close()
    }
}
