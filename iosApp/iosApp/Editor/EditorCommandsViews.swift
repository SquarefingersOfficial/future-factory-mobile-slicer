import SwiftUI
import UIKit
import Shared

/// The editor's keyboard shortcuts (mac spec AC14) as key commands of the view around the canvas' web view: with the focus there (a
/// click on the canvas) they come before the web view's own key handling, also for the keys without a modifier, and the system lists them
/// while Cmd is held. A text field is outside this view, so its keys stay the system's. Mirror: KeyShortcutsEffect (KeyShortcuts.android.kt).
final class KeyCommandsView: UIView {
    var shortcuts: [ShortcutState] = []
    var onShortcut: (EditorAction) -> Void = { _ in }

    override init(frame: CGRect) {
        super.init(frame: frame)
        for name in [UITextField.textDidEndEditingNotification, UITextView.textDidEndEditingNotification] {
            NotificationCenter.default.addObserver(self, selector: #selector(focusSoon), name: name, object: nil)
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { nil }

    override var canBecomeFirstResponder: Bool { true }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        focusSoon()
    }

    /// Takes the focus when no one else wants keys: after a text field, a menu or a sheet nothing else may hold it.
    @objc func focusSoon() {
        DispatchQueue.main.async { [weak self] in self?.focus() }
    }

    private func focus() {
        guard !shortcuts.isEmpty, let window, !window.hasPresentedController else { return }
        let current = UIResponder.currentFirstResponder
        if let view = current as? UIView, view.isDescendant(of: self) { return }
        if current is UITextInput || current is ContextMenuButton { return }
        becomeFirstResponder()
    }

    override var keyCommands: [UIKeyCommand]? {
        // A sheet or alert lies over the editor (also one that only this UI knows of): nothing acts behind it.
        guard window?.hasPresentedController == false else { return [] }
        return shortcuts.filter(\.enabled).flatMap { item -> [UIKeyCommand] in
            var inputs = [keyInput(item.shortcut.key)]
            // The keyboard's forward delete does what Backspace does.
            if item.shortcut.key == .delete_ { inputs.append(UIKeyCommand.inputDelete) }
            return inputs.map { input in
                let command = UIKeyCommand(
                    title: item.title, action: #selector(performShortcut(_:)), input: input, modifierFlags: item.shortcut.command ? .command : [],
                    propertyList: item.action.name
                )
                command.wantsPriorityOverSystemBehavior = true
                return command
            }
        }
    }

    @objc private func performShortcut(_ command: UIKeyCommand) {
        guard let name = command.propertyList as? String, let item = shortcuts.first(where: { $0.action.name == name }) else { return }
        onShortcut(item.action)
    }
}

private func keyInput(_ key: ShortcutKey) -> String {
    switch key {
    case .a: return "a"
    case .c: return "c"
    case .x: return "x"
    case .v: return "v"
    case .d: return "d"
    case .z: return "z"
    case .r: return "r"
    case .o: return "o"
    case .delete_: return "\u{8}"
    case .bracketleft: return "["
    case .bracketright: return "]"
    case .escape: return UIKeyCommand.inputEscape
    default: return "\r"
    }
}

private extension UIWindow {
    var hasPresentedController: Bool { rootViewController?.presentedViewController != nil }
}

private extension UIResponder {
    private static weak var found: UIResponder?

    static var currentFirstResponder: UIResponder? {
        found = nil
        UIApplication.shared.sendAction(#selector(reportAsFirstResponder), to: nil, from: nil, for: nil)
        return found
    }

    @objc private func reportAsFirstResponder() { UIResponder.found = self }
}

/// The right-click menu (mac spec AC19 to AC24) as a native menu at the clicked point of the canvas. An invisible button sits at the
/// point and presents its menu by code: nothing here reacts to touch, so fingers and the pencil have no menu.
struct ContextMenuAnchor: UIViewRepresentable {
    let menu: ContextMenuState?
    let onPicked: (String) -> Void
    let onDismissed: () -> Void

    func makeUIView(context: Context) -> ContextMenuHostView { ContextMenuHostView() }

    func updateUIView(_ view: ContextMenuHostView, context: Context) {
        view.button.onPicked = onPicked
        view.button.onDismissed = onDismissed
        view.show(menu)
    }
}

/// Covers the canvas and takes no touches.
final class ContextMenuHostView: UIView {
    let button = ContextMenuButton(frame: .zero)
    private var shownId: Int32?

    override init(frame: CGRect) {
        super.init(frame: frame)
        button.showsMenuAsPrimaryAction = true
        // Keeps the order of the rows when the menu opens upwards.
        button.preferredMenuElementOrder = .fixed
        button.isAccessibilityElement = false
        addSubview(button)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { nil }

    override func point(inside point: CGPoint, with event: UIEvent?) -> Bool { false }

    func show(_ menu: ContextMenuState?) {
        guard let menu else {
            if shownId != nil { button.contextMenuInteraction?.dismissMenu() }
            shownId = nil
            return
        }
        guard menu.id != shownId else { return }
        shownId = menu.id
        button.frame = CGRect(x: menu.x, y: menu.y, width: 1, height: 1)
        button.menu = button.build(menu)
        // After this view update: presenting from inside it is dropped.
        DispatchQueue.main.async { [button] in
            // The menu is placed by the button's frame on screen.
            button.window?.layoutIfNeeded()
            // The rows with a shortcut are sent along the responder chain, which starts here while the menu is open.
            button.becomeFirstResponder()
            button.performPrimaryAction()
        }
    }
}

final class ContextMenuButton: UIButton {
    var onPicked: (String) -> Void = { _ in }
    var onDismissed: () -> Void = {}

    override var canBecomeFirstResponder: Bool { true }

    func build(_ menu: ContextMenuState) -> UIMenu {
        UIMenu(children: menu.sections.map { section in
            UIMenu(options: .displayInline, children: section.items.map(element))
        })
    }

    private func element(_ item: ContextMenuItemState) -> UIMenuElement {
        var attributes: UIMenuElement.Attributes = []
        if !item.enabled { attributes.insert(.disabled) }
        if item.destructive { attributes.insert(.destructive) }
        let image = item.icon.flatMap { UIImage(systemName: symbol($0)) }
        let state: UIMenuElement.State = item.checked ? .on : .off
        if let shortcut = item.shortcut {
            let command = UIKeyCommand(
                title: item.label, image: image, action: #selector(pick(_:)), input: keyInput(shortcut.key),
                modifierFlags: shortcut.command ? .command : [], propertyList: item.id
            )
            command.attributes = attributes
            command.state = state
            return command
        }
        let id = item.id
        return UIAction(title: item.label, image: image, attributes: attributes, state: state) { [weak self] _ in self?.onPicked(id) }
    }

    @objc private func pick(_ sender: UICommand) {
        if let id = sender.propertyList as? String { onPicked(id) }
    }

    private func symbol(_ icon: ContextMenuIcon) -> String {
        switch icon {
        case .selectall: return "checkmark.circle"
        case .center: return "scope"
        case .theCopy: return "square.on.square"
        case .cut: return "scissors"
        case .paste: return "doc.on.clipboard"
        case .duplicate: return "plus.square.on.square"
        case .layonface: return "square.3.layers.3d.down.forward"
        case .paint: return "paintbrush.pointed"
        case .settings: return "slider.horizontal.3"
        case .delete_: return "trash"
        case .add: return "plus"
        case .arrange: return "square.grid.2x2"
        case .resetview: return "viewfinder"
        case .undo: return "arrow.uturn.backward"
        case .back: return "chevron.left"
        case .brush: return "paintbrush.pointed"
        default: return "drop"
        }
    }

    override func contextMenuInteraction(
        _ interaction: UIContextMenuInteraction, willEndFor configuration: UIContextMenuConfiguration, animator: (any UIContextMenuInteractionAnimating)?
    ) {
        super.contextMenuInteraction(interaction, willEndFor: configuration, animator: animator)
        resignFirstResponder()
        onDismissed()
    }
}
