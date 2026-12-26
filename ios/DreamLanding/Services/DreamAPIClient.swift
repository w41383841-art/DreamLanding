import Foundation

enum DreamAPIError: LocalizedError {
    case notConfigured
    case badStatus(Int, String)

    var errorDescription: String? {
        switch self {
        case .notConfigured:
            return "请先在设置中填写 Mac 服务端地址与 Token"
        case .badStatus(let code, let body):
            return "服务端返回 HTTP \(code): \(body)"
        }
    }
}

final class DreamAPIClient {
    static let shared = DreamAPIClient()
    private let session: URLSession

    private init() {
        let cfg = URLSessionConfiguration.default
        cfg.timeoutIntervalForRequest = 12
        cfg.timeoutIntervalForResource = 20
        self.session = URLSession(configuration: cfg)
    }

    private func makeRequest(path: String, method: String = "GET", body: Data? = nil, auth: Bool = true) throws -> URLRequest {
        let store = DreamConfigStore.shared
        guard let base = store.normalizedBaseURL,
              let url = URL(string: path, relativeTo: base) else {
            throw DreamAPIError.notConfigured
        }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if auth {
            let token = store.bearerToken.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !token.isEmpty else { throw DreamAPIError.notConfigured }
            req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        req.httpBody = body
        return req
    }

    private func perform<T: Decodable>(_ req: URLRequest, as type: T.Type) async throws -> T {
        let (data, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard (200..<300).contains(status) else {
            let msg = String(data: data, encoding: .utf8) ?? ""
            throw DreamAPIError.badStatus(status, msg)
        }
        return try JSONDecoder().decode(T.self, from: data)
    }

    func checkHealth() async throws -> Bool {
        let req = try makeRequest(path: "/health", auth: false)
        let (data, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard status == 200 else {
            throw DreamAPIError.badStatus(status, String(data: data, encoding: .utf8) ?? "")
        }
        return true
    }

    func fetchSummary() async throws -> StateSummaryResponse {
        let req = try makeRequest(path: "/api/state/summary")
        let summary = try await perform(req, as: StateSummaryResponse.self)
        await MainActor.run {
            DreamConfigStore.shared.cachedSummary = summary
            LiveActivityManager.shared.sync(with: summary)
        }
        return summary
    }

    func sendReport(_ envelope: ReportEnvelope) async throws {
        let data = try JSONEncoder().encode(envelope)
        let req = try makeRequest(path: "/api/report", method: "POST", body: data)
        let (respData, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard (200..<300).contains(status) else {
            throw DreamAPIError.badStatus(status, String(data: respData, encoding: .utf8) ?? "")
        }
    }

    func listParcels(status: String? = nil) async throws -> [ParcelItem] {
        let path = status == nil ? "/api/parcels" : "/api/parcels?status=\(status!)"
        let req = try makeRequest(path: path)
        return try await perform(req, as: ParcelsResponse.self).items
    }

    func addParcel(pickupCode: String, stationName: String, courier: String = "", rawText: String = "", source: String = "ocr") async throws -> ParcelItem {
        struct Body: Encodable {
            let pickup_code: String
            let station_name: String
            let courier: String
            let raw_text: String
            let source: String
        }
        struct Resp: Decodable { let item: ParcelItem }
        let data = try JSONEncoder().encode(Body(pickup_code: pickupCode, station_name: stationName, courier: courier, raw_text: rawText, source: source))
        let req = try makeRequest(path: "/api/parcels", method: "POST", body: data)
        return try await perform(req, as: Resp.self).item
    }

    func markParcelPicked(id: String, picked: Bool) async throws -> ParcelItem {
        struct Body: Encodable { let status: String }
        struct Resp: Decodable { let item: ParcelItem }
        let data = try JSONEncoder().encode(Body(status: picked ? "picked" : "pending"))
        let req = try makeRequest(path: "/api/parcels/\(id)", method: "PATCH", body: data)
        return try await perform(req, as: Resp.self).item
    }

    func deleteParcel(id: String) async throws {
        let req = try makeRequest(path: "/api/parcels/\(id)", method: "DELETE")
        let (data, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard (200..<300).contains(status) else {
            throw DreamAPIError.badStatus(status, String(data: data, encoding: .utf8) ?? "")
        }
    }

    func sendMood(sticker: String, note: String) async throws {
        struct Body: Encodable { let sticker: String; let note: String }
        let data = try JSONEncoder().encode(Body(sticker: sticker, note: note))
        let req = try makeRequest(path: "/api/mood", method: "POST", body: data)
        let (respData, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard (200..<300).contains(status) else {
            throw DreamAPIError.badStatus(status, String(data: respData, encoding: .utf8) ?? "")
        }
    }

    func fetchSmartHome() async throws -> SmartHomeStateResponse {
        let req = try makeRequest(path: "/api/extensions/smarthome")
        return try await perform(req, as: SmartHomeStateResponse.self)
    }

    func fetchSmartHomeRooms() async throws -> SmartHomeRoomsResponse {
        let req = try makeRequest(path: "/api/extensions/smarthome/rooms")
        return try await perform(req, as: SmartHomeRoomsResponse.self)
    }

    func smartHomeAction(entityId: String, service: String, data: [String: Any]? = nil) async throws {
        var payload: [String: Any] = ["entity_id": entityId, "service": service]
        if let data = data, !data.isEmpty {
            payload["data"] = data
        }
        let body = try JSONSerialization.data(withJSONObject: payload)
        let req = try makeRequest(path: "/api/extensions/smarthome/action", method: "POST", body: body)
        let (respData, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard (200..<300).contains(status) else {
            throw DreamAPIError.badStatus(status, String(data: respData, encoding: .utf8) ?? "")
        }
    }

    func smartHomeAllLightsOff() async throws -> SmartHomeAllLightsOffResponse {
        let req = try makeRequest(
            path: "/api/extensions/smarthome/all_lights_off",
            method: "POST",
            body: Data("{}".utf8)
        )
        return try await perform(req, as: SmartHomeAllLightsOffResponse.self)
    }

    func triggerSmartHomeAction(entityId: String, service: String = "toggle") async throws {
        struct Body: Encodable {
            let entity_id: String
            let service: String
        }
        let data = try JSONEncoder().encode(Body(entity_id: entityId, service: service))
        let req = try makeRequest(path: "/api/extensions/smarthome/action", method: "POST", body: data)
        let (respData, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard (200..<300).contains(status) else {
            throw DreamAPIError.badStatus(status, String(data: respData, encoding: .utf8) ?? "")
        }
    }

    // ---- Todos ----
    func listTodos() async throws -> [TodoItem] {
        struct Resp: Decodable { let items: [TodoItem] }
        let req = try makeRequest(path: "/api/todos")
        return try await perform(req, as: Resp.self).items
    }

    func createTodo(title: String, dueText: String? = nil, prio: Int = 2) async throws -> TodoItem {
        struct Body: Encodable {
            let title: String
            let due_text: String?
            let prio: Int
        }
        struct Resp: Decodable { let item: TodoItem }
        let data = try JSONEncoder().encode(Body(title: title, due_text: dueText, prio: prio))
        let req = try makeRequest(path: "/api/todos", method: "POST", body: data)
        return try await perform(req, as: Resp.self).item
    }

    func toggleTodo(id: Int, done: Bool) async throws -> TodoItem {
        struct Body: Encodable { let done: Bool }
        struct Resp: Decodable { let item: TodoItem }
        let data = try JSONEncoder().encode(Body(done: done))
        let req = try makeRequest(path: "/api/todos/\(id)", method: "PATCH", body: data)
        return try await perform(req, as: Resp.self).item
    }

    func deleteTodo(id: Int) async throws {
        let req = try makeRequest(path: "/api/todos/\(id)", method: "DELETE")
        let (respData, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard (200..<300).contains(status) else {
            throw DreamAPIError.badStatus(status, String(data: respData, encoding: .utf8) ?? "")
        }
    }

    // ---- Periods ----
    func listPeriods() async throws -> (items: [PeriodRecord], summary: PeriodSummary) {
        struct Resp: Decodable {
            let items: [PeriodRecord]
            let summary: PeriodSummary
        }
        let req = try makeRequest(path: "/api/periods")
        let r = try await perform(req, as: Resp.self)
        return (r.items, r.summary)
    }

    func createPeriod(startDate: String, endDate: String? = nil, note: String? = nil) async throws -> PeriodRecord {
        struct Body: Encodable {
            let start_date: String
            let end_date: String?
            let note: String?
        }
        struct Resp: Decodable { let item: PeriodRecord }
        let data = try JSONEncoder().encode(Body(start_date: startDate, end_date: endDate, note: note))
        let req = try makeRequest(path: "/api/periods", method: "POST", body: data)
        return try await perform(req, as: Resp.self).item
    }

    func deletePeriod(id: Int) async throws {
        let req = try makeRequest(path: "/api/periods/\(id)", method: "DELETE")
        let (respData, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard (200..<300).contains(status) else {
            throw DreamAPIError.badStatus(status, String(data: respData, encoding: .utf8) ?? "")
        }
    }

    // MARK: - 驿站围栏（station_fences）

    func listStationFences() async throws -> [StationFence.ServerRecord] {
        struct Resp: Decodable { let items: [StationFence.ServerRecord] }
        let req = try makeRequest(path: "/api/station_fences", method: "GET")
        return try await perform(req, as: Resp.self).items
    }

    func createStationFence(stationName: String, radiusMeters: Double = 150, enabled: Bool = true) async throws -> StationFence.ServerRecord {
        struct Body: Encodable {
            let station_name: String
            let radius_meters: Double
            let enabled: Bool
        }
        struct Resp: Decodable { let item: StationFence.ServerRecord }
        let data = try JSONEncoder().encode(Body(station_name: stationName, radius_meters: radiusMeters, enabled: enabled))
        let req = try makeRequest(path: "/api/station_fences", method: "POST", body: data)
        return try await perform(req, as: Resp.self).item
    }

    func updateStationFence(id: Int, stationName: String? = nil, radiusMeters: Double? = nil, enabled: Bool? = nil) async throws -> StationFence.ServerRecord {
        struct Body: Encodable {
            let station_name: String?
            let radius_meters: Double?
            let enabled: Bool?
        }
        struct Resp: Decodable { let item: StationFence.ServerRecord }
        let data = try JSONEncoder().encode(Body(station_name: stationName, radius_meters: radiusMeters, enabled: enabled))
        let req = try makeRequest(path: "/api/station_fences/\(id)", method: "PATCH", body: data)
        return try await perform(req, as: Resp.self).item
    }

    func deleteStationFence(id: Int) async throws {
        let req = try makeRequest(path: "/api/station_fences/\(id)", method: "DELETE")
        let (respData, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard (200..<300).contains(status) else {
            throw DreamAPIError.badStatus(status, String(data: respData, encoding: .utf8) ?? "")
        }
    }

    // MARK: - 经期批量幂等同步（HealthKit <-> Server）

    struct PeriodSyncItem: Encodable {
        let start_date: String
        let end_date: String?
        let note: String?
    }

    struct PeriodSyncResponse: Decodable {
        let ok: Bool
        let inserted: Int
        let updated: Int
        let items: [PeriodRecord]
        let summary: PeriodSummary
    }

    func syncPeriods(records: [PeriodSyncItem], source: String = "healthkit") async throws -> PeriodSyncResponse {
        struct Body: Encodable {
            let items: [PeriodSyncItem]
            let source: String
        }
        let data = try JSONEncoder().encode(Body(items: records, source: source))
        let req = try makeRequest(path: "/api/periods/sync", method: "POST", body: data)
        return try await perform(req, as: PeriodSyncResponse.self)
    }

    // MARK: - 短信提取与 Mac chat.db 守护状态

    struct SmsIngestResponse: Decodable {
        let ok: Bool
        let matched: Int
        let created: Int
        let items: [ParcelItem]

        var parsedCount: Int { matched }
        var insertedCount: Int { created }
    }

    func ingestSms(text: String, sender: String? = nil, source: String = "ios_shortcut") async throws -> SmsIngestResponse {
        struct Body: Encodable {
            let text: String
            let sender: String?
            let source: String
        }
        let data = try JSONEncoder().encode(Body(text: text, sender: sender, source: source))
        let req = try makeRequest(path: "/api/parcels/ingest_sms", method: "POST", body: data)
        return try await perform(req, as: SmsIngestResponse.self)
    }

    struct SmsWatcherStatus: Decodable {
        let enabled: Bool
        let status: String
        let lastRowId: Int?
        let ingestedTotal: Int?
        let error: String?
        let hint: String?

        var running: Bool {
            enabled && (status == "ok" || status == "idle" || status == "running")
        }

        enum CodingKeys: String, CodingKey {
            case enabled, status, error, hint
            case lastRowId = "last_rowid"
            case ingestedTotal = "ingested_total"
        }
    }

    func fetchSmsWatcherStatus() async throws -> SmsWatcherStatus {
        let req = try makeRequest(path: "/api/sms_watcher", method: "GET")
        return try await perform(req, as: SmsWatcherStatus.self)
    }

    // MARK: - 排班表 (Shifts)

    func listShifts(start: String? = nil, end: String? = nil) async throws -> ShiftsListResponse {
        var queryItems: [String] = []
        if let start, !start.isEmpty { queryItems.append("start=\(start)") }
        if let end, !end.isEmpty { queryItems.append("end=\(end)") }
        let path = queryItems.isEmpty ? "/api/shifts" : "/api/shifts?\(queryItems.joined(separator: "&"))"
        let req = try makeRequest(path: path, method: "GET")
        return try await perform(req, as: ShiftsListResponse.self)
    }

    func upsertShift(shiftDate: String, rawLabel: String, isRest: Bool? = nil, note: String = "", source: String = "manual") async throws -> ShiftItem {
        struct Body: Encodable {
            let shift_date: String
            let raw_label: String
            let is_rest: Bool?
            let note: String
            let source: String
        }
        struct Resp: Decodable { let item: ShiftItem }
        let data = try JSONEncoder().encode(Body(shift_date: shiftDate, raw_label: rawLabel, is_rest: isRest, note: note, source: source))
        let req = try makeRequest(path: "/api/shifts", method: "POST", body: data)
        return try await perform(req, as: Resp.self).item
    }

    func bulkUpsertShifts(items: [ShiftBulkSaveItem], source: String = "ocr") async throws -> ShiftBulkSaveResponse {
        struct Body: Encodable {
            let items: [ShiftBulkSaveItem]
            let source: String
        }
        let data = try JSONEncoder().encode(Body(items: items, source: source))
        let req = try makeRequest(path: "/api/shifts/bulk", method: "POST", body: data)
        return try await perform(req, as: ShiftBulkSaveResponse.self)
    }

    func deleteShift(shiftDate: String) async throws {
        let req = try makeRequest(path: "/api/shifts/\(shiftDate)", method: "DELETE")
        let (respData, resp) = try await session.data(for: req)
        let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
        guard (200..<300).contains(status) else {
            throw DreamAPIError.badStatus(status, String(data: respData, encoding: .utf8) ?? "")
        }
    }

    func sendSleepSignal(event: String, source: String = "ios") async throws -> SleepStatusInfo? {
        struct Body: Encodable {
            let event: String
            let source: String
        }
        struct Resp: Decodable {
            let ok: Bool
            let status: SleepStatusInfo?
            let sleep_status: SleepStatusInfo?
        }
        let data = try JSONEncoder().encode(Body(event: event, source: source))
        let req = try makeRequest(path: "/api/sleep/signal", method: "POST", body: data)
        let resp = try await perform(req, as: Resp.self)
        return resp.sleep_status ?? resp.status
    }
}
