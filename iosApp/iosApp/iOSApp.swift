import SwiftUI
import Shared

@main
struct iOSApp: App {
    init() {
        // iOS requires the background check to be registered before the app finishes launching.
        ProgressNotifier_iosKt.registerProgressChecks()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}
