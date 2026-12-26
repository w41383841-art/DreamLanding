import SwiftUI

struct WeatherView: View {
    let weather: WeatherInfo?
    let placeLabel: String

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                if let w = weather, w.ok {
                    heroCard(w)
                    if let tip = w.tip, !tip.isEmpty {
                        tipCard(tip)
                    }
                    if let hourly = w.hourly, !hourly.isEmpty {
                        hourlyCard(hourly)
                    }
                    if let daily = w.daily, !daily.isEmpty {
                        dailyCard(daily)
                    }
                    Text("数据源：Open-Meteo · 仅上报约 1km 粗略位置\(w.updatedAt.map { " · 更新于 \($0.replacingOccurrences(of: "T", with: " "))" } ?? "")")
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.55))
                        .padding(.horizontal, 4)
                } else {
                    emptyCard
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
        .background(DreamTheme.paperBackground.ignoresSafeArea())
        .navigationTitle("天气")
        .navigationBarTitleDisplayMode(.inline)
    }

    private func heroCard(_ w: WeatherInfo) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 6) {
                    Label(placeLabel.isEmpty ? "当前位置" : placeLabel, systemImage: "location.fill")
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.75))

                    Text(formatTemp(w.temp))
                        .font(.system(size: 52, weight: .bold, design: .rounded))
                        .foregroundStyle(DreamTheme.bentoInkText)

                    Text("\(w.condition)  ·  \(formatTemp(w.tempMin)) ~ \(formatTemp(w.tempMax))")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.85))
                }
                Spacer()
                Image(systemName: w.icon)
                    .font(.system(size: 48, weight: .medium))
                    .symbolRenderingMode(.hierarchical)
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.85))
                    .padding(.top, 8)
            }

            Divider().opacity(0.25)

            HStack(spacing: 10) {
                metricPill(icon: "thermometer.medium", label: "体感", value: formatTemp(w.feelsLike))
                metricPill(icon: "humidity", label: "湿度", value: w.humidity.map { "\($0)%" } ?? "--")
                metricPill(icon: "wind", label: "风速", value: w.windKmh.map { "\(Int($0.rounded()))km/h" } ?? "--")
                metricPill(icon: "drop.fill", label: "降水", value: w.precipProb.map { "\($0)%" } ?? "--")
            }
        }
        .padding(18)
        .bentoCard(color: DreamTheme.bentoLilac, cornerRadius: 26)
    }

    private func metricPill(icon: String, label: String, value: String) -> some View {
        VStack(spacing: 4) {
            Image(systemName: icon)
                .font(.caption.weight(.semibold))
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.7))
            Text(value)
                .font(.caption.weight(.bold))
                .foregroundStyle(DreamTheme.bentoInkText)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
            Text(label)
                .font(.system(size: 10))
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.6))
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
        .background(Color.white.opacity(0.42))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func tipCard(_ tip: String) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "sparkles")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(DreamTheme.bentoInkText)
            Text(tip)
                .font(.subheadline.weight(.medium))
                .foregroundStyle(DreamTheme.bentoInkText)
            Spacer(minLength: 0)
        }
        .padding(14)
        .bentoCard(color: DreamTheme.bentoButter, cornerRadius: 20)
    }

    private func hourlyCard(_ hourly: [WeatherHourlyItem]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("未来 12 小时")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(DreamTheme.bentoInkText)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 10) {
                    ForEach(hourly) { item in
                        VStack(spacing: 6) {
                            Text(item.time)
                                .font(.caption2.weight(.semibold))
                                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.68))
                            Image(systemName: item.icon)
                                .font(.system(size: 16, weight: .medium))
                                .foregroundStyle(DreamTheme.bentoInkText)
                            Text(formatTemp(item.temp))
                                .font(.caption.weight(.bold))
                                .foregroundStyle(DreamTheme.bentoInkText)
                            if let pp = item.precipProb, pp >= 20 {
                                Text("\(pp)%")
                                    .font(.system(size: 9, weight: .semibold))
                                    .foregroundStyle(Color.blue.opacity(0.75))
                            } else {
                                Text(" ")
                                    .font(.system(size: 9))
                            }
                        }
                        .frame(width: 52)
                        .padding(.vertical, 8)
                        .background(Color.white.opacity(0.45))
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                    }
                }
            }
        }
        .padding(16)
        .bentoCard(color: DreamTheme.bentoBg, cornerRadius: 22)
    }

    private func dailyCard(_ daily: [WeatherDailyItem]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("未来 7 天")
                .font(.subheadline.weight(.bold))
                .foregroundStyle(DreamTheme.bentoInkText)

            ForEach(daily) { day in
                HStack(spacing: 10) {
                    Text(shortDate(day.date))
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(DreamTheme.bentoInkText)
                        .frame(width: 48, alignment: .leading)
                    Image(systemName: day.icon)
                        .font(.subheadline)
                        .foregroundStyle(DreamTheme.bentoInkText)
                        .frame(width: 24)
                    Text(day.condition)
                        .font(.caption)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.78))
                        .lineLimit(1)
                    Spacer()
                    if let pp = day.precipProb, pp >= 20 {
                        Text("💧\(pp)%")
                            .font(.caption2)
                            .foregroundStyle(DreamTheme.bentoInkText.opacity(0.68))
                    }
                    Text("\(formatTemp(day.tempMin)) ~ \(formatTemp(day.tempMax))")
                        .font(.caption.weight(.bold))
                        .foregroundStyle(DreamTheme.bentoInkText)
                        .frame(width: 76, alignment: .trailing)
                }
                .padding(.vertical, 4)
            }
        }
        .padding(16)
        .bentoCard(color: DreamTheme.bentoBg, cornerRadius: 22)
    }

    private var emptyCard: some View {
        VStack(spacing: 10) {
            Image(systemName: "cloud.sun")
                .font(.largeTitle)
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.55))
            Text("暂无天气数据")
                .font(.headline)
                .foregroundStyle(DreamTheme.bentoInkText)
            Text("回首页点一下「同步状态」，上传当前粗略位置后就能看到实时天气和未来预报啦。")
                .font(.footnote)
                .multilineTextAlignment(.center)
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.68))
        }
        .frame(maxWidth: .infinity)
        .padding(28)
        .bentoCard(color: DreamTheme.bentoLilac, cornerRadius: 24)
    }

    private func formatTemp(_ val: Double?) -> String {
        guard let val else { return "--" }
        return "\(Int(val.rounded()))°"
    }

    private func shortDate(_ iso: String) -> String {
        let parts = iso.split(separator: "-")
        guard parts.count == 3 else { return iso }
        return "\(parts[1])/\(parts[2])"
    }
}
