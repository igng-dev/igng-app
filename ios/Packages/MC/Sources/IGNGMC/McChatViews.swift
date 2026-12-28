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

private struct McChatFilter: Equatable {
    var query = ""
    var sender = ""
    var day: Date?
    var kind = ""
    var atAll = false
    var focusedID: String?
}

private struct McChatFilterSheet: View {
    @Environment(\.dismiss) private var dismiss
    let source: String
    let platform: String
    let isPrivate: Bool
    @State var draft: McChatFilter
    let apply: (McChatFilter) -> Void

    var body: some View {
        NavigationStack {
            Form {
                Section("搜索消息") {
                    TextField("搜索消息关键词…", text: $draft.query)
                    if !isPrivate {
                        TextField(source == "server" ? "输入 MC 玩家名" : (platform == "wechat" ? "输入微信昵称、备注或 wxid" : "输入 QQ 号或群昵称"),
                                  text: $draft.sender)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                    }
                }
                Section("按天浏览") {
                    HStack {
                        Button("不限日期") { draft.day = nil }
                        Spacer()
                        ForEach(0..<3) { offset in
                            Button(["今天", "昨天", "前天"][offset]) {
                                draft.day = Calendar.current.date(byAdding: .day, value: -offset, to: Date())
                            }
                        }
                    }.buttonStyle(.borderless)
                    DatePicker("选择日期", selection: Binding(get: { draft.day ?? Date() }, set: { draft.day = $0 }),
                               in: ...Date(), displayedComponents: .date)
                    if draft.day == nil { Text("不限日期").bentoType(.caption) }
                }
                if source == "qq" {
                    Section("消息类型") {
                        if !isPrivate {
                            Toggle(platform == "wechat" ? "@所有人" : "@全体成员", isOn: $draft.atAll)
                        }
                        Picker("消息类型", selection: $draft.kind) {
                            Text("全部").tag("")
                            Text("含图片").tag("media")
                            Text("含转发").tag("forward")
                            if !isPrivate { Text("云萤回复").tag("bot") }
                        }
                        .pickerStyle(.segmented)
                    }
                }
                HStack {
                    Button("清除筛选") { apply(.init()); dismiss() }
                        .buttonStyle(BentoSecondaryButtonStyle())
                    Button("应用筛选") {
                        draft.focusedID = nil
                        apply(draft)
                        dismiss()
                    }.buttonStyle(BentoButtonStyle())
                }
            }
            .navigationTitle("筛选消息")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } } }
        }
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
    @State private var filter = McChatFilter()
    @State private var effectiveGroupID: String?
    private var messages: [McChatMessageDTO] { history.messages }
    @State private var yunyingStatus: McChatYunyingStatusDTO?
    @State private var loading = true
    @State private var loadingOlder = false
    @State private var errorMessage: String?

    @State private var showFilterBar = false
    @State private var forwardDetail: McChatForwardResponse?
    @State private var usageResponse: McChatUsageResponse?
    @State private var usageError: String?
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
                            showUsageSheet = true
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
                if filter != McChatFilter() {
                    HStack {
                        Text(filter.focusedID == nil ? "已应用筛选" : "正在查看原消息")
                            .bentoType(.caption)
                        Spacer()
                        Button("返回最新消息") { filter = McChatFilter() }
                            .bentoType(.bodyMedium)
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
                if let errorMessage {
                    BentoErrorBanner(message: errorMessage, onDismiss: { self.errorMessage = nil })
                }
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
        .task(id: filter) {
            queryGeneration = UUID()
            history = .init()
            loadingOlder = false
            await loadLatest()
            guard !Task.isCancelled else { return }
            if let focused = filter.focusedID {
                proxy.scrollTo(focused, anchor: .center)
            } else if let id = messages.last?.id {
                proxy.scrollTo(id, anchor: .bottom)
            }
        }
        .sheet(isPresented: $showFilterBar) {
            McChatFilterSheet(source: source, platform: platform, isPrivate: isPrivate, draft: filter) {
                filter = $0
            }
        }
        .bentoForegroundPolling(interval: .seconds(15), enabled: filter == McChatFilter()) {
            await loadLatest()
        }
        .sheet(item: Binding(
            get: { forwardDetail.map { ForwardSheetBox(response: $0) } },
            set: { if $0 == nil { forwardDetail = nil } }
        )) { box in
            forwardSheet(box.response)
        }
        .sheet(isPresented: $showUsageSheet) {
            usageSheet.task { await loadUsage() }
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
                        Button("回复 \(reply.senderName)：\(reply.preview)") {
                            filter = McChatFilter(focusedID: reply.id)
                        }
                            .disabled(reply.id.isEmpty)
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
                        if att.kind == "image" || att.kind == "sticker" || att.mimeType?.hasPrefix("image/") == true, let url = services.chat.http.endpoints.resolveMediaURL(att.previewURL) {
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
                                do {
                                    forwardDetail = try await services.chat.fetchForwardDetail(messageID: msg.id)
                                } catch {
                                    errorMessage = McErrorMapper.message(for: error)
                                }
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

    private func loadUsage() async {
        usageError = nil
        usageResponse = nil
        do {
            usageResponse = try await services.chat.fetchChatUsage(groupID: effectiveGroupID ?? targetID)
        } catch {
            usageError = McErrorMapper.message(for: error)
        }
    }

    private func quotaCard(_ label: String, quota: McChatQuotaSourceDTO?) -> some View {
        BentoCard {
            Text(label).bentoType(.cardTitle)
            if let quota, quota.state == "ok" {
                if !quota.groupName.isEmpty { Text(quota.groupName).bentoType(.caption) }
                Text("5小时：\(quota.windows.fiveHour.summary)").bentoType(.body)
                Text("每周：\(quota.windows.weekly.summary)").bentoType(.body)
            } else {
                Text(quota?.unavailableMessage ?? "未配置 Bot 运行时额度来源")
                    .bentoType(.caption).foregroundStyle(palette.textSecondary.color)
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
                            if usageResponse.conversationType != "console" {
                                let sessionLabel = isPrivate ? "当前私聊会话今日消耗" : "当前群会话今日消耗"
                                Text("\(sessionLabel)：\(usageResponse.usage.session?.summary ?? "不可用（用量账本查询失败）")")
                                    .bentoType(.body)
                            }
                            Text("全 bot 聊天模块今日：\(usageResponse.usage.total?.summary ?? "不可用（站点尚未提供全 bot 合计）")")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                        quotaCard("Codex 运行时账号", quota: usageResponse.codex)
                        quotaCard("AGY Gemini 运行时账号", quota: usageResponse.agy)
                    } else if let usageError {
                        BentoErrorState(message: usageError) { Task { await loadUsage() } }
                    } else {
                        BentoSkeletonCard(lines: 3)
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
                            Text(status.headline(fallback: personaLabel)).bentoType(.sectionTitle)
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

    private func fetchPage(beforeID: String? = nil) async throws -> McChatLogsResponse {
        try await services.chat.fetchMessages(
            source: source,
            serverID: source == "server" ? Int(targetID) : nil,
            groupID: source == "qq" ? (effectiveGroupID ?? targetID) : nil,
            query: filter.query,
            senderID: filter.sender,
            atAll: filter.atAll,
            kind: filter.kind,
            beforeID: beforeID,
            aroundID: beforeID == nil ? filter.focusedID : nil,
            day: filter.day
        )
    }

    private func loadLatest() async {
        let request = UUID()
        latestRequest = request
        loading = messages.isEmpty
        errorMessage = nil
        do {
            let resp = try await fetchPage()
            guard latestRequest == request, !Task.isCancelled else { return }
            if let group = resp.channelGroupID, !group.isEmpty { effectiveGroupID = group }
            history.merge(resp, older: false)
            yunyingStatus = resp.yunyingStatus
        } catch {
            guard latestRequest == request else { return }
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }

    private func loadOlder(_ proxy: ScrollViewProxy) async {
        guard let oldestID = messages.first?.id, !loadingOlder else { return }
        let generation = queryGeneration
        loadingOlder = true
        defer { if generation == queryGeneration { loadingOlder = false } }
        do {
            let resp = try await fetchPage(beforeID: oldestID)
            guard generation == queryGeneration, messages.first?.id == oldestID else { return }
            history.merge(resp, older: true)
            if messages.first?.id != oldestID {
                proxy.scrollTo(oldestID, anchor: .top)
            }
            errorMessage = nil
        } catch {
            guard generation == queryGeneration else { return }
            errorMessage = McErrorMapper.message(for: error)
        }
    }
}

private struct ForwardSheetBox: Identifiable {
    let response: McChatForwardResponse
    var id: String { response.messageID }
}
#endif
