import Combine
import Foundation
import Shared

enum LedgerDeepLinkRoute: String, Equatable {
    case add = "add"
    case smartPaste = "smart-paste"
}

extension Notification.Name {
    static let ledgerDeepLinkReceived = Notification.Name("com.siangloh.ledger.deepLinkReceived")
}

@MainActor
final class DeepLinkBus: ObservableObject {
    static let shared = DeepLinkBus()

    @Published private(set) var pendingRoute: LedgerDeepLinkRoute?

    private init() {}

    @discardableResult
    func handle(url: URL) -> Bool {
        guard url.scheme?.lowercased() == "ledgerapp" else {
            return false
        }

        let host = (url.host ?? "").lowercased()
        let path = url.path.trimmingCharacters(in: CharacterSet(charactersIn: "/")).lowercased()
        let target = host.isEmpty ? path : host

        guard let route = LedgerDeepLinkRoute(rawValue: target) else {
            return false
        }

        pendingRoute = route
        IosLedgerBridge.shared.handleDeepLink(route: route.rawValue)
        NotificationCenter.default.post(
            name: .ledgerDeepLinkReceived,
            object: nil,
            userInfo: [
                "route": route.rawValue,
                "url": url.absoluteString
            ]
        )
        return true
    }

    func consumePendingRoute() -> LedgerDeepLinkRoute? {
        let route = pendingRoute
        pendingRoute = nil
        return route
    }
}
