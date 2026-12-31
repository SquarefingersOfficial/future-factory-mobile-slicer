import Foundation
import OSLog
import Shared

/// Console sink for Kotlin's Napier on iOS: every line goes through `os.Logger` (Console.app, `log stream`). No logic here;
/// formatting, masking and the log file live in Kotlin (core/logging).
enum AppLogging {
    private static let subsystem = Bundle.main.bundleIdentifier ?? "de.crysxd.pocketknife"
    private static let lock = NSLock()
    private static var loggers: [String: Logger] = [:]

    static func install() {
        #if DEBUG
        let isDebug = true
        #else
        let isDebug = false
        #endif
        IosLogging.shared.install(isDebug: isDebug) { level, tag, message in
            // Also stderr: `simctl launch --console` / `devicectl --console` capture it (os.Logger is only in `log stream`).
            FileHandle.standardError.write(Data("\(level) \(tag): \(message)\n".utf8))
            let logger = logger(for: tag)
            switch level {
            case "V", "D": logger.debug("\(message, privacy: .public)")
            case "I": logger.info("\(message, privacy: .public)")
            case "W": logger.warning("\(message, privacy: .public)")
            case "E": logger.error("\(message, privacy: .public)")
            default: logger.fault("\(message, privacy: .public)")
            }
        }
    }

    private static func logger(for tag: String) -> Logger {
        lock.lock()
        defer { lock.unlock() }
        if let existing = loggers[tag] { return existing }
        let created = Logger(subsystem: subsystem, category: tag)
        loggers[tag] = created
        return created
    }
}
