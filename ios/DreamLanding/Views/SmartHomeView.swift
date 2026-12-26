import SwiftUI

/// 小窝家居详情页：分类折叠（灯光 / 窗帘与开窗器）+ 猫厕所告警 + 扫地机 + 底部浇花独立卡（可选实体通过后端 client_config 下发）
struct SmartHomeView: View {
    let homeSummary: HomeSummary?
    let smartHomeState: SmartHomeStateResponse?

    @State private var rooms: SmartHomeRoomsResponse?
    @State private var isLoading = false
    @State private var busyID: String?
    @State private var errorMsg: String?
    @State private var notice: String?
    @State private var showAllOffConfirm = false
    @State private var showAllOnConfirm = false

    // 折叠状态：分类卡片默认收起，保持一屏清爽；房间可逐层展开
    @State private var lightsExpanded = false
    @State private var expandedLightRooms: Set<String> = []
    @State private var coversExpanded = false

    // MARK: - 可选配置（通过后端 client_config 下发）
    /// 一键清洁模式列表（仅在后端配置了 vacuum_button_prefix 时显示）
    private static let vacuumModes: [(String, String, String)] = [
        ("xian_sao_hou_tuo", "先扫后拖", "paintbrush.fill"),
        ("quan_wu_sao_tuo", "全屋扫拖", "house.fill"),
        ("jing_xi_man_tuo", "精细慢拖", "drop.fill"),
        ("qiang_li_sao_di", "强力扫地", "wind"),
        ("shen_du_qing_ji", "深度清洁", "wand.and.stars")
    ]

    private var vacuumButtonPrefix: String? {
        guard let raw = rooms?.clientConfig?.vacuumButtonPrefix?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else { return nil }
        return raw
    }

    private var vacuumDefaultMode: String {
        guard let raw = rooms?.clientConfig?.vacuumDefaultMode?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else { return "xian_sao_hou_tuo" }
        return raw
    }

    private var wateringEntityId: String? {
        guard let raw = rooms?.clientConfig?.wateringEntityId?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else { return nil }
        return raw
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                headerCard

                if let errorMsg {
                    Text(errorMsg)
                        .font(.caption)
                        .foregroundStyle(DreamTheme.terracotta)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 4)
                }

                if let rooms {
                    lightsCategoryCard(rooms)
                    coversCategoryCard(rooms)
                    petkitCard(rooms)
                    vacuumCard(rooms)
                    if let watering = findWateringDevice(in: rooms) {
                        wateringCard(watering)
                    }
                } else if isLoading {
                    ProgressView()
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 40)
                } else {
                    emptyCard
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
        .background(DreamTheme.paperBackground.ignoresSafeArea())
        .navigationTitle("小窝家居")
        .navigationBarTitleDisplayMode(.inline)
        .task { await reload() }
        .refreshable { await reload() }
        .confirmationDialog("确定把家里所有灯都关掉？", isPresented: $showAllOffConfirm, titleVisibility: .visible) {
            Button("全部关灯", role: .destructive) {
                Task { await turnAllOff() }
            }
            Button("取消", role: .cancel) {}
        }
        .confirmationDialog("确定把家里所有灯都打开？", isPresented: $showAllOnConfirm, titleVisibility: .visible) {
            Button("全部开灯") {
                Task { await turnAllOn() }
            }
            Button("取消", role: .cancel) {}
        }
    }

    // MARK: - 顶栏

    private var headerCard: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 10) {
                SketchIconBadge(systemName: "house.fill", tintColor: DreamTheme.bentoSeaSalt)
                VStack(alignment: .leading, spacing: 2) {
                    Text("小窝家居")
                        .font(.headline.weight(.bold))
                        .foregroundStyle(DreamTheme.inkPrimary)
                    Text("按分类收起，点开可按房间或单设备控制")
                        .font(.caption)
                        .foregroundStyle(DreamTheme.inkSecondary)
                        .lineLimit(2)
                }
                Spacer()
                Button {
                    Task { await reload() }
                } label: {
                    Image(systemName: "arrow.clockwise")
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(DreamTheme.inkPrimary)
                        .padding(8)
                        .background(DreamTheme.softSurface)
                        .clipShape(Circle())
                }
                .buttonStyle(.plain)
                .disabled(isLoading)
            }

            if let notice {
                Text(notice)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(DreamTheme.sageGreen)
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .sketchCard(cornerRadius: 22)
    }

    private var emptyCard: some View {
        VStack(spacing: 6) {
            Text("🏠")
                .font(.title2)
            Text("还没拿到家里的状态")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(DreamTheme.inkPrimary)
            Text("下拉刷新试试，或者检查服务端地址")
                .font(.caption)
                .foregroundStyle(DreamTheme.inkSecondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 28)
        .sketchCard(cornerRadius: 22)
    }

    // MARK: - 分类 1：灯光（可折叠 + 房间快捷全开/全关 + 房间展开单控）

    private func lightsCategoryCard(_ resp: SmartHomeRoomsResponse) -> some View {
        let lightRooms = resp.rooms.filter { !roomLightDevices($0).isEmpty }
        let onRoomNames = lightRooms
            .filter { roomLightDevices($0).contains(where: \.on) }
            .map(\.name)
        let total = resp.summary?.lightsTotal ?? lightRooms.reduce(0) { $0 + roomLightDevices($1).count }
        let on = resp.summary?.lightsOn ?? lightRooms.reduce(0) { $0 + roomLightDevices($1).filter(\.on).count }

        return VStack(alignment: .leading, spacing: 12) {
            Button {
                withAnimation(.snappy(duration: 0.24)) {
                    lightsExpanded.toggle()
                }
            } label: {
                HStack(spacing: 10) {
                    SketchIconBadge(systemName: "lightbulb.fill", tintColor: DreamTheme.bentoButter)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("灯光")
                            .font(.subheadline.weight(.bold))
                            .foregroundStyle(DreamTheme.inkPrimary)
                        if !onRoomNames.isEmpty {
                            Text("开着：\(onRoomNames.joined(separator: "、"))")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(DreamTheme.inkPrimary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        Text(on > 0 ? "开着 \(on) / 共 \(total) · \(lightRooms.count) 个房间" : "灯都关着 · 共 \(total) 个 · \(lightRooms.count) 个房间")
                            .font(.caption)
                            .foregroundStyle(DreamTheme.inkSecondary)
                    }
                    Spacer()
                    Image(systemName: lightsExpanded ? "chevron.up" : "chevron.down")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(DreamTheme.inkSecondary)
                        .padding(6)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            HStack(spacing: 8) {
                Button {
                    showAllOnConfirm = true
                } label: {
                    Text(busyID == "all_lights_on" ? "正在开…" : "全开")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(DreamTheme.inkPrimary)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .background(Color.white.opacity(0.85))
                        .clipShape(Capsule())
                        .overlay(Capsule().stroke(DreamTheme.inkBorder.opacity(0.6), lineWidth: 1))
                }
                .buttonStyle(.plain)
                .disabled(busyID != nil)

                Button {
                    showAllOffConfirm = true
                } label: {
                    Text(busyID == "all_lights_off" ? "正在关…" : "全关")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(DreamTheme.pillDarkFg)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .background(DreamTheme.pillDarkBg)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
                .disabled(busyID != nil)
            }

            if lightsExpanded {
                VStack(spacing: 8) {
                    ForEach(lightRooms) { room in
                        roomLightsSection(room)
                    }
                }
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .bentoCard(color: DreamTheme.bentoButter, cornerRadius: 22)
    }

    private func roomLightsSection(_ room: SmartHomeRoom) -> some View {
        let items = roomLightDevices(room)
        let onCount = items.filter(\.on).count
        let isExpanded = expandedLightRooms.contains(room.name)
        let roomBusy = busyID == "room:\(room.name)"

        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                Button {
                    withAnimation(.snappy(duration: 0.22)) {
                        if isExpanded {
                            expandedLightRooms.remove(room.name)
                        } else {
                            expandedLightRooms.insert(room.name)
                        }
                    }
                } label: {
                    HStack(spacing: 10) {
                        Image(systemName: roomIcon(room.name))
                            .font(.system(size: 14, weight: .semibold))
                            .foregroundStyle(onCount > 0 ? DreamTheme.starGold : DreamTheme.inkSecondary)
                            .frame(width: 28, height: 28)
                            .background(Color.white.opacity(0.75))
                            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

                        VStack(alignment: .leading, spacing: 1) {
                            Text(room.name)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(DreamTheme.inkPrimary)
                            Text(onCount > 0 ? "开着 \(onCount) / \(items.count)" : "已全关 · \(items.count) 项")
                                .font(.caption2)
                                .foregroundStyle(DreamTheme.inkSecondary)
                        }

                        Spacer(minLength: 4)

                        Image(systemName: isExpanded ? "chevron.up" : "chevron.down")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(DreamTheme.inkSecondary)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                HStack(spacing: 6) {
                    Button {
                        Task { await toggleRoomLights(room, items: items, turnOff: false) }
                    } label: {
                        Text(roomBusy ? "…" : "全开")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(DreamTheme.inkPrimary)
                            .frame(width: 42, height: 28)
                            .background(Color.white.opacity(0.85))
                            .clipShape(Capsule())
                            .overlay(Capsule().stroke(DreamTheme.inkBorder.opacity(0.6), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .disabled(busyID != nil)

                    Button {
                        Task { await toggleRoomLights(room, items: items, turnOff: true) }
                    } label: {
                        Text(roomBusy ? "…" : "全关")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(onCount > 0 ? DreamTheme.pillDarkFg : DreamTheme.inkPrimary)
                            .frame(width: 42, height: 28)
                            .background(onCount > 0 ? DreamTheme.pillDarkBg : Color.white.opacity(0.75))
                            .clipShape(Capsule())
                            .overlay(Capsule().stroke(DreamTheme.inkBorder.opacity(onCount > 0 ? 0 : 0.6), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .disabled(busyID != nil)
                }
            }

            if isExpanded {
                VStack(spacing: 8) {
                    if !room.lights.isEmpty {
                        ForEach(room.lights) { item in
                            deviceRow(item)
                        }
                    }
                    let lightKeys = room.keys.filter { $0.isLight == true }
                    if !lightKeys.isEmpty {
                        if !room.lights.isEmpty {
                            subHeader("墙壁开关")
                        }
                        ForEach(lightKeys) { item in
                            deviceRow(item)
                        }
                    }
                }
                .padding(.top, 4)
                .padding(.leading, 6)
                .transition(.opacity.combined(with: .move(edge: .top)))
            }
        }
        .padding(10)
        .background(Color.white.opacity(0.58))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    // MARK: - 分类 2：窗帘与开窗器（可折叠）

    private func coversCategoryCard(_ resp: SmartHomeRoomsResponse) -> some View {
        let entries: [(roomName: String, cover: SmartHomeCover)] = resp.rooms.flatMap { room in
            room.covers.map { (room.name, $0) }
        }
        let curtains = entries.filter { $0.cover.kind != "window_opener" }
        let windows = entries.filter { $0.cover.kind == "window_opener" }
        let openEntries = entries.filter { isCoverOpen($0.cover) }
        let closedEntries = entries.filter { $0.cover.available && !isCoverOpen($0.cover) }
        let offlineEntries = entries.filter { !$0.cover.available }

        return Group {
            if !entries.isEmpty {
                VStack(alignment: .leading, spacing: 12) {
                    Button {
                        withAnimation(.snappy(duration: 0.24)) {
                            coversExpanded.toggle()
                        }
                    } label: {
                        HStack(spacing: 10) {
                            SketchIconBadge(systemName: "curtains.closed", tintColor: DreamTheme.bentoBlue)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("窗帘与开窗器")
                                    .font(.subheadline.weight(.bold))
                                    .foregroundStyle(DreamTheme.inkPrimary)
                                Text(coverSummaryText(total: entries.count, open: openEntries.count, offline: offlineEntries.count))
                                    .font(.caption)
                                    .foregroundStyle(DreamTheme.inkSecondary)
                            }
                            Spacer()
                            Image(systemName: coversExpanded ? "chevron.up" : "chevron.down")
                                .font(.caption.weight(.bold))
                                .foregroundStyle(DreamTheme.inkSecondary)
                                .padding(6)
                        }
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)

                    // 分状态按房间显示哪儿开着、哪儿关着
                    VStack(alignment: .leading, spacing: 4) {
                        if !openEntries.isEmpty {
                            coverStateLine("开着", text: groupCoverNames(openEntries), accent: true)
                        }
                        if !closedEntries.isEmpty {
                            coverStateLine("关着", text: groupCoverNames(closedEntries), accent: false)
                        }
                        if !offlineEntries.isEmpty {
                            coverStateLine("离线", text: groupCoverNames(offlineEntries), accent: false)
                        }
                    }
                    .padding(10)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(Color.white.opacity(0.5))
                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))

                    VStack(spacing: 8) {
                        if !curtains.isEmpty {
                            coverGroupActionRow(title: "窗帘", busyKey: "covers:curtain", items: curtains)
                        }
                        if !windows.isEmpty {
                            coverGroupActionRow(title: "窗户", busyKey: "covers:window", items: windows)
                        }
                    }

                    if coversExpanded {
                        VStack(spacing: 8) {
                            ForEach(entries, id: \.cover.entityId) { entry in
                                coverRow(entry.cover, roomName: entry.roomName)
                            }
                        }
                        .transition(.opacity.combined(with: .move(edge: .top)))
                    }
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .bentoCard(color: DreamTheme.bentoBlue.opacity(0.88), cornerRadius: 22)
            }
        }
    }

    private func isCoverOpen(_ cover: SmartHomeCover) -> Bool {
        guard cover.available else { return false }
        if cover.state == "open" || cover.state == "opening" { return true }
        if let pos = cover.position, pos > 0 { return true }
        return false
    }

    private func groupCoverNames(_ entries: [(roomName: String, cover: SmartHomeCover)]) -> String {
        var order: [String] = []
        var map: [String: [String]] = [:]
        for e in entries {
            if map[e.roomName] == nil {
                order.append(e.roomName)
                map[e.roomName] = []
            }
            var short = cleanName(e.cover.name)
            if short.hasPrefix(e.roomName) {
                short = String(short.dropFirst(e.roomName.count)).trimmingCharacters(in: .whitespaces)
            }
            if short.isEmpty { short = e.cover.kindLabel }
            map[e.roomName]?.append(short)
        }
        return order.map { room in
            let names = map[room] ?? []
            return "\(room)(\(names.joined(separator: "/")))"
        }.joined(separator: " · ")
    }

    private func coverStateLine(_ label: String, text: String, accent: Bool) -> some View {
        HStack(alignment: .top, spacing: 6) {
            Text(label)
                .font(.caption2.weight(.bold))
                .foregroundStyle(accent ? DreamTheme.inkPrimary : DreamTheme.inkSecondary)
                .frame(width: 28, alignment: .leading)
            Text(text)
                .font(.caption2)
                .foregroundStyle(accent ? DreamTheme.inkPrimary : DreamTheme.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func coverGroupActionRow(title: String, busyKey: String, items: [(roomName: String, cover: SmartHomeCover)]) -> some View {
        let isBusy = busyID == busyKey
        return HStack(spacing: 8) {
            Text(title)
                .font(.caption.weight(.bold))
                .foregroundStyle(DreamTheme.inkPrimary)
                .frame(width: 34, alignment: .leading)

            Button {
                Task { await setCovers(items, label: title, busyKey: busyKey, open: true) }
            } label: {
                Text(isBusy ? "…" : "全开")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(DreamTheme.inkPrimary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background(Color.white.opacity(0.85))
                    .clipShape(Capsule())
                    .overlay(Capsule().stroke(DreamTheme.inkBorder.opacity(0.6), lineWidth: 1))
            }
            .buttonStyle(.plain)
            .disabled(busyID != nil)

            Button {
                Task { await setCovers(items, label: title, busyKey: busyKey, open: false) }
            } label: {
                Text(isBusy ? "…" : "全关")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(DreamTheme.pillDarkFg)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .background(DreamTheme.pillDarkBg)
                    .clipShape(Capsule())
            }
            .buttonStyle(.plain)
            .disabled(busyID != nil)
        }
    }

    private func coverSummaryText(total: Int, open: Int, offline: Int) -> String {
        var parts: [String] = []
        if open > 0 {
            parts.append("开着 \(open) 个")
        } else {
            parts.append("都关着")
        }
        parts.append("共 \(total) 个")
        if offline > 0 {
            parts.append("离线 \(offline)")
        }
        return parts.joined(separator: " · ")
    }

    // MARK: - 猫厕所（去掉不准的猫砂百分比，补集便盒 / 除味 / 告警高亮）

    private func petkitCard(_ resp: SmartHomeRoomsResponse) -> some View {
        Group {
            if let pk = resp.petkit {
                let s = pk.sensors
                let hasAlert = s.hasAlert
                let cardColor = hasAlert ? DreamTheme.terracotta.opacity(0.24) : DreamTheme.bentoOrange.opacity(0.9)

                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 10) {
                        SketchIconBadge(
                            systemName: hasAlert ? "exclamationmark.triangle.fill" : "cat.fill",
                            tintColor: hasAlert ? DreamTheme.terracotta.opacity(0.35) : DreamTheme.bentoOrange
                        )
                        VStack(alignment: .leading, spacing: 2) {
                            Text("猫厕所")
                                .font(.subheadline.weight(.bold))
                                .foregroundStyle(DreamTheme.inkPrimary)
                            Text(petkitSubtitle(pk))
                                .font(.caption)
                                .foregroundStyle(DreamTheme.inkSecondary)
                        }
                        Spacer()
                    }

                    LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                        sensorChip(
                            "集便盒",
                            value: s.wastebinFilled == true ? "已满" : "正常",
                            alert: s.wastebinFilled == true
                        )
                        sensorChip(
                            "猫砂状态",
                            value: s.sandLack == true ? "缺砂" : "充足",
                            alert: s.sandLack == true
                        )
                        sensorChip(
                            "猫砂重量",
                            value: s.litterWeight.map { String(format: "%.1f kg", $0) } ?? "—",
                            alert: false
                        )
                        sensorChip(
                            "今日如厕",
                            value: timesUsedText(s),
                            alert: false
                        )
                        if let n50 = s.n50Days {
                            sensorChip(
                                "N50 除味",
                                value: n50 <= 0 ? "已到期" : "剩 \(n50) 天",
                                alert: n50 <= 0
                            )
                        }
                        if let n60 = s.n60Days, n60 >= 0 {
                            sensorChip(
                                "N60 除味",
                                value: n60 == 0 ? "已到期" : "剩 \(n60) 天",
                                alert: n60 == 0
                            )
                        }
                    }

                    if pk.maintenance {
                        Button {
                            Task { await press(pk.button(suffix: "_maintenance_exit")) }
                        } label: {
                            chipLabelText("退出维护模式", filled: true)
                        }
                        .buttonStyle(.plain)
                        .disabled(busyID != nil)
                    } else {
                        HStack(spacing: 8) {
                            Button {
                                Task { await press(pk.button(suffix: "_maintenance_start")) }
                            } label: {
                                chipLabelText("进入维护模式", filled: true)
                            }
                            .buttonStyle(.plain)
                            .disabled(busyID != nil)

                            Button {
                                Task { await press(pk.button(suffix: "_scoop")) }
                            } label: {
                                chipLabelText("立即清理", filled: false)
                            }
                            .buttonStyle(.plain)
                            .disabled(busyID != nil)
                        }
                    }
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .bentoCard(color: cardColor, cornerRadius: 22)
                .overlay(
                    RoundedRectangle(cornerRadius: 22, style: .continuous)
                        .stroke(hasAlert ? DreamTheme.terracotta.opacity(0.65) : .clear, lineWidth: 1.4)
                )
            }
        }
    }

    private func petkitSubtitle(_ pk: SmartHomePetkit) -> String {
        if pk.maintenance {
            return "维护模式进行中 · 加完猫砂记得退出"
        }
        if pk.sensors.toiletOccupied == true {
            return "猫咪正在使用"
        }
        return "日常模式"
    }

    private func timesUsedText(_ s: SmartHomePetkitSensors) -> String {
        guard let t = s.timesUsed else { return "—" }
        if let cat = s.lastUsedBy, !cat.isEmpty {
            return "\(t) 次 · \(cat)"
        }
        return "\(t) 次"
    }

    private func sensorChip(_ label: String, value: String, alert: Bool) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label)
                .font(.caption2)
                .foregroundStyle(alert ? DreamTheme.terracotta : DreamTheme.inkSecondary)
            Text(value)
                .font(.subheadline.weight(.bold))
                .foregroundStyle(alert ? DreamTheme.terracotta : DreamTheme.inkPrimary)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .background(Color.white.opacity(alert ? 0.82 : 0.55))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    // MARK: - 扫地机

    private func vacuumCard(_ resp: SmartHomeRoomsResponse) -> some View {
        Group {
            if let v = resp.vacuum {
                VStack(alignment: .leading, spacing: 12) {
                    HStack(spacing: 10) {
                        SketchIconBadge(systemName: "sparkles", tintColor: DreamTheme.bentoSeaSalt)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(v.friendlyName)
                                .font(.subheadline.weight(.bold))
                                .foregroundStyle(DreamTheme.inkPrimary)
                            Text(vacuumStatusLine(v, currentRoom: resp.vacuumCurrentRoom))
                                .font(.caption)
                                .foregroundStyle(DreamTheme.inkSecondary)
                        }
                        Spacer()
                        if let prefix = vacuumButtonPrefix {
                            let defaultMode = Self.vacuumModes.first { $0.0 == vacuumDefaultMode }
                            let defaultEid = prefix + vacuumDefaultMode
                            let defaultName = defaultMode?.1 ?? "先扫后拖"
                            Button {
                                Task { await pressEntity(defaultEid) }
                            } label: {
                                VStack(spacing: 3) {
                                    Group {
                                        if busyID == defaultEid {
                                            ProgressView()
                                                .tint(DreamTheme.starGold)
                                        } else {
                                            Image(systemName: "star.fill")
                                                .font(.system(size: 18, weight: .bold))
                                                .foregroundStyle(DreamTheme.starGold)
                                        }
                                    }
                                    .frame(width: 40, height: 40)
                                    .background(Color.white.opacity(0.92))
                                    .clipShape(Circle())
                                    .overlay(
                                        Circle()
                                            .stroke(DreamTheme.starGold.opacity(0.85), lineWidth: 1.5)
                                    )
                                    .shadow(color: DreamTheme.starGold.opacity(0.18), radius: 4, x: 0, y: 2)

                                    Text("按星标")
                                        .font(.caption2.weight(.semibold))
                                        .foregroundStyle(DreamTheme.starGold)
                                }
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .disabled(busyID != nil)
                            .accessibilityLabel("按星标模式「\(defaultName)」干活")
                            .accessibilityHint("点击直接启动已星标的默认清洁模式")
                        }
                    }

                    if let prefix = vacuumButtonPrefix {
                        HStack(spacing: 5) {
                            Image(systemName: "star.fill")
                                .font(.system(size: 10, weight: .bold))
                                .foregroundStyle(DreamTheme.starGold)
                            Text("点右上角星星，直接按星标模式「\(Self.vacuumModes.first { $0.0 == vacuumDefaultMode }?.1 ?? "先扫后拖")」干活")
                                .font(.caption2)
                                .foregroundStyle(DreamTheme.inkSecondary)
                        }
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Color.white.opacity(0.65))
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))

                        VStack(alignment: .leading, spacing: 8) {
                            Text("一键清洁")
                                .font(.caption.weight(.semibold))
                                .foregroundStyle(DreamTheme.inkSecondary)
                            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 3), spacing: 8) {
                                ForEach(Self.vacuumModes, id: \.0) { mode in
                                    let eid = prefix + mode.0
                                    let isDefault = mode.0 == vacuumDefaultMode
                                Button {
                                    Task { await pressEntity(eid) }
                                } label: {
                                    ZStack(alignment: .topTrailing) {
                                        VStack(spacing: 6) {
                                            Image(systemName: mode.2)
                                                .font(.system(size: 24, weight: .semibold))
                                                .foregroundStyle(isDefault ? DreamTheme.inkPrimary : DreamTheme.inkSecondary)
                                                .frame(height: 30)
                                            Text(mode.1)
                                                .font(.caption.weight(isDefault ? .bold : .semibold))
                                                .foregroundStyle(DreamTheme.inkPrimary)
                                                .lineLimit(1)
                                                .minimumScaleFactor(0.8)
                                        }
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 12)

                                        if isDefault {
                                            Image(systemName: "star.fill")
                                                .font(.system(size: 11, weight: .bold))
                                                .foregroundStyle(DreamTheme.starGold)
                                                .padding(6)
                                        }
                                    }
                                    .background(Color.white.opacity(isDefault ? 0.85 : 0.55))
                                    .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                                    .overlay(
                                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                                            .stroke(isDefault ? DreamTheme.starGold.opacity(0.8) : Color.clear, lineWidth: 1.5)
                                    )
                                }
                                .buttonStyle(.plain)
                                    .disabled(busyID != nil)
                                }
                            }
                        }
                    }

                    Button {
                        Task { await act(v.entityId, "return_to_base") }
                    } label: {
                        chipLabelText("回充", filled: true)
                    }
                    .buttonStyle(.plain)
                    .disabled(busyID != nil)
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .bentoCard(color: DreamTheme.bentoSeaSalt.opacity(0.9), cornerRadius: 22)
            }
        }
    }

    private func vacuumStatusLine(_ v: SmartHomeVacuum, currentRoom: String?) -> String {
        var parts: [String] = []
        parts.append(vacuumStateCN(v.state))
        if let b = v.battery { parts.append("电量 \(b)%") }
        if let room = currentRoom, !room.isEmpty { parts.append("在\(room)") }
        return parts.joined(separator: " · ")
    }

    private func vacuumStateCN(_ s: String) -> String {
        switch s {
        case "docked": return "在充电座"
        case "cleaning": return "正在清扫"
        case "returning": return "正在回充"
        case "paused": return "已暂停"
        case "idle": return "待机"
        case "error": return "出错了"
        case "unavailable": return "离线"
        default: return s
        }
    }

    // MARK: - 阳台浇花（最底独立卡片，无二级展开，仅开/关）

    private func wateringCard(_ device: SmartHomeRoomDevice) -> some View {
        HStack(spacing: 12) {
            SketchIconBadge(systemName: "drop.fill", tintColor: DreamTheme.bentoMint)
            VStack(alignment: .leading, spacing: 2) {
                Text("阳台浇花")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(DreamTheme.inkPrimary)
                Text(!device.available ? "离线" : (device.on ? "浇水中" : "已关闭"))
                    .font(.caption)
                    .foregroundStyle(device.on ? DreamTheme.sageGreen : DreamTheme.inkSecondary)
            }
            Spacer()
            if device.available {
                HStack(spacing: 8) {
                    Button {
                        Task { await act(device.entityId, "turn_on") }
                    } label: {
                        Text("开")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(device.on ? DreamTheme.pillDarkFg : DreamTheme.inkPrimary)
                            .frame(width: 46, height: 32)
                            .background(device.on ? DreamTheme.pillDarkBg : Color.white.opacity(0.75))
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .disabled(busyID != nil)

                    Button {
                        Task { await act(device.entityId, "turn_off") }
                    } label: {
                        Text("关")
                            .font(.caption.weight(.bold))
                            .foregroundStyle(!device.on ? DreamTheme.pillDarkFg : DreamTheme.inkPrimary)
                            .frame(width: 46, height: 32)
                            .background(!device.on ? DreamTheme.pillDarkBg : Color.white.opacity(0.75))
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .disabled(busyID != nil)
                }
            }
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .bentoCard(color: DreamTheme.bentoMint.opacity(0.88), cornerRadius: 22)
    }

    // MARK: - 通用行组件与工具

    private func subHeader(_ title: String) -> some View {
        Text(title)
            .font(.caption2.weight(.semibold))
            .foregroundStyle(DreamTheme.inkSecondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, 4)
    }

    private func deviceRow(_ item: SmartHomeRoomDevice) -> some View {
        HStack(spacing: 10) {
            Circle()
                .fill(item.on ? DreamTheme.starGold : DreamTheme.inkBorder.opacity(0.6))
                .frame(width: 8, height: 8)

            VStack(alignment: .leading, spacing: 1) {
                Text(cleanName(item.name))
                    .font(.caption.weight(.medium))
                    .foregroundStyle(item.available ? DreamTheme.inkPrimary : DreamTheme.inkSecondary)
                    .lineLimit(2)
                if !item.available {
                    Text("离线")
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.inkSecondary)
                }
            }

            Spacer()

            if item.available {
                HStack(spacing: 5) {
                    Button {
                        Task { await act(item.entityId, "turn_on") }
                    } label: {
                        Text("开")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(item.on ? Color.white : DreamTheme.inkPrimary)
                            .frame(width: 34, height: 26)
                            .background(item.on ? DreamTheme.inkPrimary.opacity(0.85) : Color.white.opacity(0.85))
                            .clipShape(Capsule())
                            .overlay(Capsule().stroke(DreamTheme.inkBorder.opacity(item.on ? 0 : 0.6), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .disabled(busyID != nil)

                    Button {
                        Task { await act(item.entityId, "turn_off") }
                    } label: {
                        Text("关")
                            .font(.caption2.weight(.bold))
                            .foregroundStyle(!item.on ? DreamTheme.pillDarkFg : DreamTheme.inkPrimary)
                            .frame(width: 34, height: 26)
                            .background(!item.on ? DreamTheme.pillDarkBg : Color.white.opacity(0.85))
                            .clipShape(Capsule())
                            .overlay(Capsule().stroke(DreamTheme.inkBorder.opacity(!item.on ? 0 : 0.6), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .disabled(busyID != nil)
                }
            }
        }
        .padding(.vertical, 2)
    }

    private func coverRow(_ cover: SmartHomeCover, roomName: String) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                Image(systemName: cover.iconName)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(DreamTheme.inkSecondary)
                    .frame(width: 28, height: 28)
                    .background(Color.white.opacity(0.75))
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

                VStack(alignment: .leading, spacing: 1) {
                    Text(cleanName(cover.name))
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(cover.available ? DreamTheme.inkPrimary : DreamTheme.inkSecondary)
                        .lineLimit(2)
                    Text(coverSubtitle(cover, roomName: roomName))
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.inkSecondary)
                }

                Spacer()

                if cover.available {
                    Button {
                        Task { await act(cover.entityId, "open_cover") }
                    } label: {
                        coverButtonLabel("开", active: cover.state == "open" || cover.position == 100)
                    }
                    .buttonStyle(.plain)
                    .disabled(busyID != nil)

                    Button {
                        Task { await act(cover.entityId, "close_cover") }
                    } label: {
                        coverButtonLabel("关", active: cover.state == "closed" || cover.position == 0)
                    }
                    .buttonStyle(.plain)
                    .disabled(busyID != nil)
                }
            }

            if cover.available {
                CoverPositionSlider(
                    position: cover.position ?? (cover.state == "open" ? 100 : 0),
                    disabled: busyID != nil
                ) { value in
                    Task { await actCoverPosition(cover.entityId, value) }
                }
            }
        }
        .padding(10)
        .background(Color.white.opacity(0.55))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func coverSubtitle(_ cover: SmartHomeCover, roomName: String) -> String {
        var parts = [roomName, cover.kindLabel, coverStateCN(cover.state)]
        if let pos = cover.position { parts.append("开合 \(pos)%") }
        return parts.joined(separator: " · ")
    }

    private func coverButtonLabel(_ title: String, active: Bool) -> some View {
        Text(title)
            .font(.caption.weight(.bold))
            .foregroundStyle(active ? Color.white : DreamTheme.inkPrimary)
            .frame(width: 40, height: 30)
            .background(active ? DreamTheme.inkPrimary.opacity(0.85) : Color.white.opacity(0.85))
            .clipShape(Capsule())
            .overlay(Capsule().stroke(DreamTheme.inkBorder.opacity(0.6), lineWidth: 1))
    }

    @MainActor
    private func actCoverPosition(_ entityId: String, _ position: Int) async {
        busyID = entityId
        notice = nil
        errorMsg = nil
        defer { busyID = nil }
        do {
            try await DreamAPIClient.shared.smartHomeAction(entityId: entityId, service: "set_cover_position", data: ["position": position])
            await reload()
        } catch {
            errorMsg = error.localizedDescription
        }
    }

    private func roomLightDevices(_ room: SmartHomeRoom) -> [SmartHomeRoomDevice] {
        room.lights + room.keys.filter { $0.isLight == true }
    }

    private func findWateringDevice(in resp: SmartHomeRoomsResponse) -> SmartHomeRoomDevice? {
        for room in resp.rooms {
            if let hit = room.keys.first(where: { (wateringEntityId != nil && $0.entityId == wateringEntityId) || ($0.isLight != true && $0.name.contains("浇花")) }) {
                return hit
            }
        }
        return nil
    }

    private func roomIcon(_ name: String) -> String {
        switch name {
        case "客厅": return "sofa.fill"
        case "主卧": return "bed.double.fill"
        case "儿童房": return "teddybear.fill"
        case "厨房": return "fork.knife"
        case "走廊": return "figure.walk"
        case "健身房": return "dumbbell.fill"
        case "书房": return "books.vertical.fill"
        case "客卫": return "shower.fill"
        case "主卫": return "bathtub.fill"
        case "阳台": return "leaf.fill"
        case "仓库": return "archivebox.fill"
        default: return "house.fill"
        }
    }

    private func coverStateCN(_ s: String) -> String {
        switch s {
        case "open": return "已打开"
        case "closed": return "已关闭"
        case "opening": return "正在打开"
        case "closing": return "正在关闭"
        case "unavailable": return "离线"
        default: return s
        }
    }

    private func cleanName(_ s: String) -> String {
        s.replacingOccurrences(of: "  ", with: " ").trimmingCharacters(in: .whitespaces)
    }

    private func chipLabelText(_ title: String, filled: Bool) -> some View {
        Text(title)
            .font(.caption.weight(.bold))
            .foregroundStyle(filled ? DreamTheme.pillDarkFg : DreamTheme.inkPrimary)
            .padding(.horizontal, 14)
            .padding(.vertical, 9)
            .background(filled ? DreamTheme.pillDarkBg : DreamTheme.softSurface)
            .clipShape(Capsule())
    }

    // MARK: - 动作

    @MainActor
    private func reload() async {
        if rooms == nil { isLoading = true }
        defer { isLoading = false }
        do {
            rooms = try await DreamAPIClient.shared.fetchSmartHomeRooms()
            errorMsg = nil
        } catch {
            errorMsg = error.localizedDescription
        }
    }

    @MainActor
    private func act(_ entityId: String, _ service: String) async {
        busyID = entityId
        notice = nil
        defer { busyID = nil }
        do {
            try await DreamAPIClient.shared.smartHomeAction(entityId: entityId, service: service)
            await reload()
        } catch {
            errorMsg = error.localizedDescription
        }
    }

    @MainActor
    private func toggleRoomLights(_ room: SmartHomeRoom, items: [SmartHomeRoomDevice], turnOff: Bool) async {
        busyID = "room:\(room.name)"
        notice = nil
        errorMsg = nil
        defer { busyID = nil }

        let service = turnOff ? "turn_off" : "turn_on"
        let targets = items.filter { item in
            guard item.available else { return false }
            return turnOff ? item.on : !item.on
        }
        var seen = Set<String>()
        var done = 0
        var failed = 0
        for item in targets where seen.insert(item.entityId).inserted {
            do {
                try await DreamAPIClient.shared.smartHomeAction(entityId: item.entityId, service: service)
                done += 1
            } catch {
                failed += 1
            }
        }
        notice = failed == 0
            ? "\(room.name)已\(turnOff ? "关" : "开") \(done) 项"
            : "\(room.name)\(turnOff ? "关" : "开")了 \(done) 项，失败 \(failed) 项"
        await reload()
    }

    @MainActor
    private func press(_ btn: SmartHomePetkitButton?) async {
        guard let btn else {
            errorMsg = "找不到这个按钮"
            return
        }
        await pressEntity(btn.entityId)
    }

    @MainActor
    private func pressEntity(_ entityId: String) async {
        busyID = entityId
        notice = nil
        defer { busyID = nil }
        do {
            try await DreamAPIClient.shared.smartHomeAction(entityId: entityId, service: "press")
            await reload()
        } catch {
            errorMsg = error.localizedDescription
        }
    }

    @MainActor
    private func turnAllOff() async {
        busyID = "all_lights_off"
        notice = nil
        defer { busyID = nil }
        do {
            let r = try await DreamAPIClient.shared.smartHomeAllLightsOff()
            notice = "已关掉 \(r.turnedOff) 盏灯"
            await reload()
        } catch {
            errorMsg = error.localizedDescription
        }
    }

    @MainActor
    private func turnAllOn() async {
        guard let resp = rooms else { return }
        busyID = "all_lights_on"
        notice = nil
        errorMsg = nil
        defer { busyID = nil }

        let targets = resp.rooms
            .flatMap { roomLightDevices($0) }
            .filter { $0.available && !$0.on }
        var seen = Set<String>()
        var done = 0
        var failed = 0
        for item in targets where seen.insert(item.entityId).inserted {
            do {
                try await DreamAPIClient.shared.smartHomeAction(entityId: item.entityId, service: "turn_on")
                done += 1
            } catch {
                failed += 1
            }
        }
        notice = failed == 0
            ? "已打开 \(done) 项灯具"
            : "已打开 \(done) 项，失败 \(failed) 项"
        await reload()
    }

    @MainActor
    private func setCovers(_ items: [(roomName: String, cover: SmartHomeCover)], label: String, busyKey: String, open: Bool) async {
        busyID = busyKey
        notice = nil
        errorMsg = nil
        defer { busyID = nil }

        let service = open ? "open_cover" : "close_cover"
        let targets = items.map(\.cover).filter(\.available)
        var seen = Set<String>()
        var done = 0
        var failed = 0
        for cover in targets where seen.insert(cover.entityId).inserted {
            do {
                try await DreamAPIClient.shared.smartHomeAction(entityId: cover.entityId, service: service)
                done += 1
            } catch {
                failed += 1
            }
        }
        let verb = open ? "全开" : "全关"
        notice = failed == 0
            ? "\(label)已\(verb) \(done) 项"
            : "\(label)\(verb)成功 \(done) 项，失败 \(failed) 项"
        await reload()
    }
}


/// 窗帘 / 开窗器百分比滑块：拖动只改本地值，松手（onEditingChanged=false）才提交
private struct CoverPositionSlider: View {
    let position: Int
    let disabled: Bool
    let onCommit: (Int) -> Void

    @State private var value: Double = 0
    @State private var isDragging = false

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "sun.max")
                .font(.system(size: 10))
                .foregroundStyle(DreamTheme.inkSecondary)
            Slider(value: $value, in: 0 ... 100, step: 1) { editing in
                isDragging = editing
                if !editing { onCommit(Int(value.rounded())) }
            }
            .tint(DreamTheme.inkPrimary)
            .disabled(disabled)
            Text("\(Int(value.rounded()))%")
                .font(.caption.weight(.semibold))
                .monospacedDigit()
                .foregroundStyle(DreamTheme.inkPrimary)
                .frame(width: 40, alignment: .trailing)
        }
        .onAppear { value = Double(position) }
        .onChange(of: position) { _, newPos in
            if !isDragging { value = Double(newPos) }
        }
    }
}
