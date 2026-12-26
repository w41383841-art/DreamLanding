import PhotosUI
import SwiftUI

struct ShiftsView: View {
    @ObservedObject var config = DreamConfigStore.shared

    @State private var items: [ShiftItem] = []
    @State private var summary: ShiftSummary?
    @State private var isLoading = false
    @State private var errorMessage: String?
    @State private var toastMessage: String?

    @State private var selectedPhotoItem: PhotosPickerItem?
    @State private var isRunningOCR = false
    @State private var ocrCandidates: [ShiftOCRCandidate] = []
    @State private var ocrWarnings: [String] = []
    @State private var showOCRSheet = false

    @State private var editingDate = Date()
    @State private var editingLabel = ""
    @State private var editingIsRest = false
    @State private var editingNote = ""
    @State private var editingExistingDate: String?
    @State private var showManualSheet = false
    @State private var pendingDeleteItem: ShiftItem?

    private let columns = Array(repeating: GridItem(.flexible(), spacing: 6), count: 7)
    private let weekdayHeaders = ["一", "二", "三", "四", "五", "六", "日"]

    private struct CalendarSlot: Identifiable {
        let isoDate: String
        let date: Date
        let item: ShiftItem?
        var id: String { isoDate }
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                summaryCard

                actionRow

                if let errorMessage {
                    Text(errorMessage)
                        .font(.caption)
                        .foregroundStyle(DreamTheme.terracotta)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 4)
                }

                if items.isEmpty && !isLoading {
                    emptyStateCard
                } else {
                    calendarGridSection
                    listSection
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
            .padding(.bottom, 30)
        }
        .background(DreamTheme.paperBackground.ignoresSafeArea())
        .navigationTitle("医生排班")
        .navigationBarTitleDisplayMode(.inline)
        .task { await load() }
        .refreshable { await load() }
        .onChange(of: selectedPhotoItem) { _, newItem in
            guard let newItem else { return }
            Task { await handlePhotoSelection(newItem) }
        }
        .sheet(isPresented: $showOCRSheet) {
            ocrConfirmSheet
        }
        .sheet(isPresented: $showManualSheet) {
            manualEditSheet
        }
        .alert("删除这条排班？", isPresented: Binding(
            get: { pendingDeleteItem != nil },
            set: { if !$0 { pendingDeleteItem = nil } }
        ), presenting: pendingDeleteItem) { item in
            Button("取消", role: .cancel) { pendingDeleteItem = nil }
            Button("删除", role: .destructive) {
                pendingDeleteItem = nil
                Task { await delete(item) }
            }
        } message: { item in
            Text("\(item.shiftDate) \(weekdayLabel(for: item.shiftDate)) · \(item.rawLabel)")
        }
        .overlay(alignment: .bottom) {
            if let toastMessage {
                Text(toastMessage)
                    .font(.footnote.weight(.medium))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 9)
                    .background(DreamTheme.pillDarkBg)
                    .clipShape(Capsule())
                    .padding(.bottom, 16)
            }
        }
    }

    // MARK: - 顶部摘要

    private var summaryCard: some View {
        HStack(spacing: 12) {
            SketchIconBadge(systemName: "calendar.badge.clock", size: 42)
            VStack(alignment: .leading, spacing: 4) {
                Text(todayHeadline)
                    .font(.headline.weight(.bold))
                    .foregroundStyle(DreamTheme.bentoInkText)
                Text(tomorrowSubline)
                    .font(.caption)
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.78))
            }
            Spacer()
            if let total = summary?.totalCount, total > 0 {
                Text("\(total) 天")
                    .font(.caption.weight(.bold))
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(Color.white.opacity(0.65))
                    .clipShape(Capsule())
                    .foregroundStyle(DreamTheme.bentoInkText)
            }
        }
        .padding(14)
        .bentoCard(color: DreamTheme.bentoLatte, cornerRadius: 22)
    }

    private var todayHeadline: String {
        if let today = summary?.today {
            return "今日：\(today.displayLabel)"
        }
        return "今日暂无排班"
    }

    private var tomorrowSubline: String {
        if let tomorrow = summary?.tomorrow {
            let badge = tomorrow.specialBadgeText.map { " · \($0)" } ?? ""
            return "明天：\(tomorrow.displayLabel)\(badge)"
        }
        return "支持上传排班表截图自动识别，或手动添加"
    }

    // MARK: - 操作按钮

    private var actionRow: some View {
        HStack(spacing: 10) {
            PhotosPicker(selection: $selectedPhotoItem, matching: .images) {
                HStack(spacing: 6) {
                    if isRunningOCR {
                        ProgressView().tint(DreamTheme.inkPrimary)
                    } else {
                        Image(systemName: "photo.badge.plus")
                    }
                    Text(isRunningOCR ? "识别中…" : "选图识别")
                        .font(.subheadline.weight(.semibold))
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 11)
                .foregroundStyle(DreamTheme.inkPrimary)
                .background(DreamTheme.bentoBlue)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
            .disabled(isRunningOCR)

            Button {
                editingExistingDate = nil
                editingDate = Date()
                editingLabel = ""
                editingIsRest = false
                editingNote = ""
                showManualSheet = true
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "plus.circle")
                    Text("手动添加")
                        .font(.subheadline.weight(.semibold))
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 11)
                .foregroundStyle(DreamTheme.inkPrimary)
                .background(DreamTheme.bentoPink)
                .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            }
            .buttonStyle(.plain)
        }
    }

    private var emptyStateCard: some View {
        VStack(spacing: 8) {
            Image(systemName: "calendar")
                .font(.title2)
                .foregroundStyle(DreamTheme.inkSecondary)
            Text("还没有排班记录")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(DreamTheme.inkPrimary)
            Text("点上方「选图识别」丢入排班表照片，或手动添加。")
                .font(.caption)
                .foregroundStyle(DreamTheme.inkSecondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 28)
        .bentoCard(color: Color.white.opacity(0.6), cornerRadius: 20)
    }

    // MARK: - 周一至周日排班网格（按真实日期对齐，空档留白）

    private var calendarGridSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("排班总览")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(DreamTheme.inkPrimary)

            HStack(spacing: 6) {
                ForEach(weekdayHeaders, id: \.self) { header in
                    Text(header)
                        .font(.caption2.weight(.semibold))
                        .foregroundStyle(DreamTheme.inkSecondary)
                        .frame(maxWidth: .infinity)
                }
            }

            LazyVGrid(columns: columns, spacing: 6) {
                ForEach(calendarSlots) { slot in
                    if let item = slot.item {
                        VStack(spacing: 4) {
                            Text(shortDateText(item.shiftDate))
                                .font(.system(size: 10, weight: .medium))
                                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.7))
                            Text(item.displayLabel)
                                .font(.caption2.weight(.bold))
                                .foregroundStyle(item.isRest ? DreamTheme.terracotta : DreamTheme.bentoInkText)
                                .lineLimit(1)
                                .minimumScaleFactor(0.7)
                        }
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .padding(.vertical, 6)
                        .background(cellColor(for: item))
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .onTapGesture {
                            openEditor(for: item)
                        }
                    } else {
                        VStack(spacing: 4) {
                            Text(shortDateText(slot.isoDate))
                                .font(.system(size: 10, weight: .regular))
                                .foregroundStyle(DreamTheme.inkSecondary.opacity(0.55))
                            Text("—")
                                .font(.caption2)
                                .foregroundStyle(DreamTheme.inkSecondary.opacity(0.35))
                        }
                        .frame(maxWidth: .infinity, minHeight: 46)
                        .padding(.vertical, 6)
                        .background(Color.white.opacity(0.28))
                        .overlay(
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .stroke(DreamTheme.pencilBorder.opacity(0.55), style: StrokeStyle(lineWidth: 1, dash: [3, 3]))
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                        .onTapGesture {
                            openNewEditor(for: slot.date)
                        }
                    }
                }
            }
        }
        .padding(14)
        .bentoCard(color: DreamTheme.bentoLatte.opacity(0.55), cornerRadius: 20)
    }

    // MARK: - 列表明细

    private var listSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("明细（点击可编辑）")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(DreamTheme.inkPrimary)

            ForEach(items) { item in
                HStack(spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(spacing: 6) {
                            Text(item.shiftDate)
                                .font(.caption.weight(.bold))
                                .foregroundStyle(DreamTheme.inkPrimary)
                            Text(weekdayLabel(for: item.shiftDate))
                                .font(.caption2.weight(.medium))
                                .foregroundStyle(DreamTheme.inkSecondary)
                        }
                        if !item.note.isEmpty {
                            Text(item.note)
                                .font(.caption2)
                                .foregroundStyle(DreamTheme.inkSecondary)
                        }
                    }
                    Spacer()
                    if let special = item.specialBadgeText {
                        Text(special)
                            .font(.caption2.weight(.bold))
                            .padding(.horizontal, 7)
                            .padding(.vertical, 3)
                            .background(DreamTheme.terracotta.opacity(0.18))
                            .clipShape(Capsule())
                            .foregroundStyle(DreamTheme.terracotta)
                    }
                    Text(item.rawLabel)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(item.isRest ? DreamTheme.terracotta : DreamTheme.inkPrimary)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 4)
                        .background(cellColor(for: item))
                        .clipShape(Capsule())
                    Button {
                        pendingDeleteItem = item
                    } label: {
                        Image(systemName: "trash")
                            .font(.caption)
                            .foregroundStyle(DreamTheme.terracotta.opacity(0.85))
                            .padding(6)
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .background(Color.white.opacity(0.65))
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .contentShape(Rectangle())
                .onTapGesture {
                    openEditor(for: item)
                }
                .contextMenu {
                    Button(role: .destructive) {
                        Task { await delete(item) }
                    } label: {
                        Label("删除", systemImage: "trash")
                    }
                }
            }
        }
    }

    // MARK: - OCR 确认弹层

    private var ocrConfirmSheet: some View {
        NavigationStack {
            List {
                if !ocrWarnings.isEmpty {
                    Section("提示") {
                        ForEach(ocrWarnings, id: \.self) { w in
                            Text(w).font(.caption).foregroundStyle(DreamTheme.terracotta)
                        }
                    }
                }
                Section("识别结果（共 \(ocrCandidates.count) 天）") {
                    ForEach($ocrCandidates) { $c in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(c.shiftDate).font(.caption.weight(.bold))
                                if !c.note.isEmpty {
                                    Text(c.note).font(.caption2).foregroundStyle(.secondary)
                                }
                            }
                            TextField("班次", text: $c.rawLabel)
                                .textFieldStyle(.roundedBorder)
                                .frame(maxWidth: 110)
                            Toggle("休", isOn: $c.isRest)
                                .labelsHidden()
                        }
                    }
                    .onDelete { offsets in
                        ocrCandidates.remove(atOffsets: offsets)
                    }
                }
            }
            .navigationTitle("确认导入排班")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { showOCRSheet = false }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        Task { await saveOCRCandidates() }
                    }
                    .disabled(ocrCandidates.isEmpty)
                }
            }
        }
    }

    // MARK: - 手动编辑弹层

    private var manualEditSheet: some View {
        NavigationStack {
            Form {
                DatePicker("日期", selection: $editingDate, displayedComponents: .date)
                TextField("班次（如 主 / 值 / 门诊 / 休）", text: $editingLabel)
                Toggle("休息日（红字）", isOn: $editingIsRest)
                TextField("备注（可选，如 早孕/内分泌）", text: $editingNote)
                if let existingDate = editingExistingDate,
                   let existingItem = items.first(where: { $0.shiftDate == existingDate }) {
                    Section {
                        Button(role: .destructive) {
                            showManualSheet = false
                            pendingDeleteItem = existingItem
                        } label: {
                            HStack {
                                Spacer()
                                Label("删除这条排班", systemImage: "trash")
                                Spacer()
                            }
                        }
                    }
                }
            }
            .navigationTitle(editingExistingDate == nil ? "添加排班" : "编辑排班")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { showManualSheet = false }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        Task { await saveManual() }
                    }
                    .disabled(editingLabel.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
        }
    }

    // MARK: - Helpers & Network

    private func cellColor(for item: ShiftItem) -> Color {
        if item.isRest { return DreamTheme.bentoPink.opacity(0.65) }
        if item.shiftType == "night" || item.rawLabel.contains("值") {
            return DreamTheme.bentoLilac.opacity(0.8)
        }
        if item.shiftType == "post_night" || item.rawLabel.contains("查") {
            return DreamTheme.bentoMint.opacity(0.7)
        }
        return DreamTheme.bentoBlue.opacity(0.65)
    }

    private func shortDateText(_ iso: String) -> String {
        let parts = iso.split(separator: "-")
        guard parts.count == 3 else { return iso }
        return "\(Int(parts[1]) ?? 0)/\(Int(parts[2]) ?? 0)"
    }

    private static var isoFormatter: DateFormatter = {
        let fmt = DateFormatter()
        fmt.calendar = Calendar(identifier: .gregorian)
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.dateFormat = "yyyy-MM-dd"
        return fmt
    }()

    private static var mondayCalendar: Calendar = {
        var cal = Calendar(identifier: .gregorian)
        cal.firstWeekday = 2
        return cal
    }()

    private var calendarSlots: [CalendarSlot] {
        guard !items.isEmpty else { return [] }
        let dict = Dictionary(uniqueKeysWithValues: items.map { ($0.shiftDate, $0) })
        let dates = items.compactMap { Self.isoFormatter.date(from: $0.shiftDate) }.sorted()
        guard let minDate = dates.first, let maxDate = dates.last else { return [] }
        let cal = Self.mondayCalendar
        guard let startOfFirstWeek = cal.dateInterval(of: .weekOfYear, for: minDate)?.start,
              let endOfLastWeekInterval = cal.dateInterval(of: .weekOfYear, for: maxDate),
              let lastDayOfLastWeek = cal.date(byAdding: .day, value: -1, to: endOfLastWeekInterval.end) else {
            return []
        }
        var slots: [CalendarSlot] = []
        var cursor = startOfFirstWeek
        while cursor <= lastDayOfLastWeek {
            let iso = Self.isoFormatter.string(from: cursor)
            slots.append(CalendarSlot(isoDate: iso, date: cursor, item: dict[iso]))
            guard let next = cal.date(byAdding: .day, value: 1, to: cursor) else { break }
            cursor = next
        }
        return slots
    }

    private func weekdayLabel(for iso: String) -> String {
        guard let date = Self.isoFormatter.date(from: iso) else { return "" }
        let wd = Calendar(identifier: .gregorian).component(.weekday, from: date)
        switch wd {
        case 1: return "周日"
        case 2: return "周一"
        case 3: return "周二"
        case 4: return "周三"
        case 5: return "周四"
        case 6: return "周五"
        case 7: return "周六"
        default: return ""
        }
    }

    private func openNewEditor(for date: Date) {
        editingExistingDate = nil
        editingDate = date
        editingLabel = ""
        editingIsRest = false
        editingNote = ""
        showManualSheet = true
    }

    private func openEditor(for item: ShiftItem) {
        editingExistingDate = item.shiftDate
        editingDate = Self.isoFormatter.date(from: item.shiftDate) ?? Date()
        editingLabel = item.rawLabel
        editingIsRest = item.isRest
        editingNote = item.note
        showManualSheet = true
    }

    private func showToast(_ msg: String) {
        toastMessage = msg
        Task {
            try? await Task.sleep(nanoseconds: 2_200_000_000)
            if toastMessage == msg { toastMessage = nil }
        }
    }

    private func load() async {
        guard config.isConfigured else { return }
        isLoading = true
        defer { isLoading = false }
        do {
            let resp = try await DreamAPIClient.shared.listShifts()
            items = resp.items
            summary = resp.summary
            errorMessage = nil
        } catch {
            errorMessage = "加载失败：\(error.localizedDescription)"
        }
    }

    private func handlePhotoSelection(_ photoItem: PhotosPickerItem) async {
        isRunningOCR = true
        defer {
            isRunningOCR = false
            selectedPhotoItem = nil
        }
        do {
            guard let data = try await photoItem.loadTransferable(type: Data.self),
                  let image = UIImage(data: data) else {
                showToast("无法读取图片")
                return
            }
            let year = Calendar.current.component(.year, from: Date())
            let result = try await ShiftOCRParser.parse(image: image, targetName: AppBranding.defaultShiftTargetName, anchorYear: year)
            ocrCandidates = result.candidates
            ocrWarnings = result.warnings
            showOCRSheet = true
        } catch {
            showToast("识别失败：\(error.localizedDescription)")
        }
    }

    private func saveOCRCandidates() async {
        guard config.isConfigured else { return }
        let payload = ocrCandidates.map {
            ShiftBulkSaveItem(
                shift_date: $0.shiftDate,
                raw_label: $0.rawLabel,
                is_rest: $0.isRest,
                note: $0.note,
                source: "ocr"
            )
        }
        do {
            let resp = try await DreamAPIClient.shared.bulkUpsertShifts(items: payload, source: "ocr")
            items = resp.items
            summary = resp.summary
            showOCRSheet = false
            showToast("已导入 \(resp.savedCount) 天排班")
        } catch {
            showToast("保存失败：\(error.localizedDescription)")
        }
    }

    private func saveManual() async {
        guard config.isConfigured else { return }
        let fmt = DateFormatter()
        fmt.dateFormat = "yyyy-MM-dd"
        let dateStr = fmt.string(from: editingDate)
        do {
            _ = try await DreamAPIClient.shared.upsertShift(
                shiftDate: dateStr,
                rawLabel: editingLabel.trimmingCharacters(in: .whitespaces),
                isRest: editingIsRest,
                note: editingNote.trimmingCharacters(in: .whitespaces),
                source: "manual"
            )
            showManualSheet = false
            await load()
            showToast("已保存 \(dateStr)")
        } catch {
            showToast("保存失败：\(error.localizedDescription)")
        }
    }

    private func delete(_ item: ShiftItem) async {
        guard config.isConfigured else { return }
        do {
            try await DreamAPIClient.shared.deleteShift(shiftDate: item.shiftDate)
            await load()
            showToast("已删除 \(item.shiftDate)")
        } catch {
            showToast("删除失败：\(error.localizedDescription)")
        }
    }
}