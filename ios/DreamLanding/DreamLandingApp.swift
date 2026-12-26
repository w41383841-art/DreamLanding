import BackgroundTasks
import SwiftUI

@main
struct DreamLandingApp: App {
    static let refreshTaskIdentifier = AppBranding.refreshTaskIdentifier
    @Environment(\.scenePhase) private var scenePhase

    init() {
        Self.registerBackgroundTasks()
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .onOpenURL { url in
                    if url.scheme?.lowercased() == "dreamlanding" {
                        let target = (url.host ?? url.path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))).lowercased()
                        if target == "parcels" {
                            NotificationCenter.default.post(name: .dreamNavigateToTab, object: DreamTab.parcels)
                            return
                        } else if target == "settings" {
                            NotificationCenter.default.post(name: .dreamNavigateToTab, object: DreamTab.settings)
                            return
                        } else if target == "home" {
                            NotificationCenter.default.post(name: .dreamNavigateToTab, object: DreamTab.home)
                            return
                        }
                    }
                    _ = DreamConfigStore.shared.applyConfigImport(rawText: url.absoluteString)
                }
                .onChange(of: scenePhase) { _, newPhase in
                    if newPhase == .active {
                        SignalCollector.shared.handleAppDidBecomeActive()
                        Self.scheduleAppRefresh()
                        if DreamConfigStore.shared.isConfigured {
                            Task {
                                _ = try? await DreamAPIClient.shared.sendSleepSignal(event: "phone_active", source: "ios")
                                if DreamConfigStore.shared.liveActivityEnabled {
                                    _ = try? await DreamAPIClient.shared.fetchSummary()
                                }
                            }
                        }
                    } else if newPhase == .background {
                        Self.scheduleAppRefresh()
                    }
                }
        }
    }

    private static func registerBackgroundTasks() {
        BGTaskScheduler.shared.register(forTaskWithIdentifier: refreshTaskIdentifier, using: nil) { task in
            guard let refreshTask = task as? BGAppRefreshTask else {
                task.setTaskCompleted(success: false)
                return
            }
            handleAppRefresh(task: refreshTask)
        }
    }

    static func scheduleAppRefresh() {
        let req = BGAppRefreshTaskRequest(identifier: refreshTaskIdentifier)
        req.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        do {
            try BGTaskScheduler.shared.submit(req)
        } catch {
            // 模拟器或后台刷新被系统关闭时会抛错，静默忽略避免影响前台使用
        }
    }

    private static func handleAppRefresh(task: BGAppRefreshTask) {
        scheduleAppRefresh()

        let workTask = Task { @MainActor in
            do {
                try await SignalCollector.shared.buildAndSendReport(triggerReason: "bg_app_refresh")
                task.setTaskCompleted(success: true)
            } catch {
                task.setTaskCompleted(success: false)
            }
        }

        task.expirationHandler = {
            workTask.cancel()
        }
    }
}
