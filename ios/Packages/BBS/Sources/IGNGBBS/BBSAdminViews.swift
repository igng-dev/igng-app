#if os(iOS)
import IGNGCore
import SwiftUI

struct BBSAdminConsoleView: View {
    @Environment(BBSService.self) private var bbs
    @Environment(\.bentoPalette) private var palette

    @State private var tab = "reviews"
    @State private var reviews: [BBSAdminReviewItemDTO] = []
    @State private var reports: [BBSAdminReviewItemDTO] = []
    @State private var riskEntries: [BBSAdminRiskEntryDTO] = []
    @State private var isLoading = false
    @State private var errorMessage: String?

    var body: some View {
        BentoListPage("社区管理台", onRefresh: { await load() }) {
            if !bbs.isAdmin {
                BentoErrorState(message: "当前账号没有 BBS 管理权限。") {
                    Task { await bbs.loadBootstrap(force: true) }
                }
            } else {
                HStack(spacing: BentoSpacing.small) {
                    BBSFilterChip(title: "待审内容", selected: tab == "reviews") { tab = "reviews" }
                    BBSFilterChip(title: "举报队列", selected: tab == "reports") { tab = "reports" }
                    BBSFilterChip(title: "风险名单", selected: tab == "risk") { tab = "risk" }
                }
            }
        } content: {
            if bbs.isAdmin {
                if isLoading {
                    ForEach(0..<3, id: \.self) { _ in BentoSkeletonCard(lines: 2) }
                } else if let errorMessage {
                    BentoErrorState(message: errorMessage) { Task { await load() } }
                } else {
                    switch tab {
                    case "reviews":
                        if reviews.isEmpty {
                            BentoEmptyState(symbol: "checkmark.circle", title: "暂无待审内容", message: "所有审核已处理完毕。")
                        } else {
                            ForEach(reviews) { item in
                                BentoCard {
                                    Text(item.titleSnapshot ?? item.targetId).bentoType(.cardTitle)
                                    if let snapshot = item.contentSnapshot, !snapshot.isEmpty {
                                        Text(snapshot).bentoType(.caption).foregroundStyle(palette.textSecondary.color).lineLimit(3)
                                    }
                                    HStack(spacing: BentoSpacing.small) {
                                        Button("通过") { Task { await decideReview(item.id, decision: "approve") } }
                                            .buttonStyle(BentoButtonStyle(compact: true))
                                        Button("驳回") { Task { await decideReview(item.id, decision: "reject") } }
                                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                                    }
                                }
                            }
                        }
                    case "reports":
                        if reports.isEmpty {
                            BentoEmptyState(symbol: "flag.slash", title: "暂无举报", message: "目前没有待处理举报。")
                        } else {
                            ForEach(reports) { item in
                                BentoCard {
                                    Text(item.titleSnapshot ?? item.targetId).bentoType(.cardTitle)
                                    if let reason = item.reason, !reason.isEmpty {
                                        Text(reason).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                                    }
                                    HStack(spacing: BentoSpacing.small) {
                                        Button("驳回举报") { Task { await decideReport(item.id, action: "dismiss") } }
                                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                                        Button("确认违规") { Task { await decideReport(item.id, action: "violation") } }
                                            .buttonStyle(BentoButtonStyle(compact: true))
                                    }
                                }
                            }
                        }
                    default:
                        if riskEntries.isEmpty {
                            BentoEmptyState(symbol: "shield", title: "暂无风险记录", message: "当前没有受限账号。")
                        } else {
                            ForEach(riskEntries) { entry in
                                BentoCard {
                                    HStack {
                                        Text(entry.user.displayName).bentoType(.cardTitle)
                                        Spacer()
                                        BBSBadge(text: entry.scope, tone: .warning)
                                    }
                                    if let reason = entry.reason, !reason.isEmpty {
                                        Text(reason).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        .navigationTitle("管理台")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: "\(bbs.isAdmin)_\(tab)") {
            if bbs.isAdmin { await load() }
        }
    }

    private func load() async {
        isLoading = true
        errorMessage = nil
        defer { isLoading = false }
        do {
            switch tab {
            case "reviews": reviews = try await bbs.admin.listReviews().data
            case "reports": reports = try await bbs.admin.listReports().data
            default: riskEntries = try await bbs.admin.listRisk().data
            }
        } catch {
            errorMessage = BBSErrorMapper.friendlyMessage(for: error)
        }
    }

    private func decideReview(_ id: String, decision: String) async {
        do {
            _ = try await bbs.admin.decideReview(id, decision: decision)
            reviews.removeAll { $0.id == id }
            bbs.showToast("已处理审核", kind: .success)
        } catch { bbs.showError(error) }
    }

    private func decideReport(_ id: String, action: String) async {
        do {
            _ = try await bbs.admin.decideReport(id, action: action)
            reports.removeAll { $0.id == id }
            bbs.showToast("已处理举报", kind: .success)
        } catch { bbs.showError(error) }
    }
}
#endif
