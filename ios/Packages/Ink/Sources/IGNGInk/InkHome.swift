import IGNGCore
import SwiftUI

public struct InkHome: View {
    public init() {}

    public var body: some View {
        BentoTabs([.init("书架", "books.vertical"), .init("小说", "book"), .init("漫画", "rectangle.stack")]) { tab in
            BentoPage(["书架", "小说", "漫画"][tab]) {
                if tab == 2 {
                    BentoCard {
                        Label("暂无漫画", systemImage: "rectangle.stack").bentoType(.cardTitle)
                        Text("书架中还没有收藏的漫画。")
                    }
                } else {
                    BentoCard {
                        HStack(spacing: BentoSpacing.inset) {
                            ZStack {
                                LinearGradient(colors: [.indigo, .teal], startPoint: .topLeading, endPoint: .bottomTrailing)
                                Image(systemName: "mountain.2.fill").font(.largeTitle).foregroundStyle(.white)
                            }
                            .frame(width: 84, height: 116)
                            .clipShape(RoundedRectangle(cornerRadius: BentoRadius.badge))
                            VStack(alignment: .leading, spacing: BentoSpacing.small) {
                                Text("山海之间").bentoType(.heroTitle)
                                Text("短篇小说 · 本地试读").bentoType(.caption)
                                Text("共 2 章").bentoType(.meta)
                            }
                        }
                        NavigationLink("开始阅读") { Reader(start: 0) }
                            .buttonStyle(BentoButtonStyle())
                    }
                    BentoLink("第二章 · 潮汐", "从海边继续", symbol: "bookmark") { Reader(start: 2) }
                }
            }
        }
    }
}

private struct Reader: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.bentoMotion) private var motion
    let start: Int

    var body: some View {
        ChapterPages(start: start, paper: palette.reader(.warmPaper), reduced: motion == .reduced)
            .id([palette.isDark, motion == .reduced])
            .navigationTitle("山海之间")
            .navigationBarTitleDisplayMode(.inline)
    }
}

private struct ChapterPages: UIViewControllerRepresentable {
    let start: Int
    let paper: BentoPalette
    let reduced: Bool

    func makeCoordinator() -> Coordinator { Coordinator(paper: paper) }

    func makeUIViewController(context: Context) -> UIPageViewController {
        let pages = UIPageViewController(transitionStyle: reduced ? .scroll : .pageCurl,
                                         navigationOrientation: .horizontal)
        pages.dataSource = context.coordinator
        pages.setViewControllers([context.coordinator.pages[start]], direction: .forward, animated: false)
        return pages
    }

    func updateUIViewController(_ controller: UIPageViewController, context: Context) {}

    @MainActor
    final class Coordinator: NSObject, UIPageViewControllerDataSource {
        let pages: [UIViewController]

        init(paper: BentoPalette) {
            let text = [
                "穿过最后一片杉林时，雾正沿着山道缓慢地落下来。远处传来一声汽笛，像是从很久以前寄来的一封信。",
                "山风翻过手里的地图。沿着那条褪色的细线向东，山的另一边，就是海。",
                "清晨，海水退到了礁石以外。小镇还没醒，只有第一班渡船载着两盏暖黄的灯靠岸。",
                "她把地图折回原样，在空白处画下一道波纹。下一次出发，就从这里开始。"
            ]
            pages = text.enumerated().map { index, paragraph in
                UIHostingController(rootView:
                    ScrollView {
                        VStack(alignment: .leading, spacing: BentoSpacing.section) {
                            Text(index < 2 ? "第一章 · 山路" : "第二章 · 潮汐").bentoType(.pageTitle)
                            Text(paragraph).font(.system(.title3, design: .serif)).lineSpacing(10)
                            Text("\(index + 1) / \(text.count)").bentoType(.meta).foregroundStyle(paper.textSecondary.color)
                        }.padding(32).frame(maxWidth: 640)
                    }
                    .frame(maxWidth: .infinity)
                    .foregroundStyle(paper.textPrimary.color)
                    .background(paper.canvas.color.ignoresSafeArea())
                )
            }
        }

        func pageViewController(_ pageViewController: UIPageViewController,
                                viewControllerBefore viewController: UIViewController) -> UIViewController? {
            guard let index = pages.firstIndex(of: viewController), index > 0 else { return nil }
            return pages[index - 1]
        }

        func pageViewController(_ pageViewController: UIPageViewController,
                                viewControllerAfter viewController: UIViewController) -> UIViewController? {
            guard let index = pages.firstIndex(of: viewController), index + 1 < pages.count else { return nil }
            return pages[index + 1]
        }
    }
}
