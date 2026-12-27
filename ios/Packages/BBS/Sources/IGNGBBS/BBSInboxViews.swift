#if os(iOS)
import IGNGCore
import SwiftUI

struct BBSInboxView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette

    @State private var tab = BBSInboxTab.all
    @State private var unreadOnly = false
    @State private var searchText = ""
    @State private var items: [BBSInboxItemDTO] = []
    @State private var unread = BBSUnreadCountsDTO()
    @State private var page = 1
    @State private var hasMore = false
    @State private var isLoading = false
    @State private var isLoadingMore = false
    @State private var errorMessage: String?

    @State private var detail: BBSInboxItemDTO?
    @State private var requestID = UUID()
    @State private var submittedSearch = ""
    @State private var marking = Set<String>()

    var body: some View {
        BentoListPage("", onRefresh: { await load(reset: true) }) {
            if !session.isSignedIn {
                BBSAuthRequiredCard(title: "登录后查看消息", message: "回复提醒、@提及、协作邀请与专栏通知会显示在这里。")
            } else {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: BentoSpacing.small) {
                        ForEach(BBSInboxTab.allCases, id: \.self) { item in
                            BBSFilterChip(title: item.label, selected: tab == item) {
                                tab = item
                            }
                        }
                    }
                }

                HStack(spacing: BentoSpacing.small) {
                    Toggle("仅看未读", isOn: $unreadOnly)
                        .bentoType(.caption)
                    Spacer()
                    if unread.total > 0 {
                        Button("全部已读") {
                            Task { await markAllRead() }
                        }
                        .bentoType(.caption)
                        .foregroundStyle(palette.accent.color)
                    }
                }

                TextField("搜索消息内容…", text: $searchText)
                    .textFieldStyle(.plain)
                    .submitLabel(.search)
                    .onSubmit {
                        submittedSearch = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
                        Task { await load(reset: true) }
                    }
                    .padding(.horizontal, BentoSpacing.gap)
                    .frame(minHeight: 40)
                    .background(palette.tile.color, in: RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: BentoRadius.control, style: .continuous)
                            .strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline)
                    )
            }
        } content: {
            if session.isSignedIn {
                if isLoading && items.isEmpty {
                    ForEach(0..<4, id: \.self) { _ in BentoSkeletonCard(lines: 2) }
                } else if let errorMessage, items.isEmpty {
                    BentoErrorState(message: errorMessage) { Task { await load(reset: true) } }
                } else if items.isEmpty {
                    BentoEmptyState(symbol: "tray", title: "暂时没有消息", message: unreadOnly ? "所有消息都已阅读。" : "有新的互动或通知时会在这里提醒你。")
                } else {
                    ForEach(items) { item in
                        inboxRow(item)
                            .onAppear {
                                if item.id == items.last?.id && hasMore && !isLoadingMore {
                                    Task { await load(reset: false) }
                                }
                            }
                    }
                    if isLoadingMore {
                        BentoPaginationFooter(.loading)
                    } else if !hasMore {
                        BentoPaginationFooter(.end("已显示全部消息"))
                    }
                }
            }
        }
        .navigationTitle("消息收件箱")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $detail) { item in
            NavigationStack {
                BentoPage(item.title.isEmpty ? "系统消息" : item.title) {
                    Text(item.content).textSelection(.enabled)
                    Text(IgngFormatters.relativeTime(item.createdAt)).bentoType(.meta)
                }
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) { Button("完成") { detail = nil } }
                }
            }
        }
        .task(id: "\(session.isSignedIn)_\(tab)_\(unreadOnly)") {
            guard session.isSignedIn else { return }
            await load(reset: true)
        }
    }

    @ViewBuilder
    private func inboxRow(_ item: BBSInboxItemDTO) -> some View {
        let card = BentoCard(soft: !item.isRead) {
            HStack(alignment: .top, spacing: BentoSpacing.small) {
                if !item.isRead {
                    Circle()
                        .fill(palette.accent.color)
                        .frame(width: 8, height: 8)
                        .padding(.top, 6)
                }
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(item.title.isEmpty ? "系统消息" : item.title)
                            .bentoType(.bodyMedium)
                            .lineLimit(1)
                        Spacer()
                        if let created = item.createdAt {
                            Text(IgngFormatters.relativeTime(created))
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                    }
                    if !item.content.isEmpty {
                        Text(item.content)
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                            .lineLimit(3)
                    }
                }
            }
        }

        if let postId = item.postId, !postId.isEmpty {
            NavigationLink {
                BBSPostDetailView(postId: postId, targetCommentID: item.commentId,
                                  openComments: item.kind == "reply" || item.kind == "mention")
            } label: {
                card
            }
            .buttonStyle(BentoCardButtonStyle())
            .simultaneousGesture(TapGesture().onEnded {
                if !item.isRead {
                    Task { await markRead(item) }
                }
            })
        } else {
            Button {
                detail = item
                if !item.isRead { Task { await markRead(item) } }
            } label: { card }.buttonStyle(BentoCardButtonStyle())
        }
    }

    private func load(reset: Bool) async {
        guard session.isSignedIn else { return }
        if reset {
            isLoading = true
            errorMessage = nil
            page = 1
            isLoadingMore = false
            hasMore = false
            items = []
        } else {
            guard !isLoading && !isLoadingMore && hasMore else { return }
            isLoadingMore = true
        }
        let request = UUID()
        requestID = request
        defer {
            if requestID == request {
                isLoading = false
                isLoadingMore = false
            }
        }
        let query = submittedSearch
        do {
            let res = try await bbs.inbox.listInbox(
                tab: tab.rawValue,
                page: reset ? 1 : page + 1,
                pageSize: 25,
                query: query.isEmpty ? nil : query,
                unreadOnly: unreadOnly
            )
            guard request == requestID, !Task.isCancelled else { return }
            if reset {
                items = res.data
            } else {
                let ids = Set(items.map(\.id))
                items.append(contentsOf: res.data.filter { !ids.contains($0.id) })
            }
            unread = res.unread
            bbs.setUnreadCount(res.unread.total)
            page = res.pagination.page
            hasMore = res.pagination.hasMore
        } catch {
            guard request == requestID, !Task.isCancelled else { return }
            let message = BBSErrorMapper.friendlyMessage(for: error)
            if reset && items.isEmpty { errorMessage = message } else { bbs.showToast(message, kind: .warning) }
        }
    }

    private func markRead(_ item: BBSInboxItemDTO) async {
        guard marking.insert(item.id).inserted else { return }
        defer { marking.remove(item.id) }
        do {
            _ = try await bbs.inbox.markItemRead(item.id)
            if let idx = items.firstIndex(where: { $0.id == item.id }), !items[idx].isRead {
                if unreadOnly { items.remove(at: idx) } else { items[idx].isRead = true }
                unread.total = max(0, unread.total - 1)
                bbs.setUnreadCount(unread.total)
            }
        } catch {
            bbs.showError(error)
        }
    }

    private func markAllRead() async {
        do {
            _ = try await bbs.inbox.markAllRead(scope: "all")
            for idx in items.indices { items[idx].isRead = true }
            bbs.showToast("已全部标记为已读", kind: .success)
            await load(reset: true)
        } catch {
            bbs.showError(error)
        }
    }
}
#endif
