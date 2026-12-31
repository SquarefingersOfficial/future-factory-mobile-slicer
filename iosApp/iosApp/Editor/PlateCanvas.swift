import SwiftUI
import Shared

/// Hosts the Kotlin-created PlateWebView (three.js canvas). Mirror: composeApp PlateCanvas (Platform.android.kt).
/// Owns the `PlateWebView` of one editor so the canvas survives moving between hosts: it loads in a hidden preload behind
/// Projects, then the pushed editor page takes the same view over (no second load, no half-rendered plate).
final class CanvasHolder {
    private final class Relay { var onEvent: ((CanvasEvent) -> Void)? }
    private let relay = Relay()
    let plate: PlateWebView
    /// The canvas as it is hosted: the web view inside the view that carries the keyboard shortcuts.
    let keys = KeyCommandsView()
    var lastSnapshot: Int32 = 0
    var onEvent: ((CanvasEvent) -> Void)? {
        get { relay.onEvent }
        set { relay.onEvent = newValue }
    }

    init() {
        let relay = relay
        plate = PlateWebView(onEvent: { relay.onEvent?($0) })
        plate.view.frame = keys.bounds
        plate.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        keys.addSubview(plate.view)
    }

    deinit {
        // Dropped together with the editor (after its slide-out): free the WebView.
        let plate = plate
        DispatchQueue.main.async { plate.destroy() }
    }
}

struct PlateCanvas: UIViewRepresentable {
    let holder: CanvasHolder
    let state: CanvasState
    let onEvent: (CanvasEvent) -> Void
    /// Keyboard shortcuts of the editor; nil while the canvas only preloads, which leaves the editor's alone.
    var shortcuts: [ShortcutState]?
    var onShortcut: (EditorAction) -> Void = { _ in }

    func makeUIView(context: Context) -> UIView {
        holder.onEvent = onEvent
        updateKeys()
        return holder.keys
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        holder.onEvent = onEvent
        holder.plate.render(state: state)
        updateKeys()
        FileDrop.releaseDrops(of: holder.plate.view) // the web view sets its own up again with every page process
        // Project thumbnails (AC20): Kotlin bumps the counter, the canvas answers with CanvasEvent.Snapshot.
        if state.snapshotRequest != holder.lastSnapshot {
            holder.lastSnapshot = state.snapshotRequest
            if state.snapshotRequest > 0 { holder.plate.snapshot() }
        }
    }

    private func updateKeys() {
        guard let shortcuts else { return }
        holder.keys.shortcuts = shortcuts
        holder.keys.onShortcut = onShortcut
        holder.keys.focusSoon()
    }
}

/// System share sheet for a file.
struct ShareSheet: UIViewControllerRepresentable {
    let url: URL

    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: [url], applicationActivities: nil)
    }

    func updateUIViewController(_ controller: UIActivityViewController, context: Context) {}
}
