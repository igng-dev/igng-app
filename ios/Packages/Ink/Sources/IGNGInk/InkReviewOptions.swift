import Foundation
import IGNGCore

struct InkImageOptions: Codable, Equatable, Sendable {
    var privateOnly = false
    var limited = false

    var fields: [String: String] {
        ["visibility": privateOnly ? "PRIVATE" : "PUBLIC", "authorLimited": limited ? "1" : "0"]
    }
}

enum InkLabelChoice: String, CaseIterable, Sendable {
    case keep = "沿用原标记"
    case limited = "限制查看"
    case remove = "撤销自标"

    var field: InkJSONValue? {
        switch self {
        case .keep: nil
        case .limited: .bool(true)
        case .remove: .bool(false)
        }
    }
}

struct InkSubmissionOptions {
    var limited: Bool
    var batch: InkLabelChoice = .keep
    var nodes: [String: InkLabelChoice] = [:]
    var essays: [String: InkLabelChoice] = [:]

    func fields(selected: Set<String>, notes: Set<Int>) -> InkJSONObject {
        var result: InkJSONObject = ["authorLimited": .bool(limited)]
        result["selectedAuthorLimited"] = batch.field
        let nodeMap = nodes.filter { selected.contains($0.key) }.compactMapValues(\.field)
        let essayMap = essays.filter { notes.contains(Int($0.key) ?? -1) }.compactMapValues(\.field)
        if !nodeMap.isEmpty { result["nodeAuthorLimited"] = .object(nodeMap) }
        if !essayMap.isEmpty { result["essayAuthorLimited"] = .object(essayMap) }
        return result
    }
}

extension Dictionary where Key == String, Value == InkJSONValue {
    func withIntent(_ source: InkJSONObject) -> InkJSONObject {
        guard let revision = source["intentRevision"] ?? source["stateSeq"] else { return self }
        return changing(["intentRevision": revision])
    }

    var releaseLabel: String {
        let publication = switch str("publicationState") {
        case "LIVE": "已发布"
        case "WAIT_RIGHTS": "需补充转载依据"
        case "WAIT_REVIEW": "等待审核结论"
        case "WAIT_STRUCTURE": str("reviewState") == "SKIPPED_PRIVATE" ? "仅自己可见" : "暂未对外发布，请检查作品资料和目录"
        case "PRIVATE": "仅自己可见"
        default: "已提交，请查看发布状态"
        }
        let review = switch str("reviewState") {
        case "SKIPPED_SELF": " · 自标免审"
        case "SKIPPED_PRIVATE": " · 私密免审"
        case "QUEUED", "RUNNING", "RETRY": " · 审核进行中"
        case "PASSED", "APPROVED": " · 已通过"
        default: ""
        }
        return publication + (str("effectiveRestriction") == "LIMITED" ? " · 限制查看" : "") + review
    }
}

#if os(iOS)
import SwiftUI

struct InkImageOptionsForm: View {
    @Binding var options: InkImageOptions
    var body: some View {
        Toggle("图片设为私密", isOn: $options.privateOnly)
        Toggle("图片限制查看", isOn: $options.limited)
        if options.privateOnly { Text("仅你可单独查看。分享作品后，获准阅读的人仍能看到封面和文内插图。").bentoType(.caption) }
        if options.limited { Text("新图将跳过内容审核，单独打开时你也会看到警告。").bentoType(.caption) }
    }
}

struct InkWorkRestriction: View {
    @Binding var limited: Bool
    var body: some View {
        Toggle("整部作品限制查看", isOn: $limited)
        Text(limited ? "作品资料与新增内容免内容审核，首次分享也适用。作者和读者打开时都要确认，不会扩大可见范围或跳过转载资格检查。"
             : "首次对外发布须先完成资料审核。撤销自标后，待补审内容仍会显示警告。").bentoType(.caption)
    }
}

struct InkItemLabelPicker: View {
    let name: String
    let batch: InkLabelChoice
    @Binding var choice: InkLabelChoice
    var body: some View {
        Picker(name, selection: $choice) {
            ForEach(InkLabelChoice.allCases.filter { batch == .keep || $0 != .keep }, id: \.self) {
                Text($0.rawValue).tag($0)
            }
        }
        .pickerStyle(.segmented)
    }
}

struct InkRightsEditor: View {
    @Binding var metadata: InkJSONObject
    let locked: Bool

    private func field(_ key: String, fallback: String = "") -> Binding<String> {
        Binding(get: { metadata.str(key).nilIfBlank ?? fallback }, set: { metadata[key] = .string($0) })
    }

    var body: some View {
        BentoCard {
            Text("创作与授权").bentoType(.cardTitle)
            Picker("作品来源", selection: field("creationOrigin", fallback: "ORIGINAL")) {
                Text("原创").tag("ORIGINAL")
                Text("转载").tag("REPRINT")
            }
            .pickerStyle(.segmented)
            .disabled(locked)
            if metadata.str("creationOrigin") == "REPRINT" {
                TextField("原作者", text: field("reprintOriginalAuthor"))
                Picker("转载依据", selection: field("reprintBasis")) {
                    Text("请选择").tag("")
                    Text("公版").tag("PUBLIC_DOMAIN")
                    Text("开放许可").tag("OPEN_LICENSE")
                    Text("授权转载").tag("AUTHORIZED")
                    Text("个人归档").tag("PERSONAL_ARCHIVE")
                }
                TextField("原作链接", text: field("reprintSourceUrl")).textInputAutocapitalization(.never)
                TextField("授权说明", text: field("reprintNote"), axis: .vertical)
                Text("公开转载仍需核实来源和依据。个人归档无法作为公开授权。").bentoType(.caption)
            }
        }
    }
}
#endif
