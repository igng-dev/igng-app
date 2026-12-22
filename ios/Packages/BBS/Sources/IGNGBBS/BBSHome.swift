import IGNGCore
import SwiftUI

public struct BBSHome: View {
    public init() {}

    public var body: some View {
        BentoTabs([.init("首页", "house"), .init("专栏", "newspaper"), .init("创作", "square.and.pencil")]) { tab in
            switch tab {
            case 0:
                BentoPage("IGNG BBS") {
                    Text("社区精选 · 示例").bentoType(.sectionLabel)
                    BentoLink("城市漫步计划", "摄影交流 · 6 条回复", symbol: "camera") {
                        Post()
                    }
                    BentoLink("周末读书会", "生活分享 · 3 条回复", symbol: "books.vertical") {
                        BentoPage("周末读书会") {
                            BentoCard { Text("这周读到了哪本好书？欢迎分享最喜欢的段落。") }
                        }
                    }
                }
            case 1:
                BentoPage("专栏") {
                    BentoLink("光影手记", "城市漫步计划", symbol: "photo.on.rectangle") { Post() }
                }
            default:
                BentoPage("创作") {
                    BentoLink("写帖子", "本地试写 · 离开编辑器后清空", symbol: "pencil") { Editor() }
                }
            }
        }
    }
}

private struct Post: View {
    var body: some View {
        BentoPage("城市漫步计划") {
            BentoCard {
                Text("摄影交流").bentoType(.sectionLabel)
                Text("从老街出发，沿河走到日落。带上相机，用三张照片记录这段路上的光线变化。")
                BentoDivider()
                Text("精选回复").bentoType(.sectionLabel)
                Text("桥边的倒影很适合拍傍晚的蓝调。")
            }
        }
    }
}
