import SwiftUI
import Shared

/// Mirrors a Kotlin `StateFlow<S>` that belongs to somebody else (a child view model, a `SettingsEditor`) into SwiftUI.
/// Unlike `StateObserver` it does not own or close anything. No logic belongs here.
@MainActor
final class FlowObserver<S: AnyObject>: ObservableObject {
    @Published private(set) var state: S
    private var observation: StateObservation<S>?

    init(_ flow: any Kotlinx_coroutines_coreStateFlow) {
        // swiftlint:disable:next force_cast
        self.state = flow.value as! S
        self.observation = StateObservation<S>(flow: flow) { [weak self] value in
            self?.state = value
        }
    }

    deinit {
        observation?.cancel()
    }
}
