import FirebaseAuth
import GoogleSignIn
import IKCore
import SwiftUI
import UIKit
import UserNotifications

@main
struct PrawkoRadarApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @StateObject private var model = AppModel.shared
    @Environment(\.scenePhase) private var phase

    init() {
        Account.configure()
        Billing.configure(uid: Account.shared.user?.uid)
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(model)
                .onOpenURL { url in _ = GIDSignIn.sharedInstance.handle(url) }
        }
        .onChange(of: phase) { newPhase in
            switch newPhase {
            case .active:
                model.sceneBecameActive()
                Task { await Billing.shared.refresh() }
            case .background: model.sceneWentToBackground()
            default: break
            }
        }
        .backgroundTask(.appRefresh(AppModel.refreshTaskId)) {
            await PrawkoRadarApp.runBackgroundRefresh()
        }
    }

    @MainActor
    static func runBackgroundRefresh() async {
        await AppModel.shared.backgroundRefresh()
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(_ application: UIApplication,
                     didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification,
                                withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .list, .sound])
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
                                withCompletionHandler completionHandler: @escaping () -> Void) {
        let route = response.notification.request.content.userInfo["route"] as? String
        Task { @MainActor in
            AppModel.shared.open(route: route)
            completionHandler()
        }
    }
}
