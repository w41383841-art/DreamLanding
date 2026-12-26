import SwiftUI
import PhotosUI
import WidgetKit

struct ParcelsView: View {
    var onBackHome: (() -> Void)? = nil
    @ObservedObject var config = DreamConfigStore.shared

    @State private var items: [ParcelItem] = []
    @State private var showPicked = false
    @State private var isSelecting = false
    @State private var selectedParcelIds: Set<String> = []
    @State private var showBatchConfirmAlert = false
    @State private var showBatchDeleteAlert = false
    @State private var pendingDeleteParcel: ParcelItem? = nil
    @State private var selectedPhotoItem: PhotosPickerItem?
    @State private var candidates: [ParsedParcelCandidate] = []
    @State private var showAddSheet = false
    @State private var pendingConfirmParcel: ParcelItem?
    @State private var manualCode = ""
    @State private var manualStation = ""
    @State private var manualCourier = ""
    @State private var statusMsg: String?
    @State private var isBusy = false

    private var pendingCount: Int {
        items.filter { $0.status == "pending" }.count
    }

    private var groupedPending: [(String, [ParcelItem])] {
        let filtered = items.filter { showPicked ? true : $0.status == "pending" }
        let dict = Dictionary(grouping: filtered) { item in
            PickupCodeParser.normalizeStationKey(item.stationName)
        }
        let groups: [(String, [ParcelItem])] = dict.values.compactMap { list in
            guard !list.isEmpty else { return nil }
            let cleanedNames = list.map { PickupCodeParser.cleanStationDisplay($0.stationName) }.filter { !$0.isEmpty }
            let display = cleanedNames.min(by: { a, b in
                let aDirty = a.contains("｜") || a.contains("|")
                let bDirty = b.contains("｜") || b.contains("|")
                if aDirty != bDirty { return !aDirty }
                return a.count < b.count
            }) ?? "未填写地址"
            return (display, list)
        }
        return groups.sorted { $0.0 < $1.0 }
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    topHeader
                    heroBanner
                    actionBar

                    if let statusMsg {
                        Text(statusMsg)
                            .font(.caption.weight(.medium))
                            .foregroundStyle(DreamTheme.inkSecondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 6)
                    }

                    if !candidates.isEmpty {
                        candidateCard
                    }

                    if groupedPending.isEmpty {
                        VStack(spacing: 10) {
                            Image("chibi_parcel")
                                .resizable()
                                .scaledToFit()
                                .frame(height: 150)
                                .shadow(color: Color.black.opacity(0.08), radius: 8, y: 4)
                            Text(showPicked ? "暂无快递记录" : AppBranding.emptyParcelsText)
                                .font(.subheadline.weight(.medium))
                                .foregroundStyle(DreamTheme.inkSecondary)
                        }
                        .frame(maxWidth: .infinity)
                        .padding(24)
                        .sketchCard(cornerRadius: 24)
                    } else {
                        ForEach(groupedPending, id: \.0) { station, list in
                            stationCard(station: station, list: list)
                        }
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 6)
                .padding(.bottom, 24)
            }
            .background(DreamTheme.paperBackground.ignoresSafeArea())
            .toolbar(.hidden, for: .navigationBar)
            .refreshable { await loadParcels() }
            .task {
                if config.isConfigured { await loadParcels() }
            }
            .onChange(of: selectedPhotoItem) { _, newItem in
                guard let newItem else { return }
                Task { await handlePhotoOCR(newItem) }
            }
            .sheet(isPresented: $showAddSheet) {
                addManualSheet
            }
            .alert(
                "确认已取走这件快递？",
                isPresented: Binding(
                    get: { pendingConfirmParcel != nil },
                    set: { if !$0 { pendingConfirmParcel = nil } }
                ),
                presenting: pendingConfirmParcel
            ) { item in
                Button("取消", role: .cancel) {
                    pendingConfirmParcel = nil
                }
                Button("确认已取") {
                    pendingConfirmParcel = nil
                    Task { await togglePicked(item) }
                }
            } message: { item in
                let station = item.stationName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? "未填写地址" : item.stationName
                Text("驿站：\(station)\n取件码：\(item.pickupCode)\n确认后会把它从待取列表和小组件里撤下。")
            }
            .alert("确认删除这件快递？", isPresented: Binding(
                get: { pendingDeleteParcel != nil },
                set: { if !$0 { pendingDeleteParcel = nil } }
            ), presenting: pendingDeleteParcel) { item in
                Button("取消", role: .cancel) {
                    pendingDeleteParcel = nil
                }
                Button("确认删除", role: .destructive) {
                    pendingDeleteParcel = nil
                    Task { await removeParcel(item) }
                }
            } message: { item in
                Text("取件码：\(item.pickupCode)\n删除后将无法恢复。")
            }
            .alert("是否取走了这些待取快递？", isPresented: $showBatchConfirmAlert) {
                Button("取消", role: .cancel) {}
                Button("确认已取") {
                    let ids = Array(selectedParcelIds)
                    Task {
                        for id in ids {
                            if let it = items.first(where: { $0.id == id && $0.status != "picked" }) {
                                await togglePicked(it)
                            }
                        }
                        selectedParcelIds.removeAll()
                        isSelecting = false
                    }
                }
            } message: {
                let pendingSelected = items.filter { selectedParcelIds.contains($0.id) && $0.status != "picked" }.count
                Text("确认后这 \(pendingSelected) 个待取快递会从待取列表和小组件里撤下。")
            }
            .alert("确认删除选中的 \(selectedParcelIds.count) 件快递？", isPresented: $showBatchDeleteAlert) {
                Button("取消", role: .cancel) {}
                Button("确认删除", role: .destructive) {
                    let toDelete = items.filter { selectedParcelIds.contains($0.id) }
                    Task {
                        for it in toDelete {
                            await removeParcel(it)
                        }
                        selectedParcelIds.removeAll()
                        isSelecting = false
                    }
                }
            } message: {
                Text("删除后将无法恢复，包括其中已选中的取件记录。")
            }
        }
    }

    private var topHeader: some View {
        HStack(spacing: 10) {
            if let onBackHome {
                Button(action: onBackHome) {
                    HStack(spacing: 4) {
                        Image(systemName: "chevron.left")
                            .font(.caption.weight(.bold))
                        Text("返回")
                            .font(.subheadline.weight(.bold))
                            .lineLimit(1)
                    }
                    .foregroundStyle(DreamTheme.inkPrimary)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(DreamTheme.cardBackground)
                    .clipShape(Capsule())
                    .overlay(Capsule().stroke(DreamTheme.inkBorder, lineWidth: 1))
                }
                .fixedSize(horizontal: true, vertical: false)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text("取件码")
                    .font(.system(size: 24, weight: .bold, design: .rounded))
                    .foregroundStyle(DreamTheme.inkPrimary)
                    .lineLimit(1)
                Text("按驿站分组 · 截图/剪贴板一键提取")
                    .font(.caption2.weight(.medium))
                    .foregroundStyle(DreamTheme.inkSecondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            Spacer(minLength: 4)
            HStack(spacing: 6) {
                Button {
                    showPicked = false
                    if isSelecting {
                        selectedParcelIds.removeAll()
                    }
                } label: {
                    Text("待取")
                        .font(.caption.weight(.bold))
                        .lineLimit(1)
                        .foregroundStyle(!showPicked ? DreamTheme.pillDarkFg : DreamTheme.inkPrimary)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(!showPicked ? DreamTheme.pillDarkBg : DreamTheme.cardBackground)
                        .clipShape(Capsule())
                }
                Button {
                    showPicked = true
                    if isSelecting {
                        selectedParcelIds.removeAll()
                    }
                } label: {
                    Text("全部")
                        .font(.caption.weight(.bold))
                        .lineLimit(1)
                        .foregroundStyle(showPicked ? DreamTheme.pillDarkFg : DreamTheme.inkPrimary)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(showPicked ? DreamTheme.pillDarkBg : DreamTheme.cardBackground)
                        .clipShape(Capsule())
                }
            }
            .fixedSize(horizontal: true, vertical: false)
        }
        .padding(.vertical, 4)
    }

    private var heroBanner: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 6) {
                Text(pendingCount > 0 ? "待取 \(pendingCount) 件" : "全部已取走")
                    .font(.system(size: 22, weight: .bold, design: .rounded))
                    .foregroundStyle(DreamTheme.bentoInkText)
                Text(pendingCount > 0 ? "点一下取件码，或点「批量选择」一次处理多件。" : "可以截图短信或粘贴通知，自动识别取件码。")
                    .font(.caption)
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.78))
            }
            Spacer()
            Image("chibi_parcel")
                .resizable()
                .scaledToFit()
                .frame(width: 96, height: 124)
                .shadow(color: Color.black.opacity(0.08), radius: 6, y: 3)
        }
        .padding(.leading, 18)
        .padding(.trailing, 12)
        .padding(.vertical, 8)
        .bentoCard(color: DreamTheme.bentoOrange, cornerRadius: 24)
    }

    private var actionBar: some View {
        VStack(spacing: 10) {
            HStack(spacing: 8) {
                PhotosPicker(selection: $selectedPhotoItem, matching: .images) {
                    Label("截图识别", systemImage: "text.viewfinder")
                        .font(.caption.weight(.bold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .foregroundStyle(DreamTheme.pillDarkFg)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 10)
                        .frame(maxWidth: .infinity)
                        .background(DreamTheme.pillDarkBg)
                        .clipShape(Capsule())
                }

                Button {
                    parseClipboard()
                } label: {
                    Label("剪贴板", systemImage: "doc.on.clipboard")
                        .font(.caption.weight(.bold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .foregroundStyle(DreamTheme.inkPrimary)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 10)
                        .frame(maxWidth: .infinity)
                        .background(DreamTheme.cardBackground)
                        .clipShape(Capsule())
                        .overlay(Capsule().stroke(DreamTheme.inkBorder, lineWidth: 1))
                }

                Button {
                    showAddSheet = true
                } label: {
                    Label("手动", systemImage: "plus")
                        .font(.caption.weight(.bold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .foregroundStyle(DreamTheme.inkPrimary)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 10)
                        .frame(maxWidth: .infinity)
                        .background(DreamTheme.cardBackground)
                        .clipShape(Capsule())
                        .overlay(Capsule().stroke(DreamTheme.inkBorder, lineWidth: 1))
                }
            }
            if isSelecting {
                let selectableIds = (showPicked ? items : items.filter { $0.status != "picked" }).map(\.id)
                let selectedPendingCount = items.filter { selectedParcelIds.contains($0.id) && $0.status != "picked" }.count
                HStack(spacing: 6) {
                    Text("已选 \(selectedParcelIds.count)")
                        .font(.caption.weight(.bold))
                        .lineLimit(1)
                        .foregroundStyle(DreamTheme.inkPrimary)
                    Spacer(minLength: 4)
                    Button {
                        if selectedParcelIds.count == selectableIds.count && !selectableIds.isEmpty {
                            selectedParcelIds.removeAll()
                        } else {
                            selectedParcelIds = Set(selectableIds)
                        }
                    } label: {
                        Text(selectedParcelIds.count == selectableIds.count && !selectableIds.isEmpty ? "取消全选" : (showPicked ? "全选" : "全选待取"))
                            .font(.caption2.weight(.semibold))
                            .lineLimit(1)
                            .foregroundStyle(DreamTheme.inkPrimary)
                            .padding(.horizontal, 9)
                            .padding(.vertical, 6)
                            .background(DreamTheme.cardBackground)
                            .clipShape(Capsule())
                            .overlay(Capsule().stroke(DreamTheme.inkBorder, lineWidth: 1))
                    }
                    .fixedSize(horizontal: true, vertical: false)
                    if selectedPendingCount > 0 || !showPicked {
                        Button {
                            if selectedPendingCount > 0 {
                                showBatchConfirmAlert = true
                            }
                        } label: {
                            Text("已取(\(selectedPendingCount))")
                                .font(.caption2.weight(.bold))
                                .lineLimit(1)
                                .foregroundStyle(DreamTheme.pillDarkFg)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(selectedPendingCount == 0 ? DreamTheme.inkSecondary.opacity(0.4) : DreamTheme.sageGreen)
                                .clipShape(Capsule())
                        }
                        .fixedSize(horizontal: true, vertical: false)
                        .disabled(selectedPendingCount == 0)
                    }
                    Button(role: .destructive) {
                        if !selectedParcelIds.isEmpty {
                            showBatchDeleteAlert = true
                        }
                    } label: {
                        Text("删除(\(selectedParcelIds.count))")
                            .font(.caption2.weight(.bold))
                            .lineLimit(1)
                            .foregroundStyle(Color.white)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(selectedParcelIds.isEmpty ? DreamTheme.inkSecondary.opacity(0.4) : DreamTheme.terracotta)
                            .clipShape(Capsule())
                    }
                    .fixedSize(horizontal: true, vertical: false)
                    .disabled(selectedParcelIds.isEmpty)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .background(DreamTheme.bentoButter)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(DreamTheme.inkBorder, lineWidth: 1))
            }
        }
    }

    private var candidateCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("识别结果（可直接修改后入库）")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(DreamTheme.inkPrimary)
                Spacer()
                Button("清空") {
                    candidates.removeAll()
                }
                .font(.caption.weight(.medium))
                .foregroundStyle(DreamTheme.inkSecondary)
            }

            ForEach($candidates) { $c in
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 8) {
                        TextField("取件码", text: $c.pickupCode)
                            .font(.headline.monospaced())
                            .foregroundStyle(DreamTheme.inkPrimary)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 6)
                            .background(DreamTheme.softSurface)
                            .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

                        Button("入库") {
                            Task { await addCandidate(c) }
                        }
                        .font(.caption.weight(.bold))
                        .foregroundStyle(DreamTheme.pillDarkFg)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(DreamTheme.pillDarkBg)
                        .clipShape(Capsule())
                        .disabled(c.pickupCode.trimmingCharacters(in: .whitespaces).isEmpty)
                    }

                    HStack(spacing: 6) {
                        Image(systemName: "mappin.and.ellipse")
                            .font(.caption)
                            .foregroundStyle(DreamTheme.inkSecondary)
                        TextField("取件地址/驿站（如 XX路菜鸟驿站）", text: $c.stationName)
                            .font(.caption.weight(.medium))
                            .foregroundStyle(DreamTheme.inkPrimary)
                    }
                    .padding(.horizontal, 8)
                    .padding(.vertical, 6)
                    .background(DreamTheme.softSurface)
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

                    HStack(spacing: 6) {
                        Image(systemName: "shippingbox")
                            .font(.caption)
                            .foregroundStyle(DreamTheme.inkSecondary)
                        TextField("快递公司（选填）", text: $c.courier)
                            .font(.caption)
                            .foregroundStyle(DreamTheme.inkSecondary)
                    }
                    .padding(.horizontal, 8)
                    .padding(.vertical, 5)
                    .background(DreamTheme.softSurface.opacity(0.7))
                    .clipShape(RoundedRectangle(cornerRadius: 8, style: .continuous))

                    if !c.rawLine.isEmpty {
                        Text("原文：\(c.rawLine)")
                            .font(.caption2)
                            .foregroundStyle(DreamTheme.inkSecondary)
                            .lineLimit(2)
                    }
                }
                .padding(12)
                .background(DreamTheme.paperBackground)
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
        }
        .padding(16)
        .bentoCard(color: DreamTheme.bentoButter, cornerRadius: 22)
    }

    private func hasMatchingFence(for station: String) -> Bool {
        let trimmed = station.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, trimmed != "未填写地址" else { return false }
        return config.stationFences.contains { fence in
            fence.enabled && SignalCollector.stationNameMatches(fenceName: fence.stationName, parcelStation: trimmed)
        }
    }

    private func stationCard(station: String, list: [ParcelItem]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .center, spacing: 6) {
                Image(systemName: "mappin.and.ellipse")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(DreamTheme.inkPrimary)
                Text(station)
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(DreamTheme.inkPrimary)
                    .fixedSize(horizontal: false, vertical: true)
                if hasMatchingFence(for: station) {
                    Image(systemName: "bell.badge.fill")
                        .font(.caption2.weight(.bold))
                        .foregroundStyle(DreamTheme.terracotta)
                        .accessibilityLabel("已关联围栏提醒")
                }
                Spacer(minLength: 4)
                if isSelecting || !list.isEmpty {
                    Button {
                        withAnimation(.easeInOut(duration: 0.18)) {
                            isSelecting.toggle()
                            selectedParcelIds.removeAll()
                        }
                    } label: {
                        Text(isSelecting ? "取消" : "批量选择")
                            .font(.caption2.weight(.bold))
                            .lineLimit(1)
                            .foregroundStyle(isSelecting ? DreamTheme.pillDarkFg : DreamTheme.inkPrimary)
                            .padding(.horizontal, 9)
                            .padding(.vertical, 4)
                            .background(isSelecting ? DreamTheme.terracotta : DreamTheme.cardBackground)
                            .clipShape(Capsule())
                            .overlay(Capsule().stroke(isSelecting ? DreamTheme.terracotta : DreamTheme.inkBorder, lineWidth: 1))
                    }
                    .fixedSize(horizontal: true, vertical: false)
                }
                Text("\(list.count) 件")
                    .font(.caption2.weight(.bold))
                    .lineLimit(1)
                    .foregroundStyle(DreamTheme.inkSecondary)
                    .padding(.horizontal, 9)
                    .padding(.vertical, 4)
                    .background(DreamTheme.softSurface)
                    .clipShape(Capsule())
                    .fixedSize(horizontal: true, vertical: false)
            }

            ForEach(list) { item in
                HStack(spacing: 12) {
                    if isSelecting {
                        Image(systemName: selectedParcelIds.contains(item.id) ? "checkmark.circle.fill" : "circle")
                            .font(.title3)
                            .foregroundStyle(selectedParcelIds.contains(item.id) ? DreamTheme.sageGreen : DreamTheme.inkPrimary)
                    }

                    VStack(alignment: .leading, spacing: 3) {
                        Text(item.pickupCode)
                            .font(.system(size: 18, weight: .bold, design: .monospaced))
                            .strikethrough(item.status == "picked")
                            .foregroundStyle(item.status == "picked" ? DreamTheme.inkSecondary : DreamTheme.inkPrimary)
                        if !item.courier.isEmpty {
                            Text(item.courier)
                                .font(.caption)
                                .foregroundStyle(DreamTheme.inkSecondary)
                        }
                    }
                    Spacer()
                    Button(role: .destructive) {
                        pendingDeleteParcel = item
                    } label: {
                        Image(systemName: "trash")
                            .font(.caption)
                            .foregroundStyle(DreamTheme.inkSecondary)
                            .padding(8)
                            .background(DreamTheme.softSurface)
                            .clipShape(Circle())
                    }
                }
                .padding(12)
                .background(DreamTheme.paperBackground)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .contentShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
                .onTapGesture {
                    if isSelecting {
                        if selectedParcelIds.contains(item.id) {
                            selectedParcelIds.remove(item.id)
                        } else {
                            selectedParcelIds.insert(item.id)
                        }
                    } else if item.status != "picked" {
                        pendingConfirmParcel = item
                    } else {
                        Task { await togglePicked(item) }
                    }
                }
            }
        }
        .padding(16)
        .sketchCard(cornerRadius: 22)
    }

    private var addManualSheet: some View {
        NavigationStack {
            Form {
                Section("手动录入取件码") {
                    TextField("取件码（如 3-2-1042）", text: $manualCode)
                    TextField("驿站名称", text: $manualStation)
                    TextField("快递公司（可选）", text: $manualCourier)
                }
            }
            .navigationTitle("新增取件码")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { showAddSheet = false }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        Task {
                            await saveManual()
                            showAddSheet = false
                        }
                    }
                    .disabled(manualCode.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
        }
    }

    private func loadParcels() async {
        guard config.isConfigured else { return }
        isBusy = true
        defer { isBusy = false }
        do {
            items = try await DreamAPIClient.shared.listParcels()
            if let summary = try? await DreamAPIClient.shared.fetchSummary() {
                config.cachedSummary = summary
                WidgetCenter.shared.reloadAllTimelines()
            }
            statusMsg = nil
        } catch {
            statusMsg = error.localizedDescription
        }
    }

    private func handlePhotoOCR(_ item: PhotosPickerItem) async {
        statusMsg = "正在识别截图文字..."
        do {
            guard let data = try await item.loadTransferable(type: Data.self),
                  let uiImage = UIImage(data: data) else {
                statusMsg = "读取图片失败"
                return
            }
            let text = try await PickupCodeParser.recognizeText(from: uiImage)
            let parsed = PickupCodeParser.parseCandidates(from: text)
            candidates = parsed
            statusMsg = parsed.isEmpty ? "未识别到明显取件码，请尝试手动录入" : "识别完成，请确认入库"
        } catch {
            statusMsg = "OCR 识别失败：\(error.localizedDescription)"
        }
    }

    private func parseClipboard() {
        let text = UIPasteboard.general.string ?? ""
        guard !text.isEmpty else {
            statusMsg = "剪贴板为空"
            return }
        let parsed = PickupCodeParser.parseCandidates(from: text)
        candidates = parsed
        statusMsg = parsed.isEmpty ? "剪贴板中未找到取件码" : "已从剪贴板识别到 \(parsed.count) 条"
    }

    private func addCandidate(_ c: ParsedParcelCandidate) async {
        do {
            _ = try await DreamAPIClient.shared.addParcel(
                pickupCode: c.pickupCode,
                stationName: c.stationName,
                courier: c.courier,
                rawText: c.rawLine,
                source: "ocr"
            )
            candidates.removeAll { $0.id == c.id }
            await loadParcels()
        } catch {
            statusMsg = error.localizedDescription
        }
    }

    private func saveManual() async {
        do {
            _ = try await DreamAPIClient.shared.addParcel(
                pickupCode: manualCode.trimmingCharacters(in: .whitespaces),
                stationName: manualStation.trimmingCharacters(in: .whitespaces),
                courier: manualCourier.trimmingCharacters(in: .whitespaces),
                source: "manual"
            )
            manualCode = ""
            manualCourier = ""
            await loadParcels()
        } catch {
            statusMsg = error.localizedDescription
        }
    }

    private func togglePicked(_ item: ParcelItem) async {
        do {
            _ = try await DreamAPIClient.shared.markParcelPicked(id: item.id, picked: item.status != "picked")
            await loadParcels()
        } catch {
            statusMsg = error.localizedDescription
        }
    }

    private func removeParcel(_ item: ParcelItem) async {
        do {
            try await DreamAPIClient.shared.deleteParcel(id: item.id)
            await loadParcels()
        } catch {
            statusMsg = error.localizedDescription
        }
    }
}
