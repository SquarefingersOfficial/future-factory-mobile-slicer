import Network
import XCTest
import Shared

/// AC24 / privacy page: the config GET "carries nothing about you". URLSession adds the device language (`Accept-Language`) on its own;
/// this runs the real Kotlin `IosHttpUpload.get` against a local socket and reads the request it sends.
final class ConfigRequestTests: XCTestCase {
    func testConfigRequestCarriesNoLanguageCookieOrIdentifier() async throws {
        let server = try CapturingServer()
        let port = try await server.start()
        _ = await Task.detached { IosHttpUpload().get(url: "http://127.0.0.1:\(port)/config/app.json") }.value
        let request = try await server.request()
        server.stop()
        print("PK_CONFIG_REQUEST \(request.replacingOccurrences(of: "\r\n", with: " | "))")

        let headers = request.components(separatedBy: "\r\n").dropFirst().compactMap { line -> (String, String)? in
            guard let colon = line.firstIndex(of: ":") else { return nil }
            return (line[..<colon].lowercased(), line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces))
        }
        let names = Set(headers.map(\.0))
        XCTAssertTrue(request.hasPrefix("GET /config/app.json "))
        XCTAssertEqual(headers.first { $0.0 == "user-agent" }?.1, "PocketKnife")
        XCTAssertTrue(headers.filter { $0.0 == "accept-language" }.allSatisfy { $0.1.isEmpty }, "no locale in the request: \(headers)")
        XCTAssertTrue(names.isDisjoint(with: ["cookie", "authorization", "x-forwarded-for"]))
    }
}

/// One-shot HTTP/1.1 server on a random localhost port; keeps the first request's head and answers 200 `{}`.
private final class CapturingServer {
    private let listener: NWListener
    private let queue = DispatchQueue(label: "ConfigRequestTests.server")
    private var head: String?
    private var waiters: [CheckedContinuation<String, Never>] = []

    init() throws {
        listener = try NWListener(using: .tcp, on: .any)
    }

    func start() async throws -> UInt16 {
        listener.newConnectionHandler = { [weak self] connection in self?.serve(connection) }
        return try await withCheckedThrowingContinuation { continuation in
            var resumed = false
            listener.stateUpdateHandler = { [listener] state in
                guard !resumed else { return }
                switch state {
                case .ready:
                    resumed = true
                    continuation.resume(returning: listener.port!.rawValue)
                case .failed(let error):
                    resumed = true
                    continuation.resume(throwing: error)
                default: break
                }
            }
            listener.start(queue: queue)
        }
    }

    func request() async throws -> String {
        await withCheckedContinuation { continuation in
            queue.async {
                if let head = self.head { continuation.resume(returning: head) } else { self.waiters.append(continuation) }
            }
        }
    }

    func stop() { listener.cancel() }

    private func serve(_ connection: NWConnection) {
        connection.start(queue: queue)
        connection.receive(minimumIncompleteLength: 1, maximumLength: 16_384) { [weak self] data, _, _, _ in
            guard let self, let data, let text = String(data: data, encoding: .utf8) else { return }
            self.head = text
            self.waiters.forEach { $0.resume(returning: text) }
            self.waiters = []
            let body = "{}"
            let response = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: \(body.utf8.count)\r\nConnection: close\r\n\r\n\(body)"
            connection.send(content: response.data(using: .utf8), completion: .contentProcessed { _ in connection.cancel() })
        }
    }
}
