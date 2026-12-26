import Foundation

struct SignalPayload: Codable {
    let status: String
    let value: AnyCodable?
    let observedAt: String

    enum CodingKeys: String, CodingKey {
        case status
        case value
        case observedAt = "observed_at"
    }
}

struct ReportEnvelope: Codable {
    let schemaVersion: String
    let reportId: String
    let deviceId: String
    let ts: String
    let triggerReason: String
    let signals: [String: SignalPayload]

    enum CodingKeys: String, CodingKey {
        case schemaVersion = "schema_version"
        case reportId = "report_id"
        case deviceId = "device_id"
        case ts
        case triggerReason = "trigger_reason"
        case signals
    }
}

struct ParcelItem: Codable, Identifiable, Hashable {
    let id: String
    let pickupCode: String
    let stationName: String
    let courier: String
    let rawText: String
    let source: String
    let status: String
    let createdAt: String
    let pickedAt: String?

    enum CodingKeys: String, CodingKey {
        case id
        case pickupCode = "pickup_code"
        case stationName = "station_name"
        case courier
        case rawText = "raw_text"
        case source
        case status
        case createdAt = "created_at"
        case pickedAt = "picked_at"
    }
}

struct ParcelsResponse: Codable {
    let items: [ParcelItem]
    let count: Int
}

struct MoodNote: Codable {
    let id: Int?
    let sticker: String
    let note: String
    let createdAt: String

    enum CodingKeys: String, CodingKey {
        case id, sticker, note
        case createdAt = "created_at"
    }
}

struct CompanionNote: Codable {
    let id: Int?
    let message: String
    let createdAt: String
    let readAt: String?

    enum CodingKeys: String, CodingKey {
        case id, message
        case createdAt = "created_at"
        case readAt = "read_at"
    }
}

struct PendingParcelBrief: Codable, Identifiable {
    let id: String
    let pickupCode: String
    let courier: String
    let createdAt: String

    enum CodingKeys: String, CodingKey {
        case id
        case pickupCode = "pickup_code"
        case courier
        case createdAt = "created_at"
    }
}

struct StateSummaryResponse: Codable {
    let updatedAt: String
    let chibiPose: String
    let signals: [String: SignalStateEntry]?
    let pendingParcelsCount: Int
    let pendingByStation: [String: [PendingParcelBrief]]
    let todos: [TodoItem]?
    let pendingTodosCount: Int?
    let periodSummary: PeriodSummary?
    let shiftSummary: ShiftSummary?
    let latestMood: MoodNote?
    let companionNote: CompanionNote?
    let summaryText: String
    let weather: WeatherInfo?
    let home: HomeSummary?
    let sleepStatus: SleepStatusInfo?

    enum CodingKeys: String, CodingKey {
        case updatedAt = "updated_at"
        case chibiPose = "chibi_pose"
        case signals
        case pendingParcelsCount = "pending_parcels_count"
        case pendingByStation = "pending_by_station"
        case todos
        case pendingTodosCount = "pending_todos_count"
        case periodSummary = "period_summary"
        case shiftSummary = "shift_summary"
        case latestMood = "latest_mood"
        case companionNote = "companion_note"
        case summaryText = "summary_text"
        case weather
        case home
        case sleepStatus = "sleep_status"
    }
}

/// 实时天气（服务端基于粗坐标拉取 Open-Meteo）
struct WeatherHourlyItem: Codable, Identifiable {
    let time: String
    let temp: Double?
    let condition: String
    let icon: String
    let code: Int?
    let precipProb: Int?

    var id: String { time }

    enum CodingKeys: String, CodingKey {
        case time, temp, condition, icon, code
        case precipProb = "precip_prob"
    }
}

struct WeatherDailyItem: Codable, Identifiable {
    let date: String
    let condition: String
    let icon: String
    let code: Int?
    let tempMax: Double?
    let tempMin: Double?
    let precipProb: Int?

    var id: String { date }

    enum CodingKeys: String, CodingKey {
        case date, condition, icon, code
        case tempMax = "temp_max"
        case tempMin = "temp_min"
        case precipProb = "precip_prob"
    }
}

struct WeatherInfo: Codable {
    let ok: Bool
    let provider: String?
    let latApprox: Double?
    let lonApprox: Double?
    let updatedAt: String?
    let timezone: String?
    let temp: Double?
    let feelsLike: Double?
    let humidity: Int?
    let windKmh: Double?
    let weatherCode: Int?
    let isDay: Bool?
    let condition: String
    let icon: String
    let tempMin: Double?
    let tempMax: Double?
    let precipProb: Int?
    let tip: String?
    let hourly: [WeatherHourlyItem]?
    let daily: [WeatherDailyItem]?

    enum CodingKeys: String, CodingKey {
        case ok, provider, timezone, temp, humidity, condition, icon, tip, hourly, daily
        case latApprox = "lat_approx"
        case lonApprox = "lon_approx"
        case updatedAt = "updated_at"
        case feelsLike = "feels_like"
        case windKmh = "wind_kmh"
        case weatherCode = "weather_code"
        case isDay = "is_day"
        case tempMin = "temp_min"
        case tempMax = "temp_max"
        case precipProb = "precip_prob"
    }
}

/// 睡眠/唤醒状态（服务端汇总：HealthKit 优先，否则手动标记 / 手机夜间静默推测）
struct SleepLastNight: Codable {
    let source: String?
    let hours: Double?
    let isInferred: Bool?
    let confidence: String?
    let startHm: String?
    let endHm: String?
    let wakesCount: Int?
    let wakeHms: [String]?

    enum CodingKeys: String, CodingKey {
        case source, hours, confidence
        case isInferred = "is_inferred"
        case startHm = "start_hm"
        case endHm = "end_hm"
        case wakesCount = "wakes_count"
        case wakeHms = "wake_hms"
    }
}

struct SleepStatusInfo: Codable {
    let enabled: Bool?
    let state: String?
    let isInferredState: Bool?
    let stateSince: String?
    let stateSinceHm: String?
    let silentMinutes: Int?
    let isCharging: Bool?
    let lastNight: SleepLastNight?
    let summaryLine: String?

    enum CodingKeys: String, CodingKey {
        case enabled, state
        case isInferredState = "is_inferred_state"
        case stateSince = "state_since"
        case stateSinceHm = "state_since_hm"
        case silentMinutes = "silent_minutes"
        case isCharging = "is_charging"
        case lastNight = "last_night"
        case summaryLine = "summary_line"
    }

    var stateLabel: String {
        switch state {
        case "asleep": return "已标记入睡"
        case "probably_asleep": return "可能已睡着"
        default: return "清醒中"
        }
    }
}

/// 家状态摘要（Phase 4：8795 汇总 Home Assistant 快照）
struct HomeSummary: Codable {
    let ok: Bool
    let line: String
    let snapshot: HomeSnapshot?

    init(ok: Bool, line: String, snapshot: HomeSnapshot? = nil) {
        self.ok = ok
        self.line = line
        self.snapshot = snapshot
    }
}

struct HomeSnapshot: Codable {
    let lights: HomeLightsInfo?
    let tv: HomeTVInfo?
    let vacuum: HomeVacuumInfo?
    let petkitSummary: HomePetkitSummary?
    let windows: HomeWindowsInfo?
    let doorbellSummary: HomeDoorbellSummary?

    enum CodingKeys: String, CodingKey {
        case lights, tv, vacuum, windows
        case petkitSummary = "petkit_summary"
        case doorbellSummary = "doorbell_summary"
    }
}

struct HomeLightsInfo: Codable {
    let total: Int?
    let on: Int?
    let onNames: [String]?

    enum CodingKeys: String, CodingKey {
        case total, on
        case onNames = "on_names"
    }
}

struct HomeTVInfo: Codable {
    let entityId: String?
    let name: String?
    let state: String?

    enum CodingKeys: String, CodingKey {
        case name, state
        case entityId = "entity_id"
    }
}

struct HomeVacuumInfo: Codable {
    let entityId: String?
    let name: String?
    let state: String?
    let lastCleanEnd: String?
    let lastCleanDays: Int?
    let cleanOverdue: Bool?

    enum CodingKeys: String, CodingKey {
        case name, state
        case entityId = "entity_id"
        case lastCleanEnd = "last_clean_end"
        case lastCleanDays = "last_clean_days"
        case cleanOverdue = "clean_overdue"
    }
}

struct HomePetkitSummary: Codable {
    let state: String?
    let error: String?
    let occupied: Bool?
    let wastebinFilled: Bool?
    let sandLack: Bool?
    let litterLevel: Int?
    let litterWeight: String?
    let n50Days: Int?
    let n60Days: Int?
    let lastUsedBy: String?
    let timesUsed: Int?
    let alerts: [String]?

    enum CodingKeys: String, CodingKey {
        case state, error, occupied, alerts
        case wastebinFilled = "wastebin_filled"
        case sandLack = "sand_lack"
        case litterLevel = "litter_level"
        case litterWeight = "litter_weight"
        case n50Days = "n50_days"
        case n60Days = "n60_days"
        case lastUsedBy = "last_used_by"
        case timesUsed = "times_used"
    }
}

struct HomeWindowsInfo: Codable {
    let total: Int?
    let open: Int?
    let openNames: [String]?

    enum CodingKeys: String, CodingKey {
        case total, open
        case openNames = "open_names"
    }
}

struct HomeDoorbellSummary: Codable {
    let battery: Int?
    let sdStatus: String?

    enum CodingKeys: String, CodingKey {
        case battery
        case sdStatus = "sd_status"
    }
}

struct SignalStateEntry: Codable {
    let status: String
    let value: AnyCodable?
    let observedAt: String?
    let updatedAt: String?

    enum CodingKeys: String, CodingKey {
        case status, value
        case observedAt = "observed_at"
        case updatedAt = "updated_at"
    }
}

struct FencePlace: Codable, Identifiable, Hashable {
    var id: UUID = UUID()
    var name: String
    var latitude: Double
    var longitude: Double
    var radiusMeters: Double
    var isHome: Bool
    var city: String? = nil
    var category: String? = nil // "home" | "custom"
    var enabled: Bool = true
    var priority: Int = 1 // 2=高频常驻, 1=普通

    init(
        id: UUID = UUID(),
        name: String,
        latitude: Double,
        longitude: Double,
        radiusMeters: Double,
        isHome: Bool = false,
        city: String? = nil,
        category: String? = nil,
        enabled: Bool = true,
        priority: Int = 1
    ) {
        self.id = id
        self.name = name
        self.latitude = latitude
        self.longitude = longitude
        self.radiusMeters = radiusMeters
        self.isHome = isHome
        self.city = city
        self.category = category
        self.enabled = enabled
        self.priority = priority
    }

    enum CodingKeys: String, CodingKey {
        case id, name, latitude, longitude, radiusMeters, isHome, city, category, enabled, priority
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(UUID.self, forKey: .id) ?? UUID()
        name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
        latitude = try c.decodeIfPresent(Double.self, forKey: .latitude) ?? 0
        longitude = try c.decodeIfPresent(Double.self, forKey: .longitude) ?? 0
        radiusMeters = try c.decodeIfPresent(Double.self, forKey: .radiusMeters) ?? 200
        isHome = try c.decodeIfPresent(Bool.self, forKey: .isHome) ?? false
        city = try c.decodeIfPresent(String.self, forKey: .city)
        category = try c.decodeIfPresent(String.self, forKey: .category)
        enabled = try c.decodeIfPresent(Bool.self, forKey: .enabled) ?? true
        priority = try c.decodeIfPresent(Int.self, forKey: .priority) ?? (isHome ? 2 : 1)
    }
}

struct StationFence: Codable, Identifiable, Hashable {
    var id: UUID = UUID()
    var stationName: String
    var latitude: Double = 0
    var longitude: Double = 0
    var radiusMeters: Double = 150
    var enabled: Bool = true
    /// 服务端 station_fences.id（用户手动建点后上传/绑定）
    var serverId: Int? = nil

    init(id: UUID = UUID(), stationName: String, latitude: Double = 0, longitude: Double = 0,
         radiusMeters: Double = 150, enabled: Bool = true, serverId: Int? = nil) {
        self.id = id
        self.stationName = stationName
        self.latitude = latitude
        self.longitude = longitude
        self.radiusMeters = radiusMeters
        self.enabled = enabled
        self.serverId = serverId
    }

    enum CodingKeys: String, CodingKey {
        case id, stationName, latitude, longitude, radiusMeters, enabled, serverId
    }

    // 容错解码：旧版本存下来的 JSON 没有 enabled / serverId 字段
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(UUID.self, forKey: .id) ?? UUID()
        stationName = try c.decodeIfPresent(String.self, forKey: .stationName) ?? ""
        latitude = try c.decodeIfPresent(Double.self, forKey: .latitude) ?? 0
        longitude = try c.decodeIfPresent(Double.self, forKey: .longitude) ?? 0
        radiusMeters = try c.decodeIfPresent(Double.self, forKey: .radiusMeters) ?? 150
        enabled = try c.decodeIfPresent(Bool.self, forKey: .enabled) ?? true
        serverId = try c.decodeIfPresent(Int.self, forKey: .serverId)
    }

    /// 服务端 /api/station_fences 返回的一条记录
    struct ServerRecord: Codable, Hashable {
        let id: Int
        let name: String
        let stationName: String
        let radiusMeters: Double
        let enabled: Bool

        enum CodingKeys: String, CodingKey {
            case id, name, enabled
            case stationName = "station_name"
            case radiusMeters = "radius_meters"
        }

        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            id = try c.decode(Int.self, forKey: .id)
            name = try c.decodeIfPresent(String.self, forKey: .name) ?? ""
            stationName = try c.decodeIfPresent(String.self, forKey: .stationName) ?? name
            radiusMeters = try c.decodeIfPresent(Double.self, forKey: .radiusMeters) ?? 150
            if let b = try? c.decode(Bool.self, forKey: .enabled) {
                enabled = b
            } else if let n = try? c.decode(Int.self, forKey: .enabled) {
                enabled = n != 0
            } else {
                enabled = true
            }
        }
    }
}

struct TodoItem: Codable, Identifiable, Hashable {
    let id: Int
    let title: String
    let dueText: String?
    let prio: Int
    let done: Bool
    let createdAt: String
    let doneAt: String?

    enum CodingKeys: String, CodingKey {
        case id, title, prio, done
        case dueText = "due_text"
        case createdAt = "created_at"
        case doneAt = "done_at"
    }
}

struct PeriodRecord: Codable, Identifiable, Hashable {
    let id: Int
    let startDate: String
    let endDate: String?
    let note: String?
    let createdAt: String

    enum CodingKeys: String, CodingKey {
        case id, note
        case startDate = "start_date"
        case endDate = "end_date"
        case createdAt = "created_at"
    }
}

struct PeriodSummary: Codable {
    let count: Int
    let latest: PeriodRecord?
    let avgCycleDays: Int?
    let predictedNextStart: String?

    enum CodingKeys: String, CodingKey {
        case count, latest
        case avgCycleDays = "avg_cycle_days"
        case predictedNextStart = "predicted_next_start"
    }
}

struct MoodStickerOption: Identifiable {
    let id: String
    let emoji: String
    let title: String
}

enum MoodPresets {
    static let all: [MoodStickerOption] = [
        MoodStickerOption(id: "happy", emoji: "✨", title: "开心冒泡"),
        MoodStickerOption(id: "sleepy", emoji: "🌙", title: "想睡觉了"),
        MoodStickerOption(id: "tired", emoji: "🧸", title: "求抱抱"),
        MoodStickerOption(id: "exhausted", emoji: "😫", title: "累趴了"),
        MoodStickerOption(id: "sad", emoji: "😢", title: "伤心"),
        MoodStickerOption(id: "angry", emoji: "😤", title: "生气"),
        MoodStickerOption(id: "snack", emoji: "🍵", title: "喝奶茶中"),
        MoodStickerOption(id: "busy", emoji: "📝", title: "忙一会儿"),
        MoodStickerOption(id: "miss", emoji: "🌟", title: "想你了")
    ]
}

/// Lightweight type-erased Codable wrapper for JSON values.
struct AnyCodable: Codable {
    let value: Any

    init(_ value: Any) {
        self.value = value
    }

    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        if container.decodeNil() {
            value = NSNull()
        } else if let b = try? container.decode(Bool.self) {
            value = b
        } else if let i = try? container.decode(Int.self) {
            value = i
        } else if let d = try? container.decode(Double.self) {
            value = d
        } else if let s = try? container.decode(String.self) {
            value = s
        } else if let arr = try? container.decode([AnyCodable].self) {
            value = arr.map { $0.value }
        } else if let dict = try? container.decode([String: AnyCodable].self) {
            value = dict.mapValues { $0.value }
        } else {
            throw DecodingError.dataCorruptedError(in: container, debugDescription: "Unsupported JSON type")
        }
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        switch value {
        case is NSNull:
            try container.encodeNil()
        case let b as Bool:
            try container.encode(b)
        case let i as Int:
            try container.encode(i)
        case let d as Double:
            try container.encode(d)
        case let s as String:
            try container.encode(s)
        case let arr as [Any]:
            try container.encode(arr.map { AnyCodable($0) })
        case let dict as [String: Any]:
            try container.encode(dict.mapValues { AnyCodable($0) })
        default:
            try container.encode(String(describing: value))
        }
    }

    var dictValue: [String: Any]? { value as? [String: Any] }
}

struct SmartHomeDevice: Codable, Identifiable {
    let entityId: String
    let name: String
    let domain: String
    let state: String
    let unit: String
    let icon: String

    var id: String { entityId }

    enum CodingKeys: String, CodingKey {
        case entityId = "entity_id"
        case name, domain, state, unit, icon
    }
}

struct SmartHomeStateResponse: Codable {
    let ok: Bool
    let provider: String
    let configured: Bool
    let status: String
    let message: String
    let devices: [SmartHomeDevice]
}

// MARK: - Smart Home Rooms View (GET /api/extensions/smarthome/rooms)

struct SmartHomeRoomDevice: Codable, Identifiable, Hashable {
    let entityId: String
    let name: String
    let state: String
    let on: Bool
    let isLight: Bool?
    let available: Bool

    var id: String { entityId }

    enum CodingKeys: String, CodingKey {
        case entityId = "entity_id"
        case name, state, on
        case isLight = "is_light"
        case available
    }
}

struct SmartHomeCover: Codable, Identifiable, Hashable {
    let entityId: String
    let name: String
    let state: String
    let kind: String
    let position: Int?
    let available: Bool

    var id: String { entityId }

    enum CodingKeys: String, CodingKey {
        case entityId = "entity_id"
        case name, state, kind, position, available
    }

    var kindLabel: String {
        kind == "window_opener" ? "开窗器" : "窗帘"
    }
    var iconName: String {
        kind == "window_opener" ? "window.vertical.open" : "curtains.closed"
    }
}

struct SmartHomeRoom: Codable, Identifiable, Hashable {
    let name: String
    let lights: [SmartHomeRoomDevice]
    let keys: [SmartHomeRoomDevice]
    let covers: [SmartHomeCover]

    var id: String { name }
    var itemCount: Int { lights.count + keys.count + covers.count }
}

struct SmartHomeRoomsSummary: Codable, Hashable {
    let lightsTotal: Int
    let lightsOn: Int

    enum CodingKeys: String, CodingKey {
        case lightsTotal = "lights_total"
        case lightsOn = "lights_on"
    }
}

struct SmartHomePetkitButton: Codable, Identifiable, Hashable {
    let entityId: String
    let name: String
    let state: String

    var id: String { entityId }
    enum CodingKeys: String, CodingKey {
        case entityId = "entity_id"
        case name, state
    }
}

struct SmartHomePetkitSensors: Codable, Hashable {
    let litterLevel: Int?
    let litterWeight: Double?
    let sandLack: Bool?
    let wastebinFilled: Bool?
    let toiletOccupied: Bool?
    let weightError: Bool?
    let n50Days: Int?
    let n60Days: Int?
    let timesUsed: Int?
    let lastUsedBy: String?
    let error: String?

    enum CodingKeys: String, CodingKey {
        case litterLevel = "litter_level"
        case litterWeight = "litter_weight"
        case sandLack = "sand_lack"
        case wastebinFilled = "wastebin_filled"
        case toiletOccupied = "toilet_occupied"
        case weightError = "weight_error"
        case n50Days = "n50_days"
        case n60Days = "n60_days"
        case timesUsed = "times_used"
        case lastUsedBy = "last_used_by"
        case error
    }

    var alertMessages: [String] {
        var list: [String] = []
        if wastebinFilled == true { list.append("集便盒已满") }
        if sandLack == true { list.append("猫砂不足") }
        if weightError == true { list.append("称重异常") }
        if let n50 = n50Days, n50 <= 0 { list.append("N50 除味已到期") }
        if let n60 = n60Days, n60 == 0 { list.append("N60 除味已到期") }
        if list.isEmpty, let err = error, !err.isEmpty { list.append(err) }
        return list
    }

    var hasAlert: Bool { !alertMessages.isEmpty }
}

struct SmartHomePetkit: Codable, Hashable {
    let maintenance: Bool
    let buttons: [SmartHomePetkitButton]
    let sensors: SmartHomePetkitSensors

    func button(suffix: String) -> SmartHomePetkitButton? {
        buttons.first { $0.entityId.hasSuffix(suffix) }
    }
}

struct SmartHomeVacuum: Codable, Hashable {
    let entityId: String
    let state: String
    let battery: Int?
    let friendlyName: String

    enum CodingKeys: String, CodingKey {
        case entityId = "entity_id"
        case state, battery
        case friendlyName = "friendly_name"
    }
}

struct SmartHomeClientConfig: Codable, Hashable {
    let vacuumButtonPrefix: String?
    let vacuumDefaultMode: String?
    let wateringEntityId: String?
    let wateringState: String?

    enum CodingKeys: String, CodingKey {
        case vacuumButtonPrefix = "vacuum_button_prefix"
        case vacuumDefaultMode = "vacuum_default_mode"
        case wateringEntityId = "watering_entity_id"
        case wateringState = "watering_state"
    }
}

struct SmartHomeRoomsResponse: Codable {
    let ok: Bool
    let configured: Bool
    let generatedAt: String?
    let rooms: [SmartHomeRoom]
    let summary: SmartHomeRoomsSummary?
    let petkit: SmartHomePetkit?
    let vacuum: SmartHomeVacuum?
    let vacuumCurrentRoom: String?
    let clientConfig: SmartHomeClientConfig?

    enum CodingKeys: String, CodingKey {
        case ok, configured
        case generatedAt = "generated_at"
        case rooms, summary, petkit, vacuum
        case vacuumCurrentRoom = "vacuum_current_room"
        case clientConfig = "client_config"
    }
}

struct SmartHomeAllLightsOffResponse: Codable {
    let ok: Bool
    let turnedOff: Int
    let candidates: Int?

    enum CodingKeys: String, CodingKey {
        case ok
        case turnedOff = "turned_off"
        case candidates
    }
}

// MARK: - 排班表 (Shifts)

struct ShiftItem: Codable, Identifiable, Hashable {
    let shiftDate: String
    let rawLabel: String
    let shiftType: String
    let shortLabel: String
    let specialTag: String
    let isRest: Bool
    let note: String
    let source: String
    let updatedAt: String?

    var id: String { shiftDate }

    var displayLabel: String {
        shortLabel.isEmpty ? rawLabel : shortLabel
    }

    var specialBadgeText: String? {
        switch specialTag {
        case "early_pregnancy": return "早孕"
        case "endocrine": return "内分泌"
        default: return nil
        }
    }

    enum CodingKeys: String, CodingKey {
        case shiftDate = "shift_date"
        case rawLabel = "raw_label"
        case shiftType = "shift_type"
        case shortLabel = "short_label"
        case specialTag = "special_tag"
        case isRest = "is_rest"
        case note, source
        case updatedAt = "updated_at"
    }
}

struct ShiftSummary: Codable {
    let totalCount: Int
    let latestDate: String?
    let today: ShiftItem?
    let tomorrow: ShiftItem?
    let upcoming: [ShiftItem]

    enum CodingKeys: String, CodingKey {
        case totalCount = "total_count"
        case latestDate = "latest_date"
        case today, tomorrow, upcoming
    }
}

struct ShiftsListResponse: Codable {
    let items: [ShiftItem]
    let count: Int
    let summary: ShiftSummary
}

struct ShiftBulkSaveItem: Encodable {
    let shift_date: String
    let raw_label: String
    let is_rest: Bool?
    let note: String?
    let source: String?
}

struct ShiftBulkSaveResponse: Codable {
    let ok: Bool
    let savedCount: Int
    let items: [ShiftItem]
    let summary: ShiftSummary

    enum CodingKeys: String, CodingKey {
        case ok
        case savedCount = "saved_count"
        case items, summary
    }
}
