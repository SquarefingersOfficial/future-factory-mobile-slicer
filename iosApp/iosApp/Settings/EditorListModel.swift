import Shared

/// Memoizes the shared list model (`EditList`, built in Kotlin) per state instance: the body runs more often than the state changes.
final class EditorListCache {
    private var state: EditState?
    private var model: EditList?

    func model(for next: EditState) -> EditList {
        if let state, let model, state === next { return model }
        let built = EditList.companion.from(state: next)
        state = next
        model = built
        return built
    }
}
