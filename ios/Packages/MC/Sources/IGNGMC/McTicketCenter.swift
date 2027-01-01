#if os(iOS)
import SwiftUI
import IGNGCore

public struct McTicketsListView: View {
    let services: McServices
    let initial: McTicketQuery?
    @State private var filter: McTicketQuery
    @State private var search = ""
    @State private var options: McTicketOptionsResponse?
    @State private var advanced = false
    @State private var refreshID = UUID()

    init(services: McServices, initial: McTicketQuery? = nil) {
        self.services = services
        self.initial = initial
        let saved = services.localStore.preferredQueue
        let scope = services.bootstrapStore.allows(.tickets) ? saved ?? .management : .personal
        _filter = State(initialValue: initial ?? McTicketQuery(scope: scope))
    }

    private var allowed: Bool { services.bootstrapStore.allows(.tickets) }
    private var scopes: [McTicketQuery.Scope] { allowed ? [.personal, .eligible, .management] : [.personal, .eligible] }

    public var body: some View {
        McSubpageScaffold(title: "工单中心", onRefresh: { await refresh() }, trailing: {
            NavigationLink(value: McRoute.createTicket(initialServerID: nil)) { Label("新建", systemImage: "plus") }
        }, header: {
            VStack {
                Picker("工单范围", selection: Binding(get: { filter.scope }, set: { scope in
                    filter = McTicketQuery(scope: scope)
                    search = ""
                    services.localStore.preferredQueue = scope
                })) {
                    ForEach(scopes, id: \.self) { Text($0.rawValue).tag($0) }
                }.pickerStyle(.segmented)
                HStack {
                    McSearchField($search, placeholder: "标题或工单编号") { filter.search = search.mcTrimmed }
                        .onChange(of: search) { _, value in if value.isEmpty { filter.search = "" } }
                    Button("筛选", systemImage: "slider.horizontal.3") { advanced = true }
                        .labelStyle(.iconOnly)
                }
                Picker("工单状态", selection: $filter.status) {
                    Text("全部").tag("")
                    Text("进行中").tag("open")
                    Text("已结单").tag("closed")
                    if filter.scope == .management { Text("待回复").tag("pending") }
                }.pickerStyle(.segmented)
            }
            .padding(.horizontal, BentoSpacing.inset)
        }) {
            if filter.scope == .management && allowed {
                AdminList(refreshID: refreshID) {
                    try await services.admin.fetchTicketOverview()
                } content: { stats in
                    HStack {
                        Button("全部 \(stats.totalCount)") { filter.status = "" }
                        Spacer()
                        Button("进行中 \(stats.openCount)") { filter.status = "open" }
                        Spacer()
                        if let count = stats.pendingReplyCount { Button("待回复 \(count)") { filter.status = "pending" } }
                    }.bentoType(.badge)
                    if let label = stats.visibilityLabel { Text(label).bentoType(.caption) }
                }.id(services.changes.tickets)
                McRouteLink(route: .ticketRanking) { Label("工单玩家统计", systemImage: "chart.bar") }
            }
            if filter != McTicketQuery(scope: filter.scope, status: filter.status, search: filter.search) {
                Button("已应用附加筛选 · 清除") {
                    filter = McTicketQuery(scope: filter.scope, status: filter.status, search: filter.search)
                }.bentoType(.caption)
            }
            if scopes.contains(filter.scope) {
                McTicketRows(services: services, filter: filter, refreshID: refreshID).id(filter)
            }
        }
        .task { options = try? await services.ticket.fetchOptions() }
        .sheet(isPresented: $advanced) {
            McTicketFilters(draft: filter, options: options) { filter = $0 }
        }
        .onChange(of: allowed) { _, flag in
            if !flag { filter = McTicketQuery() }
            else if initial == nil { filter = McTicketQuery(scope: services.localStore.preferredQueue ?? .management) }
        }
    }

    private func refresh() async { refreshID = UUID() }
}

private struct McTicketFilters: View {
    @Environment(\.dismiss) private var dismiss
    @State var draft: McTicketQuery
    let options: McTicketOptionsResponse?
    let apply: (McTicketQuery) -> Void

    var body: some View {
        NavigationStack {
            Form {
                if draft.scope == .personal {
                    Picker("个人关系", selection: $draft.relation) {
                        Text("全部相关").tag("")
                        Text("我发起的").tag("created")
                        Text("我参与的").tag("participated")
                    }
                }
                if draft.scope == .management {
                    TextField("发起人名称", text: $draft.creator)
                    TextField("涉事角色", text: $draft.player)
                    if !draft.creatorID.isEmpty { Button("清除账号 \(draft.creatorID)") { draft.creatorID = "" } }
                }
                Picker("工单类型", selection: $draft.type) {
                    Text("全部类型").tag("")
                    ForEach(options?.typesList ?? ["report", "feedback", "appeal"], id: \.self) {
                        Text(McTicketLabels.typeLabel($0)).tag($0)
                    }
                }
                Picker("服务器", selection: $draft.server) {
                    Text("全部服务器").tag("")
                    ForEach(options?.servers ?? []) { Text($0.name).tag($0.v1ID) }
                }
                Picker("排序", selection: $draft.sort) {
                    Text("最近更新").tag("")
                    Text("最早更新").tag("updated_at")
                    Text("最新创建").tag("-created_at")
                    Text("最早创建").tag("created_at")
                }
                Section("创建日期（UTC）") {
                    TextField("起始 YYYY-MM-DD", text: $draft.from)
                    TextField("结束 YYYY-MM-DD", text: $draft.to)
                }
            }
            .navigationTitle("筛选工单")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("应用") { apply(draft); dismiss() } }
            }
        }
    }
}

struct McTicketRows: View {
    let services: McServices
    let filter: McTicketQuery
    let refreshID: UUID
    @State private var pages = McTicketPages()
    @State private var error: String?
    @State private var token: UUID?
    @State private var loaded: [UUID] = []

    var body: some View {
        let version = [refreshID, services.changes.tickets]
        Group {
            if pages.page == 0 && error == nil {
                BentoSkeletonCard(lines: 3)
            } else if pages.rows.isEmpty && error == nil {
                BentoEmptyState(symbol: "ticket", title: "没有符合筛选条件的工单")
            }
            ForEach(pages.rows) { ticket in
                McRouteLink(route: .ticketDetail(ticketID: ticket.id, context: filter.scope.context)) {
                    BentoCard {
                        HStack {
                            Text("#\(ticket.id) \(ticket.title)").bentoType(.cardTitle).lineLimit(2)
                            Spacer()
                            McBadge(ticket.pendingReply == true ? "待回复" : ticket.statusLabel,
                                    tone: ticket.pendingReply == true ? .warning : ticket.isClosed ? .neutral : .success)
                        }
                        let creator = ticket.creator?.displayName
                        Text([ticket.typeLabel, ticket.serverName ?? "全服", creator, IgngFormatters.relativeTime(ticket.updatedAt)]
                            .compactMap { $0 }.joined(separator: " · ")).bentoType(.caption).foregroundStyle(.secondary)
                        if let preview = ticket.lastMessagePreview { Text(preview).lineLimit(2).bentoType(.body) }
                    }
                }
            }
            if let error {
                BentoErrorState(message: error) { Task { await load(reset: pages.page == 0, version: version) } }
            } else if pages.page > 0 {
                Text("已加载 \(pages.rows.count) / \(pages.total)").bentoType(.caption)
                if pages.hasMore {
                    Button("加载更多") { Task { await load(reset: false, version: version) } }
                        .disabled(token != nil)
                        .task(id: pages.page) { await load(reset: false, version: version) }
                }
            }
        }
        .task(id: version) {
            if loaded != version { await load(reset: true, version: version) }
        }
    }

    private func load(reset: Bool, version: [UUID]) async {
        guard reset || (token == nil && pages.hasMore) else { return }
        let request = UUID()
        token = request
        error = nil
        defer { if token == request { token = nil } }
        if reset { pages = McTicketPages() }
        do {
            let value = try await services.ticket.page(filter, page: pages.page + 1)
            guard !Task.isCancelled, token == request else { return }
            pages.append(value)
            loaded = version
        } catch {
            if !Task.isCancelled, token == request { self.error = McErrorMapper.message(for: error) }
        }
    }
}

struct McTicketRanking: View {
    let services: McServices
    @State private var mode = "created"
    @State private var page = 1
    @State private var refreshID = UUID()

    var body: some View {
        McSubpageScaffold(title: "工单玩家统计") {
            if services.bootstrapStore.allows(.tickets) {
                Picker("统计方式", selection: $mode) {
                    Text("发起数量").tag("created")
                    Text("参与数量").tag("participated")
                }.pickerStyle(.segmented).onChange(of: mode) { page = 1 }
                AdminList(refreshID: refreshID) {
                    try await services.ticket.ranks(mode: mode, page: page)
                } content: { response in
                    McPager(page: $page, pagination: response.pagination)
                    ForEach(Array(response.data.enumerated()), id: \.offset) { index, item in
                        let query = McTicketQuery(scope: .management, player: item.mc_username ?? "", creatorID: item.user_id ?? "")
                        McRouteLink(route: .ticketQueue(query)) {
                            BentoCard {
                                HStack {
                                    Text("\((page - 1) * 25 + index + 1). \(item.name)").bentoType(.cardTitle)
                                    Spacer()
                                    McBadge("\(item.ticket_count) 张", tone: .accent)
                                }
                            }
                        }
                    }
                }.id("\(mode)-\(page)")
            }
        }
    }
}

struct McPager: View {
    @Binding var page: Int
    let pagination: CorePaginationDTO
    var body: some View {
        HStack {
            Button("上一页") { page -= 1 }.disabled(page <= 1)
            Spacer()
            Text("\(page) / \(max(1, pagination.totalPages)) · 共 \(pagination.total) 条").bentoType(.caption)
            Spacer()
            Button("下一页") { page += 1 }.disabled(page >= pagination.totalPages)
        }
    }
}
#endif
