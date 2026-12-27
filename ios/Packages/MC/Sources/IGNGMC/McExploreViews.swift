#if os(iOS)
import IGNGCore
import SwiftUI

// MARK: - Explore Companion Root ("游玩" Tab)

public struct McExploreRootView: View {
    @Environment(IgngSessionManager.self) private var session
    @Environment(BentoTabRouter.self) private var router
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoHaptics) private var haptics

    let services: McServices

    @State private var families: [McServerFamilyDTO] = []
    @State private var statusResponse: McPublicStatusResponse?
    @State private var historyResponse: McPublicStatusHistoryResponse?
    @State private var hallFakes: [McHallFakePlayerDTO] = []
    @State private var selectedTargetID: String?
    @State private var seasonOverrides: [String: String] = [:]
    @State private var loading = true
    @State private var errorMessage: String?

    public init(services: McServices) {
        self.services = services
    }

    public var body: some View {
        let targets = McCompanionTarget.tabs(for: families)
        let currentTarget = McCompanionTarget.resolve(
            targets, selection: selectedTargetID ?? services.localStore.lastSelectedServerKey()
        )
        let statusesByServerID = statusResponse?.byServerID ?? [:]
        let statuses = statusResponse?.servers ?? []
        let onlineServers = statuses.filter(\.online).count
        let totalOnlinePlayers = statuses.compactMap(\.onlinePlayers).reduce(0, +)

        BentoListPage(
            "",
            onRefresh: { await loadAll(force: true) },
            header: {
                VStack(alignment: .leading, spacing: BentoSpacing.small) {
                    HStack(spacing: BentoSpacing.small) {
                        Text("IGNG MC").bentoType(.pageTitle).accessibilityAddTraits(.isHeader)

                        if !statuses.isEmpty {
                            NavigationLink(value: McRoute.statusWall) {
                                HStack(spacing: 5) {
                                    Circle()
                                        .fill(onlineServers > 0 ? palette.success.color : palette.danger.color)
                                        .frame(width: 7, height: 7)
                                    Text("\(onlineServers)/\(statuses.count) · \(totalOnlinePlayers)人")
                                        .bentoType(.badge)
                                        .foregroundStyle(palette.textSecondary.color)
                                }
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(palette.tile.color, in: Capsule())
                                .overlay(Capsule().strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline))
                            }
                            .buttonStyle(.plain)
                        }

                        Spacer(minLength: 0)

                        NavigationLink(value: McRoute.globalSearch) {
                            Image(systemName: "magnifyingglass")
                                .font(.system(size: 16, weight: .medium))
                                .foregroundStyle(palette.textPrimary.color)
                                .frame(width: 34, height: 34)
                                .background(palette.tile.color, in: Circle())
                                .overlay(Circle().strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline))
                        }
                        .accessibilityLabel("全局搜索")

                        Button {
                            if session.isSignedIn {
                                router.select(3)
                            } else {
                                Task { await session.signIn() }
                            }
                        } label: {
                            Text(session.authStatus.requiresReauth ? "重新授权" : (session.activeAccount?.displayName ?? "登录"))
                                .bentoType(.caption)
                                .foregroundStyle(session.authStatus.requiresReauth ? palette.warning.color : palette.accent.color)
                                .lineLimit(1)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.sm, style: .continuous))
                                .overlay(RoundedRectangle(cornerRadius: BentoRadius.sm, style: .continuous).strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline))
                        }
                        .buttonStyle(.plain)
                    }

                    if !targets.isEmpty {
                        ScrollView(.horizontal, showsIndicators: false) {
                            HStack(spacing: BentoSpacing.small) {
                                ForEach(targets) { item in
                                    let isSelected = item.id == currentTarget?.id
                                    let status = item.serverID.flatMap { statusesByServerID[$0] }
                                    let count = status?.online == true ? status?.onlinePlayers : nil
                                    let accentColor = ARGB(item.themeKey.accentHex).color
                                    Button {
                                        selectedTargetID = item.id
                                        services.localStore.setLastSelectedServerKey(item.id)
                                    } label: {
                                        HStack(spacing: 6) {
                                            Circle()
                                                .fill(accentColor)
                                                .frame(width: 7, height: 7)
                                            Text(item.label + (count.map { " · \($0)" } ?? ""))
                                                .bentoType(.caption)
                                                .foregroundStyle(isSelected ? palette.textPrimary.color : palette.textSecondary.color)
                                        }
                                        .padding(.horizontal, 12)
                                        .padding(.vertical, 7)
                                        .background(
                                            isSelected ? accentColor.opacity(0.14) : palette.tile.color,
                                            in: Capsule()
                                        )
                                        .overlay(
                                            Capsule().strokeBorder(
                                                isSelected ? accentColor.opacity(0.5) : palette.line.color,
                                                lineWidth: BentoStroke.hairline
                                            )
                                        )
                                    }
                                    .buttonStyle(.plain)
                                }
                            }
                        }
                        .sensoryFeedback(.selection, trigger: selectedTargetID) { _, _ in haptics }
                    }
                }
            }
        ) {
            if loading && families.isEmpty {
                BentoSkeletonCard(lines: 3)
                BentoSkeletonCard(lines: 4)
            } else if let errorMessage, families.isEmpty {
                BentoErrorState(title: "服务器目录暂时不可用", message: errorMessage) {
                    Task { await loadAll(force: true) }
                }
            } else if let currentTarget {
                switch currentTarget {
                case .activeServer(let family, let baseSeason, let siblings):
                    let overrideSlug = seasonOverrides[currentTarget.id]
                    let season = siblings.first(where: { $0.slug == overrideSlug }) ?? baseSeason
                    let serverID = season.serverID
                    let liveStatus = serverID.flatMap { statusesByServerID[$0] }
                    let series = serverID.flatMap { historyResponse?.series(for: $0) }
                    let serverHallFakes = hallFakes.filter { $0.numericServerID == serverID }

                    ActiveServerSectionView(
                        services: services,
                        family: family,
                        season: season,
                        siblings: siblings,
                        liveStatus: liveStatus,
                        series: series,
                        hallFakeCount: serverHallFakes.count,
                        onSelectSibling: { nextSlug in
                            seasonOverrides[currentTarget.id] = nextSlug
                        }
                    )
                    .id(season.id)
                case .archiveHub(let archiveFamilies):
                    ArchiveHubSectionView(
                        archiveFamilies: archiveFamilies,
                        statuses: statusesByServerID
                    )
                }
            } else {
                BentoEmptyState(
                    symbol: "server.rack",
                    title: "暂无服务器信息",
                    message: "下拉刷新试试看。"
                )
            }
        }
        .task {
            await loadAll(force: false)
        }
        .bentoForegroundPolling(interval: .seconds(30), enabled: true) {
            await refreshLiveStatusOnly()
        }
    }

    private func loadAll(force: Bool) async {
        loading = families.isEmpty
        errorMessage = nil
        do {
            async let famTask = services.explore.fetchHomeFamilies(force: force)
            async let statusTask = services.status.fetchPublicStatus(force: force)
            async let historyTask = services.status.fetchPublicHistory(preset: .h24, force: force)
            async let fakesTask = services.explore.fetchPublicFakePlayers()

            families = try await famTask
            statusResponse = try? await statusTask
            historyResponse = try? await historyTask
            hallFakes = (try? await fakesTask) ?? []
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }

    private func refreshLiveStatusOnly() async {
        if let latest = try? await services.status.fetchPublicStatus(force: true) {
            statusResponse = latest
        }
    }
}

private struct ActiveServerSectionView: View {
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette

    let services: McServices
    let family: McServerFamilyDTO
    let season: McServerSeasonDTO
    let siblings: [McServerSeasonDTO]
    let liveStatus: McPublicServerStatusDTO?
    let series: McServerHistorySeriesDTO?
    let hallFakeCount: Int
    let onSelectSibling: (String) -> Void

    @State private var motd: McMotdResponse?

    var body: some View {
        let themeKey = ServerThemeKey.resolve(season.backgroundKey ?? family.themeKey)
        let accentColor = ARGB(themeKey.accentHex).color
        let serverID = season.serverID

        if siblings.count > 1 {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: BentoSpacing.small) {
                    ForEach(siblings) { item in
                        let active = item.slug == season.slug
                        Button(item.label.isEmpty ? item.slug : item.label) {
                            onSelectSibling(item.slug)
                        }
                        .bentoType(.badge)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 6)
                        .foregroundStyle(active ? accentColor : palette.textSecondary.color)
                        .background(active ? accentColor.opacity(0.14) : palette.tile.color, in: Capsule())
                        .overlay(Capsule().strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline))
                    }
                }
            }
        }

        BentoCard {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                    HStack(spacing: BentoSpacing.small) {
                        Text(family.name).bentoType(.sectionTitle)
                        McBadge(themeKey.badge, customColor: accentColor)
                    }
                    let subtitle = [season.label, season.version, season.core]
                        .compactMap { $0 }
                        .filter { !$0.isEmpty }
                        .joined(separator: " · ")
                    if !subtitle.isEmpty {
                        Text(subtitle).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                    }
                }
                Spacer(minLength: 0)
                if let liveStatus {
                    McBadge(
                        McFormatters.statusLabel(liveStatus.status),
                        tone: liveStatus.online ? .success : (liveStatus.status == "degraded" ? .warning : .danger)
                    )
                }
            }

            if let desc = season.cardDescription.isEmpty ? (family.tagline.isEmpty ? nil : family.tagline) : season.cardDescription {
                Text(desc).bentoType(.body).foregroundStyle(palette.textSecondary.color)
            }

            if let motdText = motd?.motd, !motdText.isEmpty {
                Text(motdText)
                    .bentoType(.caption)
                    .foregroundStyle(palette.textMuted.color)
                    .lineLimit(2)
            }

            if let address = season.address ?? liveStatus?.address, !address.isEmpty {
                McCopyPill(value: address, label: "服务器地址：\(address)")
            }

            if let liveStatus {
                BentoDivider()
                HStack(spacing: BentoSpacing.gap) {
                    let playerValue: String = {
                        if let on = liveStatus.onlinePlayers, let max = liveStatus.maxPlayers, max > 0 {
                            return "\(on)/\(max)"
                        }
                        return McFormatters.number(liveStatus.onlinePlayers)
                    }()
                    metricCell("在线玩家", playerValue)
                    metricCell("TPS", McFormatters.decimal(liveStatus.tps, digits: 1))
                    metricCell("延迟", McFormatters.decimal(liveStatus.pingMs, digits: 0, suffix: "ms"))
                    metricCell("假人", "\(hallFakeCount)")
                }
            }
        }

        .task(id: serverID) {
            guard let serverID else { return }
            motd = try? await services.explore.fetchMotd(serverID: serverID)
        }

        // Real TPS / Latency Trend Chart (from /api/v1/mc/status/history)
        if let series {
            let tpsSamples: [McChartSample] = series.performance.enumerated().compactMap { idx, point in
                guard let tps = point.avgTps else { return nil }
                return McChartSample(
                    id: idx,
                    label: IgngFormatters.shortDateTime(point.recordedAt),
                    value: tps,
                    detail: point.onlinePlayers.map { "\($0)人在线" } ?? ""
                )
            }
            if !tpsSamples.isEmpty {
                McInteractiveChartCard(
                    title: "\(family.name) · 24h TPS 趋势",
                    samples: tpsSamples,
                    lineColor: accentColor,
                    referenceValue: 20.0,
                    referenceLabel: "基准 20.0",
                    fixedMinY: 0,
                    fixedMaxY: 20.5
                ) { val in
                    String(format: "TPS %.2f", val)
                }
            }
        }

        if season.hasViewableMap {
            McRouteLink(route: .worldMap(familySlug: family.slug, seasonSlug: season.slug)) {
                actionTile("世界地图", season.isSnapshotMap ? "历史周目快照（支持双指缩放）" : "查看实时地图", symbol: "map")
            }
        }

        if session.isSignedIn, let serverID {
            BentoCard {
                Text("我的工具").bentoType(.sectionTitle)
                HStack {
                    toolLink("假人", symbol: "cpu", route: .fakePlayers(initialServerID: serverID))
                    toolLink("传送点", symbol: "location", route: .teleports(initialServerID: serverID))
                    toolLink("领地", symbol: "map", route: .lands(initialServerID: serverID))
                    toolLink("原版统计", symbol: "chart.bar", route: .vanillaStats(initialServerID: serverID))
                }
            }
        }

        if let serverID {
            McRouteLink(route: .chatConversation(
                source: "server", targetID: String(serverID), platform: "mc",
                title: "\(family.name) · \(season.label)"
            )) {
                actionTile("服内聊天同步", "查看服务器实时聊天记录", symbol: "bubble.left.and.bubble.right")
            }
        }

        McRouteLink(route: .communityHall(initialServerID: serverID, initialTab: "lands")) {
            actionTile("公共大厅", "公开领地、公共假人状态与公开工单", symbol: "building.2")
        }

        BentoCard {
            Text("游玩指南与服务").bentoType(.sectionTitle)
            if !season.worlds.isEmpty {
                DisclosureGroup("世界与维度") {
                    ForEach(Array(season.worlds.enumerated()), id: \.offset) { _, world in
                        Text("\(world.label) · \(world.world)").bentoType(.caption)
                    }
                }
                BentoDivider()
            }
            DisclosureGroup("规则、亮点与特色插件") {
                ForEach(Array((season.rules + season.highlights).enumerated()), id: \.offset) { _, line in
                    Text(line).bentoType(.caption)
                }
                ForEach(Array(season.plugins.enumerated()), id: \.offset) { _, plugin in
                    if let raw = plugin.href, let url = URL(string: raw), url.scheme == "https" {
                        Link(plugin.displayTitle, destination: url).bentoType(.caption)
                    } else {
                        Text(plugin.displayTitle).bentoType(.caption)
                    }
                }
                if season.rules.isEmpty && season.highlights.isEmpty && season.plugins.isEmpty {
                    Text("暂无指南").bentoType(.caption)
                }
            }
            BentoDivider()
            if session.isSignedIn {
                McServiceLink("提交本服问题工单", symbol: "ticket", route: .createTicket(initialServerID: serverID))
            } else {
                Button { Task { await session.signIn() } } label: {
                    Label("登录后提交本服问题工单", systemImage: "ticket")
                }
            }
            BentoDivider()
            McServiceLink("往期周目与历史档案", symbol: "clock.arrow.circlepath", route: .familyDetail(familySlug: family.slug))
        }
    }

    private func toolLink(_ label: String, symbol: String, route: McRoute) -> some View {
        McRouteLink(route: route) {
            VStack {
                Image(systemName: symbol).foregroundStyle(palette.accent.color)
                Text(label).bentoType(.caption)
            }
            .frame(maxWidth: .infinity, minHeight: 44)
        }
    }

    private func metricCell(_ title: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).bentoType(.badge).foregroundStyle(palette.textMuted.color)
            Text(value).bentoType(.mono).foregroundStyle(palette.textPrimary.color)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func actionTile(_ title: String, _ subtitle: String, symbol: String) -> some View {
        BentoCard {
            HStack(spacing: BentoSpacing.gap) {
                Image(systemName: symbol)
                    .font(.title3)
                    .foregroundStyle(palette.accent.color)
                    .frame(width: 40, height: 40)
                    .background(palette.accentSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                    Text(title).bentoType(.cardTitle)
                    Text(subtitle).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
            }
        }
    }
}

private struct McServiceLink: View {
    let title: String
    let symbol: String
    let route: McRoute

    init(_ title: String, symbol: String, route: McRoute) {
        self.title = title
        self.symbol = symbol
        self.route = route
    }

    var body: some View {
        McRouteLink(route: route) {
            HStack {
                Label(title, systemImage: symbol).bentoType(.bodyMedium)
                Spacer()
                Image(systemName: "chevron.right").font(.caption)
            }
            .frame(minHeight: 40)
            .contentShape(Rectangle())
        }
    }
}

private struct ArchiveHubSectionView: View {
    let archiveFamilies: [McServerFamilyDTO]
    let statuses: [Int: McPublicServerStatusDTO]

    var body: some View {
        let lobby = archiveFamilies.first(where: \.isArchiveFamily)?.primarySeason
        BentoCard {
            HStack {
                Text("历史周目档案馆").bentoType(.sectionTitle)
                Spacer()
                if let id = lobby?.serverID, let status = statuses[id] {
                    McBadge(McFormatters.statusLabel(status.status), tone: status.online ? .success : .warning)
                }
            }
            if let address = lobby?.address, !address.isEmpty {
                McCopyPill(value: address, label: "大厅地址：\(address)")
            }
        }
        ForEach(archiveFamilies) { family in
            let sleeping = family.allKnownSeasons.filter { $0.state.lowercased() == "hibernating" }
            let retired = family.allKnownSeasons.filter { $0.state.lowercased() == "retired" }
            if !sleeping.isEmpty {
                BentoCard {
                    Text("休眠可唤醒存档 · \(family.name)").bentoType(.sectionTitle)
                    Text("通过档案馆大厅按需进入或直接浏览归档地图").bentoType(.caption)
                    ForEach(sleeping) { season in
                        HStack {
                            Text(season.label.isEmpty ? season.slug : season.label).bentoType(.bodyMedium)
                            McBadge("休眠", tone: .warning)
                            Spacer()
                            if season.hasViewableMap {
                                McRouteLink(route: .worldMap(familySlug: family.slug, seasonSlug: season.slug)) {
                                    Label("地图", systemImage: "map")
                                }
                            }
                        }
                    }
                }
            }
            if !retired.isEmpty {
                BentoCard {
                    McServiceLink("\(family.name) · \(retired.count) 个已关停历史周目", symbol: "archivebox",
                                  route: .familyDetail(familySlug: family.slug))
                }
            }
        }
        BentoCard {
            Text("全服社区与服务").bentoType(.sectionTitle)
            McServiceLink("全服运行状态墙", symbol: "waveform.path.ecg", route: .statusWall)
            BentoDivider()
            McServiceLink("完美之人", symbol: "rosette", route: .perfectRoster)
            BentoDivider()
            McServiceLink("社区公开工单", symbol: "ticket", route: .communityHall(initialTab: "tickets"))
            BentoDivider()
            McServiceLink("全服世界地图目录", symbol: "map", route: .worldMap())
        }
    }
}

// MARK: - Status Wall

public struct McStatusWallView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var preset: McStatusRangePreset = .h24
    @State private var statusResponse: McPublicStatusResponse?
    @State private var historyResponse: McPublicStatusHistoryResponse?
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var inspectedServer: McPublicServerStatusDTO?

    public var body: some View {
        let servers = statusResponse?.servers ?? []
        let onlineCount = servers.filter(\.online).count
        let totalPlayers = servers.compactMap(\.onlinePlayers).reduce(0, +)
        let tpsList = servers.compactMap(\.tps)
        let avgTps = tpsList.isEmpty ? nil : tpsList.reduce(0, +) / Double(tpsList.count)

        McSubpageScaffold(
            title: "服务器状态",
            subtitle: statusResponse?.generatedAt.map { "更新于 \(IgngFormatters.relativeTime($0))" },
            onRefresh: { await load(force: true) }
        ) {
            if loading && servers.isEmpty {
                BentoSkeletonCard(lines: 2)
                BentoSkeletonCard(lines: 3)
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, servers.isEmpty {
                BentoErrorState(title: "服务器状态读取失败", message: errorMessage) {
                    Task { await load(force: true) }
                }
            } else {
                HStack(spacing: BentoSpacing.small) {
                    overviewTile("存活节点", "\(onlineCount) / \(servers.count)")
                    overviewTile("在线玩家", McFormatters.number(totalPlayers))
                    overviewTile("平均 TPS", McFormatters.decimal(avgTps, digits: 1))
                }

                Picker("时间范围", selection: $preset) {
                    ForEach(McStatusRangePreset.allCases) { item in
                        Text(item.label).tag(item)
                    }
                }
                .pickerStyle(.segmented)

                ForEach(servers) { server in
                    let themeKey = ServerThemeKey.resolve(server.themeKey ?? server.familySlug)
                    let accent = ARGB(themeKey.accentHex).color
                    let series = historyResponse?.series(for: server.id)

                    Button {
                        inspectedServer = server
                    } label: {
                        BentoCard {
                            HStack {
                                RoundedRectangle(cornerRadius: 2, style: .continuous)
                                    .fill(accent)
                                    .frame(width: 3, height: 24)
                                VStack(alignment: .leading, spacing: 2) {
                                    let title = [server.familyName ?? server.name, server.seasonLabel]
                                        .compactMap { $0 }
                                        .filter { !$0.isEmpty }
                                        .joined(separator: " · ")
                                    Text(title).bentoType(.cardTitle)
                                    let meta = [server.version, server.core]
                                        .compactMap { $0 }
                                        .filter { !$0.isEmpty }
                                        .joined(separator: " · ")
                                    if !meta.isEmpty {
                                        Text(meta).bentoType(.badge).foregroundStyle(palette.textSecondary.color)
                                    }
                                }
                                Spacer(minLength: 0)
                                McBadge(
                                    McFormatters.statusLabel(server.status),
                                    tone: server.online ? .success : (server.status == "degraded" ? .warning : .danger)
                                )
                            }

                            HStack(spacing: BentoSpacing.small) {
                                let playersText: String = {
                                    if let on = server.onlinePlayers, let max = server.maxPlayers, max > 0 {
                                        return "\(on)/\(max)"
                                    }
                                    return McFormatters.number(server.onlinePlayers)
                                }()
                                statChip("玩家", playersText)
                                statChip("TPS", McFormatters.decimal(server.tps, digits: 1))
                                statChip("延迟", McFormatters.decimal(server.pingMs, digits: 0, suffix: "ms"))
                                statChip("内存", server.memoryUsageMB.map { "\(Int($0))M" } ?? "—")
                            }

                            if let grid = series?.statusGrid, !grid.isEmpty {
                                HStack(spacing: 2) {
                                    ForEach(Array(grid.suffix(36).enumerated()), id: \.offset) { _, bucket in
                                        RoundedRectangle(cornerRadius: 1.5, style: .continuous)
                                            .fill(bucketColor(bucket.status))
                                            .frame(height: 8)
                                    }
                                }
                                .accessibilityHidden(true)
                            }
                        }
                    }
                    .buttonStyle(BentoCardButtonStyle())
                }
            }
        }
        .task(id: preset) {
            await load(force: false)
        }
        .bentoForegroundPolling(interval: .seconds(30), enabled: true) {
            await load(force: true)
        }
        .sheet(item: $inspectedServer) { server in
            McServerTelemetrySheet(
                server: server,
                series: historyResponse?.series(for: server.id),
                preset: preset
            )
        }
    }

    private func overviewTile(_ label: String, _ value: String) -> some View {
        BentoCard {
            Text(label).bentoType(.badge).foregroundStyle(palette.textSecondary.color)
            Text(value).bentoType(.metricMedium)
        }
    }

    private func statChip(_ label: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).bentoType(.badge).foregroundStyle(palette.textMuted.color)
            Text(value).bentoType(.mono)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func bucketColor(_ status: String) -> Color {
        switch status.lowercased() {
        case "good", "healthy", "online", "ok": palette.success.color
        case "degraded", "warn", "warning", "stale": palette.warning.color
        case "critical", "down", "offline", "unreachable", "error": palette.danger.color
        default: palette.lineStrong.color
        }
    }

    private func load(force: Bool) async {
        loading = statusResponse == nil
        errorMessage = nil
        do {
            async let statusTask = services.status.fetchPublicStatus(force: force)
            async let histTask = services.status.fetchPublicHistory(preset: preset, force: force)
            statusResponse = try await statusTask
            historyResponse = try? await histTask
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

private struct McServerTelemetrySheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.bentoPalette) private var palette

    let server: McPublicServerStatusDTO
    let series: McServerHistorySeriesDTO?
    let preset: McStatusRangePreset

    var body: some View {
        let themeKey = ServerThemeKey.resolve(server.themeKey ?? server.familySlug)
        let accent = ARGB(themeKey.accentHex).color

        let tpsPoints: [McChartSample] = (series?.performance ?? []).enumerated().compactMap { idx, p in
            guard let tps = p.avgTps else { return nil }
            return McChartSample(
                id: idx,
                label: IgngFormatters.shortDateTime(p.recordedAt),
                value: tps,
                detail: p.avgMspt.map { String(format: "MSPT %.1fms", $0) } ?? ""
            )
        }
        let pingPoints: [McChartSample] = (series?.latencies ?? []).enumerated().compactMap { idx, l in
            guard let ms = l.avgLatencyMs else { return nil }
            return McChartSample(
                id: idx,
                label: IgngFormatters.shortDateTime(l.timestampAt),
                value: ms,
                detail: l.packetLossPct.map { String(format: "丢包 %.1f%%", $0) } ?? ""
            )
        }
        let avgPing = pingPoints.isEmpty ? nil : pingPoints.map(\.value).reduce(0, +) / Double(pingPoints.count)

        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: BentoSpacing.gap) {
                    if let address = server.address, !address.isEmpty {
                        McCopyPill(value: address, label: "连接地址：\(address)")
                    }
                    McInteractiveChartCard(
                        title: "TPS 趋势（\(preset.label)）",
                        samples: tpsPoints,
                        lineColor: accent,
                        referenceValue: 20.0,
                        referenceLabel: "基准 20.0",
                        fixedMinY: 0,
                        fixedMaxY: 20.5
                    ) { val in
                        String(format: "TPS %.2f", val)
                    }
                    McInteractiveChartCard(
                        title: "网络延迟（\(preset.label)）",
                        samples: pingPoints,
                        lineColor: palette.accent.color,
                        referenceValue: avgPing,
                        referenceLabel: avgPing.map { "均值 \(Int($0))ms" }
                    ) { val in
                        String(format: "%.1f ms", val)
                    }
                }
                .padding(BentoSpacing.inset)
            }
            .background(palette.canvas.color.ignoresSafeArea())
            .navigationTitle([server.familyName ?? server.name, server.seasonLabel].compactMap { $0 }.joined(separator: " · "))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") { dismiss() }
                }
            }
        }
    }
}

// MARK: - Global Search

public struct McGlobalSearchView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var query = ""
    @State private var results: [McSearchResultItem] = []
    @State private var loading = false
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(
            title: "全局搜索",
            subtitle: "搜索 IGNG 玩家、MC 角色与公开数据",
            header: {
                McSearchField($query, placeholder: "输入至少 2 个字符搜索玩家或角色…") {
                    Task { await runSearch() }
                }
                .padding(.horizontal, BentoSpacing.inset)
                .padding(.bottom, BentoSpacing.small)
            }
        ) {
            if loading {
                BentoSkeletonCard(lines: 2)
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage {
                BentoErrorState(message: errorMessage) {
                    Task { await runSearch() }
                }
            } else if query.trimmingCharacters(in: .whitespacesAndNewlines).count < 2 {
                BentoEmptyState(
                    symbol: "magnifyingglass",
                    title: "搜索玩家或游戏角色",
                    message: "输入至少 2 个字符，实时检索公开的玩家名片与游戏角色。"
                )
            } else if results.isEmpty {
                BentoEmptyState(symbol: "person.slash", title: "没有找到匹配结果", message: "换个关键词试试。")
            } else {
                ForEach(results) { item in
                    let targetRoute: McRoute? = {
                        if let mcName = item.mcUsername, !mcName.isEmpty, item.kind == "mc_character" {
                            return .mcCharacter(username: mcName)
                        }
                        if let igngID = item.igngID, igngID > 0 {
                            return .playerPassport(igngID: igngID)
                        }
                        if let mcName = item.mcUsername, !mcName.isEmpty {
                            return .mcCharacter(username: mcName)
                        }
                        return nil
                    }()
                    if let targetRoute {
                        McRouteLink(route: targetRoute) {
                            searchResultCard(item)
                        }
                    } else {
                        searchResultCard(item)
                    }
                }
            }
        }
        .task(id: query) {
            let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
            guard trimmed.count >= 2 else {
                results = []
                return
            }
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled else { return }
            await runSearch()
        }
    }

    private func searchResultCard(_ item: McSearchResultItem) -> some View {
        BentoCard {
            HStack(spacing: BentoSpacing.gap) {
                if let mcName = item.mcUsername, !mcName.isEmpty {
                    BentoAsyncImage(url: services.endpoints.mcAvatarURL(username: mcName, size: 64), fallbackSymbol: "person.fill")
                        .frame(width: 40, height: 40)
                        .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                } else {
                    Image(systemName: "person.crop.circle")
                        .font(.title2)
                        .foregroundStyle(palette.accent.color)
                        .frame(width: 40, height: 40)
                }
                VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                    Text(item.displayName ?? item.mcUsername ?? "玩家")
                        .bentoType(.cardTitle)
                    if let mc = item.mcUsername, !mc.isEmpty {
                        Text("MC 角色：\(mc)").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                    }
                    if let s = item.summary {
                        Text("游玩 \(McFormatters.playTime(seconds: s.playTimeSeconds)) · 挖掘 \(McFormatters.number64(s.blocksMined)) · 勋章 \(s.medalCount)")
                            .bentoType(.meta)
                            .foregroundStyle(palette.textMuted.color)
                    }
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
            }
        }
    }

    private func runSearch() async {
        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard trimmed.count >= 2 else { return }
        loading = true
        errorMessage = nil
        do {
            results = try await services.explore.search(query: trimmed)
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

// MARK: - Family Detail

public struct McFamilyDetailView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices
    let familySlug: String

    @State private var family: McServerFamilyDTO?
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(
            title: family?.name ?? "周目档案",
            subtitle: family?.tagline.isEmpty == false ? family?.tagline : nil,
            onRefresh: { await load(force: true) }
        ) {
            if loading && family == nil {
                BentoSkeletonCard(lines: 3)
                BentoSkeletonCard(lines: 5)
            } else if let errorMessage, family == nil {
                BentoErrorState(message: errorMessage) { Task { await load(force: true) } }
            } else if let family {
                if !family.description.isEmpty {
                    BentoCard {
                        Text(family.description).bentoType(.body).foregroundStyle(palette.textSecondary.color)
                    }
                }

                Text("周目档案（\(family.allKnownSeasons.count)）")
                    .bentoType(.sectionLabel)
                    .foregroundStyle(palette.textSecondary.color)

                ForEach(family.allKnownSeasons) { season in
                    BentoCard {
                        HStack {
                            Text(season.label.isEmpty ? season.slug : season.label).bentoType(.sectionTitle)
                            Spacer(minLength: 0)
                            McBadge(
                                McFormatters.seasonStateLabel(season.state),
                                tone: season.isAlive ? .success : .neutral
                            )
                        }
                        let meta = [season.version, season.core, season.platform, season.modpack]
                            .compactMap { $0 }
                            .filter { !$0.isEmpty }
                            .joined(separator: " · ")
                        if !meta.isEmpty {
                            Text(meta).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                        }
                        if !season.description.isEmpty {
                            Text(season.description).bentoType(.body)
                        }
                        if let addr = season.address, !addr.isEmpty {
                            McCopyPill(value: addr, label: "连接地址：\(addr)")
                        }
                        if !season.highlights.isEmpty {
                            BentoDivider()
                            ForEach(season.highlights, id: \.self) { h in
                                Text("• \(h)").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                            }
                        }
                        if !season.plugins.isEmpty {
                            BentoDivider()
                            Text("主要插件 / 模组：\(season.plugins.map(\.displayTitle).joined(separator: "、"))")
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                        if season.hasViewableMap {
                            McRouteLink(route: .worldMap(familySlug: family.slug, seasonSlug: season.slug)) {
                                HStack {
                                    Label(season.isSnapshotMap ? "查看历史地图快照" : "打开实时地图", systemImage: "map")
                                        .bentoType(.bodyMedium)
                                        .foregroundStyle(palette.accent.color)
                                    Spacer()
                                    Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                                }
                                .padding(.top, BentoSpacing.tight)
                            }
                        }
                    }
                }
            }
        }
        .task { await load(force: false) }
    }

    private func load(force: Bool) async {
        loading = family == nil
        errorMessage = nil
        do {
            let list = try await services.explore.fetchHomeFamilies(force: force)
            family = list.first(where: { $0.slug == familySlug })
            if family == nil { errorMessage = "未找到该服务器家族档案" }
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

// MARK: - Community Hall (Public Lands / Fake Players / Tickets)

public struct McCommunityHallView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices
    let initialServerID: Int?
    let initialTab: String

    @State private var selectedTab = "lands"
    @State private var lands: [McHallLandDTO] = []
    @State private var fakes: [McHallFakePlayerDTO] = []
    @State private var tickets: [McTicketSummaryDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(
            title: "公共大厅",
            subtitle: "公开领地、在线假人与公开工单",
            onRefresh: { await load() },
            header: {
                Picker("大厅分区", selection: $selectedTab) {
                    Text("公开领地").tag("lands")
                    Text("公共假人").tag("fakes")
                    Text("公开工单").tag("tickets")
                }
                .pickerStyle(.segmented)
                .padding(.horizontal, BentoSpacing.inset)
                .padding(.bottom, BentoSpacing.small)
            }
        ) {
            if loading {
                BentoSkeletonCard(lines: 3)
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else {
                switch selectedTab {
                case "lands":
                    if lands.isEmpty {
                        BentoEmptyState(symbol: "map", title: "暂无公开领地", message: "玩家可前往个人领地设置将领地设为公开。")
                    } else {
                        ForEach(lands) { land in
                            BentoCard {
                                HStack {
                                    Text(land.name).bentoType(.cardTitle)
                                    Spacer(minLength: 0)
                                    McBadge(land.serverName, tone: .accent)
                                }
                                Text("领主：\(land.ownerName) · 世界：\(land.world)")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                                if let coords = McFormatters.coordinates(x: land.center.x, y: land.center.y, z: land.center.z) {
                                    Text("坐标：\(coords)").bentoType(.mono).foregroundStyle(palette.textMuted.color)
                                }
                                if !land.description.isEmpty {
                                    Text(land.description).bentoType(.body)
                                }
                            }
                        }
                    }
                case "fakes":
                    if fakes.isEmpty {
                        BentoEmptyState(symbol: "cpu", title: "当前没有公共假人", message: "各服务器在线假人将同步展示在这里。")
                    } else {
                        ForEach(fakes) { fake in
                            BentoCard {
                                HStack {
                                    Text(fake.name).bentoType(.cardTitle)
                                    Spacer(minLength: 0)
                                    McBadge(fake.serverName, tone: .success)
                                }
                                Text("创建者：\(fake.ownerName) · 在线 \(McFormatters.playTime(seconds: fake.onlineSeconds))")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                                if let coords = McFormatters.coordinates(x: fake.x, y: fake.y, z: fake.z) {
                                    Text("\(fake.world ?? "world") · \(coords)").bentoType(.mono).foregroundStyle(palette.textMuted.color)
                                }
                            }
                        }
                    }
                default:
                    if tickets.isEmpty {
                        BentoEmptyState(symbol: "ticket", title: "暂无公开工单")
                    } else {
                        ForEach(tickets) { t in
                            McRouteLink(route: .ticketDetail(ticketID: t.id, context: .hall)) {
                                BentoCard {
                                    HStack {
                                        Text("#\(t.id) \(t.title)").bentoType(.cardTitle).lineLimit(1)
                                        Spacer(minLength: 0)
                                        McBadge(t.statusLabel, tone: t.isClosed ? .neutral : .success)
                                    }
                                    Text("\(t.typeLabel) · \(t.serverName ?? "全服") · \(IgngFormatters.relativeTime(t.updatedAt))")
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.textSecondary.color)
                                }
                            }
                        }
                    }
                }
            }
        }
        .task {
            selectedTab = initialTab
            await load()
        }
    }

    private func load() async {
        loading = true
        errorMessage = nil
        do {
            async let l = services.explore.fetchPublicLands(serverID: initialServerID)
            async let f = services.explore.fetchPublicFakePlayers()
            async let t = services.explore.fetchPublicTickets()
            lands = try await l
            fakes = try await f
            tickets = try await t.data
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

// MARK: - Perfect Roster & Public Passports

public struct McPerfectRosterView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var roster: McPublicPerfectRosterResponse?
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: "Perfect 名录", subtitle: "全服高阶荣誉资格与权益", onRefresh: { await load() }) {
            if loading && roster == nil {
                BentoSkeletonCard(lines: 3)
                BentoSkeletonCard(lines: 4)
            } else if let errorMessage, roster == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let roster {
                BentoCard {
                    Text("全服持有数：\(roster.resolvedTotal) 位").bentoType(.sectionTitle)
                    Text("公开展示 \(roster.publicCount) 位 · 隐藏 \(roster.hiddenCount) 位")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                }

                if !roster.benefits.isEmpty {
                    Text("专属权益").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(roster.benefits) { b in
                        BentoCard {
                            Text(b.title).bentoType(.cardTitle)
                            if !b.summary.isEmpty {
                                Text(b.summary).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                            }
                        }
                    }
                }

                if !roster.criteria.isEmpty {
                    BentoCard {
                        Text("申请条件").bentoType(.sectionTitle)
                        ForEach(Array(roster.criteria.enumerated()), id: \.offset) { _, c in
                            Text("• \(c.displayLine)").bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                        }
                    }
                }

                if !roster.members.isEmpty {
                    Text("公开成员").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(roster.members) { member in
                        let card = BentoCard {
                            HStack {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(member.username).bentoType(.cardTitle)
                                    let meta = [member.memberNoLabel, member.qualificationLabel, member.since]
                                        .compactMap { $0 }
                                        .filter { !$0.isEmpty }
                                        .joined(separator: " · ")
                                    if !meta.isEmpty {
                                        Text(meta).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                                    }
                                }
                                Spacer(minLength: 0)
                                if member.igngID != nil {
                                    Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                                }
                            }
                        }
                        if let igngID = member.igngID {
                            McRouteLink(route: .playerPassport(igngID: igngID)) { card }
                        } else {
                            card
                        }
                    }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        loading = roster == nil
        errorMessage = nil
        do {
            roster = try await services.explore.fetchPublicPerfectRoster()
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McPlayerPassportView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices
    let igngID: Int

    @State private var profile: McPublicPlayerProfileResponse?
    @State private var stats: McVanillaStatsResponse?
    @State private var medals: McMedalProfileDTO?
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: profile?.user?.displayName ?? "玩家名片", onRefresh: { await load() }) {
            if loading && profile == nil {
                BentoSkeletonCard(lines: 3)
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, profile == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let profile {
                if let user = profile.user {
                    BentoCard {
                        HStack(spacing: BentoSpacing.gap) {
                            BentoAsyncImage(url: services.explore.http.endpoints.resolveMediaURL(user.avatarURL), fallbackSymbol: "person.fill")
                                .frame(width: 52, height: 52)
                                .clipShape(Circle())
                            VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                                Text(user.displayName).bentoType(.sectionTitle)
                                Text("@\(user.username) · ID \(user.numericID)")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                            Spacer(minLength: 0)
                        }
                    }
                }

                if !profile.accounts.isEmpty {
                    BentoCard {
                        Text("公开的游戏角色").bentoType(.sectionTitle)
                        ForEach(profile.accounts) { acc in
                            McRouteLink(route: .mcCharacter(username: acc.username)) {
                                HStack {
                                    BentoAsyncImage(url: services.endpoints.mcAvatarURL(username: acc.username, size: 48), fallbackSymbol: "person.fill")
                                        .frame(width: 28, height: 28)
                                        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                                    Text(acc.username).bentoType(.bodyMedium)
                                    Spacer()
                                    Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                                }
                                .padding(.vertical, 4)
                            }
                        }
                    }
                }

                if let stats, stats.available {
                    BentoCard {
                        Text("原版统计总览").bentoType(.sectionTitle)
                        HStack {
                            statCell("在线时长", stats.overview.playTimeFormatted.isEmpty ? McFormatters.playTime(seconds: stats.overview.playTimeSeconds) : stats.overview.playTimeFormatted)
                            statCell("挖掘", McFormatters.number64(stats.overview.blocksMined))
                            statCell("击杀", McFormatters.number64(stats.overview.mobKills))
                        }
                    }
                }

                if let medals, !medals.medals.isEmpty {
                    BentoCard {
                        Text("获得勋章（\(medals.medals.count)）").bentoType(.sectionTitle)
                        ForEach(medals.medals.prefix(8)) { m in
                            HStack {
                                Text(m.name).bentoType(.bodyMedium)
                                Spacer()
                                Text(m.serverName ?? "全服").bentoType(.meta).foregroundStyle(palette.textMuted.color)
                            }
                        }
                    }
                }
            }
        }
        .task { await load() }
    }

    private func statCell(_ label: String, _ val: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(label).bentoType(.badge).foregroundStyle(palette.textMuted.color)
            Text(val).bentoType(.mono)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func load() async {
        loading = profile == nil
        errorMessage = nil
        do {
            async let p = services.explore.fetchPlayerProfile(igngID: igngID)
            async let s = services.explore.fetchPlayerProfileStats(igngID: igngID)
            async let m = services.explore.fetchPlayerProfileMedals(igngID: igngID)
            profile = try await p
            stats = try? await s
            medals = try? await m
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McCharacterPublicView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices
    let username: String

    @State private var detail: McCharacterProfileResponse?
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: username, subtitle: "Minecraft 角色公开档案", onRefresh: { await load() }) {
            if loading && detail == nil {
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, detail == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let detail {
                BentoCard {
                    HStack(spacing: BentoSpacing.gap) {
                        BentoAsyncImage(url: services.endpoints.mcAvatarURL(username: detail.character.username, size: 64), fallbackSymbol: "person.fill")
                            .frame(width: 48, height: 48)
                            .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                        VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                            Text(detail.character.username).bentoType(.sectionTitle)
                            if let last = detail.character.lastLoginAt {
                                Text("最近登录：\(IgngFormatters.relativeTime(last))")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                        }
                        Spacer(minLength: 0)
                        if detail.character.inAuthme {
                            McBadge("已注册", tone: .success)
                        }
                    }
                    if let binding = detail.publicBinding, let igngID = binding.igngID {
                        BentoDivider()
                        McRouteLink(route: .playerPassport(igngID: igngID)) {
                            HStack {
                                Text("归属 IGNG 玩家：\(binding.nickname ?? binding.username)")
                                    .bentoType(.bodyMedium)
                                    .foregroundStyle(palette.accent.color)
                                Spacer()
                                Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                            }
                        }
                    }
                }

                if let stats = detail.stats, stats.available {
                    BentoCard {
                        Text("统计概览").bentoType(.sectionTitle)
                        Text("在线时长：\(stats.overview.playTimeFormatted.isEmpty ? McFormatters.playTime(seconds: stats.overview.playTimeSeconds) : stats.overview.playTimeFormatted)")
                            .bentoType(.body)
                        Text("挖掘方块：\(McFormatters.number64(stats.overview.blocksMined)) · 击杀生物：\(McFormatters.number64(stats.overview.mobKills))")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                    }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        loading = detail == nil
        errorMessage = nil
        do {
            detail = try await services.explore.fetchMcCharacter(username: username)
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}
#endif
