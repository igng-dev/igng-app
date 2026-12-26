#if os(iOS)
import IGNGCore
import SwiftUI

private enum McChatSessionTab: String, CaseIterable, Identifiable {
    case all = "全部"
    case qq = "QQ"
    case wechat = "微信"
    case mc = "MC"
    case `private` = "私聊"

    var id: String { rawValue }
}

private struct McChatSessionItem: Identifiable, Equatable {
    let id: String
    let source: String
    let targetID: String
    let platform: String
    let isPrivate: Bool
    let title: String
    let preview: String
    let lastTime: String?
    let avatarURL: String?
    let isAdminGroup: Bool
    let isTechGroup: Bool
    let persona: McChatPersonaDTO?
}

public struct McChatRootView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var sources: McChatSourcesResponse?
    @State private var selectedTab: McChatSessionTab = .all
    @State private var searchQuery = ""
    @State private var loading = true
    @State private var errorMessage: String?

    public init(services: McServices) {
        self.services = services
    }

    private var allSessions: [McChatSessionItem] {
        guard let sources else { return [] }
        var items: [McChatSessionItem] = []
        for g in sources.qqGroups {
            items.append(McChatSessionItem(
                id: "qq:\(g.id)",
                source: "qq",
                targetID: g.id,
                platform: g.platform,
                isPrivate: g.isPrivate,
                title: g.name,
                preview: g.lastPreview ?? g.lastMessage?.content ?? "",
                lastTime: g.lastMessageAt ?? g.lastMessage?.createdAt,
                avatarURL: g.avatarURL,
                isAdminGroup: g.isAdminGroup,
                isTechGroup: g.isTechGroup,
                persona: g.persona
            ))
        }
        for p in sources.privateChats {
            items.append(McChatSessionItem(
                id: "priv:\(p.id)",
                source: "qq",
                targetID: p.id,
                platform: p.platform,
                isPrivate: true,
                title: p.name,
                preview: p.lastPreview ?? p.lastMessage?.content ?? "",
                lastTime: p.lastMessageAt ?? p.lastMessage?.createdAt,
                avatarURL: p.avatarURL,
                isAdminGroup: p.isAdminGroup,
                isTechGroup: p.isTechGroup,
                persona: p.persona
            ))
        }
        for s in sources.servers {
            items.append(McChatSessionItem(
                id: "srv:\(s.id)",
                source: "server",
                targetID: String(s.id),
                platform: "mc",
                isPrivate: false,
                title: s.name,
                preview: s.lastPreview ?? s.lastMessage?.content ?? "",
                lastTime: s.lastMessageAt ?? s.lastMessage?.createdAt,
                avatarURL: nil,
                isAdminGroup: false,
                isTechGroup: false,
                persona: nil
            ))
        }
        return items.sorted { ($0.lastTime ?? "") > ($1.lastTime ?? "") }
    }

    private var visibleTabs: [McChatSessionTab] {
        let hasPrivate = allSessions.contains(where: \.isPrivate)
        return hasPrivate ? [.all, .qq, .wechat, .mc, .private] : [.all, .qq, .wechat, .mc]
    }

    private var filteredSessions: [McChatSessionItem] {
        let byTab = allSessions.filter { item in
            switch selectedTab {
            case .all: true
            case .qq: item.platform == "qq" && !item.isPrivate
            case .wechat: item.platform == "wechat" && !item.isPrivate
            case .mc: item.source == "server"
            case .private: item.isPrivate
            }
        }
        let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return byTab }
        return byTab.filter {
            $0.title.lowercased().contains(q) ||
            $0.targetID.lowercased().contains(q) ||
            $0.preview.lowercased().contains(q)
        }
    }

    public var body: some View {
        BentoListPage(
            "",
            onRefresh: { await load(force: true) },
            header: {
                VStack(alignment: .leading, spacing: BentoSpacing.small) {
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("聊天").bentoType(.pageTitle).accessibilityAddTraits(.isHeader)
                            if !allSessions.isEmpty {
                                Text("\(allSessions.count) 个同步会话 · QQ / 微信 / MC")
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                        }
                        Spacer(minLength: 0)
                        NavigationLink(value: McRoute.communityChannels) {
                            Label("交流群", systemImage: "person.3")
                                .bentoType(.caption)
                                .foregroundStyle(palette.accent.color)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.sm, style: .continuous))
                                .overlay(RoundedRectangle(cornerRadius: BentoRadius.sm, style: .continuous).strokeBorder(palette.lineStrong.color, lineWidth: BentoStroke.hairline))
                        }
                        .buttonStyle(.plain)
                    }

                    McSearchField($searchQuery, placeholder: "搜索会话、群名、群号或服务器…")

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: BentoSpacing.small) {
                            ForEach(visibleTabs) { tab in
                                let active = tab == selectedTab
                                Button(tab.rawValue) {
                                    selectedTab = tab
                                }
                                .bentoType(.caption)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .foregroundStyle(active ? palette.accent.color : palette.textSecondary.color)
                                .background(active ? palette.accentSoft.color : palette.tile.color, in: Capsule())
                                .overlay(Capsule().strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline))
                            }
                        }
                    }
                }
            }
        ) {
            if loading && allSessions.isEmpty {
                BentoSkeletonCard(lines: 2)
                BentoSkeletonCard(lines: 2)
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, allSessions.isEmpty {
                BentoErrorState(title: "会话列表读取失败", message: errorMessage) {
                    Task { await load(force: true) }
                }
            } else if filteredSessions.isEmpty {
                BentoEmptyState(
                    symbol: "bubble.left.and.bubble.right",
                    title: selectedTab == .wechat ? "暂无已同步的微信会话" : "没有匹配的会话",
                    message: "下拉刷新或切换其他平台筛选查看。"
                )
            } else {
                ForEach(filteredSessions) { item in
                    McRouteLink(route: .chatConversation(
                        source: item.source,
                        targetID: item.targetID,
                        platform: item.platform,
                        isPrivate: item.isPrivate,
                        title: item.title,
                        avatarURL: item.avatarURL,
                        isAdminGroup: item.isAdminGroup,
                        isTechGroup: item.isTechGroup,
                        personaLabel: item.persona?.label,
                        personaDescription: item.persona?.description
                    )) {
                        BentoCard {
                            HStack(spacing: BentoSpacing.gap) {
                                if let avatar = item.avatarURL, let url = services.chat.http.endpoints.resolveMediaURL(avatar) {
                                    BentoAsyncImage(url: url, fallbackSymbol: "person.2.fill")
                                        .frame(width: 44, height: 44)
                                        .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                                } else {
                                    Image(systemName: item.source == "server" ? "server.rack" : "bubble.left.fill")
                                        .font(.title3)
                                        .foregroundStyle(palette.accent.color)
                                        .frame(width: 44, height: 44)
                                        .background(palette.accentSoft.color, in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                                }
                                VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                                    HStack {
                                        Text(item.title).bentoType(.cardTitle).lineLimit(1)
                                        Spacer(minLength: 0)
                                        if let t = item.lastTime {
                                            Text(IgngFormatters.relativeTime(t))
                                                .bentoType(.meta)
                                                .foregroundStyle(palette.textMuted.color)
                                        }
                                    }
                                    HStack(spacing: BentoSpacing.tight) {
                                        McBadge(item.source == "server" ? "MC" : item.platform.uppercased(), tone: item.source == "server" ? .success : .accent)
                                        Text(item.preview.isEmpty ? "点击查看聊天同步记录" : item.preview)
                                            .bentoType(.caption)
                                            .foregroundStyle(palette.textSecondary.color)
                                            .lineLimit(1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        .task { await load(force: false) }
        .bentoForegroundPolling(interval: .seconds(60), enabled: true) {
            await load(force: true)
        }
    }

    private func load(force: Bool) async {
        loading = sources == nil
        errorMessage = nil
        do {
            sources = try await services.chat.fetchSources(force: force)
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McCommunityChannelsView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var sources: McChatSourcesResponse?
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: "官方交流群与频道", subtitle: "公开同步的 QQ 群与服务器频道", onRefresh: { await load() }) {
            if loading && sources == nil {
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, sources == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let sources {
                if !sources.qqGroups.isEmpty {
                    Text("QQ 交流群（\(sources.qqGroups.count)）").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(sources.qqGroups) { group in
                        McRouteLink(route: .chatConversation(
                            source: "qq",
                            targetID: group.id,
                            platform: group.platform,
                            isPrivate: group.isPrivate,
                            title: group.name,
                            avatarURL: group.avatarURL,
                            isAdminGroup: group.isAdminGroup,
                            isTechGroup: group.isTechGroup,
                            personaLabel: group.persona?.label,
                            personaDescription: group.persona?.description
                        )) {
                            BentoCard {
                                HStack {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(group.name).bentoType(.cardTitle)
                                        Text("群号：\(group.id) · 消息 \(group.messageCount) 条")
                                            .bentoType(.caption)
                                            .foregroundStyle(palette.textSecondary.color)
                                    }
                                    Spacer()
                                    if group.isAdminGroup { McBadge("管理群", tone: .warning) }
                                    Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                                }
                            }
                        }
                    }
                }
                if !sources.servers.isEmpty {
                    Text("服务器聊天频道（\(sources.servers.count)）").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                    ForEach(sources.servers) { srv in
                        McRouteLink(route: .chatConversation(
                            source: "server",
                            targetID: String(srv.id),
                            platform: "mc",
                            isPrivate: false,
                            title: srv.name
                        )) {
                            BentoCard {
                                HStack {
                                    Text(srv.name).bentoType(.cardTitle)
                                    Spacer()
                                    Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                                }
                            }
                        }
                    }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        loading = sources == nil
        errorMessage = nil
        do {
            sources = try await services.chat.fetchSources(force: true)
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McChatConversationView: View {
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette

    let services: McServices
    let source: String
    let targetID: String
    let platform: String
    let isPrivate: Bool
    let title: String
    let avatarURL: String?
    let isAdminGroup: Bool
    let isTechGroup: Bool
    let personaLabel: String?
    let personaDescription: String?

    @State private var history = McChatHistory()
    @State private var queryGeneration = UUID()
    @State private var latestRequest = UUID()
    @State private var appliedQuery = ""
    @State private var appliedAtAll = false
    private var messages: [McChatMessageDTO] { history.messages }
    @State private var yunyingStatus: McChatYunyingStatusDTO?
    @State private var loading = true
    @State private var loadingOlder = false
    @State private var errorMessage: String?

    @State private var searchQuery = ""
    @State private var atAllOnly = false
    @State private var showFilterBar = false
    @State private var forwardDetail: McChatForwardResponse?
    @State private var usageResponse: McChatUsageResponse?
    @State private var showUsageSheet = false
    @State private var showYunyingSheet = false

    public var body: some View {
        ScrollViewReader { proxy in
            conversation(proxy)
        }
    }

    private func conversation(_ proxy: ScrollViewProxy) -> some View {
        McSubpageScaffold(
            title: title.isEmpty ? "聊天记录" : title,
            subtitle: source == "server" ? "MC 服内同步消息" : "\(platform.uppercased()) 归档会话",
            onRefresh: { await loadLatest() },
            trailing: {
                HStack(spacing: BentoSpacing.tight) {
                    if yunyingStatus?.available == true {
                        Button {
                            showYunyingSheet = true
                        } label: {
                            Image(systemName: "sparkles")
                                .frame(width: 34, height: 34)
                                .background(palette.tile.color, in: Circle())
                        }
                        .accessibilityLabel("云萤状态")
                    }
                    if source == "qq" && session.isSignedIn {
                        Button {
                            Task {
                                usageResponse = try? await services.chat.fetchChatUsage(groupID: targetID)
                                showUsageSheet = true
                            }
                        } label: {
                            Image(systemName: "chart.bar")
                                .frame(width: 34, height: 34)
                                .background(palette.tile.color, in: Circle())
                        }
                        .accessibilityLabel("群聊使用量")
                    }
                    Button {
                        showFilterBar.toggle()
                    } label: {
                        Image(systemName: "line.3.horizontal.decrease.circle")
                            .frame(width: 34, height: 34)
                            .background(palette.tile.color, in: Circle())
                    }
                    .accessibilityLabel("筛选与搜索")
                }
            },
            header: {
                if showFilterBar {
                    VStack(spacing: BentoSpacing.small) {
                        McSearchField($searchQuery, placeholder: "搜索消息关键词…") {
                            Task { await loadLatest() }
                        }
                        if source == "qq" {
                            Toggle("仅看 @全体成员", isOn: $atAllOnly)
                                .bentoType(.caption)
                                .onChange(of: atAllOnly) { _, _ in
                                    Task { await loadLatest() }
                                }
                        }
                    }
                    .padding(.horizontal, BentoSpacing.inset)
                    .padding(.bottom, BentoSpacing.small)
                }
            }
        ) {
            if loading && messages.isEmpty {
                BentoSkeletonCard(lines: 2)
                BentoSkeletonCard(lines: 2)
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, messages.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await loadLatest() } }
            } else if messages.isEmpty {
                BentoEmptyState(symbol: "bubble.left", title: "暂无聊天消息", message: "当前筛选条件下没有消息记录。")
            } else {
                if history.hasMore {
                    Button {
                        Task { await loadOlder(proxy) }
                    } label: {
                        Text(loadingOlder ? "加载更早消息中…" : "加载更早消息")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(BentoSecondaryButtonStyle(compact: false))
                    .disabled(loadingOlder)
                }

                ForEach(messages) { msg in
                    chatMessageCard(msg)
                }
            }
        }
        .task { await loadLatest() }
        .bentoForegroundPolling(interval: .seconds(15), enabled: searchQuery.isEmpty && !atAllOnly) {
            await loadLatest()
        }
        .sheet(item: Binding(
            get: { forwardDetail.map { ForwardSheetBox(response: $0) } },
            set: { if $0 == nil { forwardDetail = nil } }
        )) { box in
            forwardSheet(box.response)
        }
        .sheet(isPresented: $showUsageSheet) {
            usageSheet
        }
        .sheet(isPresented: $showYunyingSheet) {
            yunyingSheet
        }
    }

    @ViewBuilder
    private func chatMessageCard(_ msg: McChatMessageDTO) -> some View {
        let profile = msg.profile(in: history.profiles)
        BentoCard {
            HStack(alignment: .top, spacing: BentoSpacing.small) {
                let avatarStr = profile?.igngAvatarURL ?? profile?.avatarURL ?? msg.senderAvatar
                if let url = services.chat.http.endpoints.resolveMediaURL(avatarStr) {
                    BentoAsyncImage(url: url, fallbackSymbol: "person.fill")
                        .frame(width: 32, height: 32)
                        .clipShape(Circle())
                }
                VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                    HStack(spacing: BentoSpacing.tight) {
                        Text(profile?.displayName.isEmpty == false ? (profile?.displayName ?? msg.senderName) : msg.senderName)
                            .bentoType(.bodyMedium)
                        if msg.isBot { McBadge("BOT", tone: .accent) }
                        if msg.mentionsAll { McBadge("@全体", tone: .warning) }
                        if msg.isRecalled { McBadge("已撤回", tone: .danger) }
                        Spacer(minLength: 0)
                        if let ts = msg.createdAt {
                            Text(IgngFormatters.shortDateTime(ts))
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                    }

                    if let reply = msg.replyTo, !reply.preview.isEmpty {
                        Text("回复 \(reply.senderName)：\(reply.preview)")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(palette.tileSoft.color, in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                    }

                    if !msg.content.isEmpty {
                        Text(msg.content).bentoType(.body).textSelection(.enabled)
                    }

                    ForEach(Array(msg.attachments.enumerated()), id: \.offset) { _, att in
                        if att.kind == "image", let url = services.chat.http.endpoints.resolveMediaURL(att.previewURL) {
                            BentoAsyncImage(url: url, contentMode: .fit)
                                .frame(maxWidth: 240, maxHeight: 180)
                                .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                        } else {
                            Text("附件：\(att.name ?? att.kind)")
                                .bentoType(.caption)
                                .foregroundStyle(palette.accent.color)
                        }
                    }

                    if msg.hasForward {
                        Button(msg.forwardSummary ?? "查看合并转发详情") {
                            Task {
                                forwardDetail = try? await services.chat.fetchForwardDetail(messageID: msg.id)
                            }
                        }
                        .bentoType(.caption)
                        .foregroundStyle(palette.accent.color)
                    }

                    if let igngID = profile?.igngID {
                        NavigationLink(value: McRoute.playerPassport(igngID: igngID)) {
                            Text("查看玩家名片 →")
                                .bentoType(.badge)
                                .foregroundStyle(palette.accent.color)
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private func forwardSheet(_ detail: McChatForwardResponse) -> some View {
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: BentoSpacing.small) {
                    ForEach(detail.nodes) { node in
                        BentoCard {
                            HStack {
                                Text(node.author).bentoType(.bodyMedium)
                                Spacer()
                                if let sent = node.sentAt {
                                    Text(IgngFormatters.shortDateTime(sent)).bentoType(.meta).foregroundStyle(palette.textMuted.color)
                                }
                            }
                            Text(node.content).bentoType(.body)
                        }
                    }
                }
                .padding(BentoSpacing.inset)
            }
            .background(palette.canvas.color.ignoresSafeArea())
            .navigationTitle(detail.title ?? "合并转发")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { forwardDetail = nil }
                }
            }
        }
    }

    private var usageSheet: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: BentoSpacing.gap) {
                    if let usageResponse {
                        BentoCard {
                            Text("统计日期：\(usageResponse.day)").bentoType(.cardTitle)
                            if let sessionScope = usageResponse.usage.session {
                                Text("本会话请求 \(sessionScope.jobs) 次 · Tokens \(IgngFormatters.compactNumber(sessionScope.totalTokens))")
                                    .bentoType(.body)
                            }
                            if let totalScope = usageResponse.usage.total {
                                Text("累计请求 \(totalScope.jobs) 次 · Tokens \(IgngFormatters.compactNumber(totalScope.totalTokens))")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                        }
                    } else {
                        BentoEmptyState(symbol: "chart.bar", title: "暂无用量数据", message: "当前群聊未开启 AI 用量统计或无权限查看。")
                    }
                }
                .padding(BentoSpacing.inset)
            }
            .background(palette.canvas.color.ignoresSafeArea())
            .navigationTitle("群聊使用量")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { showUsageSheet = false }
                }
            }
        }
    }

    private var yunyingSheet: some View {
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: BentoSpacing.gap) {
                    if let status = yunyingStatus {
                        BentoCard {
                            Text(status.base?.label ?? "云萤").bentoType(.sectionTitle)
                            if !status.summaryLabel.isEmpty {
                                Text(status.summaryLabel).bentoType(.body)
                            }
                            if let mood = status.mood {
                                Text("心情：\(mood.modeLabel) · \(mood.dominantSummary)")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                        }
                    }
                }
                .padding(BentoSpacing.inset)
            }
            .background(palette.canvas.color.ignoresSafeArea())
            .navigationTitle("云萤状态")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { showYunyingSheet = false }
                }
            }
        }
    }

    private func loadLatest() async {
        if appliedQuery != searchQuery || appliedAtAll != atAllOnly {
            queryGeneration = UUID()
            history = .init()
            loadingOlder = false
            appliedQuery = searchQuery
            appliedAtAll = atAllOnly
        }
        let request = UUID()
        latestRequest = request
        loading = messages.isEmpty
        errorMessage = nil
        do {
            let resp = try await services.chat.fetchMessages(
                source: source,
                serverID: source == "server" ? Int(targetID) : nil,
                groupID: source == "qq" ? targetID : nil,
                query: searchQuery,
                atAll: atAllOnly
            )
            guard latestRequest == request else { return }
            history.merge(resp, older: false)
            yunyingStatus = resp.yunyingStatus
        } catch {
            guard latestRequest == request else { return }
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }

    private func loadOlder(_ proxy: ScrollViewProxy) async {
        guard let oldestID = messages.first?.id, !loadingOlder,
              appliedQuery == searchQuery, appliedAtAll == atAllOnly else { return }
        let generation = queryGeneration
        loadingOlder = true
        defer { if generation == queryGeneration { loadingOlder = false } }
        if let resp = try? await services.chat.fetchMessages(
            source: source,
            serverID: source == "server" ? Int(targetID) : nil,
            groupID: source == "qq" ? targetID : nil,
            query: searchQuery,
            atAll: atAllOnly,
            beforeID: oldestID
        ) {
            guard generation == queryGeneration, messages.first?.id == oldestID else { return }
            history.merge(resp, older: true)
            if messages.first?.id != oldestID {
                proxy.scrollTo(oldestID, anchor: .top)
            }
        }
    }
}

private struct ForwardSheetBox: Identifiable {
    let response: McChatForwardResponse
    var id: String { response.messageID }
}
#endif
