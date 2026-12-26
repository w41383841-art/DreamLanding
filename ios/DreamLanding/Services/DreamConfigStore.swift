import Foundation
import WidgetKit

final class DreamConfigStore: ObservableObject {
    static let shared = DreamConfigStore()
    static let appGroupID = AppBranding.appGroupID

    private let defaults: UserDefaults

    @Published var serverURL: String {
        didSet { defaults.set(serverURL, forKey: "dl_server_url") }
    }
    @Published var bearerToken: String {
        didSet { defaults.set(bearerToken, forKey: "dl_bearer_token") }
    }
    @Published var deviceID: String {
        didSet { defaults.set(deviceID, forKey: "dl_device_id") }
    }
    @Published var fences: [FencePlace] {
        didSet { saveFences() }
    }
    @Published var stationFences: [StationFence] {
        didSet { saveStationFences() }
    }
    @Published var homeCity: String {
        didSet { defaults.set(homeCity, forKey: "dl_home_city") }
    }
    @Published var parcelNotifyEnabled: Bool {
        didSet { defaults.set(parcelNotifyEnabled, forKey: "dl_parcel_notify_enabled") }
    }
    @Published var liveActivityEnabled: Bool {
        didSet { defaults.set(liveActivityEnabled, forKey: "dl_live_activity_enabled") }
    }
    @Published var cachedSummary: StateSummaryResponse? {
        didSet { saveCachedSummary() }
    }

    private init() {
        self.defaults = UserDefaults(suiteName: Self.appGroupID) ?? .standard
        self.serverURL = defaults.string(forKey: "dl_server_url") ?? ""
        self.bearerToken = defaults.string(forKey: "dl_bearer_token") ?? ""
        self.homeCity = defaults.string(forKey: "dl_home_city") ?? ""
        if defaults.object(forKey: "dl_parcel_notify_enabled") == nil {
            self.parcelNotifyEnabled = true
        } else {
            self.parcelNotifyEnabled = defaults.bool(forKey: "dl_parcel_notify_enabled")
        }
        if defaults.object(forKey: "dl_live_activity_enabled") == nil {
            self.liveActivityEnabled = true
        } else {
            self.liveActivityEnabled = defaults.bool(forKey: "dl_live_activity_enabled")
        }
        if let savedDev = defaults.string(forKey: "dl_device_id"), !savedDev.isEmpty {
            self.deviceID = savedDev
        } else {
            let newID = "iphone-\(UUID().uuidString.prefix(8).lowercased())"
            defaults.set(newID, forKey: "dl_device_id")
            self.deviceID = newID
        }
        if let data = defaults.data(forKey: "dl_fences"),
           let decoded = try? JSONDecoder().decode([FencePlace].self, from: data) {
            self.fences = decoded
        } else {
            self.fences = []
        }
        if let sData = defaults.data(forKey: "dl_station_fences"),
           let sDecoded = try? JSONDecoder().decode([StationFence].self, from: sData) {
            self.stationFences = sDecoded
        } else {
            self.stationFences = []
        }
        if let data = defaults.data(forKey: "dl_cached_summary"),
           let decoded = try? JSONDecoder().decode(StateSummaryResponse.self, from: data) {
            self.cachedSummary = decoded
        } else {
            self.cachedSummary = nil
        }
    }

    var isConfigured: Bool {
        !serverURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
        !bearerToken.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var normalizedBaseURL: URL? {
        var raw = serverURL.trimmingCharacters(in: .whitespacesAndNewlines)
        if raw.hasSuffix("/") { raw.removeLast() }
        if !raw.hasPrefix("http://") && !raw.hasPrefix("https://") {
            raw = "http://\(raw)"
        }
        return URL(string: raw)
    }

    func applyConfigImport(rawText: String) -> Bool {
        let trimmed = rawText.trimmingCharacters(in: .whitespacesAndNewlines)
        if let url = URL(string: trimmed), url.scheme == "dreamlanding",
           let comps = URLComponents(url: url, resolvingAgainstBaseURL: false) {
            let items = comps.queryItems ?? []
            if let u = items.first(where: { $0.name == "url" })?.value { serverURL = u }
            if let t = items.first(where: { $0.name == "token" })?.value { bearerToken = t }
            return isConfigured
        }
        if let data = trimmed.data(using: .utf8),
           let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] {
            if let u = json["server_url"] as? String ?? json["url"] as? String { serverURL = u }
            if let t = json["bearer_token"] as? String ?? json["token"] as? String { bearerToken = t }
            return isConfigured
        }
        return false
    }

    private func saveFences() {
        if let data = try? JSONEncoder().encode(fences) {
            defaults.set(data, forKey: "dl_fences")
        }
    }

    private func saveStationFences() {
        if let data = try? JSONEncoder().encode(stationFences) {
            defaults.set(data, forKey: "dl_station_fences")
        }
    }

    // MARK: - 驿站围栏：从服务端拉取并合并进本地（保留已配好的经纬度）
    @MainActor
    func refreshStationFencesFromServer() async {
        guard isConfigured else { return }
        do {
            let records = try await DreamAPIClient.shared.listStationFences()
            mergeServerStationFences(records)
        } catch {
            // 离线/服务端不可用时保留本地缓存，不影响主流程
        }
    }

    /// 合并策略：
    /// - 按 serverId 找本地同一驿站 → 更新名字/半径/开关，经纬度不动（用户手动静默填的）
    /// - 服务端新出现的车站 → 若本地按 stationName 有同名记录就补绑定 serverId，否则以 0,0 占位（待用户在地图上选点）
    @MainActor
    func mergeServerStationFences(_ records: [StationFence.ServerRecord]) {
        var list = stationFences
        for rec in records {
            if let i = list.firstIndex(where: { $0.serverId == rec.id }) {
                list[i].stationName = rec.stationName
                list[i].radiusMeters = rec.radiusMeters
                list[i].enabled = rec.enabled
            } else if let j = list.firstIndex(where: { $0.serverId == nil && $0.stationName == rec.stationName }) {
                list[j].serverId = rec.id
                list[j].radiusMeters = rec.radiusMeters
                list[j].enabled = rec.enabled
            } else {
                var sf = StationFence(stationName: rec.stationName, latitude: 0, longitude: 0,
                                      radiusMeters: rec.radiusMeters, enabled: rec.enabled)
                sf.serverId = rec.id
                list.append(sf)
            }
        }
        // 服务端已删除的驿站：本地同步移除
        let serverIDs = Set(records.map { $0.id })
        list.removeAll { sf in
            if let sid = sf.serverId { return !serverIDs.contains(sid) }
            return false
        }
        stationFences = list
    }

    private var lastWidgetReloadSignature: String = ""
    private var lastWidgetReloadAt: Date = .distantPast

    private func saveCachedSummary() {
        guard let summary = cachedSummary, let data = try? JSONEncoder().encode(summary) else { return }
        defaults.set(data, forKey: "dl_cached_summary")

        let placeDict = summary.signals?["location.place"]?.value?.dictValue
        let placeSig = "\(placeDict?["poi"] ?? "")|\(placeDict?["place_name"] ?? "")"
        let stepsDict = summary.signals?["health.steps"]?.value?.dictValue
        let stepsSig = "\(summary.signals?["health.steps"]?.status ?? ""):\(stepsDict?["steps"] ?? "")"
        let sleepDict = summary.signals?["health.sleep"]?.value?.dictValue
        let sleepSig = "\(summary.signals?["health.sleep"]?.status ?? ""):\(sleepDict?["hours"] ?? "")"
        let sig = "\(summary.chibiPose)|\(summary.pendingParcelsCount)|\(placeSig)|\(stepsSig)|\(sleepSig)|\(summary.companionNote?.message ?? "")|\(summary.latestMood?.sticker ?? "")"

        let now = Date()
        if sig != lastWidgetReloadSignature || now.timeIntervalSince(lastWidgetReloadAt) > 300 {
            lastWidgetReloadSignature = sig
            lastWidgetReloadAt = now
            WidgetCenter.shared.reloadTimelines(ofKind: "DreamLandingWidget")
        }
    }
}
