import SwiftUI

/// Lightweight, domain-agnostic Markdown AST supporting headings, paragraphs, lists, quotes,
/// fenced code blocks, thematic breaks, and images (usable across community posts, wiki, essays).
public enum MarkdownBlock: Equatable, Sendable {
    case heading(level: Int, text: String)
    case paragraph(String)
    case quote(String)
    case codeBlock(language: String?, code: String)
    case bulletList([String])
    case orderedList([String])
    case image(alt: String, url: String)
    case divider
}

public enum MarkdownParser {
    public static func parse(_ source: String) -> [MarkdownBlock] {
        let lines = source.replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
            .components(separatedBy: "\n")
        var blocks: [MarkdownBlock] = []
        var index = 0

        while index < lines.count {
            let line = lines[index]
            let trimmed = line.trimmingCharacters(in: .whitespaces)

            if trimmed.isEmpty {
                index += 1
                continue
            }

            // Fenced code block
            if trimmed.hasPrefix("```") {
                let lang = String(trimmed.dropFirst(3)).trimmingCharacters(in: .whitespaces)
                var codeLines: [String] = []
                index += 1
                while index < lines.count && !lines[index].trimmingCharacters(in: .whitespaces).hasPrefix("```") {
                    codeLines.append(lines[index])
                    index += 1
                }
                index += 1
                blocks.append(.codeBlock(language: lang.isEmpty ? nil : lang, code: codeLines.joined(separator: "\n")))
                continue
            }

            // Divider
            if trimmed == "---" || trimmed == "***" || trimmed == "___" {
                blocks.append(.divider)
                index += 1
                continue
            }

            // ATX Heading
            if trimmed.hasPrefix("#") {
                let level = trimmed.prefix { $0 == "#" }.count
                if level >= 1 && level <= 6 {
                    let rest = trimmed.dropFirst(level)
                    if rest.first == " " || rest.isEmpty {
                        blocks.append(.heading(level: level, text: rest.trimmingCharacters(in: .whitespaces)))
                        index += 1
                        continue
                    }
                }
            }

            // Standalone image ![alt](url)
            if let image = parseImageLine(trimmed) {
                blocks.append(.image(alt: image.alt, url: image.url))
                index += 1
                continue
            }

            // Blockquote
            if trimmed.hasPrefix(">") {
                var quoteLines: [String] = []
                while index < lines.count {
                    let q = lines[index].trimmingCharacters(in: .whitespaces)
                    guard q.hasPrefix(">") else { break }
                    let stripped = q.dropFirst().drop { $0 == " " }
                    quoteLines.append(String(stripped))
                    index += 1
                }
                blocks.append(.quote(quoteLines.joined(separator: "\n")))
                continue
            }

            // Bullet list
            if isBulletItem(trimmed) {
                var items: [String] = []
                while index < lines.count {
                    let t = lines[index].trimmingCharacters(in: .whitespaces)
                    guard isBulletItem(t) else { break }
                    items.append(String(t.dropFirst(2)).trimmingCharacters(in: .whitespaces))
                    index += 1
                }
                blocks.append(.bulletList(items))
                continue
            }

            // Ordered list
            if let firstText = parseOrderedItem(trimmed) {
                var items: [String] = [firstText]
                index += 1
                while index < lines.count {
                    let t = lines[index].trimmingCharacters(in: .whitespaces)
                    guard let nextText = parseOrderedItem(t) else { break }
                    items.append(nextText)
                    index += 1
                }
                blocks.append(.orderedList(items))
                continue
            }

            // Paragraph
            var paraLines: [String] = []
            while index < lines.count {
                let raw = lines[index]
                let t = raw.trimmingCharacters(in: .whitespaces)
                if t.isEmpty || t.hasPrefix("```") || t.hasPrefix("#") || t.hasPrefix(">")
                    || isBulletItem(t) || parseOrderedItem(t) != nil || parseImageLine(t) != nil
                    || t == "---" || t == "***" || t == "___" {
                    break
                }
                paraLines.append(t)
                index += 1
            }
            if !paraLines.isEmpty {
                blocks.append(.paragraph(paraLines.joined(separator: "\n")))
            } else {
                index += 1
            }
        }
        return blocks
    }

    private static func isBulletItem(_ line: String) -> Bool {
        line.hasPrefix("- ") || line.hasPrefix("* ") || line.hasPrefix("+ ")
    }

    private static func parseOrderedItem(_ line: String) -> String? {
        guard let dotIndex = line.firstIndex(of: ".") else { return nil }
        let prefix = line[..<dotIndex]
        guard !prefix.isEmpty, prefix.allSatisfy(\.isNumber) else { return nil }
        let afterDot = line.index(after: dotIndex)
        guard afterDot < line.endIndex, line[afterDot] == " " else { return nil }
        return String(line[line.index(after: afterDot)...]).trimmingCharacters(in: .whitespaces)
    }

    private static func parseImageLine(_ line: String) -> (alt: String, url: String)? {
        guard line.hasPrefix("!["),
              let mid = line.range(of: "]("),
              line.hasSuffix(")") else {
            return nil
        }
        let altStart = line.index(line.startIndex, offsetBy: 2)
        let alt = String(line[altStart..<mid.lowerBound])
        let url = String(line[mid.upperBound..<line.index(before: line.endIndex)])
        guard !url.isEmpty else { return nil }
        return (alt, url)
    }
}

/// Renders parsed Markdown blocks using Bento typography and palette tokens.
public struct BentoMarkdownView: View {
    @Environment(\.bentoPalette) private var palette
    private let blocks: [MarkdownBlock]
    private let endpoints: IgngEndpoints

    public init(_ markdown: String, endpoints: IgngEndpoints = .production) {
        self.blocks = MarkdownParser.parse(markdown)
        self.endpoints = endpoints
    }

    public init(blocks: [MarkdownBlock], endpoints: IgngEndpoints = .production) {
        self.blocks = blocks
        self.endpoints = endpoints
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: BentoSpacing.gap) {
            ForEach(Array(blocks.enumerated()), id: \.offset) { _, block in
                switch block {
                case .heading(let level, let text):
                    Text(inlineText(text))
                        .bentoType(level <= 1 ? .pageTitle : (level == 2 ? .subpageTitle : .sectionTitle))
                        .accessibilityAddTraits(.isHeader)
                        .padding(.top, level <= 2 ? BentoSpacing.small : BentoSpacing.tight)
                case .paragraph(let text):
                    Text(inlineText(text))
                        .bentoType(.body)
                        .fixedSize(horizontal: false, vertical: true)
                case .quote(let text):
                    HStack(alignment: .top, spacing: BentoSpacing.gap) {
                        RoundedRectangle(cornerRadius: 2, style: .continuous)
                            .fill(palette.quoteBar.color)
                            .frame(width: 3)
                        Text(inlineText(text))
                            .bentoType(.body)
                            .foregroundStyle(palette.textSecondary.color)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(.vertical, BentoSpacing.tight)
                case .codeBlock(let language, let code):
                    VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                        if let language {
                            Text(language.uppercased())
                                .bentoType(.badge)
                                .foregroundStyle(palette.textMuted.color)
                        }
                        ScrollView(.horizontal, showsIndicators: false) {
                            Text(code)
                                .bentoType(.mono)
                                .textSelection(.enabled)
                        }
                    }
                    .padding(BentoSpacing.gap)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(palette.codeBackground.color, in: RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous)
                            .strokeBorder(palette.line.color, lineWidth: BentoStroke.hairline)
                    )
                case .bulletList(let items):
                    VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                        ForEach(Array(items.enumerated()), id: \.offset) { _, item in
                            HStack(alignment: .firstTextBaseline, spacing: BentoSpacing.small) {
                                Text("•").foregroundStyle(palette.accent.color)
                                Text(inlineText(item)).bentoType(.body)
                            }
                        }
                    }
                case .orderedList(let items):
                    VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                        ForEach(Array(items.enumerated()), id: \.offset) { idx, item in
                            HStack(alignment: .firstTextBaseline, spacing: BentoSpacing.small) {
                                Text("\(idx + 1).")
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.accent.color)
                                Text(inlineText(item)).bentoType(.body)
                            }
                        }
                    }
                case .image(let alt, let urlString):
                    if let url = endpoints.resolveMediaURL(urlString) {
                        BentoAsyncImage(url: url, contentMode: .fit)
                            .frame(maxWidth: .infinity)
                            .clipShape(RoundedRectangle(cornerRadius: BentoRadius.inner, style: .continuous))
                            .accessibilityLabel(alt.isEmpty ? "图片" : alt)
                    }
                case .divider:
                    BentoDivider()
                        .padding(.vertical, BentoSpacing.tight)
                }
            }
        }
    }

    private func inlineText(_ raw: String) -> AttributedString {
        (try? AttributedString(markdown: raw, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace)))
            ?? AttributedString(raw)
    }
}
