import SwiftUI

struct PeriodsView: View {
    @ObservedObject var config = DreamConfigStore.shared
    @ObservedObject var collector = SignalCollector.shared

    @State private var items: [PeriodRecord] = []
    @State private var summary: PeriodSummary?
    @State private var startDate = Date()
    @State private var hasEndDate = false
    @State private var endDate = Date()
    @State private var note = ""
    @State private var writeBackHealthKit = true
    @State private var isLoading = false
    @State private var isSending = false
    @State private var isSyncingHealth = false
    @State private var syncHint: String?
    @State private var errorMsg: String?

    private let dateFmt: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "yyyy-MM-dd"
        return f
    }()

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                summaryCard
                healthSyncCard
                addCard

                if let syncHint {
                    Text(syncHint)
                        .font(.caption)
                        .foregroundStyle(DreamTheme.sageGreen)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }

                if let errorMsg {
                    Text(errorMsg)
                        .font(.caption)
                        .foregroundStyle(DreamTheme.terracotta)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }

                if isLoading && items.isEmpty {
                    ProgressView().padding(.top, 30)
                } else if items.isEmpty {
                    Text("还没有记录～")
                        .font(.caption)
                        .foregroundStyle(DreamTheme.inkSecondary)
                        .padding(.top, 20)
                } else {
                    recordCard
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 30)
        }
        .background(DreamTheme.paperBackground.ignoresSafeArea())
        .navigationTitle("经期")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .refreshable { await load() }
    }

    // MARK: - 摘要卡片

    private var summaryCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                SketchIconBadge(systemName: "drop.fill", size: 34)
                Text("周期小结")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(DreamTheme.inkPrimary)
                Spacer()
            }

            HStack(spacing: 18) {
                statCell(title: "已记录", value: "\(summary?.count ?? items.count) 次")
                statCell(title: "平均周期", value: summary?.avgCycleDays.map { "\($0) 天" } ?? "—")
                statCell(title: "预计下次", value: summary?.predictedNextStart ?? "—")
            }
        }
        .padding(16)
        .bentoCard(color: DreamTheme.bentoLilac, cornerRadius: 22)
    }

    private func statCell(title: String, value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.caption2)
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.8))
            Text(value)
                .font(.subheadline.weight(.bold))
                .foregroundStyle(DreamTheme.bentoInkText)
        }
    }

    // MARK: - iPhone「健康」经期跟踪同步

    private var healthSyncCard: some View {
        HStack(spacing: 12) {
            Image(systemName: "heart.text.square.fill")
                .font(.system(size: 24))
                .foregroundStyle(Color(red: 0.86, green: 0.40, blue: 0.52))
            VStack(alignment: .leading, spacing: 3) {
                Text("与 iPhone「健康」经期跟踪同步")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(DreamTheme.inkPrimary)
                Text("你在系统健康里记过的周期可直接同步过来；在这里记也会自动写回健康。")
                    .font(.caption2)
                    .foregroundStyle(DreamTheme.inkSecondary)
            }
            Spacer(minLength: 4)
            Button {
                Task { await syncFromHealthKit() }
            } label: {
                Text(isSyncingHealth ? "同步中…" : "立即同步")
                    .font(.caption.weight(.bold))
                    .foregroundStyle(DreamTheme.pillDarkFg)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(DreamTheme.pillDarkBg)
                    .clipShape(Capsule())
            }
            .disabled(isSyncingHealth || !config.isConfigured)
        }
        .padding(14)
        .bentoCard(color: DreamTheme.bentoPink, cornerRadius: 20)
    }

    // MARK: - 新增记录

    private var addCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("记一次")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(DreamTheme.inkPrimary)

            DatePicker("开始日期", selection: $startDate, displayedComponents: .date)
                .font(.caption)
                .foregroundStyle(DreamTheme.inkPrimary)

            Toggle("记录结束日期", isOn: $hasEndDate)
                .font(.caption)
                .tint(DreamTheme.sageGreen)

            if hasEndDate {
                DatePicker("结束日期", selection: $endDate, in: startDate..., displayedComponents: .date)
                    .font(.caption)
                    .foregroundStyle(DreamTheme.inkPrimary)
            }

            Toggle("同时写回 iPhone「健康」App", isOn: $writeBackHealthKit)
                .font(.caption)
                .tint(Color(red: 0.86, green: 0.40, blue: 0.52))

            TextField("备注（可选）", text: $note)
                .font(.caption)
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(DreamTheme.paperBackground)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(DreamTheme.inkBorder, lineWidth: 1))

            Button {
                Task { await addPeriod() }
            } label: {
                Text(isSending ? "…" : "记录")
                    .font(.subheadline.weight(.bold))
                    .foregroundStyle(DreamTheme.pillDarkFg)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
                    .background(DreamTheme.pillDarkBg)
                    .clipShape(Capsule())
            }
            .disabled(isSending || !config.isConfigured)
        }
        .padding(16)
        .sketchCard(cornerRadius: 22)
    }

    // MARK: - 记录列表

    private var recordCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("历史记录")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(DreamTheme.inkPrimary)

            ForEach(items) { item in
                HStack(alignment: .top) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(periodRange(item))
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(DreamTheme.inkPrimary)
                        if let note = item.note, !note.isEmpty {
                            Text(note)
                                .font(.caption2)
                                .foregroundStyle(DreamTheme.inkSecondary)
                        }
                    }
                    Spacer()
                    Button {
                        Task { await remove(item) }
                    } label: {
                        Image(systemName: "trash")
                            .font(.caption)
                            .foregroundStyle(DreamTheme.inkSecondary.opacity(0.7))
                    }
                    .buttonStyle(.plain)
                }
                .padding(.vertical, 3)
                if item.id != items.last?.id {
                    Divider().overlay(DreamTheme.inkBorder.opacity(0.5))
                }
            }
        }
        .padding(16)
        .sketchCard(cornerRadius: 22)
    }

    private func periodRange(_ item: PeriodRecord) -> String {
        if let end = item.endDate, !end.isEmpty {
            return "\(item.startDate) → \(end)"
        }
        return item.startDate
    }

    // MARK: - 数据操作

    private func load() async {
        guard config.isConfigured else {
            errorMsg = "还没配置 Mac 服务端地址与 Token"
            return
        }
        isLoading = true
        errorMsg = nil
        defer { isLoading = false }
        do {
            let r = try await DreamAPIClient.shared.listPeriods()
            items = r.items
            summary = r.summary
        } catch {
            errorMsg = "加载失败：\(error.localizedDescription)"
        }
    }

    private func addPeriod() async {
        isSending = true
        errorMsg = nil
        defer { isSending = false }
        do {
            let start = dateFmt.string(from: startDate)
            var end: String? = nil
            var resolvedEndDate: Date? = nil
            if hasEndDate {
                let e = endDate < startDate ? startDate : endDate
                resolvedEndDate = e
                end = dateFmt.string(from: e)
            }
            let n = note.trimmingCharacters(in: .whitespaces)
            let rec = try await DreamAPIClient.shared.createPeriod(
                startDate: start,
                endDate: end,
                note: n.isEmpty ? nil : n
            )
            if writeBackHealthKit {
                try? await collector.savePeriodToHealthKit(startDate: startDate, endDate: resolvedEndDate)
            }
            items.insert(rec, at: 0)
            note = ""
            hasEndDate = false
            syncHint = writeBackHealthKit ? "已记录并同步写回 iPhone「健康」✓" : "已记录 ✓"
            await reloadSummary()
        } catch {
            errorMsg = "记录失败：\(error.localizedDescription)"
        }
    }

    private func syncFromHealthKit() async {
        guard config.isConfigured else {
            errorMsg = "还没配置 Mac 服务端地址与 Token"
            return
        }
        isSyncingHealth = true
        errorMsg = nil
        syncHint = nil
        defer { isSyncingHealth = false }
        do {
            let cycles = await collector.fetchHealthKitPeriodCycles(monthsBack: 12)
            if cycles.isEmpty {
                syncHint = "暂未在「健康」读到经期记录（请确认已授权经期跟踪读写权限）"
                return
            }
            let resp = try await DreamAPIClient.shared.syncPeriods(records: cycles)
            items = resp.items
            summary = resp.summary
            syncHint = "健康同步完成：新增 \(resp.inserted) 条，更新 \(resp.updated) 条 ✓"
        } catch {
            errorMsg = "同步失败：\(error.localizedDescription)"
        }
    }

    private func reloadSummary() async {
        if let r = try? await DreamAPIClient.shared.listPeriods() {
            items = r.items
            summary = r.summary
        }
    }

    private func remove(_ item: PeriodRecord) async {
        errorMsg = nil
        do {
            try await DreamAPIClient.shared.deletePeriod(id: item.id)
            items.removeAll { $0.id == item.id }
            await reloadSummary()
        } catch {
            errorMsg = "删除失败：\(error.localizedDescription)"
        }
    }
}
