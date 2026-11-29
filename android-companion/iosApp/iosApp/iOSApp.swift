import SwiftUI

@main
struct iOSApp: App {
    var body: some Scene {
        WindowGroup {
            ContentView()
                .onOpenURL { url in
                    Task { @MainActor in
                        _ = DeepLinkBus.shared.handle(url: url)
                    }
                }
        }
    }
}
