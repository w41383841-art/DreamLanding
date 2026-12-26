import Foundation
import UIKit
import Vision

struct ParsedParcelCandidate: Identifiable, Hashable {
    let id = UUID()
    var pickupCode: String
    var stationName: String
    var courier: String
    var rawLine: String
}

enum PickupCodeParser {
    static func recognizeText(from image: UIImage) async throws -> String {
        guard let cgImage = image.cgImage else { return "" }
        return try await withCheckedThrowingContinuation { continuation in
            let request = VNRecognizeTextRequest { req, err in
                if let err {
                    continuation.resume(throwing: err)
                    return
                }
                let observations = req.results as? [VNRecognizedTextObservation] ?? []
                // 按视觉行坐标从上到下、同行从左到右排序，避免卡片布局文字乱序
                let sortedObs = observations.sorted { a, b in
                    let dy = abs(a.boundingBox.midY - b.boundingBox.midY)
                    if dy > 0.018 {
                        return a.boundingBox.midY > b.boundingBox.midY
                    }
                    return a.boundingBox.minX < b.boundingBox.minX
                }
                var rows: [[VNRecognizedTextObservation]] = []
                for obs in sortedObs {
                    if let lastRow = rows.last,
                       let refY = lastRow.first?.boundingBox.midY,
                       abs(obs.boundingBox.midY - refY) <= 0.018 {
                        rows[rows.count - 1].append(obs)
                    } else {
                        rows.append([obs])
                    }
                }
                let lines: [String] = rows.compactMap { row in
                    let text = row
                        .sorted { $0.boundingBox.minX < $1.boundingBox.minX }
                        .compactMap { $0.topCandidates(1).first?.string }
                        .joined(separator: " ")
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    return text.isEmpty ? nil : text
                }
                continuation.resume(returning: lines.joined(separator: "\n"))
            }
            request.recognitionLanguages = ["zh-Hans", "en-US"]
            request.recognitionLevel = .accurate
            request.usesLanguageCorrection = true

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

    /// 归一化驿站/地址分组键：去除全角/半角竖线、空格及常见分隔符，避免 OCR 标点差异拆组或重复入库
    static func normalizeStationKey(_ name: String) -> String {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, trimmed != "未填写地址" else { return "未填写地址" }
        let cleaned = trimmed
            .replacingOccurrences(of: #"[\s|｜│丨/\\·•・,，。.;；:：、!！?？()（）\[\]【】-]+"#, with: "", options: .regularExpression)
            .lowercased()
        return cleaned.isEmpty ? "未填写地址" : cleaned
    }

    /// 清理地址中的 OCR 分隔符（如全角竖线 ｜）为单个空格，用于展示与入库
    static func cleanStationDisplay(_ name: String) -> String {
        name
            .replacingOccurrences(of: #"[|｜│丨·•・]+"#, with: " ", options: .regularExpression)
            .replacingOccurrences(of: #"\s{2,}"#, with: " ", options: .regularExpression)
            .trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "，。,；;、：:|｜·")))
    }

    static func parseCandidates(from text: String) -> [ParsedParcelCandidate] {
        let normalized = text
            .replacingOccurrences(of: "：", with: ":")
            .replacingOccurrences(of: "【", with: "[")
            .replacingOccurrences(of: "】", with: "]")
            .replacingOccurrences(of: "－", with: "-")
        let chunks = normalized
            .components(separatedBy: .newlines)
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }

        var results: [ParsedParcelCandidate] = []
        var seenCodes = Set<String>()

        let codePatterns = [
            #"(?:取件码|提货码|取货码|凭|密码)[:\s]*([A-Za-z0-9]{1,3}-\d{1,3}-\d{3,6}|\d{4,8})"#,
            #"(\d{1,3}-\d{1,2}-\d{3,5})"#,
            #"\b([A-Za-z]?\d{4,8})\b"#
        ]

        let stationKeywords = ["菜鸟驿站", "妈妈驿站", "兔喜生活", "兔喜快递超市", "兔喜超市", "丰巢快递柜", "丰巢智能柜", "丰巢柜", "快宝驿站", "熊猫快收", "速递易", "近邻宝", "京东便利店", "快递柜", "驿站", "菜鸟", "丰巢", "兔喜"]
        let addressClues = ["驿站", "菜鸟", "丰巢", "兔喜", "妈妈驿站", "熊猫快收", "近邻宝", "速递易", "快宝", "快递柜", "自提柜", "自提点", "代收点", "服务站", "便利店", "超市", "门卫", "小区", "花园", "公寓", "大厦", "广场", "栋", "单元", "号楼", "号", "路", "街", "巷"]
        let courierKeywords = ["顺丰", "圆通", "中通", "申通", "韵达", "极兔", "邮政", "EMS", "京东", "德邦"]

        func stripNoise(_ raw: String) -> String {
            var s = raw
                .replacingOccurrences(of: #"(?:一键复制|复制取件码|复制|去取件|导航|查看地图|联系驿站|拨打电话|打电话|查看详情|展开)"#, with: "", options: .regularExpression)
                .replacingOccurrences(of: #"[◎○◉●▸›>→↗︎]"#, with: "", options: .regularExpression)
                .replacingOccurrences(of: #"[|｜│丨·•・]+"#, with: " ", options: .regularExpression)
                .replacingOccurrences(of: #"\s{2,}"#, with: " ", options: .regularExpression)
                .trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "，。,；;、：:|｜·")))
            for prefix in ["您的包裹已到", "包裹已到", "快件已到", "已放至", "存放在", "已到", "请前往", "请到", "请至", "取件地址:", "取货地址:", "驿站地址:", "地址:", "位于"] {
                if s.hasPrefix(prefix), s.count > prefix.count + 2 {
                    s = String(s.dropFirst(prefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
                }
            }
            let openCnt = s.filter { $0 == "(" || $0 == "（" }.count
            let closeCnt = s.filter { $0 == ")" || $0 == "）" }.count
            if closeCnt > openCnt {
                while s.hasSuffix("）") || s.hasSuffix(")") {
                    s.removeLast()
                }
            } else if openCnt > closeCnt {
                while s.hasPrefix("（") || s.hasPrefix("(") {
                    s.removeFirst()
                }
            }
            return s.trimmingCharacters(in: .whitespacesAndNewlines)
        }

        func isPureNoiseOrMeta(_ line: String) -> Bool {
            let trimmed = line.trimmingCharacters(in: .whitespacesAndNewlines)
            if trimmed.count < 2 { return true }
            let metaPrefixes = ["取件码", "提货码", "取货码", "出库码", "取件密码", "开箱码", "运单号", "快递单号", "订单号", "物流单号", "手机号", "联系电话", "营业时间", "服务时间", "温馨提示", "客服"]
            if metaPrefixes.contains(where: { trimmed.hasPrefix($0) }) { return true }
            if trimmed.range(of: #"^\d{1,2}:\d{2}$"#, options: .regularExpression) != nil { return true }
            if trimmed.range(of: #"^1\d{10}$"#, options: .regularExpression) != nil { return true }
            return false
        }

        func detectAddressLine(in lines: [String]) -> String {
            var best = ""
            var bestScore = 0
            for raw in lines {
                let cleaned = stripNoise(raw)
                guard cleaned.count >= 3, cleaned.count <= 48, !isPureNoiseOrMeta(cleaned) else { continue }
                var score = 0
                if stationKeywords.contains(where: { cleaned.contains($0) }) { score += 4 }
                if addressClues.contains(where: { cleaned.contains($0) }) { score += 2 }
                if cleaned.range(of: #"(?:路|街|巷|号|栋|单元|楼|旁|对面|门口|路口)"#, options: .regularExpression) != nil { score += 2 }
                if cleaned.contains("（") || cleaned.contains("(") { score += 1 }
                if cleaned.contains("取件码") { score -= 3 }
                if score >= 2 && score > bestScore {
                    bestScore = score
                    best = cleaned
                }
            }
            return best
        }

        // 提取更完整的真实取件地址（优先：到/至XXX取 或 括号店名 或 无动词多行地址卡片）
        func detectStation(contextLines: [String], line: String) -> String {
            let joined = contextLines.joined(separator: " ")
            let candidatesToCheck = [joined, line]
            for src in candidatesToCheck {
                let addressPatterns = [
                    #"(?:已到|已放至|放至|存放在|送达|到|至|取件地址[:\s]*|取货地址[:\s]*|地址[:\s]*|位于|请前往|请到|请至)\s*([^\n，。,；;!！]{3,42}?(?:驿站|快递柜|丰巢|兔喜|菜鸟|近邻宝|速递易|快宝|熊猫快收|便利店|门卫|超市|商店|小区|单元|栋|号|楼|柜)[^\n，。,；;!！]{0,18}?)(?:取件码|取件|领取|凭|取|提取|提货|复制|，|。|$)"#,
                    #"\[([^\]]{3,36}(?:驿站|快递柜|丰巢|兔喜|菜鸟|近邻宝|速递易|快宝|熊猫快收|便利店)[^\]]{0,16})\]"#
                ]
                for pat in addressPatterns {
                    if let regex = try? NSRegularExpression(pattern: pat) {
                        let nsRange = NSRange(src.startIndex..., in: src)
                        if let m = regex.firstMatch(in: src, range: nsRange),
                           m.numberOfRanges > 1,
                           let r = Range(m.range(at: 1), in: src) {
                            let found = stripNoise(String(src[r]))
                            if found.count >= 3 && !found.contains("取件码") {
                                return found
                            }
                        }
                    }
                }
            }
            // 无动词多行地址卡片回溯（如淘宝/菜鸟截图中地址在取件码上方，无「到/至」动词）
            var lineVariants: [String] = []
            for i in 0..<contextLines.count {
                let cur = stripNoise(contextLines[i])
                if !cur.isEmpty && !isPureNoiseOrMeta(cur) {
                    lineVariants.append(cur)
                }
                if i + 1 < contextLines.count {
                    let next = stripNoise(contextLines[i + 1])
                    if !cur.isEmpty && !next.isEmpty
                        && !isPureNoiseOrMeta(cur) && !isPureNoiseOrMeta(next)
                        && !cur.contains("取件码") && !next.contains("取件码")
                        && cur.count + next.count <= 44
                        && (addressClues.contains(where: { cur.contains($0) }) || addressClues.contains(where: { next.contains($0) })) {
                        let looksContinued = next.hasPrefix("（") || next.hasPrefix("(") || next.hasSuffix("）") || next.hasSuffix(")")
                            || next.range(of: #"(?:路|街|巷|号|栋|单元|楼|旁|对面|门口|上|内|室|店|门|站|柜|点|区)$"#, options: .regularExpression) != nil
                        if looksContinued {
                            lineVariants.append(stripNoise(cur + next))
                        }
                    }
                }
            }
            let addrLine = detectAddressLine(in: lineVariants)
            if !addrLine.isEmpty {
                return addrLine
            }
            // 括号标签里包含关键词的完整名称
            for src in candidatesToCheck {
                if let range = src.range(of: #"\[([^\]]+)\]"#, options: .regularExpression) {
                    let tag = stripNoise(String(src[range]).trimmingCharacters(in: CharacterSet(charactersIn: "[] ")))
                    if stationKeywords.contains(where: { tag.contains($0) }) { return tag }
                }
            }
            // 再回退：关键字命中
            for src in candidatesToCheck {
                for kw in stationKeywords where src.contains(kw) {
                    return kw
                }
            }
            return ""
        }

        func detectCourier(_ src: String) -> String {
            for kw in courierKeywords where src.localizedCaseInsensitiveContains(kw) {
                return kw
            }
            return ""
        }

        func lineHasPickupCode(_ line: String) -> Bool {
            for pattern in codePatterns.prefix(2) {
                if let regex = try? NSRegularExpression(pattern: pattern) {
                    let nsRange = NSRange(line.startIndex..., in: line)
                    if regex.firstMatch(in: line, range: nsRange) != nil {
                        return true
                    }
                }
            }
            return false
        }

        // 先按行扫（优先取当前行及上方最多 4 行地址，避免串到下一张卡片；上方无地址时再向下看 2 行）
        for (idx, line) in chunks.enumerated() {
            var aboveLines: [String] = []
            var upStart = max(0, idx - 4)
            if idx > 0 {
                for j in stride(from: idx - 1, through: upStart, by: -1) {
                    if lineHasPickupCode(chunks[j]) {
                        upStart = j + 1
                        break
                    }
                }
                if upStart < idx {
                    aboveLines.append(contentsOf: chunks[upStart..<idx])
                }
            }
            aboveLines.append(line)

            var belowLines: [String] = []
            if idx + 1 < chunks.count {
                let downEnd = min(chunks.count - 1, idx + 2)
                for j in (idx + 1)...downEnd {
                    if lineHasPickupCode(chunks[j]) { break }
                    belowLines.append(chunks[j])
                }
            }
            let contextLines = aboveLines + belowLines
            let contextText = contextLines.joined(separator: " ")

            for pattern in codePatterns {
                guard let regex = try? NSRegularExpression(pattern: pattern) else { continue }
                let nsRange = NSRange(line.startIndex..., in: line)
                for match in regex.matches(in: line, range: nsRange) {
                    let groupIndex = match.numberOfRanges > 1 ? 1 : 0
                    guard let r = Range(match.range(at: groupIndex), in: line) else { continue }
                    let code = String(line[r]).replacingOccurrences(of: "－", with: "-")
                    if code.count >= 10 || (code.hasPrefix("202") && code.count == 4) { continue }
                    if seenCodes.insert(code).inserted {
                        let primaryStation = detectStation(contextLines: aboveLines, line: line)
                        let finalStation = primaryStation.isEmpty
                            ? detectStation(contextLines: contextLines, line: line)
                            : primaryStation
                        let courier = detectCourier(aboveLines.joined(separator: " "))
                        let finalCourier = courier.isEmpty ? detectCourier(contextText) : courier
                        results.append(ParsedParcelCandidate(
                            pickupCode: code,
                            stationName: finalStation,
                            courier: finalCourier,
                            rawLine: stripNoise(aboveLines.joined(separator: " "))
                        ))
                    }
                }
                if !results.isEmpty && pattern == codePatterns.first { break }
            }
        }

        if results.isEmpty {
            for pattern in codePatterns {
                guard let regex = try? NSRegularExpression(pattern: pattern) else { continue }
                let nsRange = NSRange(normalized.startIndex..., in: normalized)
                for match in regex.matches(in: normalized, range: nsRange) {
                    let groupIndex = match.numberOfRanges > 1 ? 1 : 0
                    guard let r = Range(match.range(at: groupIndex), in: normalized) else { continue }
                    let code = String(normalized[r]).replacingOccurrences(of: "－", with: "-")
                    if code.count >= 10 || (code.hasPrefix("202") && code.count == 4) { continue }
                    if seenCodes.insert(code).inserted {
                        results.append(ParsedParcelCandidate(
                            pickupCode: code,
                            stationName: detectStation(contextLines: chunks, line: normalized),
                            courier: detectCourier(normalized),
                            rawLine: stripNoise(normalized)
                        ))
                    }
                }
                if !results.isEmpty && pattern == codePatterns.first { break }
            }
        }

        return results
    }
}