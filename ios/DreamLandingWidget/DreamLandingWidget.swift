import ActivityKit
import WidgetKit
import SwiftUI

struct DreamWidgetEntry: TimelineEntry {
    let date: Date
    let pose: String
    let pendingCount: Int
    let pendingTodosCount: Int
    let companionNote: String
    let placeText: String
    let placeShort: String
    let stepsText: String
    let sleepText: String
    let moodText: String?
    let weatherIcon: String?
    let weatherTemp: String?
    let weatherCond: String?
    let weatherRange: String?
    let shiftText: String?
    let homeLine: String?
    let summaryText: String
}

struct DreamWidgetProvider: TimelineProvider {
    private let appGroupID = AppBranding.appGroupID

    func placeholder(in context: Context) -> DreamWidgetEntry {
        DreamWidgetEntry(
            date: Date(),
            pose: "waiting",
            pendingCount: 0,
            pendingTodosCount: 0,
            companionNote: AppBranding.fallbackWidgetNote,
            placeText: "在家",
            placeShort: "家",
            stepsText: "--",
            sleepText: "--",
            moodText: nil,
            weatherIcon: "cloud.sun.fill",
            weatherTemp: "22°",
            weatherCond: "晴",
            weatherRange: "18°~25°",
            shiftText: "今·主 明·休",
            homeLine: nil,
            summaryText: "一切安稳"
        )
    }

    func getSnapshot(in context: Context, completion: @escaping (DreamWidgetEntry) -> Void) {
        completion(loadCachedEntry() ?? placeholder(in: context))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<DreamWidgetEntry>) -> Void) {
        Task {
            let entry = await fetchLatestEntry() ?? loadCachedEntry() ?? placeholder(in: context)
            let nextUpdate = Calendar.current.date(byAdding: .minute, value: 30, to: Date()) ?? Date().addingTimeInterval(1800)
            completion(Timeline(entries: [entry], policy: .after(nextUpdate)))
        }
    }

    private func loadCachedEntry() -> DreamWidgetEntry? {
        guard let defaults = UserDefaults(suiteName: appGroupID),
              let data = defaults.data(forKey: "dl_cached_summary"),
              let summary = try? JSONDecoder().decode(StateSummaryResponse.self, from: data) else {
            return nil
        }
        return entryFromSummary(summary)
    }

    private func fetchLatestEntry() async -> DreamWidgetEntry? {
        guard let defaults = UserDefaults(suiteName: appGroupID) else { return nil }
        let rawURL = (defaults.string(forKey: "dl_server_url") ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let token = (defaults.string(forKey: "dl_bearer_token") ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !rawURL.isEmpty, !token.isEmpty else { return nil }
        let normalized = (rawURL.hasPrefix("http://") || rawURL.hasPrefix("https://")) ? rawURL : "http://\(rawURL)"
        guard let base = URL(string: normalized),
              let url = URL(string: "/api/state/summary", relativeTo: base) else { return nil }

        var req = URLRequest(url: url)
        req.timeoutInterval = 8
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")

        do {
            let (data, resp) = try await URLSession.shared.data(for: req)
            let status = (resp as? HTTPURLResponse)?.statusCode ?? -1
            guard (200..<300).contains(status) else { return nil }
            let summary = try JSONDecoder().decode(StateSummaryResponse.self, from: data)
            defaults.set(data, forKey: "dl_cached_summary")
            return entryFromSummary(summary)
        } catch {
            return nil
        }
    }

    private func entryFromSummary(_ s: StateSummaryResponse) -> DreamWidgetEntry {
        let place = Self.formatPlace(from: s.signals?["location.place"])
        let stepsText = Self.formatSteps(from: s.signals?["health.steps"] ?? s.signals?["activity.steps"])
        let sleepText = Self.formatSleep(from: s.signals?["health.sleep"] ?? s.signals?["sleep.last_night"], sleepStatus: s.sleepStatus)
        let moodText: String? = s.latestMood.map { mood in
            let trimmed = mood.sticker.trimmingCharacters(in: .whitespacesAndNewlines)
            return trimmed.isEmpty ? nil : trimmed
        } ?? nil

        let w = (s.weather?.ok == true) ? s.weather : nil
        let weatherTemp = w?.temp.map { "\(Int($0.rounded()))°" }
        let weatherRange: String? = {
            guard let lo = w?.tempMin, let hi = w?.tempMax else { return nil }
            return "\(Int(lo.rounded()))°~\(Int(hi.rounded()))°"
        }()

        let shiftText: String? = {
            guard let sh = s.shiftSummary else { return nil }
            var parts: [String] = []
            if let today = sh.today {
                let lbl = today.displayLabel.trimmingCharacters(in: .whitespacesAndNewlines)
                if !lbl.isEmpty { parts.append("今·\(lbl)") }
            }
            if let tomorrow = sh.tomorrow {
                let lbl = tomorrow.displayLabel.trimmingCharacters(in: .whitespacesAndNewlines)
                if !lbl.isEmpty { parts.append("明·\(lbl)") }
            }
            return parts.isEmpty ? nil : parts.joined(separator: " ")
        }()

        return DreamWidgetEntry(
            date: Date(),
            pose: s.chibiPose,
            pendingCount: s.pendingParcelsCount,
            pendingTodosCount: s.pendingTodosCount ?? 0,
            companionNote: s.companionNote?.message ?? AppBranding.fallbackDetailNote,
            placeText: place.full,
            placeShort: place.short,
            stepsText: stepsText,
            sleepText: sleepText,
            moodText: moodText,
            weatherIcon: w?.icon,
            weatherTemp: weatherTemp,
            weatherCond: w?.condition,
            weatherRange: weatherRange,
            shiftText: shiftText,
            homeLine: s.home?.ok == true ? s.home?.line : nil,
            summaryText: s.summaryText
        )
    }

    private static func cleanString(_ raw: Any?) -> String {
        guard let str = raw as? String else { return "" }
        return str.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static func formatPlace(from entry: SignalStateEntry?) -> (full: String, short: String) {
        guard let entry, entry.status == "ok", let dict = entry.value?.dictValue else {
            return ("未定位", "未定位")
        }
        let placeName = cleanString(dict["place_name"])
        let poi = cleanString(dict["poi"])
        let district = cleanString(dict["district"])
        let city = cleanString(dict["city"])
        let isHome = (dict["is_home"] as? Bool) ?? (placeName == "家")

        if !poi.isEmpty && !placeName.isEmpty && placeName != "未定位" && poi != placeName {
            if isHome || placeName != "外出中" {
                return ("\(poi) · \(placeName)", placeName)
            }
            return (poi, poi)
        }
        if !placeName.isEmpty && placeName != "未定位" && placeName != "外出中" {
            return (placeName, placeName)
        }
        if !poi.isEmpty {
            return (poi, poi)
        }
        if placeName == "外出中" {
            if !district.isEmpty {
                return ("\(district) · 外出中", district)
            }
            return ("外出中", "外出中")
        }
        if !district.isEmpty {
            return (district, district)
        }
        if !city.isEmpty {
            return (city, city)
        }
        return ("未定位", "未定位")
    }

    private static func formatSteps(from entry: SignalStateEntry?) -> String {
        guard let entry, entry.status == "ok", let dict = entry.value?.dictValue else {
            return "暂无"
        }
        let rawVal = dict["steps"] ?? dict["count"]
        let count: Int?
        if let i = rawVal as? Int {
            count = i
        } else if let d = rawVal as? Double {
            count = Int(d.rounded())
        } else if let n = rawVal as? NSNumber {
            count = n.intValue
        } else {
            count = nil
        }
        guard let count else { return "暂无" }
        let formatter = NumberFormatter()
        formatter.numberStyle = .decimal
        return formatter.string(from: NSNumber(value: count)) ?? "\(count)"
    }

    private static func formatSleep(from entry: SignalStateEntry?, sleepStatus: SleepStatusInfo? = nil) -> String {
        if let entry, entry.status == "ok", let dict = entry.value?.dictValue {
            let rawVal = dict["hours"]
            let hours: Double?
            if let d = rawVal as? Double {
                hours = d
            } else if let i = rawVal as? Int {
                hours = Double(i)
            } else if let n = rawVal as? NSNumber {
                hours = n.doubleValue
            } else {
                hours = nil
            }
            if let hours, hours > 0 {
                return String(format: "%.1fh", hours)
            }
        }
        if let ln = sleepStatus?.lastNight, let hours = ln.hours, hours > 0 {
            let prefix = (ln.isInferred == true) ? "≈" : ""
            return "\(prefix)\(String(format: "%.1f", hours))h"
        }
        if sleepStatus?.state == "asleep" { return "已睡" }
        if sleepStatus?.state == "probably_asleep" { return "疑睡" }
        return "暂无"
    }
}

struct DreamWidgetView: View {
    @Environment(\.widgetFamily) var family
    var entry: DreamWidgetEntry

    var body: some View {
        Group {
            switch family {
            case .systemSmall:
                smallLayout
            case .systemLarge:
                largeLayout
            default:
                mediumLayout
            }
        }
        .widgetURL(URL(string: entry.pendingCount > 0 ? "dreamlanding://parcels" : "dreamlanding://home"))
        .containerBackground(for: .widget) {
            CrayonPaperFill(baseColor: widgetBaseColor, seedOffset: 11)
        }
    }

    private var widgetBaseColor: Color {
        if entry.pendingCount > 0 {
            return DreamTheme.bentoOrange
        }
        switch entry.pose {
        case "nap", "low_battery", "late_candle":
            return DreamTheme.bentoLilac
        case "snack", "cozy_home":
            return DreamTheme.bentoButter
        case "parcel_wait", "parcel":
            return DreamTheme.bentoOrange
        default:
            return DreamTheme.bentoBlue
        }
    }

    private var chibiImageName: String {
        switch entry.pose {
        case "parcel_wait", "parcel": return "chibi_parcel"
        case "nap", "low_battery", "late_candle": return "chibi_nap"
        case "busy", "on_the_way": return "chibi_busy"
        case "snack", "cozy_home": return "chibi_snack"
        default: return "chibi_waiting"
        }
    }

    private var smallLayout: some View {
        VStack(spacing: 4) {
            HStack(spacing: 3) {
                Image(systemName: "location.fill")
                    .font(.system(size: 8, weight: .bold))
                Text(entry.placeShort)
                    .font(.system(size: 10, weight: .semibold))
                    .lineLimit(1)
                    .minimumScaleFactor(0.75)
                Spacer(minLength: 2)
                if let temp = entry.weatherTemp {
                    HStack(spacing: 2) {
                        Image(systemName: entry.weatherIcon ?? "cloud.sun.fill")
                            .font(.system(size: 8.5, weight: .semibold))
                        Text(temp)
                            .font(.system(size: 9.5, weight: .bold))
                    }
                    .padding(.horizontal, 4)
                    .padding(.vertical, 1.5)
                    .background(Color.white.opacity(0.48))
                    .clipShape(Capsule())
                }
            }
            .foregroundStyle(DreamTheme.bentoInkText.opacity(0.82))
            .padding(.horizontal, 3)

            Image(chibiImageName)
                .resizable()
                .scaledToFit()
                .frame(height: 82)
                .shadow(color: Color.black.opacity(0.10), radius: 5, y: 3)

            Text(entry.pendingCount > 0 ? "📦 待取 \(entry.pendingCount) 件" : AppBranding.idleParcelText)
                .font(.caption2.weight(.bold))
                .foregroundStyle(DreamTheme.pillDarkFg)
                .padding(.horizontal, 10)
                .padding(.vertical, 3.5)
                .background(DreamTheme.pillDarkBg)
                .clipShape(Capsule())
                .lineLimit(1)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 8)
    }

    private var mediumLayout: some View {
        HStack(spacing: 10) {
            Image(chibiImageName)
                .resizable()
                .scaledToFit()
                .frame(width: 92, height: 118)
                .shadow(color: Color.black.opacity(0.10), radius: 6, y: 3)

            VStack(alignment: .leading, spacing: 5) {
                HStack(spacing: 4) {
                    Text(AppBranding.companionName)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(DreamTheme.bentoInkText)
                        .lineLimit(1)
                    HStack(spacing: 2) {
                        Image(systemName: "location.fill")
                            .font(.system(size: 8.5, weight: .bold))
                        Text(entry.placeShort)
                            .font(.system(size: 10, weight: .semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.75)
                    }
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.78))
                    if let temp = entry.weatherTemp {
                        HStack(spacing: 2) {
                            Image(systemName: entry.weatherIcon ?? "cloud.sun.fill")
                                .font(.system(size: 9, weight: .semibold))
                            Text(temp)
                                .font(.system(size: 10, weight: .bold))
                        }
                        .padding(.horizontal, 5)
                        .padding(.vertical, 2)
                        .background(Color.white.opacity(0.55))
                        .clipShape(Capsule())
                        .foregroundStyle(DreamTheme.bentoInkText)
                        .lineLimit(1)
                    } else if let icon = entry.weatherIcon {
                        Image(systemName: icon)
                            .font(.system(size: 10, weight: .semibold))
                            .foregroundStyle(DreamTheme.bentoInkText.opacity(0.82))
                    }
                    Spacer(minLength: 2)
                    if entry.pendingCount > 0 {
                        Text("📦 \(entry.pendingCount)件")
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(DreamTheme.pillDarkBg)
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.pillDarkFg)
                            .lineLimit(1)
                    } else if let mood = entry.moodText {
                        Text(mood)
                            .font(.caption2.weight(.semibold))
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2)
                            .background(DreamTheme.softSurface.opacity(0.75))
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.bentoInkText.opacity(0.85))
                            .lineLimit(1)
                    }
                }

                if let shift = entry.shiftText, !shift.isEmpty {
                    HStack(spacing: 3) {
                        Image(systemName: "calendar")
                            .font(.system(size: 8.5, weight: .semibold))
                        Text(shift)
                            .font(.system(size: 9.5, weight: .bold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    }
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(DreamTheme.bentoLatte.opacity(0.85))
                    .clipShape(Capsule())
                    .foregroundStyle(DreamTheme.bentoInkText)
                }

                Text(entry.companionNote)
                    .font(.caption)
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.88))
                    .lineLimit(2)
                    .fixedSize(horizontal: false, vertical: true)

                Spacer(minLength: 0)

                HStack(spacing: 6) {
                    widgetStatChip(icon: "figure.walk", label: "步数", value: entry.stepsText)
                    widgetStatChip(icon: "moon.stars.fill", label: "睡眠", value: entry.sleepText)
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
    }

    private var largeLayout: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .center, spacing: 10) {
                Image(chibiImageName)
                    .resizable()
                    .scaledToFit()
                    .frame(width: 96, height: 108)
                    .shadow(color: Color.black.opacity(0.10), radius: 6, y: 3)

                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 6) {
                        Text(AppBranding.companionName)
                            .font(.headline.weight(.bold))
                            .foregroundStyle(DreamTheme.bentoInkText)
                        if let mood = entry.moodText {
                            Text(mood)
                                .font(.caption2.weight(.semibold))
                                .padding(.horizontal, 8)
                                .padding(.vertical, 2.5)
                                .background(Color.white.opacity(0.55))
                                .clipShape(Capsule())
                                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.85))
                                .lineLimit(1)
                        }
                        if let shift = entry.shiftText, !shift.isEmpty {
                            HStack(spacing: 3) {
                                Image(systemName: "calendar")
                                    .font(.system(size: 9, weight: .semibold))
                                Text(shift)
                                    .font(.caption2.weight(.bold))
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.8)
                            }
                            .padding(.horizontal, 7)
                            .padding(.vertical, 2.5)
                            .background(DreamTheme.bentoLatte.opacity(0.88))
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.bentoInkText)
                        }
                        Spacer(minLength: 0)
                    }

                    Text(entry.companionNote)
                        .font(.callout.weight(.medium))
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.9))
                        .lineLimit(3)
                        .fixedSize(horizontal: false, vertical: true)

                    HStack(spacing: 4) {
                        Image(systemName: "location.fill")
                            .font(.system(size: 10, weight: .bold))
                        Text(entry.placeText)
                            .font(.caption.weight(.semibold))
                            .lineLimit(1)
                    }
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.76))
                }
            }

            HStack(spacing: 8) {
                largeInfoCard(
                    icon: entry.weatherIcon ?? "cloud.sun.fill",
                    title: "实时天气",
                    value: entry.weatherTemp ?? "--°",
                    subtitle: {
                        if let c = entry.weatherCond, let r = entry.weatherRange {
                            return "\(c) · \(r)"
                        }
                        return entry.weatherCond ?? "同步位置后更新"
                    }()
                )

                largeInfoCard(
                    icon: "shippingbox.fill",
                    title: "待取快递",
                    value: entry.pendingCount > 0 ? "\(entry.pendingCount) 件" : "0 件",
                    subtitle: entry.pendingTodosCount > 0 ? "另有待办 \(entry.pendingTodosCount) 项" : "暂无待办"
                )
            }

            HStack(spacing: 8) {
                widgetStatChip(icon: "figure.walk", label: "步数", value: entry.stepsText)
                widgetStatChip(icon: "moon.stars.fill", label: "睡眠", value: entry.sleepText)
            }

            let lines = entry.summaryText
                .components(separatedBy: " | ")
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }

            VStack(alignment: .leading, spacing: 4) {
                if let home = entry.homeLine, !home.isEmpty {
                    Text("🏠 \(home)")
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.84))
                        .lineLimit(1)
                }
                ForEach(Array(lines.prefix(3).enumerated()), id: \.offset) { _, line in
                    Text("• \(line)")
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.78))
                        .lineLimit(1)
                }
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(DreamTheme.softSurface.opacity(0.55))
            )

            Spacer(minLength: 0)
        }
        .padding(14)
    }

    private func largeInfoCard(icon: String, title: String, value: String, subtitle: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.system(size: 11, weight: .semibold))
                Text(title)
                    .font(.caption2.weight(.semibold))
            }
            .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
            Text(value)
                .font(.system(size: 20, weight: .bold, design: .rounded))
                .foregroundStyle(DreamTheme.bentoInkText)
                .lineLimit(1)
            Text(subtitle)
                .font(.caption2)
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
                .lineLimit(1)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(Color.white.opacity(0.52))
        )
    }

    private func widgetStatChip(icon: String, label: String, value: String) -> some View {
        HStack(spacing: 4) {
            Image(systemName: icon)
                .font(.system(size: 10, weight: .semibold))
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
            Text(label)
                .font(.system(size: 10, weight: .medium))
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.68))
            Spacer(minLength: 2)
            Text(value)
                .font(.system(size: 11, weight: .bold))
                .foregroundStyle(DreamTheme.bentoInkText)
                .lineLimit(1)
                .minimumScaleFactor(0.75)
        }
        .padding(.horizontal, 7)
        .padding(.vertical, 5)
        .frame(maxWidth: .infinity)
        .background(
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .fill(DreamTheme.softSurface.opacity(0.62))
        )
    }
}

struct DreamLandingWidget: Widget {
    let kind: String = "DreamLandingWidget"

    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: DreamWidgetProvider()) { entry in
            DreamWidgetView(entry: entry)
        }
        .configurationDisplayName(AppBranding.widgetDisplayName)
        .description(AppBranding.widgetDescription)
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}

struct DreamLiveActivityWidget: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: DreamAttributes.self) { context in
            // 锁屏与横幅视图
            HStack(spacing: 12) {
                Image(islandImageName(for: context.state.pose))
                    .resizable()
                    .scaledToFit()
                    .frame(width: 48, height: 48)
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(context.attributes.title)
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(DreamTheme.bentoInkText)
                        Spacer()
                        if context.state.pendingCount > 0 {
                            Text("📦 \(context.state.pendingCount)件待取")
                                .font(.caption2.weight(.bold))
                                .padding(.horizontal, 8)
                                .padding(.vertical, 3)
                                .background(DreamTheme.pillDarkBg)
                                .clipShape(Capsule())
                                .foregroundStyle(DreamTheme.pillDarkFg)
                        } else {
                            Text(shortStatusLabel(for: context.state.pose))
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.65))
                        }
                    }

                    if let code = context.state.pickupCode, !code.isEmpty {
                        Text("取件码：\(code)\(context.state.stationName.map { " · \($0)" } ?? "")")
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(DreamTheme.bentoInkText)
                            .lineLimit(1)
                    } else {
                        Text(shortNote(from: context.state))
                            .font(.caption)
                            .foregroundStyle(DreamTheme.bentoInkText.opacity(0.85))
                            .lineLimit(1)
                    }
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .activityBackgroundTint(DreamTheme.bentoBg)
            .widgetURL(URL(string: context.state.pendingCount > 0 ? "dreamlanding://parcels" : "dreamlanding://home"))
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    Image(islandImageName(for: context.state.pose))
                        .resizable()
                        .scaledToFit()
                        .frame(width: 40, height: 40)
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .padding(.leading, 6)
                        .padding(.top, 2)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    if context.state.pendingCount > 0 {
                        Text("📦 \(context.state.pendingCount)件")
                            .font(.caption.weight(.bold))
                            .padding(.trailing, 8)
                            .padding(.top, 4)
                    } else {
                        Text(shortStatusLabel(for: context.state.pose))
                            .font(.caption.weight(.semibold))
                            .foregroundStyle(.secondary)
                            .padding(.trailing, 8)
                            .padding(.top, 4)
                    }
                }
                DynamicIslandExpandedRegion(.bottom) {
                    if let code = context.state.pickupCode, !code.isEmpty, context.state.pendingCount > 0 {
                        HStack(spacing: 6) {
                            Text("取件码 \(code)")
                                .font(.caption.weight(.bold))
                                .monospacedDigit()
                            if let station = context.state.stationName, !station.isEmpty {
                                Text("· \(station)")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .lineLimit(1)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 8)
                        .padding(.top, 2)
                        .padding(.bottom, 2)
                    } else {
                        Text(shortNote(from: context.state))
                            .font(.caption)
                            .lineLimit(1)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 8)
                            .padding(.top, 2)
                            .padding(.bottom, 2)
                    }
                }
            } compactLeading: {
                Image(islandImageName(for: context.state.pose))
                    .resizable()
                    .scaledToFit()
                    .frame(width: 22, height: 22)
                    .clipShape(Circle())
            } compactTrailing: {
                if context.state.pendingCount > 0 {
                    Text("\(context.state.pendingCount)")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(.orange)
                } else {
                    Image(systemName: "sparkles")
                        .font(.caption2)
                        .foregroundStyle(.cyan)
                }
            } minimal: {
                if context.state.pendingCount > 0 {
                    Text("\(context.state.pendingCount)")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(.orange)
                } else {
                    Image(systemName: "sparkles")
                        .font(.caption2)
                        .foregroundStyle(.cyan)
                }
            }
            .widgetURL(URL(string: context.state.pendingCount > 0 ? "dreamlanding://parcels" : "dreamlanding://home"))
        }
    }

    private func islandImageName(for pose: String) -> String {
        switch pose {
        case "nap", "low_battery", "late_candle": return "chibi_nap_island"
        case "parcel_wait", "parcel": return "chibi_parcel_island"
        case "busy": return "chibi_busy_island"
        case "snack": return "chibi_snack_island"
        default: return "chibi_waiting_island"
        }
    }

    private func shortStatusLabel(for pose: String) -> String {
        switch pose {
        case "nap", "low_battery", "late_candle": return "休息中"
        case "parcel_wait", "parcel": return "待取件"
        case "busy": return "忙碌中"
        case "snack": return "补给中"
        default: return "守着你"
        }
    }

    private func shortNote(from state: DreamAttributes.ContentState) -> String {
        let trimmed = state.companionNote.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty || trimmed.contains("|") {
            switch state.pose {
            case "nap", "low_battery", "late_candle": return "先眯一会儿，有事叫我"
            case "parcel_wait", "parcel": return "有快递记得去拿哦"
            case "busy": return "我在忙，别忘了休息"
            case "snack": return "记得吃点东西补充能量"
            default: return "在等你回家"
            }
        }
        return trimmed
    }
}

@main
struct DreamLandingWidgetBundle: WidgetBundle {
    var body: some Widget {
        DreamLandingWidget()
        DreamLiveActivityWidget()
    }
}
