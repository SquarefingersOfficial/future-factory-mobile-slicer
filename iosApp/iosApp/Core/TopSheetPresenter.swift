import Shared
import UIKit

/// Keeps one sheet on top of whatever is on screen, from `show` until `hide` or a swipe down.
///
/// The button that opens the sheet often closes the sheet it sits in at the same moment. UIKit removes everything above a closing
/// controller with it and tells nobody, so this waits until closing sheets are gone, and presents again if the screen below still
/// takes the sheet away later.
@MainActor
final class TopSheetPresenter: NSObject, UIAdaptivePresentationControllerDelegate {
    /// SwiftUI starts closing its sheet a moment after the state changed; before that the sheet looks like a good place to present on.
    private static let settleTime = 0.1
    private static let retryTime = 0.05

    private let root: () -> UIViewController?
    private var request: Request?
    private var attempt: DispatchWorkItem?

    /// The sheet that is on screen; nil while waiting for a closing sheet.
    private(set) var sheet: UIViewController?

    private struct Request {
        /// Builds the sheet for the controller it is presented on.
        let make: (UIViewController) -> UIViewController
        let onSwipedAway: () -> Void
    }

    init(root: @escaping () -> UIViewController?) {
        self.root = root
    }

    func show(make: @escaping (UIViewController) -> UIViewController, onSwipedAway: @escaping () -> Void) {
        guard request == nil else { return }
        request = Request(make: make, onSwipedAway: onSwipedAway)
        schedule(after: Self.settleTime)
    }

    func hide() {
        request = nil
        attempt?.cancel()
        let closing = sheet
        sheet = nil
        closing?.dismiss(animated: true)
    }

    func presentationControllerDidDismiss(_ presentationController: UIPresentationController) {
        guard let swiped = request else { return }
        request = nil
        attempt?.cancel()
        sheet = nil
        swiped.onSwipedAway()
    }

    private func schedule(after delay: Double) {
        attempt?.cancel()
        let item = DispatchWorkItem { [weak self] in self?.check() }
        attempt = item
        DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: item)
    }

    /// Presents the sheet when it is missing. Runs again when the sheet left the screen (`SheetWatcher`).
    private func check() {
        guard let request else { return }
        let chain = presentedChain()
        if let sheet {
            if chain.contains(sheet) { return }
            NapierProxy.shared.w(tag: "TopSheetPresenter", message: "Sheet was removed with the screen below it, presenting it again")
            self.sheet = nil
        }
        guard let top = chain.last, top.viewIfLoaded?.window != nil, !chain.contains(where: { $0.isBeingDismissed || $0.isBeingPresented }) else {
            return schedule(after: Self.retryTime)
        }
        let next = request.make(top)
        next.presentationController?.delegate = self
        let watcher = SheetWatcher { [weak self] in
            guard let self, self.sheet != nil else { return }
            // Later, not now: after a swipe down UIKit reports the dismissal right after this.
            self.schedule(after: Self.settleTime)
        }
        next.addChild(watcher)
        watcher.view.isHidden = true
        next.view.addSubview(watcher.view)
        watcher.didMove(toParent: next)
        sheet = next
        top.present(next, animated: true)
    }

    /// The root and everything presented above it, bottom to top.
    private func presentedChain() -> [UIViewController] {
        var chain: [UIViewController] = []
        var next = root()
        while let controller = next {
            chain.append(controller)
            next = controller.presentedViewController
        }
        return chain
    }
}

/// Child of the sheet that reports when the sheet left the screen, whoever removed it.
private final class SheetWatcher: UIViewController {
    private let onGone: () -> Void

    init(onGone: @escaping () -> Void) {
        self.onGone = onGone
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { nil }

    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        onGone()
    }
}
