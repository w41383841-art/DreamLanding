import ActivityKit
import Foundation

final class LiveActivityManager {
    static let shared = LiveActivityManager()
    private init() {}

    var isSupportedAndEnabled: Bool {
        ActivityAuthorizationInfo().areActivitiesEnabled
    }

    static func makeState(from summary: StateSummaryResponse) -> DreamAttributes.ContentState {
        let firstStation = summary.pendingByStation.keys.sorted().first
        let firstParcel = firstStation.flatMap { summary.pendingByStation[$0]?.first }
        let noteText = summary.companionNote?.message.trimmingCharacters(in: .whitespacesAndNewlines)
        let fallbackNote: String
        switch summary.chibiPose {
        case "nap", "low_battery", "late_candle": fallbackNote = "先眯一会儿，有事叫我"
        case "parcel_wait", "parcel": fallbackNote = "有快递记得去拿哦"
        case "busy": fallbackNote = "我在忙，别忘了休息"
        case "snack": fallbackNote = "记得吃点东西补充能量"
        default: fallbackNote = "在等你回家"
        }
        return DreamAttributes.ContentState(
            pose: summary.chibiPose,
            companionNote: (noteText?.isEmpty == false ? noteText! : fallbackNote),
            pendingCount: summary.pendingParcelsCount,
            pickupCode: firstParcel?.pickupCode,
            stationName: firstStation,
            summaryText: summary.summaryText
        )
    }

    static func placeholderState() -> DreamAttributes.ContentState {
        DreamAttributes.ContentState(
            pose: "waiting",
            companionNote: AppBranding.fallbackLiveActivityNote,
            pendingCount: 0,
            pickupCode: nil,
            stationName: nil,
            summaryText: "已连接 \(AppBranding.appName)"
        )
    }

    @discardableResult
    func startOrUpdate(with state: DreamAttributes.ContentState, allowCreate: Bool = true) -> String {
        guard isSupportedAndEnabled else {
            return "系统未开启实时活动权限，请到 iPhone「设置 → \(AppBranding.appName) → 实时活动」打开"
        }

        let content = ActivityContent(state: state, staleDate: nil)
        let existing = Activity<DreamAttributes>.activities

        if let primary = existing.first {
            let extras = Array(existing.dropFirst())
            Task {
                await primary.update(content)
                for extra in extras {
                    await extra.end(nil, dismissalPolicy: .immediate)
                }
            }
            return "灵动岛已刷新 ✓"
        }

        guard allowCreate else {
            return "当前没有运行中的灵动岛"
        }

        let attributes = DreamAttributes(title: AppBranding.appName)
        do {
            _ = try Activity.request(attributes: attributes, content: content, pushType: nil)
            return "灵动岛已开启 ✓"
        } catch {
            print("Live Activity start error: \(error)")
            return "灵动岛开启失败：\(error.localizedDescription)"
        }
    }

    @discardableResult
    func sync(with summary: StateSummaryResponse, enabled: Bool? = nil) -> String {
        let shouldEnable = enabled ?? DreamConfigStore.shared.liveActivityEnabled
        guard shouldEnable else {
            stop()
            return "灵动岛已关闭"
        }
        let state = Self.makeState(from: summary)
        return startOrUpdate(with: state, allowCreate: true)
    }

    func stop() {
        let existing = Activity<DreamAttributes>.activities
        guard !existing.isEmpty else { return }
        Task {
            for act in existing {
                await act.end(nil, dismissalPolicy: .immediate)
            }
        }
    }
}
