import Foundation
import UIKit
import Vision
import CoreGraphics

struct ShiftOCRCandidate: Identifiable, Hashable {
    let id = UUID()
    var shiftDate: String
    var rawLabel: String
    var isRest: Bool
    var note: String = ""
    var confidence: Double = 1.0

    var classified: (shiftType: String, shortLabel: String, specialTag: String, isRest: Bool) {
        ShiftOCRParser.classify(rawLabel: rawLabel, explicitRest: isRest)
    }

    var displayLabel: String {
        let c = classified
        return c.shortLabel.isEmpty ? rawLabel : c.shortLabel
    }

    var specialBadgeText: String? {
        switch classified.specialTag {
        case "early_pregnancy": return "早孕"
        case "endocrine": return "内分泌"
        default: return nil
        }
    }
}

struct ShiftOCRParseResult {
    var candidates: [ShiftOCRCandidate]
    var warnings: [String]
    var rawLines: [String]
    var targetNameFound: Bool
}

enum ShiftOCRParser {
    struct ObsItem {
        let text: String
        let box: CGRect // Vision normalized coordinates (origin bottom-left)
        let confidence: Double
        var midX: CGFloat { box.midX }
        var midY: CGFloat { box.midY }
    }

    // MARK: - 班次分类（与服务端 storage.py 规则保持一致）

    static func classify(rawLabel: String, explicitRest: Bool = false) -> (shiftType: String, shortLabel: String, specialTag: String, isRest: Bool) {
        let label = rawLabel.trimmingCharacters(in: .whitespacesAndNewlines)
        var specialTag = ""
        if label.contains("早孕") || label.contains("门诊早") {
            specialTag = "early_pregnancy"
        } else if label.contains("内分泌") {
            specialTag = "endocrine"
        }

        let restKeywords = ["休", "假", "年休", "补休", "婚假", "产假", "病假", "事假", "值休", "元旦", "春节", "国庆", "中秋", "端午", "清明", "五一", "节"]
        let isRest = explicitRest || restKeywords.contains(where: { label.contains($0) })

        if isRest {
            let short = label.isEmpty ? "休" : label
            return ("rest", short, specialTag, true)
        }
        if label.contains("门手") || label.contains("门诊手术") {
            return ("clinic_surgery", "门手", specialTag, false)
        }
        if !specialTag.isEmpty {
            let short = specialTag == "early_pregnancy" ? "早孕门诊" : "内分泌门诊"
            return ("clinic", short, specialTag, false)
        }
        if label.contains("门诊") {
            return ("clinic", "门诊", "", false)
        }
        if label == "值" || label.contains("值班") || label.contains("夜") {
            return ("night", "值", "", false)
        }
        if label == "查" || label.contains("查房") {
            return ("post_night", "查", "", false)
        }
        if label == "主" || label.contains("主班") {
            return ("main", "主", "", false)
        }
        return ("other", label.isEmpty ? "待确认" : label, specialTag, false)
    }

    // MARK: - 图片预处理与 OCR 入口

    static func parse(
        image: UIImage,
        targetName: String = AppBranding.defaultShiftTargetName,
        anchorYear: Int? = nil
    ) async throws -> ShiftOCRParseResult {
        guard let normalized = normalizeImage(image),
              let cgImage = normalized.cgImage else {
            return ShiftOCRParseResult(
                candidates: [],
                warnings: ["无法读取图片像素数据，请重新选择图片。"],
                rawLines: [],
                targetNameFound: false
            )
        }

        let obsItems = try await recognizeObservations(cgImage: cgImage)
        let rows = groupIntoRows(obsItems)
        let rawLines = rows.map { row in
            row.sorted { $0.midX < $1.midX }
                .map(\.text)
                .joined(separator: " | ")
        }

        let year = anchorYear ?? Calendar.current.component(.year, from: Date())
        let extracted = extractSchedule(
            rows: rows,
            cgImage: cgImage,
            targetName: targetName,
            anchorYear: year
        )
        return ShiftOCRParseResult(
            candidates: extracted.candidates,
            warnings: extracted.warnings,
            rawLines: rawLines,
            targetNameFound: extracted.targetNameFound
        )
    }

    private static func normalizeImage(_ image: UIImage) -> UIImage? {
        if image.imageOrientation == .up, image.cgImage != nil {
            return image
        }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let renderer = UIGraphicsImageRenderer(size: image.size, format: format)
        return renderer.image { _ in
            image.draw(in: CGRect(origin: .zero, size: image.size))
        }
    }

    private static func recognizeObservations(cgImage: CGImage) async throws -> [ObsItem] {
        try await withCheckedThrowingContinuation { continuation in
            let request = VNRecognizeTextRequest { req, err in
                if let err {
                    continuation.resume(throwing: err)
                    return
                }
                let observations = req.results as? [VNRecognizedTextObservation] ?? []
                let items: [ObsItem] = observations.compactMap { obs in
                    guard let top = obs.topCandidates(1).first else { return nil }
                    let cleaned = top.string.trimmingCharacters(in: .whitespacesAndNewlines)
                    guard !cleaned.isEmpty else { return nil }
                    return ObsItem(text: cleaned, box: obs.boundingBox, confidence: Double(top.confidence))
                }
                continuation.resume(returning: items)
            }
            request.recognitionLevel = .accurate
            request.recognitionLanguages = ["zh-Hans", "en-US"]
            request.usesLanguageCorrection = false
            request.minimumTextHeight = 0.008

            let handler = VNImageRequestHandler(cgImage: cgImage, options: [:])
            DispatchQueue.global(qos: .userInitiated).async {
                do {
                    try handler.perform([request])
                } catch {
                    continuation.resume(throwing: error)
                }
            }
        }
    }

    // MARK: - 按视觉行聚类（从上到下）

    private static func groupIntoRows(_ items: [ObsItem]) -> [[ObsItem]] {
        let sorted = items.sorted { a, b in
            if abs(a.midY - b.midY) > 0.012 {
                return a.midY > b.midY
            }
            return a.midX < b.midX
        }
        var rows: [[ObsItem]] = []
        for item in sorted {
            if let last = rows.last {
                let rowMidY = last.map(\.midY).reduce(0, +) / CGFloat(last.count)
                let rowH = last.map { $0.box.height }.reduce(0, +) / CGFloat(last.count)
                let threshold = max(0.010, min(0.028, max(rowH, item.box.height) * 0.72))
                if abs(item.midY - rowMidY) <= threshold {
                    rows[rows.count - 1].append(item)
                    continue
                }
            }
            rows.append([item])
        }
        return rows.map { $0.sorted { $0.midX < $1.midX } }
    }

    // MARK: - 多表解析主流程（支持上下堆叠与左右并排多表）

    private struct DateColumn {
        let month: Int
        let day: Int
        let midX: CGFloat
        var isoDate: String = ""
    }

    private struct TableRegion {
        let minX: CGFloat
        let maxX: CGFloat
        let headerRowIndex: Int
        var cols: [DateColumn]
    }

    /// 按相邻日期列间距聚类，拆出同一行里的左右并排多张表（如左 12.21-12.27 / 右 12.28-1.3）
    private static func splitIntoTableColumnGroups(_ cols: [DateColumn]) -> [[DateColumn]] {
        let sorted = cols.sorted { $0.midX < $1.midX }
        guard sorted.count >= 4 else { return sorted.isEmpty ? [] : [sorted] }
        var gaps: [CGFloat] = []
        for i in 1..<sorted.count {
            gaps.append(sorted[i].midX - sorted[i - 1].midX)
        }
        let sortedGaps = gaps.sorted()
        let medianGap = sortedGaps[sortedGaps.count / 2]
        let splitThreshold = max(0.08, medianGap * 1.65)

        var groups: [[DateColumn]] = [[sorted[0]]]
        for i in 1..<sorted.count {
            let gap = sorted[i].midX - sorted[i - 1].midX
            if gap > splitThreshold {
                groups.append([sorted[i]])
            } else {
                groups[groups.count - 1].append(sorted[i])
            }
        }
        return groups.filter { $0.count >= 3 }
    }

    private static func extractSchedule(
        rows: [[ObsItem]],
        cgImage: CGImage,
        targetName: String,
        anchorYear: Int
    ) -> (candidates: [ShiftOCRCandidate], warnings: [String], targetNameFound: Bool) {
        var warnings: [String] = []
        var targetNameFound = false

        // 1. 识别所有表头日期行，并在同一行内拆分左右并排的多个表
        var regions: [TableRegion] = []
        for (idx, row) in rows.enumerated() {
            let allCols = extractDateColumns(from: row)
            let groups = splitIntoTableColumnGroups(allCols)
            guard !groups.isEmpty else { continue }
            for (gIdx, group) in groups.enumerated() {
                let leftBound: CGFloat
                if gIdx == 0 {
                    leftBound = 0.0
                } else {
                    let prevMax = groups[gIdx - 1].last!.midX
                    let curMin = group.first!.midX
                    // 为右侧表预留姓名列空间（约 1.2 个列宽），避免漏掉右表姓名
                    let avgStep = (group.last!.midX - group.first!.midX) / max(1, CGFloat(group.count - 1))
                    leftBound = max(prevMax + 0.01, curMin - avgStep * 2.2)
                }
                let rightBound: CGFloat
                if gIdx + 1 < groups.count {
                    let curMax = group.last!.midX
                    let nextMin = groups[gIdx + 1].first!.midX
                    let nextAvg = (groups[gIdx + 1].last!.midX - groups[gIdx + 1].first!.midX) / max(1, CGFloat(groups[gIdx + 1].count - 1))
                    rightBound = min(nextMin - 0.01, max((curMax + nextMin) * 0.5, nextMin - nextAvg * 2.2))
                } else {
                    rightBound = 1.0
                }
                regions.append(TableRegion(minX: leftBound, maxX: rightBound, headerRowIndex: idx, cols: group))
            }
        }

        if regions.isEmpty {
            warnings.append("未识别到表头日期行（如 12.21 / 12/22 / 1月1日），请手动选择或补充。")
            return ([], warnings, false)
        }

        // 2. 为跨年表头分配准确 YYYY-MM-DD（如 12 月 -> 1 月自动年份 +1）
        var currentYear = anchorYear
        var prevMonth: Int?
        for rIdx in regions.indices {
            var newCols: [DateColumn] = []
            for var col in regions[rIdx].cols.sorted(by: { $0.midX < $1.midX }) {
                if let pm = prevMonth, pm >= 10 && col.month <= 3 {
                    currentYear += 1
                } else if let pm = prevMonth, pm <= 2 && col.month >= 11 {
                    currentYear -= 1
                }
                col.isoDate = String(format: "%04d-%02d-%02d", currentYear, col.month, col.day)
                prevMonth = col.month
                newCols.append(col)
            }
            regions[rIdx].cols = newCols
        }

        // 3. 在每个表区块（限定 X 范围 + Y 范围）内定位目标姓名行 + 备注行
        var byDate: [String: ShiftOCRCandidate] = [:]
        let compactTarget = targetName.replacingOccurrences(of: " ", with: "")

        for (rPos, region) in regions.enumerated() {
            let startIdx = region.headerRowIndex + 1
            let nextSameBand = regions.first(where: {
                $0.headerRowIndex > region.headerRowIndex && $0.minX < region.maxX && $0.maxX > region.minX
            })
            let endIdx = nextSameBand?.headerRowIndex ?? rows.count
            guard startIdx < endIdx else { continue }

            let blockRows: [[ObsItem]] = (startIdx..<endIdx).compactMap { rIdx in
                let filtered = rows[rIdx].filter { $0.midX >= region.minX && $0.midX <= region.maxX }
                return filtered.isEmpty ? nil : filtered
            }
            var matchedRow: [ObsItem]?
            var remarkLines: [String] = []

            for row in blockRows {
                let joined = row.map(\.text).joined(separator: " ")
                let compact = joined.replacingOccurrences(of: " ", with: "")
                if matchedRow == nil && containsFuzzyName(compact, target: compactTarget) {
                    let hasSpecialClinic = compact.contains("早孕") || compact.contains("内分泌") || compact.contains("门诊早")
                    if !hasSpecialClinic {
                        matchedRow = row
                        targetNameFound = true
                        continue
                    }
                }
                if containsFuzzyName(compact, target: compactTarget) ||
                    compact.contains("早孕") ||
                    compact.contains("内分泌") ||
                    compact.contains("门诊早") {
                    remarkLines.append(joined)
                }
            }

            guard let targetRow = matchedRow else {
                warnings.append("第 \(rPos + 1) 张表未找到「\(targetName)」行，请核对图片是否清晰。")
                continue
            }

            // 找出姓名格右侧的班次单元格
            let nameCell = targetRow.first {
                containsFuzzyName($0.text.replacingOccurrences(of: " ", with: ""), target: compactTarget)
            }
            let minCellX = (nameCell?.box.maxX ?? 0) - 0.005

            let valueCells = targetRow.filter { item in
                if let nameCell, item.box == nameCell.box { return false }
                let cleaned = item.text.trimmingCharacters(in: .whitespacesAndNewlines)
                if cleaned.isEmpty { return false }
                // 排除明显序号或名字本身
                if containsFuzzyName(cleaned.replacingOccurrences(of: " ", with: ""), target: compactTarget) {
                    return false
                }
                return item.midX >= minCellX
            }

            let sortedCols = region.cols
            let colSpacing: CGFloat = {
                guard sortedCols.count >= 2 else { return 0.1 }
                var diffs: [CGFloat] = []
                for i in 1..<sortedCols.count {
                    diffs.append(sortedCols[i].midX - sortedCols[i - 1].midX)
                }
                return diffs.reduce(0, +) / CGFloat(diffs.count)
            }()

            // 将单元格分配到最近的日期列
            var assigned: [String: [ObsItem]] = [:]
            for cell in valueCells {
                guard let bestCol = sortedCols.min(by: { abs($0.midX - cell.midX) < abs($1.midX - cell.midX) }) else {
                    continue
                }
                if abs(bestCol.midX - cell.midX) <= colSpacing * 0.65 {
                    assigned[bestCol.isoDate, default: []].append(cell)
                }
            }

            // 预解析该块备注中的特殊门诊（早孕 / 内分泌）映射
            let specialNoteMap = parseRemarkSpecialClinics(remarkLines: remarkLines, targetName: compactTarget, cols: sortedCols)

            for col in sortedCols {
                let cells = (assigned[col.isoDate] ?? []).sorted { $0.midX < $1.midX }
                var label = cells.map(\.text).joined(separator: "").trimmingCharacters(in: .whitespacesAndNewlines)
                let isRed = cells.contains { hasRedInk(in: cgImage, normalizedBox: $0.box) }

                let specialNote = specialNoteMap[col.isoDate]
                if let sn = specialNote, !sn.isEmpty {
                    if !label.contains("早孕") && !label.contains("内分泌") {
                        label = label.isEmpty ? sn : "\(label) \(sn)"
                    }
                }

                if label.isEmpty && !isRed {
                    warnings.append("\(col.isoDate) 未读出班次字样，请确认。")
                    continue
                }
                let finalLabel = label.isEmpty ? "休" : label
                let avgConf = cells.isEmpty ? 0.5 : (cells.map(\.confidence).reduce(0, +) / Double(cells.count))
                byDate[col.isoDate] = ShiftOCRCandidate(
                    shiftDate: col.isoDate,
                    rawLabel: finalLabel,
                    isRest: isRed,
                    note: specialNote ?? "",
                    confidence: avgConf
                )
            }
        }

        let sortedCandidates = byDate.values.sorted { $0.shiftDate < $1.shiftDate }
        if !targetNameFound {
            warnings.append("未定位到「\(targetName)」行，请确认图片中包含姓名列，或手动录入。")
        }
        return (sortedCandidates, warnings, targetNameFound)
    }

    // MARK: - 日期列提取（支持 12.21 / 12/21 / 12-21 / 12月21日）

    private static func extractDateColumns(from row: [ObsItem]) -> [DateColumn] {
        var cols: [DateColumn] = []
        let pattern = #"(?<!\d)(1[0-2]|0?[1-9])\s*[\./\-月]\s*(3[01]|[12]\d|0?[1-9])\s*日?(?!\d)"#
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return [] }

        for item in row {
            let text = item.text
            let nsRange = NSRange(text.startIndex..., in: text)
            let matches = regex.matches(in: text, range: nsRange)
            for (mIdx, match) in matches.enumerated() {
                guard let mRange = Range(match.range(at: 1), in: text),
                      let dRange = Range(match.range(at: 2), in: text),
                      let month = Int(text[mRange]),
                      let day = Int(text[dRange]),
                      (1...12).contains(month),
                      (1...31).contains(day) else { continue }
                let fraction: CGFloat = matches.count > 1
                    ? (CGFloat(mIdx) + 0.5) / CGFloat(matches.count)
                    : 0.5
                let estMidX = item.box.minX + item.box.width * fraction
                // 避免重复日期
                if !cols.contains(where: { $0.month == month && $0.day == day && abs($0.midX - estMidX) < 0.04 }) {
                    cols.append(DateColumn(month: month, day: day, midX: estMidX))
                }
            }
        }
        return cols.sorted { $0.midX < $1.midX }
    }

    // MARK: - 备注中的特殊门诊识别（早孕门诊 / 妇科内分泌门诊）

    private static func parseRemarkSpecialClinics(
        remarkLines: [String],
        targetName: String,
        cols: [DateColumn]
    ) -> [String: String] {
        var result: [String: String] = [:]
        let datePattern = #"(?<!\d)(1[0-2]|0?[1-9])\s*[\./\-月]\s*(3[01]|[12]\d|0?[1-9])\s*日?(?!\d)"#
        guard let dateRegex = try? NSRegularExpression(pattern: datePattern) else { return [:] }

        for line in remarkLines {
            let compact = line.replacingOccurrences(of: " ", with: "")
            guard containsFuzzyName(compact, target: targetName) else { continue }

            let tag: String?
            if compact.contains("早孕") || compact.contains("门诊早") {
                tag = "早孕门诊"
            } else if compact.contains("内分泌") {
                tag = "内分泌门诊"
            } else {
                tag = nil
            }
            guard let clinicLabel = tag else { continue }

            let nsRange = NSRange(line.startIndex..., in: line)
            let matches = dateRegex.matches(in: line, range: nsRange)
            for match in matches {
                guard let mRange = Range(match.range(at: 1), in: line),
                      let dRange = Range(match.range(at: 2), in: line),
                      let month = Int(line[mRange]),
                      let day = Int(line[dRange]),
                      let col = cols.first(where: { $0.month == month && $0.day == day }) else { continue }
                result[col.isoDate] = clinicLabel
            }
        }
        return result
    }

    // MARK: - 姓名模糊匹配（兼容 OCR 常见形近字）

    private static func containsFuzzyName(_ text: String, target: String) -> Bool {
        if text.contains(target) { return true }
        if target == "__CUSTOM_TARGET__" {
            let variants: [String] = []
            return variants.contains(where: { text.contains($0) })
        }
        return false
    }

    // MARK: - 红字检测（红字代表休息）

    private static func hasRedInk(in cgImage: CGImage, normalizedBox: CGRect) -> Bool {
        let imgW = CGFloat(cgImage.width)
        let imgH = CGFloat(cgImage.height)
        guard imgW > 0, imgH > 0 else { return false }

        // Vision bbox origin is bottom-left; CGImage cropping origin is top-left
        let padX = normalizedBox.width * 0.1
        let padY = normalizedBox.height * 0.1
        let rect = CGRect(
            x: max(0, (normalizedBox.minX - padX) * imgW),
            y: max(0, (1.0 - normalizedBox.maxY - padY) * imgH),
            width: min(imgW, (normalizedBox.width + padX * 2) * imgW),
            height: min(imgH, (normalizedBox.height + padY * 2) * imgH)
        ).integral

        guard rect.width >= 4, rect.height >= 4,
              let cropped = cgImage.cropping(to: rect) else { return false }

        let w = min(cropped.width, 48)
        let h = min(cropped.height, 48)
        let bytesPerPixel = 4
        let bytesPerRow = bytesPerPixel * w
        var buffer = [UInt8](repeating: 0, count: h * bytesPerRow)

        guard let colorSpace = CGColorSpace(name: CGColorSpace.sRGB),
              let ctx = CGContext(
                data: &buffer,
                width: w,
                height: h,
                bitsPerComponent: 8,
                bytesPerRow: bytesPerRow,
                space: colorSpace,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
              ) else { return false }

        ctx.draw(cropped, in: CGRect(x: 0, y: 0, width: w, height: h))

        var redPixels = 0
        var darkPixels = 0
        for i in stride(from: 0, to: buffer.count, by: bytesPerPixel) {
            let r = Int(buffer[i])
            let g = Int(buffer[i + 1])
            let b = Int(buffer[i + 2])
            let maxC = max(r, max(g, b))
            let minC = min(r, min(g, b))
            // 忽略白底/浅灰底像素
            if minC > 205 && maxC > 215 { continue }
            darkPixels += 1
            // 红字特征：R 明显高于 G 和 B
            if r >= 135 && (r - g) >= 48 && (r - b) >= 48 {
                redPixels += 1
            }
        }
        guard darkPixels >= 6 else { return false }
        return Double(redPixels) / Double(darkPixels) >= 0.20
    }
}
