#if os(iOS)
import IGNGCore
import SwiftUI

struct BBSAvatar: View {
    let urlString: String?
    let size: CGFloat
    let endpoints: IgngEndpoints

    init(_ urlString: String?, size: CGFloat = 32, endpoints: IgngEndpoints = .production) {
        self.urlString = urlString
        self.size = size
        self.endpoints = endpoints
    }

    var body: some View {
        BentoAsyncImage(url: endpoints.resolveMediaURL(urlString), fallbackSymbol: "person.fill")
            .frame(width: size, height: size)
            .clipShape(Circle())
    }
}

struct BBSBadge: View {
    @Environment(\.bentoPalette) private var palette
    let text: String
    var tone: Tone = .accent

    enum Tone { case accent, muted, success, warning, danger }

    var body: some View {
        let (fg, bg): (Color, Color) = switch tone {
        case .accent: (palette.accent.color, palette.accentSoft.color)
        case .muted: (palette.textSecondary.color, palette.tileSoft.color)
        case .success: (palette.success.color, palette.successBg.color)
        case .warning: (palette.warning.color, palette.warningBg.color)
        case .danger: (palette.danger.color, palette.dangerBg.color)
        }
        Text(text)
            .bentoType(.badge)
            .foregroundStyle(fg)
            .padding(.horizontal, 8)
            .padding(.vertical, 3)
            .background(bg, in: Capsule())
    }
}

struct BBSFilterChip: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion
    let title: String
    let selected: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title)
                .bentoType(.caption)
                .fontWeight(selected ? .semibold : .regular)
                .foregroundStyle((selected ? palette.accent : palette.textSecondary).color)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .background(
                    (selected ? palette.accentSoft : palette.tile).color,
                    in: Capsule()
                )
                .overlay(
                    Capsule().strokeBorder(
                        (selected ? palette.accent : palette.line).color,
                        lineWidth: BentoStroke.hairline
                    )
                )
        }
        .buttonStyle(.plain)
        .animation(motion.microAnimation, value: selected)
    }
}

struct BBSStatCell: View {
    @Environment(\.bentoPalette) private var palette
    let label: String
    let value: String

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value)
                .bentoType(.subpageTitle)
                .foregroundStyle(palette.textPrimary.color)
            Text(label)
                .bentoType(.meta)
                .foregroundStyle(palette.textMuted.color)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

struct BBSPostCard: View {
    @Environment(\.bentoPalette) private var palette
    let post: BBSPostSummaryDTO
    let endpoints: IgngEndpoints
    var showStatusBadge: Bool = false
    var reasonBadge: String? = nil

    var body: some View {
        BentoCard {
            // Author & timestamp row
            HStack(spacing: BentoSpacing.small) {
                BBSAvatar(post.author?.avatarUrl, size: 24, endpoints: endpoints)
                Text(post.author?.displayName ?? "匿名用户")
                    .bentoType(.caption)
                    .fontWeight(.medium)
                    .foregroundStyle(palette.textPrimary.color)
                    .lineLimit(1)
                if let created = post.createdAt, !created.isEmpty {
                    Text("·").foregroundStyle(palette.textMuted.color)
                    Text(IgngFormatters.relativeTime(created))
                        .bentoType(.meta)
                        .foregroundStyle(palette.textMuted.color)
                }
                Spacer(minLength: 0)
                if post.isPinned {
                    BBSBadge(text: "置顶", tone: .accent)
                }
                if showStatusBadge {
                    BBSBadge(
                        text: BBSFormatters.postStatusLabel(post.status, lifecycle: post.lifecycle),
                        tone: post.status == 0 ? .success : (post.status == 3 ? .danger : .warning)
                    )
                }
            }

            if let reasonBadge, !reasonBadge.isEmpty {
                BBSBadge(text: reasonBadge, tone: .accent)
            }

            // Title & excerpt
            Text(post.title.isEmpty ? "无标题" : post.title)
                .bentoType(.cardTitle)
                .foregroundStyle(palette.textPrimary.color)
                .lineLimit(2)

            let snippet = (post.summary?.isEmpty == false ? post.summary : nil) ?? post.excerpt
            if !snippet.isEmpty {
                Text(snippet)
                    .bentoType(.caption)
                    .foregroundStyle(palette.textSecondary.color)
                    .lineLimit(2)
            }

            // Fixed aspect-ratio cover image prevents layout jump during scroll
            if let coverId = post.coverMediaId, !coverId.isEmpty {
                let url = endpoints.resolveMediaURL(endpoints.mediaContentURL(mediaID: coverId))
                BentoAsyncImage(url: url, contentMode: .fill)
                    .aspectRatio(16 / 9, contentMode: .fill)
                    .frame(maxWidth: .infinity)
                    .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
            }

            // Category / tags / series / metrics
            HStack(spacing: BentoSpacing.small) {
                if let category = post.category, !category.name.isEmpty {
                    BBSBadge(text: category.name, tone: .muted)
                }
                if let series = post.series, !series.name.isEmpty {
                    BBSBadge(text: series.name, tone: .accent)
                }
                Spacer(minLength: 0)
                metric(symbol: "eye", count: post.views)
                metric(symbol: "heart", count: post.likeCount)
                metric(symbol: "bubble.right", count: post.commentCount)
            }
        }
    }

    private func metric(symbol: String, count: Int) -> some View {
        HStack(spacing: 3) {
            Image(systemName: symbol).font(.caption2)
            Text(IgngFormatters.compactCount(count)).bentoType(.meta)
        }
        .foregroundStyle(palette.textMuted.color)
    }
}

struct BBSAuthRequiredCard: View {
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette
    let title: String
    let message: String

    var body: some View {
        BentoCard(soft: true) {
            VStack(spacing: BentoSpacing.small) {
                Image(systemName: "person.badge.key")
                    .font(.system(size: 28))
                    .foregroundStyle(palette.accent.color)
                Text(title).bentoType(.cardTitle)
                Text(message)
                    .bentoType(.caption)
                    .foregroundStyle(palette.textSecondary.color)
                    .multilineTextAlignment(.center)
                Button("登录 IGNG 账号") {
                    Task { await session.signIn() }
                }
                .buttonStyle(BentoButtonStyle(compact: true))
                .padding(.top, BentoSpacing.tight)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, BentoSpacing.gap)
        }
    }
}
#endif

#if os(iOS)
struct BBSRecommendationCard: View {
    @Environment(\.bentoPalette) private var palette
    let slot: BBSRecommendationSlotDTO
    let endpoints: IgngEndpoints

    private var typeLabel: String {
        switch slot.type {
        case "hot": "社区热议"
        case "trending": "本周升温"
        case "discussed": "讨论正热"
        case "updated": "刚刚更新"
        case "newcomer": "新作者首作"
        default: "最新发布"
        }
    }

    private var typeColor: Color {
        switch slot.type {
        case "hot": palette.accent.color
        case "trending": palette.success.color
        case "discussed": palette.warning.color
        default: palette.textSecondary.color
        }
    }

    var body: some View {
        BentoCard {
            HStack(spacing: 8) {
                Text(typeLabel).bentoType(.badge).foregroundStyle(typeColor).layoutPriority(1)
                Text(slot.reason).bentoType(.meta).foregroundStyle(palette.textMuted.color)
            }.lineLimit(1)
            Text(slot.post.title).bentoType(.cardTitle).lineLimit(2, reservesSpace: true)
                .foregroundStyle(palette.textPrimary.color)
            HStack(spacing: 6) {
                BBSAvatar(slot.post.author?.avatarUrl, size: 18, endpoints: endpoints)
                Text(slot.post.author?.displayName ?? "匿名用户")
                Spacer()
                if let category = slot.post.category { Text(category.name) }
            }
            .lineLimit(1).bentoType(.meta).foregroundStyle(palette.textMuted.color)
        }.frame(width: 256)
    }
}

struct BBSPostMetadata: View {
    @Environment(\.bentoPalette) private var palette
    let post: BBSPostSummaryDTO
    let endpoints: IgngEndpoints
    let showCategory: Bool

    var body: some View {
        HStack(spacing: 5) {
            if let author = post.author {
                NavigationLink { BBSUserProfileView(userIdOrUsername: author.id) } label: {
                    HStack(spacing: 5) {
                        BBSAvatar(author.avatarUrl, size: 18, endpoints: endpoints)
                        Text(author.displayName)
                    }
                }.buttonStyle(.plain)
            } else {
                Text("匿名用户")
            }
            if let date = post.createdAt { Text("· \(IgngFormatters.relativeTime(date))") }
            if showCategory, let category = post.category { Text("· \(category.name)") }
            if let tag = post.tags.first, !tag.isEmpty {
                NavigationLink("· #\(tag)") { BBSFilteredPostsView(title: "#\(tag)", categorySlug: nil, tag: tag) }
            } else if !showCategory, let series = post.series {
                Text("· \(series.name)")
            }
            Spacer(minLength: 0)
            HStack(spacing: 4) {
                Image(systemName: "hand.thumbsup")
                Text(IgngFormatters.compactCount(post.likeCount))
                Image(systemName: "bubble.right").padding(.leading, 6)
                Text(IgngFormatters.compactCount(post.commentCount))
            }.fixedSize()
        }
        .bentoType(.meta).foregroundStyle(palette.textMuted.color).lineLimit(1)
    }
}
#endif
