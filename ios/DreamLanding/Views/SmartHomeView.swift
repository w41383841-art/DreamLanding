import SwiftUI

/// 智能家居详情页（占位骨架版：六个分组已留好位置，可按需接入 Home Assistant 实体）
struct SmartHomeView: View {
    let homeSummary: HomeSummary?
    let smartHomeState: SmartHomeStateResponse?

    private var isConnected: Bool {
        homeSummary?.ok == true
    }

    private var summaryLine: String? {
        guard let raw = homeSummary?.line.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else {
            return nil
        }
        return raw.hasPrefix("家：") ? String(raw.dropFirst(2)) : raw
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                statusBanner

                placeholderSection(
                    title: "猫厕所",
                    subtitle: "小佩 MAX2 · 预留维护模式 / 立即清理 / 集便仓与耗材提醒",
                    icon: "cat.fill",
                    tint: DreamTheme.bentoOrange
                )

                placeholderSection(
                    title: "石头扫地机",
                    subtitle: "扫地机 · 预留开始打扫 / 清扫模式选择 / 上次清扫记录",
                    icon: "sparkles",
                    tint: DreamTheme.bentoSeaSalt
                )

                placeholderSection(
                    title: "灯光",
                    subtitle: "全屋灯光分组与常用开关（预留）",
                    icon: "lightbulb.fill",
                    tint: DreamTheme.bentoButter
                )

                placeholderSection(
                    title: "窗帘与窗户",
                    subtitle: "开窗器状态与窗帘（含离线窗帘列表，预留）",
                    icon: "blinds.vertical.open",
                    tint: DreamTheme.bentoBlue
                )

                placeholderSection(
                    title: "猫眼门铃",
                    subtitle: "鹿客 CatX · 电量、SD 卡与近期事件（预留）",
                    icon: "bell.badge.fill",
                    tint: DreamTheme.bentoLilac
                )

                placeholderSection(
                    title: "电视",
                    subtitle: "小米电视 · 播放状态与快捷控制（预留）",
                    icon: "tv.fill",
                    tint: DreamTheme.bentoPink
                )
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
        .background(DreamTheme.paperBackground.ignoresSafeArea())
        .navigationTitle(AppBranding.smartHomeTitle)
        .navigationBarTitleDisplayMode(.inline)
    }

    private var statusBanner: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                HStack(spacing: 8) {
                    SketchIconBadge(systemName: "house.fill", size: 34)
                    Text(isConnected ? "已连接" : "暂未连接")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(DreamTheme.bentoInkText)
                }
                Spacer()
                Text(isConnected ? "在看着呢" : "未连接")
                    .font(.caption2.weight(.bold))
                    .padding(.horizontal, 9)
                    .padding(.vertical, 4)
                    .background(Color.white.opacity(0.55))
                    .clipShape(Capsule())
                    .foregroundStyle(DreamTheme.bentoInkText)
            }

            if let summaryLine {
                Text(summaryLine)
                    .font(.caption)
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.82))
                    .fixedSize(horizontal: false, vertical: true)
            } else if let sh = smartHomeState, !sh.message.isEmpty {
                Text(sh.message)
                    .font(.caption)
                    .foregroundStyle(DreamTheme.bentoInkText.opacity(0.75))
            }

            Text("这里是先留好的空房间，按钮和排版明天再慢慢装修。")
                .font(.caption2)
                .foregroundStyle(DreamTheme.bentoInkText.opacity(0.6))
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .bentoCard(color: DreamTheme.bentoButter, cornerRadius: 24)
    }

    private func placeholderSection(
        title: String,
        subtitle: String,
        icon: String,
        tint: Color
    ) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 10) {
                SketchIconBadge(systemName: icon, size: 32)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(DreamTheme.bentoInkText)
                    Text(subtitle)
                        .font(.caption2)
                        .foregroundStyle(DreamTheme.bentoInkText.opacity(0.72))
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer()
            }

            HStack(spacing: 6) {
                Image(systemName: "square.dashed")
                    .font(.caption2)
                Text("待装修 · 预留操作区")
                    .font(.caption2.weight(.medium))
            }
            .foregroundStyle(DreamTheme.bentoInkText.opacity(0.55))
            .frame(maxWidth: .infinity, alignment: .center)
            .padding(.vertical, 12)
            .background(Color.white.opacity(0.35))
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .strokeBorder(
                        DreamTheme.inkBorder,
                        style: StrokeStyle(lineWidth: 1, dash: [4, 4])
                    )
            )
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .bentoCard(color: tint.opacity(0.88), cornerRadius: 22)
    }
}
