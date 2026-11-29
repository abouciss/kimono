import Shared
import SwiftUI
import UserNotifications

/// The iPhone shell: the shared Compose app full screen, with the Swift host behind it.
@main
struct KimonoApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @Environment(\.scenePhase) private var phase

    init() { Host.shared.launched() }

    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea()
                /* A Kimono address opened elsewhere (Universal Links): the screen the website would show. */
                .onOpenURL { url in _ = LinksKt.openLink(link: url.absoluteString) }
        }
        .onChange(of: phase) { _, now in
            if now == .active { Host.shared.cameForward() }
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainKt.MainViewController(host: Host.shared)
    }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

/** iOS wakes Kimono when a background upload's piece lands; the uploader queues the next. */
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(_ application: UIApplication, handleEventsForBackgroundURLSession identifier: String, completionHandler: @escaping () -> Void) {
        BackgroundUploader.shared.finishedEvents = completionHandler
    }

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        BackgroundUploader.shared.resume()
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    /* Times' notifications show while Kimono is open too. */
    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .list, .sound]
    }

    /* Tapping one opens Times. */
    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        if response.notification.request.content.userInfo["route"] as? String == "prayer" {
            await MainActor.run { _ = LinksKt.openLink(link: "https://www.kimonolabs.dev/times") }
        }
    }
}
