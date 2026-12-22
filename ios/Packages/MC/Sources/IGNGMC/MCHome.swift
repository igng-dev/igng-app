import IGNGCore
import SwiftUI

public struct MCHome: View {
    public init() {}

    public var body: some View {
        BentoTabs([.init("游玩", "gamecontroller"), .init("聊天", "bubble.left.and.bubble.right"),
                   .init("百科", "book")]) { tab in
            switch tab {
            case 0:
                BentoPage("IGNG MC") {
                    Activity()
                    BentoLink("世界地图", "主世界 · 离线示例", symbol: "map") { WorldMap() }
                }
            case 1:
                BentoPage("聊天") {
                    BentoLink("社区大厅", "示例频道 · 只读", symbol: "bubble.left") {
                        BentoPage("社区大厅") {
                            BentoCard { Text("欢迎来到主世界！沿着河岸向东，就能找到车站。") }
                        }
                    }
                }
            default:
                BentoPage("百科") {
                    BentoLink("新手指南", "查看主世界地图", symbol: "signpost.right") { WorldMap() }
                }
            }
        }
    }
}

private struct Activity: View {
    @Environment(\.bentoPalette) private var palette
    @State private var selected = 11
    private let samples = [4, 7, 9, 8, 12, 16, 13, 19, 21, 17, 22, 24]

    var body: some View {
        BentoCard {
            Text("主世界 · 在线趋势示例").bentoType(.cardTitle)
            HStack(alignment: .firstTextBaseline) {
                Text("\(samples[selected]) 人").bentoType(.metricLarge)
                Text("\(selected + 8):00").bentoType(.meta).foregroundStyle(palette.textSecondary.color)
            }
            GeometryReader { proxy in
                let step = proxy.size.width / CGFloat(samples.count - 1)
                let height = proxy.size.height
                Canvas { context, _ in
                    var line = Path()
                    for (index, value) in samples.enumerated() {
                        let point = CGPoint(x: CGFloat(index) * step, y: height * (1 - CGFloat(value) / 28))
                        if index == 0 { line.move(to: point) } else { line.addLine(to: point) }
                        if index == selected {
                            context.fill(Path(ellipseIn: CGRect(x: point.x - 4, y: point.y - 4, width: 8, height: 8)),
                                         with: .color(palette.accent.color))
                        }
                    }
                    context.stroke(line, with: .color(palette.accent.color), lineWidth: 1.65)
                }
                .contentShape(Rectangle())
                .gesture(DragGesture(minimumDistance: 0).onChanged {
                    guard step > 0 else { return }
                    selected = min(samples.count - 1, max(0, Int(($0.location.x / step).rounded())))
                })
            }
            .frame(height: 110)
            .accessibilityElement()
            .accessibilityLabel("在线趋势")
            .accessibilityValue("\(selected + 8) 点，\(samples[selected]) 人")
            .accessibilityAdjustableAction { direction in
                selected = min(samples.count - 1, max(0, selected + (direction == .increment ? 1 : -1)))
            }
        }
    }
}

private struct WorldMap: View {
    @State private var zoom: CGFloat = 1
    @State private var offset = CGSize.zero
    @GestureState private var drag = CGSize.zero
    @GestureState private var scale: CGFloat = 1

    var body: some View {
        BentoPage("主世界") {
            BentoCard {
                Text("双指缩放，拖动探索").bentoType(.caption)
                Canvas { context, size in
                    let tile = size.width / 24 * min(6, max(1, zoom * scale))
                    context.translateBy(x: size.width / 2 + offset.width + drag.width,
                                        y: size.height / 2 + offset.height + drag.height)
                    for x in -18...18 {
                        let river = Int(4 * sin(Double(x) * 0.3))
                        for y in -18...18 {
                            let rect = CGRect(x: CGFloat(x) * tile, y: CGFloat(y) * tile, width: tile + 0.5, height: tile + 0.5)
                            let terrain = (x + y).isMultiple(of: 3) ? Color.mint : Color.green
                            let color = abs(y - river) < 2 ? Color.blue : terrain
                            context.fill(Path(rect), with: .color(color.opacity(0.7)))
                        }
                    }
                    context.draw(Text("◆ 出生点").bold().foregroundColor(.white), at: .zero)
                }
                .aspectRatio(1, contentMode: .fit)
                .clipped()
                .accessibilityLabel("离线地图示例")
                .gesture(DragGesture().updating($drag) { value, state, _ in state = value.translation }
                    .onEnded { value in
                        offset.width += value.translation.width
                        offset.height += value.translation.height
                    })
                .simultaneousGesture(MagnifyGesture().updating($scale) { value, state, _ in state = value.magnification }
                    .onEnded { zoom = min(6, max(1, zoom * $0.magnification)) })
                Button("回到出生点") {
                    zoom = 1
                    offset = .zero
                }.buttonStyle(BentoButtonStyle())
            }
        }
    }
}
