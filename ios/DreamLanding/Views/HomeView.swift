import SwiftUI

struct HomeView: View {
    @ObservedObject var config = DreamConfigStore.shared
    @ObservedObject var collector = SignalCollector.shared
    /// 由 ContentView 注入：点首页卡片时切到对应标签页
    var onSwitchTab: ((DreamTab) -> Void)? = nil

    private enum HomeRoute: Hashable {
        case todos
        case periods
        case shifts
        case weather
        case smartHome
    }

    @State private var summary: StateSummaryResponse?
    @State private var smartHome: SmartHomeStateResponse?
    @State private var isLoading = false
    @State private var errorMsg: String?
    @State private var toastMsg: String?
    @State private var pokeBounce = false
    @State private var pokeBubbleText: String?
    @State private var pokeIndex = 0
    @State private var isHeroExpanded = false
    @State private var route: [HomeRoute] = []

    private let pokeLines = [
        "戳我干嘛，再戳要收费了",
        "在呢，刚想你来着",
        "……嗯？想我了？",
        AppBranding.pokeMessages.first ?? "戳太快啦～",
        "电量满格，随时待命",
        "轻点轻点，头发又要翘起来了"
    ]

    private var activeSummary: StateSummaryResponse? {
        summary ?? config.cachedSummary
    }

    private var chibiAssetName: String {
        switch activeSummary?.chibiPose ?? "waiting" {
        case "parcel_wait", "parcel": return "chibi_parcel"
        case "nap", "low_battery", "late_candle": return "chibi_nap"
        case "busy", "on_the_way": return "chibi_busy"
        case "snack", "cozy_home": return "chibi_snack"
        default: return "chibi_waiting"
        }
    }

    private var poseLabel: String {
        switch activeSummary?.chibiPose ?? "waiting" {
        case "parcel_wait", "parcel": return "有快递在等你抱回家"
        case "nap", "low_battery", "late_candle": return "趴在桌上打个盹"
        case "busy", "on_the_way": return AppBranding.busyStatusText
        case "snack", "cozy_home": return "盘腿吃小零食等你"
        default: return "坐好乖乖等你回来"
        }
    }

    private var pendingCount: Int {
        activeSummary?.pendingParcelsCount ?? 0
    }

    var body: some View {
        NavigationStack(path: $route) {
            ScrollView {
                VStack(spacing: 14) {
                    topHeader

                    if !config.isConfigured {
                        configBanner
                    }

                    heroBentoCard

                    bentoQuickRow

                    todoPeriodRow

                    shiftsBentoCard

                    healthBentoCard

                    smartHomeBentoCard

                    companionNoteCard
                }
                .padding(.horizontal, 16)
                .padding(.top, 6)
                .padding(.bottom, 24)
            }
            .background(DreamTheme.paperBackground.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: HomeRoute.self) { r in
                switch r {
                case .todos: TodosView()
                case .periods: PeriodsView()
                case .shifts: ShiftsView()
                case .weather: WeatherView(weather: activeSummary?.weather, placeLabel: collector.currentPlaceLabel)
                case .smartHome: SmartHomeView(homeSummary: activeSummary?.home, smartHomeState: smartHome)
                }
            }
            .refreshable { await refreshAll() }
            .task {
                if config.isConfigured { await refreshAll() }
            }
            .overlay(alignment: .bottom) {
                if let toastMsg {
                    Text(toastMsg)
                        .font(.footnote.weight(.medium))
                        .foregroundStyle(DreamTheme.pillDarkFg)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 9)
                        .background(DreamTheme.pillDarkBg)
                        .clipShape(Capsule())
                        .shadow(color: Color.black.opacity(0.12), radius: 8, y: 3)
                        .padding(.bottom, 16)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
        }
    }

    private var topHeader: some View {
        HStack(alignment: .center) {
            VStack(alignment: .leading, spacing: 2) {
                Text(AppBranding.appName)
                    .font(.system(size: 26, weight: .bold, design: .rounded))
                    .foregroundStyle(DreamTheme.inkPrimary)
                Text(AppBranding.greetingLine)
                    .font(.caption.weight(.medium))
                    .foregroundStyle(DreamTheme.inkSecondary)
            }
            Spacer()
            Button {
                Task { await refreshAll() }
            } label: {
                Group {
                    if isLoading {
                        ProgressView()
                            .progressViewStyle(.circular)
                            .tint(DreamTheme.inkPrimary)
                            .scaleEffect(0.85)
                    } else {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 15, weight: .semibold))
                            .foregroundStyle(DreamTheme.inkPrimary)
                    }
                }
                .frame(width: 40, height: 40)
                .background(DreamTheme.cardBackground)
                .clipShape(Circle())
                .overlay(Circle().stroke(DreamTheme.inkBorder, lineWidth: 1))
            }
            .disabled(isLoading)
        }
        .padding(.vertical, 4)
    }

    private var configBanner: some View {
        HStack(spacing: 10) {
            Image(systemName: "link.badge.plus")
                .foregroundStyle(DreamTheme.terracotta)
            Text("请先在「设置」页填入 Mac 服务端地址与 Token")
                .font(.footnote.weight(.medium))
                .foregroundStyle(DreamTheme.inkPrimary)
            Spacer()
        }
        .padding(14)
        .bentoCard(color: DreamTheme.bentoButter, cornerRadius: 18)
    }

    private var heroBentoCard: some View {
        let rawSummary = activeSummary?.summaryText ?? ""
        let summaryItems = rawSummary
            .components(separatedBy: " | ")
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        return VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .bottom, spacing: 10) {
                VStack(alignment: .leading, spacing: 10) {
                    HStack(spacing: 6) {
                        Image(systemName: "sparkles")
                            .font(.caption2.weight(.bold))
                        Text(AppBranding.heroStatusLabel)
                            .font(.caption.weight(.semibold))
                    }
                    .foregroundStyle(DreamTheme.bentoInkText)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Color.white.opacity(0.6))
                    .clipShape(Capsule())

                    Text(poseLabel)
                        .font(.system(size: 20, weight: .bold, design: .rounded))
                        .foregroundStyle(DreamTheme.bentoInkText)
                        .fixedSize(horizontal: false, vertical: true)

                    if !rawSummary.isEmpty {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(rawSummary)
                                .font(.caption)
                                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.78))
                                .lineLimit(2)

                            HStack(spacing: 3) {
                                Text(isHeroExpanded ? "收起详情" : "点击展开详情")
                                Image(systemName: isHeroExpanded ? "chevron.up" : "chevron.down")
                            }
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(DreamTheme.bentoInkText.opacity(0.68))
                        }
                    }

                    Spacer(minLength: 4)

                    Button {
                        Task { await refreshAll() }
                    } label: {
                        Text(pendingCount > 0 ? "待取 \(pendingCount) 件" : "同步状态")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(DreamTheme.pillDarkFg)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(DreamTheme.pillDarkBg)
                            .clipShape(Capsule())
                    }
                    .disabled(!config.isConfigured || isLoading)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
                .onTapGesture {
                    guard !rawSummary.isEmpty else { return }
                    withAnimation(.spring(response: 0.32, dampingFraction: 0.85)) {
                        isHeroExpanded.toggle()
                    }
                }

                // 无底透明贴纸感 Q 版小人（居中于右侧区域，支持 APNG 动图 + 戳一戳互动）
                ZStack(alignment: .top) {
                    AnimatedChibiView(name: chibiAssetName)
                        .frame(width: 148, height: 184, alignment: .bottom)
                        .scaleEffect(pokeBounce ? 1.07 : 1.0, anchor: .bottom)
                        .rotationEffect(.degrees(pokeBounce ? -3.5 : 0), anchor: .bottom)
                        .shadow(color: Color.black.opacity(0.08), radius: 8, x: 0, y: 4)
                        .contentShape(Rectangle())
                        .onTapGesture {
                            triggerPoke()
                        }

                    if let pokeBubbleText {
                        Text(pokeBubbleText)
                            .font(.system(size: 11, weight: .semibold, design: .rounded))
                            .foregroundStyle(DreamTheme.inkPrimary)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(Color.white.opacity(0.95))
                            .clipShape(Capsule())
                            .overlay(Capsule().stroke(DreamTheme.inkBorder, lineWidth: 1))
                            .shadow(color: Color.black.opacity(0.08), radius: 4, y: 2)
                            .offset(y: -16)
                            .transition(.scale(scale: 0.7).combined(with: .opacity))
                            .allowsHitTesting(false)
                    }
                }
            }

            if isHeroExpanded {
                VStack(alignment: .leading, spacing: 8) {
                    if !summaryItems.isEmpty {
                        VStack(alignment: .leading, spacing: 5) {
                            ForEach(Array(summaryItems.enumerated()), id: \.offset) { _, line in
                                HStack(alignment: .top, spacing: 6) {
                                    Circle()
                                        .fill(DreamTheme.bentoInkText.opacity(0.45))
                                        .frame(width: 4, height: 4)
                                        .padding(.top, 6)
                                    Text(line)
                                        .font(.caption)
                                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.9))
                                        .fixedSize(horizontal: false, vertical: true)
                                }
                            }
                        }
                    }

                    Divider().opacity(0.25)

                    VStack(alignment: .leading, spacing: 4) {
                        heroDigestRow(icon: "location.fill", label: "位置", value: collector.currentPlaceLabel)
                        if let w = activeSummary?.weather, w.ok {
                            let tempStr = w.temp.map { "\(Int($0.rounded()))°" } ?? "--"
                            let rangeStr = (w.tempMin != nil && w.tempMax != nil)
                                ? " (\(Int(w.tempMin!.rounded()))°~\(Int(w.tempMax!.rounded()))°)"
                                : ""
                            heroDigestRow(icon: w.icon, label: "天气", value: "\(w.condition) \(tempStr)\(rangeStr)")
                        } else {
                            heroDigestRow(icon: "cloud.sun", label: "天气", value: "同步位置后显示")
                        }
                        heroDigestRow(
                            icon: "shippingbox.fill",
                            label: "快递",
                            value: (activeSummary?.pendingParcelsCount ?? 0) > 0
                                ? "待取 \(activeSummary?.pendingParcelsCount ?? 0) 件"
                                : "暂无待取"
                        )
                        heroDigestRow(
                            icon: "checklist",
                            label: "待办",
                            value: (activeSummary?.pendingTodosCount ?? 0) > 0
                                ? "待完成 \(activeSummary?.pendingTodosCount ?? 0) 项"
                                : "全部清空"
                        )
                        if let homeLine = activeSummary?.home?.line, !homeLine.isEmpty {
                            heroDigestRow(icon: "house.fill", label: "家里", value: homeLine)
                        }
                        heroDigestRow(icon: "clock", label: "同步", value: collector.lastSyncAt)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Color.white.opacity(0.55))
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .contentShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .onTapGesture {
                    withAnimation(.spring(response: 0.32, dampingFraction: 0.85)) {
                        isHeroExpanded = false
                    }
                }
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .padding(.leading, 18)
        .padding(.trailing, 20)
        .padding(.top, 14)
        .padding(.bottom, 16)
        .contentShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
        .bentoCard(color: DreamTheme.bentoBlue, cornerRadius: 26)
    }

    private func heroDigestRow(icon: String, label: String, value: String) -> some View {
        HStack(spacing: 6) {
            Image(systemName: icon)
                .font(.system(size: 10, weight: .semibold))
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.68))
                .frame(width: 14)
            Text(label)
                .font(.caption2.weight(.semibold))
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.65))
            Text(value)
                .font(.caption2.weight(.medium))
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.92))
                .lineLimit(1)
            Spacer(minLength: 0)
        }
    }

    private var bentoQuickRow: some View {
        let w = activeSummary?.weather
        let hasWeather = (w?.ok == true)
        let weatherIcon = hasWeather ? (w?.icon ?? "cloud.sun") : "cloud.sun"
        let tempText = w?.temp.map { "\(Int($0.rounded()))°" } ?? "--°"
        let condText: String = {
            guard hasWeather, let w else { return "点同步获取天气" }
            if let lo = w.tempMin, let hi = w.tempMax {
                return "\(w.condition) · \(Int(lo.rounded()))°~\(Int(hi.rounded()))°"
            }
            return w.condition
        }()

        return HStack(spacing: 12) {
            // 左卡：柔和粉紫 - 实时天气（点击进入天气详情页）
            Button {
                route.append(.weather)
            } label: {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        SketchIconBadge(systemName: weatherIcon, size: 34)
                        Spacer()
                        Text("天气")
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(Color.white.opacity(0.55))
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.bentoInkText)
                    }

                    Spacer(minLength: 6)

                    Text(tempText)
                        .font(.system(size: 22, weight: .bold, design: .rounded))
                        .foregroundStyle(DreamTheme.bentoInkText)
                        .lineLimit(1)
                    Text(condText)
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.75))
                        .lineLimit(1)
                }
                .padding(14)
                .frame(maxWidth: .infinity, minHeight: 118, alignment: .leading)
                .contentShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .bentoCard(color: DreamTheme.bentoLilac, cornerRadius: 24)
            }
            .buttonStyle(.plain)

            // 右卡：暖杏橙 - 待取快递（点一下切到「取件码」页）
            Button {
                onSwitchTab?(.parcels)
            } label: {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        SketchIconBadge(systemName: "shippingbox", size: 34)
                        Spacer()
                        Text(pendingCount > 0 ? "\(pendingCount) 待取" : "已清空")
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(Color.white.opacity(0.55))
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.bentoInkText)
                    }

                    Spacer(minLength: 6)

                    Text(pendingCount > 0 ? "有 \(pendingCount) 件快递" : "暂无待取件")
                        .font(.system(size: 16, weight: .bold, design: .rounded))
                        .foregroundStyle(DreamTheme.bentoInkText)
                        .lineLimit(1)
                    Text("点这里 → 取件码")
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
                        .lineLimit(1)
                }
                .padding(14)
                .frame(maxWidth: .infinity, minHeight: 118, alignment: .leading)
                .contentShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .bentoCard(color: DreamTheme.bentoOrange, cornerRadius: 24)
            }
            .buttonStyle(.plain)
        }
    }

    private var todoPeriodRow: some View {
        HStack(spacing: 12) {
            // 左卡：待办
            NavigationLink(value: HomeRoute.todos) {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        SketchIconBadge(systemName: "checklist", size: 34)
                        Spacer()
                        Text(pendingTodosText)
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(Color.white.opacity(0.55))
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.bentoInkText)
                    }
                    Text("小待办")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(DreamTheme.bentoInkText)
                    Text("点进来记一记、勾一勾")
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
                        .lineLimit(1)
                }
                .padding(14)
                .frame(maxWidth: .infinity, minHeight: 118, alignment: .leading)
                .contentShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .bentoCard(color: DreamTheme.bentoSeaSalt, cornerRadius: 24)
            }
            .buttonStyle(.plain)

            // 右卡：经期
            NavigationLink(value: HomeRoute.periods) {
                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        SketchIconBadge(systemName: "calendar", size: 34)
                        Spacer()
                        Text(periodBadgeText)
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(Color.white.opacity(0.55))
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.bentoInkText)
                    }
                    Text("生理期")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(DreamTheme.bentoInkText)
                    Text(periodSubText)
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
                        .lineLimit(1)
                }
                .padding(14)
                .frame(maxWidth: .infinity, minHeight: 118, alignment: .leading)
                .contentShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .bentoCard(color: DreamTheme.bentoPink, cornerRadius: 24)
            }
            .buttonStyle(.plain)
        }
    }

    private var pendingTodosText: String {
        let n = activeSummary?.pendingTodosCount ?? 0
        return n > 0 ? "\(n) 待办" : "空空的"
    }

    private var periodBadgeText: String {
        if let p = activeSummary?.periodSummary?.predictedNextStart, !p.isEmpty {
            return String(p.prefix(10))
        }
        return "未记录"
    }

    private var periodSubText: String {
        if let s = activeSummary?.periodSummary, s.count > 0 {
            if let avg = s.avgCycleDays, avg > 0 { return "平均周期 \(avg) 天" }
            return "已记录 \(s.count) 次"
        }
        return "点进来记一下"
    }

    private var shiftsBentoCard: some View {
        let s = activeSummary?.shiftSummary
        let todayText: String = {
            if let t = s?.today {
                return "今日 \(t.displayLabel)"
            }
            return "暂无排班"
        }()
        let subtitleText: String = {
            if let tm = s?.tomorrow {
                let badge = tm.specialBadgeText.map { " · \($0)" } ?? ""
                return "明天 \(tm.displayLabel)\(badge) · 共 \(s?.totalCount ?? 0) 天"
            }
            if let count = s?.totalCount, count > 0 {
                return "已录入 \(count) 天排班，点击查看或导入"
            }
            return "点击查看排班或上传照片识别"
        }()
        return NavigationLink(value: HomeRoute.shifts) {
            HStack(spacing: 12) {
                SketchIconBadge(systemName: "calendar.badge.clock", size: 38)
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Text("医生排班")
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(DreamTheme.bentoInkText)
                        if let special = s?.today?.specialBadgeText {
                            Text(special)
                                .font(.caption2.weight(.bold))
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(DreamTheme.terracotta.opacity(0.22))
                                .clipShape(Capsule())
                                .foregroundStyle(DreamTheme.bentoInkText)
                        }
                    }
                    Text(subtitleText)
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.75))
                        .lineLimit(1)
                }
                Spacer()
                Text(todayText)
                    .font(.caption2.weight(.bold))
                    .padding(.horizontal, 9)
                    .padding(.vertical, 5)
                    .background(Color.white.opacity(0.6))
                    .clipShape(Capsule())
                    .foregroundStyle(DreamTheme.bentoInkText)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
            .bentoCard(color: DreamTheme.bentoLatte, cornerRadius: 22)
        }
        .buttonStyle(.plain)
    }

    private var healthBentoCard: some View {
        let h = collector.latestHealth
        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "figure.walk.circle.fill")
                    .font(.system(size: 20, weight: .bold))
                    .foregroundStyle(DreamTheme.bentoInkText)
                VStack(alignment: .leading, spacing: 1) {
                    Text("健康与运动")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(DreamTheme.bentoInkText)
                    Text(h.hasAnyData ? "来自 iPhone / Apple Watch 健康" : "点击授权并同步步数、睡眠与锻炼")
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.75))
                        .lineLimit(1)
                }
                Spacer()
                Button {
                    Task {
                        let ok = await collector.requestHealthPermission()
                        await collector.refreshHealthSnapshot()
                        if ok {
                            try? await collector.buildAndSendReport(triggerReason: "manual")
                            showToast("健康数据已同步")
                        } else {
                            showToast("未获取健康权限")
                        }
                    }
                } label: {
                    Text(h.hasAnyData ? "刷新" : "授权")
                        .font(.caption2.weight(.bold))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(Color.white.opacity(0.6))
                        .clipShape(Capsule())
                        .foregroundStyle(DreamTheme.bentoInkText)
                }
            }

            HStack(spacing: 8) {
                healthMetricTile(
                    icon: "shoeprints.fill",
                    label: "今日步数",
                    value: h.steps.map { "\($0)" } ?? "--",
                    unit: "步"
                )
                healthMetricTile(
                    icon: "flame.fill",
                    label: "活动能量",
                    value: h.activeEnergyKcal.map { "\($0)" } ?? "--",
                    unit: "千卡"
                )
                healthMetricTile(
                    icon: "timer",
                    label: "锻炼时长",
                    value: h.exerciseMinutes.map { "\($0)" } ?? "--",
                    unit: "分钟"
                )
            }

            HStack(spacing: 8) {
                healthMetricTile(
                    icon: "heart.fill",
                    label: "最近心率",
                    value: h.heartRateBpm.map { "\($0)" } ?? "--",
                    unit: "bpm"
                )
                let slp = summary?.sleepStatus
                let fallbackHours = slp?.lastNight?.hours
                let sleepLabel: String = {
                    if h.sleepHours != nil { return "昨晚睡眠" }
                    if let src = slp?.lastNight?.source {
                        if src == "healthkit" { return "昨晚睡眠" }
                        return slp?.lastNight?.isInferred == true ? "昨晚睡眠·推测" : "昨晚睡眠·手动"
                    }
                    return "昨晚睡眠"
                }()
                let sleepValue: String = {
                    if let hrs = h.sleepHours { return String(format: "%.1f", hrs) }
                    if let hrs = fallbackHours { return String(format: "%.1f", hrs) }
                    if slp?.state == "asleep" { return "已入睡" }
                    if slp?.state == "probably_asleep" { return "疑已睡" }
                    return "--"
                }()
                let sleepUnit: String = (h.sleepHours != nil || fallbackHours != nil) ? "小时" : ""
                healthMetricTile(
                    icon: "bed.double.fill",
                    label: sleepLabel,
                    value: sleepValue,
                    unit: sleepUnit
                )
            }

            if config.isConfigured {
                HStack(spacing: 8) {
                    let slp = summary?.sleepStatus
                    let statusTag: String = {
                        guard let slp else { return "手机静默推测已启用" }
                        if slp.state == "asleep", let hm = slp.stateSinceHm, !hm.isEmpty {
                            return "已标记入睡（\(hm) 起）"
                        }
                        if slp.state == "probably_asleep", let hm = slp.stateSinceHm, !hm.isEmpty {
                            return "可能睡着了（\(hm) 起）"
                        }
                        if let ln = slp.lastNight, let s = ln.startHm, let e = ln.endHm, !s.isEmpty, !e.isEmpty {
                            let tag = ln.isInferred == true ? "推测" : (ln.source == "healthkit" ? "手表" : "手动")
                            let wakes = (ln.wakesCount ?? 0) > 0 ? " · 醒\(ln.wakesCount!)次" : ""
                            return "\(tag) \(s)→\(e)\(wakes)"
                        }
                        return "无手表时可点右侧快捷打卡"
                    }()
                    Image(systemName: slp?.state == "asleep" || slp?.state == "probably_asleep" ? "moon.zzz.fill" : "moon.stars")
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
                    Text(statusTag)
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.78))
                        .lineLimit(1)
                    Spacer(minLength: 4)
                    Button {
                        Task { await sendSleepEvent("sleep_start", toast: "晚安，已记下入睡") }
                    } label: {
                        Text("睡啦")
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 9)
                            .padding(.vertical, 4)
                            .background(Color.white.opacity(slp?.state == "asleep" ? 0.92 : 0.62))
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.bentoInkText)
                    }
                    Button {
                        Task { await sendSleepEvent("wake_up", toast: "早安，已记下起床") }
                    } label: {
                        Text("醒啦")
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 9)
                            .padding(.vertical, 4)
                            .background(Color.white.opacity(0.62))
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.bentoInkText)
                    }
                }
            }

            HStack(spacing: 6) {
                Image(systemName: "figure.run")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.75))
                if let wName = h.latestWorkoutName, let wMin = h.latestWorkoutMinutes {
                    Text("最近锻炼：\(wName) · \(wMin) 分钟" + (h.latestWorkoutDateText.map { "（\($0)）" } ?? ""))
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.85))
                        .lineLimit(1)
                } else {
                    Text("暂无近期锻炼记录，戴上手表运动后会自动显示。")
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
                        .lineLimit(1)
                }
                Spacer()
            }
        }
        .padding(14)
        .bentoCard(color: DreamTheme.bentoMint, cornerRadius: 24)
    }

    private func healthMetricTile(icon: String, label: String, value: String, unit: String) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 4) {
                Image(systemName: icon)
                    .font(.caption2)
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
                Text(label)
                    .font(.caption2)
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
                    .lineLimit(1)
            }
            HStack(alignment: .firstTextBaseline, spacing: 2) {
                Text(value)
                    .font(.system(size: 16, weight: .bold, design: .rounded))
                    .foregroundStyle(DreamTheme.bentoInkText)
                    .monospacedDigit()
                    .lineLimit(1)
                Text(unit)
                    .font(.caption2)
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.68))
                    .lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(Color.white.opacity(0.5))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    /// home.line 形如「家：灯全关，扫地机在充电座，...」，卡片里去掉「家：」前缀（快照缺失时兜底用）
    private var homeLineText: String? {
        guard let line = activeSummary?.home?.line, !line.isEmpty else { return nil }
        return line.hasPrefix("家：") ? String(line.dropFirst(2)) : line
    }

    private enum HomeTileTone {
        case normal
        case notice
        case alert
    }

    private var smartHomeBentoCard: some View {
        Button {
            route.append(.smartHome)
        } label: {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .center, spacing: 8) {
                    SketchIconBadge(systemName: "house", size: 32)
                    Text(AppBranding.smartHomeTitle)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(DreamTheme.bentoInkText)
                    Spacer(minLength: 4)
                    if activeSummary?.home?.snapshot?.tv?.state == "playing" {
                        HStack(spacing: 3) {
                            Image(systemName: "tv.fill")
                                .font(.caption2)
                            Text("在播放")
                                .font(.caption2.weight(.bold))
                        }
                        .padding(.horizontal, 8)
                        .padding(.vertical, 4)
                        .background(DreamTheme.starGold.opacity(0.28))
                        .clipShape(Capsule())
                        .foregroundStyle(DreamTheme.bentoInkText)
                    }
                    HStack(spacing: 4) {
                        Text(activeSummary?.home?.ok == true ? "在看着呢" : "未连接")
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 9)
                            .padding(.vertical, 4)
                            .background(Color.white.opacity(0.58))
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.bentoInkText)
                        Image(systemName: "chevron.right")
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(DreamTheme.bentoInkText.opacity(0.45))
                    }
                }

                if let snap = activeSummary?.home?.snapshot {
                    let petkitTile = makePetkitTile(snap.petkitSummary)
                    let vacuumTile = makeVacuumTile(snap.vacuum)
                    let windowTile = makeWindowTile(snap.windows)
                    let lightDoorbellTile = makeLightDoorbellTile(lights: snap.lights, doorbell: snap.doorbellSummary)

                    VStack(spacing: 8) {
                        HStack(spacing: 8) {
                            homeStatusTile(
                                icon: petkitTile.icon,
                                title: petkitTile.title,
                                primary: petkitTile.primary,
                                secondary: petkitTile.secondary,
                                tone: petkitTile.tone
                            )
                            homeStatusTile(
                                icon: vacuumTile.icon,
                                title: vacuumTile.title,
                                primary: vacuumTile.primary,
                                secondary: vacuumTile.secondary,
                                tone: vacuumTile.tone
                            )
                        }
                        HStack(spacing: 8) {
                            homeStatusTile(
                                icon: windowTile.icon,
                                title: windowTile.title,
                                primary: windowTile.primary,
                                secondary: windowTile.secondary,
                                tone: windowTile.tone
                            )
                            homeStatusTile(
                                icon: lightDoorbellTile.icon,
                                title: lightDoorbellTile.title,
                                primary: lightDoorbellTile.primary,
                                secondary: lightDoorbellTile.secondary,
                                tone: lightDoorbellTile.tone
                            )
                        }
                    }
                } else {
                    Text(homeLineText ?? "正在同步家居状态...")
                        .font(.footnote)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.82))
                        .lineLimit(3)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
            .bentoCard(color: DreamTheme.bentoButter, cornerRadius: 24)
        }
        .buttonStyle(.plain)
        .opacity(activeSummary?.home?.ok == true ? 1.0 : 0.72)
    }

    private func makePetkitTile(_ p: HomePetkitSummary?) -> (icon: String, title: String, primary: String, secondary: String, tone: HomeTileTone) {
        guard let p = p else {
            return ("pawprint.fill", "猫厕所", "暂无数据", "等待同步", .normal)
        }
        var alerts = p.alerts ?? []
        if alerts.isEmpty {
            if p.wastebinFilled == true { alerts.append("集便仓满") }
            if p.sandLack == true { alerts.append("缺砂") }
        }
        let subParts: [String] = [
            p.lastUsedBy.flatMap { $0.isEmpty ? nil : "\($0)刚去过" },
            p.timesUsed.map { "今日\($0)次" }
        ].compactMap { $0 }
        let secondary = subParts.isEmpty ? "一切正常" : subParts.joined(separator: " · ")

        if !alerts.isEmpty {
            return ("pawprint.fill", "猫厕所", alerts.joined(separator: " · "), secondary, .alert)
        }
        if p.occupied == true {
            return ("pawprint.fill", "猫厕所", "使用中", secondary, .notice)
        }
        return ("pawprint.fill", "猫厕所", "状态正常", secondary, .normal)
    }

    private func makeVacuumTile(_ v: HomeVacuumInfo?) -> (icon: String, title: String, primary: String, secondary: String, tone: HomeTileTone) {
        guard let v = v else {
            return ("circle.dashed.inset.filled", "扫地机器人", "暂无数据", "等待同步", .normal)
        }
        let stateText: String = {
            switch v.state {
            case "docked": return "充电座"
            case "cleaning": return "清扫中"
            case "returning": return "回充中"
            case "paused": return "已暂停"
            case "error": return "异常"
            case "idle": return "待机"
            default: return v.state ?? "未知"
            }
        }()
        let overdue = v.cleanOverdue == true
        let secondary: String = {
            if let days = v.lastCleanDays {
                return overdue ? "\(days)天未扫 · 该打扫了" : "上次\(days)天前"
            }
            return "随时待命"
        }()
        let tone: HomeTileTone = (v.state == "error" || overdue) ? .alert : (v.state == "cleaning" ? .notice : .normal)
        return ("circle.dashed.inset.filled", "扫地机器人", stateText, secondary, tone)
    }

    private func makeWindowTile(_ w: HomeWindowsInfo?) -> (icon: String, title: String, primary: String, secondary: String, tone: HomeTileTone) {
        guard let w = w else {
            return ("macwindow", "窗户", "暂无数据", "等待同步", .normal)
        }
        let openCount = w.open ?? 0
        if openCount > 0 {
            let shortNames = (w.openNames ?? []).map { $0.replacingOccurrences(of: "开窗器", with: "") }
            let detail = shortNames.isEmpty ? "留意关窗" : shortNames.joined(separator: "、")
            return ("macwindow", "窗户", "开着 \(openCount) 扇", detail, .notice)
        }
        let total = w.total ?? 0
        let detail = total > 0 ? "共 \(total) 扇监测中" : "均已关闭"
        return ("macwindow", "窗户", "全部已关", detail, .normal)
    }

    private func makeLightDoorbellTile(lights: HomeLightsInfo?, doorbell: HomeDoorbellSummary?) -> (icon: String, title: String, primary: String, secondary: String, tone: HomeTileTone) {
        let onCount = lights?.on ?? 0
        let lightText = onCount > 0 ? "开着 \(onCount) 盏灯" : "灯全关"
        let battery = doorbell?.battery
        let lowBattery = (battery ?? 100) <= 20
        let doorbellText: String = {
            guard let b = battery else { return "门铃电量未知" }
            return lowBattery ? "门铃 \(b)% · 快充电" : "门铃电量 \(b)%"
        }()
        let icon = onCount > 0 ? "lightbulb.fill" : "lightbulb"
        let tone: HomeTileTone = lowBattery ? .alert : (onCount > 0 ? .notice : .normal)
        return (icon, "灯光 · 门铃", lightText, doorbellText, tone)
    }

    private func homeStatusTile(
        icon: String,
        title: String,
        primary: String,
        secondary: String,
        tone: HomeTileTone
    ) -> some View {
        let bg: Color = {
            switch tone {
            case .alert: return DreamTheme.terracotta.opacity(0.16)
            case .notice, .normal: return Color.white.opacity(0.55)
            }
        }()
        let border: Color = {
            switch tone {
            case .alert: return DreamTheme.terracotta.opacity(0.45)
            case .notice, .normal: return Color.white.opacity(0.35)
            }
        }()
        let accent: Color = {
            switch tone {
            case .alert: return DreamTheme.terracotta
            case .notice: return Color(red: 0.72, green: 0.48, blue: 0.14)
            case .normal: return DreamTheme.bentoInkText.opacity(0.65)
            }
        }()

        return VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 5) {
                Image(systemName: icon)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(accent)
                Text(title)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
                    .lineLimit(1)
                Spacer(minLength: 2)
                if tone == .alert {
                    Circle()
                        .fill(DreamTheme.terracotta)
                        .frame(width: 6, height: 6)
                } else if tone == .notice {
                    Circle()
                        .fill(DreamTheme.starGold)
                        .frame(width: 6, height: 6)
                }
            }
            Text(primary)
                .font(.footnote.weight(.bold))
                .foregroundStyle(tone == .alert ? DreamTheme.terracotta : DreamTheme.bentoInkText)
                .lineLimit(2)
                .minimumScaleFactor(0.88)
                .fixedSize(horizontal: false, vertical: true)
            Text(secondary)
                .font(.caption2)
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.68))
                .lineLimit(1)
                .minimumScaleFactor(0.85)
        }
        .padding(.horizontal, 11)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(bg)
        .overlay(
            RoundedRectangle(cornerRadius: 15, style: .continuous)
                .strokeBorder(border, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 15, style: .continuous))
    }

    private var companionNoteCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                HStack(spacing: 6) {
                    Image(systemName: "envelope.open.fill")
                        .font(.caption)
                        .foregroundStyle(DreamTheme.starGold)
                    Text(AppBranding.noteCardTitle)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(DreamTheme.inkPrimary)
                }
                Spacer()
                if let ts = activeSummary?.companionNote?.createdAt {
                    Text(String(ts.prefix(16)).replacingOccurrences(of: "T", with: " "))
                        .font(.caption2.weight(.medium))
                        .foregroundStyle(DreamTheme.inkSecondary)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(DreamTheme.softSurface)
                        .clipShape(Capsule())
                }
            }

            Text(activeSummary?.companionNote?.message ?? AppBranding.defaultNote)
                .font(.subheadline)
                .lineSpacing(3)
                .foregroundStyle(DreamTheme.inkPrimary)
                .frame(maxWidth: .infinity, alignment: .leading)

            if let errorMsg {
                Text(errorMsg)
                    .font(.caption)
                    .foregroundStyle(DreamTheme.terracotta)
            }
        }
        .padding(16)
        .sketchCard(cornerRadius: 22)
    }

    private func refreshAll() async {
        guard config.isConfigured else { return }
        if isLoading { return }
        isLoading = true
        errorMsg = nil
        defer { isLoading = false }
        do {
            async let sumTask = DreamAPIClient.shared.fetchSummary()
            async let shTask = DreamAPIClient.shared.fetchSmartHome()
            summary = try await sumTask
            smartHome = try? await shTask
        } catch {
            errorMsg = error.localizedDescription
        }
        // 健康快照单独异步刷新，避免 HealthKit 回调挂起时右上角刷新图标一直转圈
        Task { @MainActor in
            await collector.refreshHealthSnapshot()
        }
    }

    private func toggleSmartHome(_ device: SmartHomeDevice) async {
        do {
            try await DreamAPIClient.shared.triggerSmartHomeAction(entityId: device.entityId)
            showToast("已触发 \(device.name)")
            smartHome = try? await DreamAPIClient.shared.fetchSmartHome()
        } catch {
            errorMsg = error.localizedDescription
        }
    }

    private func triggerPoke() {
        let impact = UIImpactFeedbackGenerator(style: .soft)
        impact.impactOccurred()
        let line = pokeLines[pokeIndex % pokeLines.count]
        pokeIndex += 1

        withAnimation(.spring(response: 0.18, dampingFraction: 0.42)) {
            pokeBounce = true
            pokeBubbleText = line
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.18) {
            withAnimation(.spring(response: 0.35, dampingFraction: 0.55)) {
                pokeBounce = false
            }
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.0) {
            if pokeBubbleText == line {
                withAnimation(.easeOut(duration: 0.25)) {
                    pokeBubbleText = nil
                }
            }
        }
    }

    private func showToast(_ text: String) {
        withAnimation { toastMsg = text }
        Task {
            try? await Task.sleep(for: .seconds(2))
            await MainActor.run { withAnimation { toastMsg = nil } }
        }
    }

    private func sendSleepEvent(_ event: String, toast: String) async {
        do {
            _ = try await DreamAPIClient.shared.sendSleepSignal(event: event, source: "manual")
            showToast(toast)
            if let fresh = try? await DreamAPIClient.shared.fetchSummary() {
                summary = fresh
            }
        } catch {
            errorMsg = error.localizedDescription
        }
    }
}
