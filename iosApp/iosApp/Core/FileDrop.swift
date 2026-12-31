import Shared
import UIKit
import UniformTypeIdentifiers

/// Files dropped on the window (mac spec AC15), on the Mac and on an iPad. Copies them into the app and hands them to Kotlin, which decides
/// what happens with them.
final class FileDrop: NSObject, UIDropInteractionDelegate {
    private let router: IncomingContentRouter

    init(router: IncomingContentRouter) { self.router = router }

    /// On the window, so a drop counts wherever it lands.
    func attach(to window: UIWindow) {
        guard !window.interactions.contains(where: { ($0 as? UIDropInteraction)?.delegate === self }) else { return }
        window.addInteraction(UIDropInteraction(delegate: self))
    }

    /// A web view takes every drop on it for its page, which has no use for one.
    static func releaseDrops(of view: UIView) {
        view.interactions.filter { $0 is UIDropInteraction }.forEach { view.removeInteraction($0) }
        view.subviews.forEach { releaseDrops(of: $0) }
    }

    private func accepts(_ interaction: UIDropInteraction) -> Bool {
        // Not behind a sheet, a full screen page or an alert.
        interaction.view?.window?.rootViewController?.presentedViewController == nil
            && (interaction.view as? UIWindow)?.rootViewController?.presentedViewController == nil
            && router.acceptsDrop()
    }

    func dropInteraction(_ interaction: UIDropInteraction, canHandle session: UIDropSession) -> Bool {
        session.localDragSession == nil && session.items.contains { !$0.itemProvider.registeredTypeIdentifiers.isEmpty }
    }

    func dropInteraction(_ interaction: UIDropInteraction, sessionDidUpdate session: UIDropSession) -> UIDropProposal {
        UIDropProposal(operation: accepts(interaction) ? .copy : .forbidden)
    }

    func dropInteraction(_ interaction: UIDropInteraction, performDrop session: UIDropSession) {
        guard accepts(interaction) else { return }
        receive(session.items.map(\.itemProvider))
    }

    func receive(_ providers: [NSItemProvider]) {
        NapierProxy.shared.i(tag: "FileDrop", message: "Drop of \(providers.count) items: \(providers.map(\.registeredTypeIdentifiers))")
        let group = DispatchGroup()
        let lock = NSLock()
        var files: [DroppedFile] = []
        let router = router
        for provider in providers {
            group.enter()
            Self.withUrl(of: provider) { original in
                Self.withFile(of: provider, original: original) { url in
                    // Copied here: a file representation is deleted when this returns.
                    if let url, let file = router.importDropped(source: url.absoluteString, displayName: Self.name(of: provider, original: original, file: url)) {
                        lock.withLock { files.append(file) }
                    }
                    group.leave()
                }
            }
        }
        group.notify(queue: .main) { router.onFilesDropped(files: files, offered: Int32(providers.count)) }
    }

    /// The name the file has where it was dragged from. A file representation can be named after its type ("Standard Tesselated Geometry ...").
    private static func name(of provider: NSItemProvider, original: URL?, file: URL) -> String {
        if let original { return original.lastPathComponent }
        guard let suggested = provider.suggestedName, !suggested.isEmpty else { return file.lastPathComponent }
        let hasExtension = (suggested as NSString).pathExtension.lowercased() == file.pathExtension.lowercased()
        return hasExtension || file.pathExtension.isEmpty ? suggested : "\(suggested).\(file.pathExtension)"
    }

    /// Calls [use] once, off the main thread, with a readable file of [provider] or nil: a copy the system makes, else the [original] itself.
    private static func withFile(of provider: NSItemProvider, original: URL?, use: @escaping (URL?) -> Void) {
        let type = provider.registeredTypeIdentifiers.first { UTType($0).map { !$0.conforms(to: .url) } ?? true }
        guard let type else { return use(original) }
        provider.loadFileRepresentation(forTypeIdentifier: type) { url, error in
            if url == nil { NapierProxy.shared.w(tag: "FileDrop", message: "No file representation: \(error?.localizedDescription ?? "unknown")") }
            use(url ?? original)
        }
    }

    /// Where the file was dragged from, nil when the source does not say.
    private static func withUrl(of provider: NSItemProvider, use: @escaping (URL?) -> Void) {
        guard provider.canLoadObject(ofClass: URL.self) else { return use(nil) }
        _ = provider.loadObject(ofClass: URL.self) { url, _ in use(url?.isFileURL == true ? url : nil) }
    }
}
