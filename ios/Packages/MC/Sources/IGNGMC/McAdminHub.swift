#if os(iOS)
import IGNGCore
import SwiftUI

public struct McAdminConsoleView: View {
    let services: McServices
    @State private var refreshID = UUID()

    private var access: McBootstrapStore { services.bootstrapStore }

    public var body: some View {
        McSubpageScaffold(title: "管理中心", subtitle: access.bootstrap?.viewer.roleNames, onRefresh: { await refresh() }) {
            if access.isMcAdmin {
                overview
                if access.allows(.tickets) || access.allows(.discipline) || access.allows(.punishments) {
                    Text("社区与秩序").bentoType(.sectionTitle)
                    modules([.tickets, .cases, .penalties])
                }
                modules([.players, .stats, .medals, .historian, .health, .traffic, .security, .lands, .permissions])
                BentoCard {
                    Text("站点管理").bentoType(.cardTitle)
                    site("玩家与身份管理", "players", .players)
                    site("统计与勋章管理", "stats", .stats)
                    site("领地管理", "world/lands", .lands)
                    site("权限组及继承关系", "luckperms", .permissions)
                    site("权限批量修改", "luckperms/bulk", .editPermissions)
                    site("权限变更日志", "luckperms/logs", .permissions)
                    site("百科内容", "content/wiki", .wiki)
                    site("服务器配置", "content/servers", .ops)
                    site("社交配置", "content/social", .ops)
                    site("工单客户端", "content/ticket-client", .ops)
                    site("完美之人", "perfect", .perfect)
                    site("AI 中继用量", "ai-relay/usage", .aiRelay)
                }
            } else {
                BentoErrorState(title: "无访问权限", message: "当前账号未授予 MC 管理权限。")
            }
        }
    }

    private func refresh() async {
        refreshID = UUID()
        await access.refresh(http: services.admin.http)
    }

    @ViewBuilder private var overview: some View {
        if access.allows(.health) {
            AdminList(refreshID: refreshID) {
                try await services.admin.fetchCurrentNodes()
            } content: { nodes in
                McRouteLink(route: .adminModule(.health)) {
                    BentoCard {
                        let healthy = nodes.servers.filter { $0.status.overall == "healthy" }.count
                        HStack {
                            Text("健康节点 \(healthy) / \(nodes.servers.count)").bentoType(.sectionTitle)
                            Spacer()
                            McBadge(nodes.collector?.label ?? "服务健康", tone: healthy == nodes.servers.count ? .success : .warning)
                        }
                        Text("在线 \(nodes.servers.reduce(0) { $0 + ($1.performance?.onlinePlayers ?? 0) }) 人 · \(IgngFormatters.relativeTime(nodes.generatedAt))")
                            .bentoType(.caption)
                    }
                }
            }
        }
        if access.allows(.tickets) {
            AdminList(refreshID: refreshID) {
                try await services.admin.fetchTicketOverview()
            } content: { stats in
                HStack {
                    metric("工单进行中", stats.openCount, .ticketQueue(.init(scope: .management, status: "open")))
                    if let count = stats.pendingReplyCount {
                        metric("待回复", count, .ticketQueue(.init(scope: .management, status: "pending")))
                    }
                }
            }.id(services.changes.tickets)
        }
        if access.allows(.discipline) {
            AdminList(refreshID: refreshID) {
                try await services.player.cases(queue: "todo")
            } content: { data in
                HStack {
                    metric("待处理", data.summary.todo_count + data.open_holds.count, .adminModule(.cases))
                    metric("待审批", data.summary.pending_approval_count, .cases("approval"))
                    metric("执行异常", data.summary.sync_case_count, .cases("sync"))
                }
            }.id(services.changes.discipline)
        }
    }

    private func metric(_ title: String, _ value: Int, _ route: McRoute) -> some View {
        McRouteLink(route: route) {
            BentoCard(soft: true) {
                Text(title).bentoType(.caption)
                Text("\(value)").bentoType(.metricMedium)
            }
        }
    }

    private func modules(_ entries: [McAdminModule]) -> some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 145))], spacing: BentoSpacing.small) {
            ForEach(entries.filter { access.allows($0.permission) }, id: \.self) { module in
                McRouteLink(route: .adminModule(module)) {
                    BentoCard { Label(module.rawValue, systemImage: module.symbol).bentoType(.bodyMedium) }
                }
            }
        }
    }

    @ViewBuilder private func site(_ title: String, _ path: String, _ capability: McCapability) -> some View {
        if access.allows(capability), let url = URL(string: "\(services.endpoints.dashBaseURL)/mc/admin/\(path)") {
            Link(destination: url) {
                HStack {
                    Text(title)
                    Spacer()
                    Image(systemName: "arrow.up.right.square")
                }.frame(minHeight: 38)
            }
        }
    }
}

public enum McAdminModule: String, Hashable, Sendable {
    case tickets = "工单管理", cases = "秩序裁决", penalties = "处罚记录", players = "玩家检视"
    case stats = "游戏统计", medals = "勋章记录", historian = "观察报告", health = "服务健康"
    case traffic = "运维流量", security = "安全审计", lands = "领地管理", permissions = "权限管理"

    var permission: McCapability {
        switch self {
        case .tickets: .tickets
        case .cases: .discipline
        case .penalties: .punishments
        case .players: .players
        case .stats, .medals: .stats
        case .historian: .historian
        case .health: .health
        case .traffic, .security: .ops
        case .lands: .lands
        case .permissions: .permissions
        }
    }

    var symbol: String {
        switch self {
        case .tickets: "ticket"
        case .cases: "scale.3d"
        case .penalties: "exclamationmark.shield"
        case .players: "person.text.rectangle"
        case .stats: "chart.bar"
        case .medals: "medal"
        case .historian: "doc.text"
        case .health: "heart.text.square"
        case .traffic: "waveform.path.ecg"
        case .security: "lock.shield"
        case .lands: "map"
        case .permissions: "key"
        }
    }
}

struct McAdminModuleView: View {
    let services: McServices
    let module: McAdminModule
    @State private var query = ""
    @State private var search = ""
    @State private var refreshID = UUID()
    @State private var page = 1
    @State private var server = ""
    @State private var servers: [McTicketServerOptionDTO] = []
    @State private var scope = "all"
    @State private var searchBy = "player"
    @State private var kind = ""
    @State private var status = ""
    @State private var from = ""
    @State private var to = ""
    @State private var hours = 24
    @State private var cursors = [""]

    var body: some View {
        if !services.bootstrapStore.allows(module.permission) {
            BentoErrorState(title: "权限已变更", message: "当前账号不能访问该模块。")
        } else if module == .tickets {
            McTicketsListView(services: services, initial: .init(scope: .management))
        } else if module == .cases {
            McCaseQueue(services: services)
        } else {
            McSubpageScaffold(title: module.rawValue, onRefresh: { await reload() }) {
                if [.players, .historian, .traffic].contains(module) {
                    Picker("服务器", selection: $server) {
                        Text("全部服务器").tag("")
                        ForEach(servers) { Text($0.name).tag($0.v1ID) }
                    }.onChange(of: server) { reset() }
                }
                if module != .health && module != .historian {
                    McSearchField($query, placeholder: module == .traffic ? "查询来源 IP" : "输入关键词，回车查询") {
                        search = query.mcTrimmed
                        reset()
                    }
                    .onChange(of: query) { if query.isEmpty && !search.isEmpty { search = ""; reset() } }
                }
                switch module {
                case .players: players
                case .penalties: penalties
                case .historian: historian
                case .traffic: traffic
                case .health: health
                case .security: insights("security")
                case .stats: insights("stats")
                case .medals: insights("medals")
                case .lands: insights("lands")
                case .permissions: insights("permissions")
                default: EmptyView()
                }
            }
            .task {
                if [.players, .historian, .traffic].contains(module) {
                    servers = (try? await services.ticket.fetchOptions().servers) ?? []
                }
            }
        }
    }

    private func reload() async { refreshID = UUID() }
    private func reset() { refreshID = UUID(); page = 1; cursors = [""] }

    private func insights(_ section: String) -> some View {
        McInsights(services: services, section: section, search: search, refreshID: refreshID)
            .id(search)
    }

    @ViewBuilder private var players: some View {
        Picker("绑定状态", selection: $scope) {
            Text("全部").tag("all")
            Text("已绑定").tag("bound")
            Text("未绑定").tag("unbound")
        }.pickerStyle(.segmented).onChange(of: scope) { reset() }
        AdminList(refreshID: refreshID) { () async throws -> McAdminPlayerSearchResponse in
            try await services.admin.http.get("/mc/admin/players/search", query: [
                "q": search, "scope": scope, "server_id": server, "limit": "100"
            ], requireAuth: true)
        } content: { response in
            Text("显示 \(response.results.count) / \(response.total) · 按游玩时长排序").bentoType(.caption)
            ForEach(response.results) { player in
                McPlayerInspection(services: services, player: player)
            }
        }
    }

    @ViewBuilder private var penalties: some View {
        Picker("检索对象", selection: $searchBy) {
            Text("玩家").tag("player")
            Text("执行人").tag("admin")
        }.pickerStyle(.segmented).onChange(of: searchBy) { reset() }
        Picker("类型", selection: $kind) {
            Text("全部处罚").tag("")
            Text("禁言").tag("mute")
            Text("封禁").tag("ban")
        }.onChange(of: kind) { reset() }
        DisclosureGroup("开始日期（UTC）") {
            TextField("起始 YYYY-MM-DD", text: $from)
            TextField("结束 YYYY-MM-DD", text: $to)
            Button("应用时间范围") { reset() }
        }
        AdminList(refreshID: refreshID) { () async throws -> McAdminPunishmentsResponse in
            try await services.admin.http.get("/mc/admin/punishments", query: [
                "page": String(page), "page_size": "25", "search_by": searchBy, "q": search,
                "type": kind, "started_from": from, "started_to": to
            ], requireAuth: true)
        } content: { response in
            McPager(page: $page, pagination: response.pagination)
            ForEach(Array(response.data.enumerated()), id: \.offset) { _, row in
                BentoCard {
                    HStack {
                        Text(row.playerName ?? "玩家").bentoType(.cardTitle)
                        Spacer()
                        McBadge(McDiscipline.label(row.type ?? "处罚"), tone: .warning)
                        McBadge(row.isActive ? "生效中" : "已结束", tone: row.isActive ? .danger : .neutral)
                    }
                    Text(row.reason ?? "无理由说明").textSelection(.enabled)
                    Text("\(row.serverOrigin ?? "全服") · \(row.adminName ?? "系统") · \(row.isPermanent ? "永久" : row.durationLabel ?? "")")
                    Text("\(IgngFormatters.shortDateTime(row.startedAt)) — \(IgngFormatters.shortDateTime(row.expiresAt, emptyFallback: "长期"))")
                    if let by = row.removedBy { Text("\(by) 于 \(IgngFormatters.shortDateTime(row.removedAt)) 撤销") }
                }.bentoType(.caption)
            }
        }.id(page)
    }

    @ViewBuilder private var historian: some View {
        HStack {
            Picker("周期", selection: $kind) {
                Text("全部周期").tag("")
                Text("日报").tag("daily")
                Text("周报").tag("weekly")
            }.onChange(of: kind) { reset() }
            Picker("状态", selection: $status) {
                Text("全部状态").tag("")
                Text("待生成").tag("pending")
                Text("生成中").tag("running")
                Text("已完成").tag("completed")
                Text("失败").tag("failed")
            }.onChange(of: status) { reset() }
        }
        AdminList(refreshID: refreshID) {
            try await services.admin.fetchHistorianReports(server: server, kind: kind, status: status, cursor: cursors.last)
        } content: { reports in
            HStack {
                Button("上一页") { _ = cursors.popLast() }.disabled(cursors.count <= 1)
                Spacer()
                Text("第 \(cursors.count) 页")
                Spacer()
                Button("下一页") { if let next = reports.nextCursor { cursors.append(next) } }.disabled(reports.nextCursor == nil)
            }
            HistorianReports(repository: services.admin, reports: reports)
        }.id(cursors)
    }

    @ViewBuilder private var health: some View {
        AdminList(refreshID: refreshID) {
            try await services.admin.fetchCurrentNodes()
        } content: { nodes in
            Text(nodes.collector?.label ?? "\(nodes.servers.count) 台启用服务器").bentoType(.sectionTitle)
            ForEach(nodes.servers) { node in
                BentoCard {
                    HStack {
                        Text(node.serverName.isEmpty ? node.serverID : node.serverName).bentoType(.cardTitle)
                        Spacer()
                        McBadge(node.status.overall, tone: node.status.overall == "healthy" ? .success : .warning)
                    }
                    Text("TPS \(McFormatters.decimal(node.performance?.tps)) · MSPT \(McFormatters.decimal(node.performance?.mspt)) · 在线 \(McFormatters.number(node.performance?.onlinePlayers))")
                    Text("延迟 \(McFormatters.decimal(node.latency?.avgLatencyMs)) ms · 丢包 \(McFormatters.decimal(node.latency?.packetLossPct))%")
                    Text("\(node.status.network) · \(node.latency?.freshness ?? "—") · \(IgngFormatters.relativeTime(node.performance?.recordedAt))")
                }.bentoType(.caption)
            }
        }
    }

    @ViewBuilder private var traffic: some View {
        Picker("统计范围", selection: $hours) {
            Text("1 小时").tag(1)
            Text("今天").tag(0)
            Text("24 小时").tag(24)
            Text("7 天").tag(168)
        }.pickerStyle(.segmented)
        AdminList(refreshID: refreshID) {
            try await services.admin.fetchTraffic(rangeHours: hours, ip: search, serverID: server)
        } content: { result in
            McTrafficReport(result: result)
        }.id(hours)
    }
}

private struct McTrafficReport: View {
    let result: McTrafficAdminResponse
    @State private var selected: String?
    var body: some View {
        BentoCard {
            Text("总流量  \(IgngFormatters.formatBytes(result.totals.total))").bentoType(.sectionTitle)
            Text("入站 \(IgngFormatters.formatBytes(result.totals.rx)) · 出站 \(IgngFormatters.formatBytes(result.totals.tx))")
                .bentoType(.caption)
            if let searched = result.searched {
                Button("\(searched.ip) · \(IgngFormatters.formatBytes(searched.total))") { selected = searched.ip }
            }
        }
        if let ip = selected ?? result.searched?.ip ?? result.topIPs.first?.ip, let points = result.series?[ip], !points.isEmpty {
            let samples = points.enumerated().map { index, item in
                McChartSample(id: index, label: IgngFormatters.shortDateTime(item.bucket_at), value: Double(item.total_bytes))
            }
            McInteractiveChartCard(title: ip, samples: samples) { IgngFormatters.formatBytes(Int64($0)) }
        }
        BentoCard {
            Text("来源流量 · 点击查看曲线").bentoType(.cardTitle)
            ForEach(result.topIPs) { entry in
                Button {
                    selected = entry.ip
                } label: {
                    HStack {
                        Text(entry.ip).bentoType(.mono)
                        Spacer()
                        Text(IgngFormatters.formatBytes(entry.total)).bentoType(.caption)
                    }
                }
                ProgressView(value: Double(max(0, entry.total)), total: Double(max(1, result.topIPs.first?.total ?? 1, entry.total)))
            }
        }
    }
}

private struct McPlayerInspection: View {
    let services: McServices
    let player: McAdminPlayerResultDTO
    @State private var expanded = false
    @State private var refresh = UUID()

    var body: some View {
        BentoCard {
            DisclosureGroup(isExpanded: $expanded) {
                Text("账号 \(player.displayName ?? "—") · \(player.hasBoundMc ? "已绑定" : "未绑定")")
                Text("挖掘 \(player.blocksMined) · 击杀 \(player.mobKills) · 勋章 \(player.medalCount)")
                if let name = player.mcUsername, expanded {
                    McInsights(services: services, section: "bindings", search: name, refreshID: refresh)
                    McRouteLink(route: .mcCharacter(username: name)) { Text("游戏角色档案") }
                    if services.bootstrapStore.allows(.tickets) {
                        McRouteLink(route: .ticketQueue(.init(scope: .management, player: name))) { Text("涉事工单") }
                    }
                }
                if let id = player.igngID {
                    McRouteLink(route: .playerPassport(igngID: id)) { Text("玩家名片") }
                    if services.bootstrapStore.allows(.tickets) {
                        McRouteLink(route: .ticketQueue(.init(scope: .management, creatorID: "usr_\(id)"))) { Text("发起的工单") }
                    }
                }
            } label: {
                VStack(alignment: .leading) {
                    Text(player.mcUsername ?? player.displayName ?? "玩家").bentoType(.cardTitle)
                    Text("游玩 \(McFormatters.playTime(seconds: player.playTimeSeconds)) · \(IgngFormatters.relativeTime(player.lastLoginAt))")
                        .bentoType(.caption)
                }
            }
        }
    }
}

private struct McInsights: View {
    struct Row: Codable, Sendable, Identifiable {
        let id, title, subtitle: String
        let details: [String]
    }
    let services: McServices
    let section: String
    let search: String
    let refreshID: UUID
    @State private var page = 1

    var body: some View {
        AdminList(refreshID: refreshID) { () async throws -> CorePaginatedResponseDTO<Row> in
            try await services.admin.http.get("/mc/admin/insights", query: [
                "section": section, "q": search, "page": String(page), "page_size": "25"
            ], requireAuth: true)
        } content: { response in
            McPager(page: $page, pagination: response.pagination)
            ForEach(response.data) { item in
                BentoCard {
                    DisclosureGroup(item.title) {
                        ForEach(Array(item.details.enumerated()), id: \.offset) { _, line in
                            Text(line).textSelection(.enabled).bentoType(.body)
                        }
                    }
                    Text(item.subtitle).bentoType(.caption)
                }
            }
        }.id(page)
    }
}
#endif
