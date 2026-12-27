import Foundation

extension McServerFamilyDTO {
    var isArchiveFamily: Bool {
        kind.lowercased() == "archive" || ["archive", "mcservers"].contains(slug.lowercased())
    }

    var playableSeasons: [McServerSeasonDTO] {
        if !aliveSeasons.isEmpty { return aliveSeasons }
        guard let primarySeason, !["retired", "hibernating"].contains(primarySeason.state.lowercased()) else { return [] }
        return [primarySeason]
    }
}

// Matches Android’s CompanionModels.kt, including the six-server threshold.
enum McCompanionTarget: Identifiable, Equatable {
    case activeServer(family: McServerFamilyDTO, season: McServerSeasonDTO, siblings: [McServerSeasonDTO])
    case archiveHub(families: [McServerFamilyDTO])

    var id: String {
        switch self {
        case .activeServer(let family, let season, let siblings):
            siblings.isEmpty ? "\(family.slug):\(season.slug)" : family.slug
        case .archiveHub: "archive"
        }
    }

    var serverID: Int? {
        guard case .activeServer(_, let season, _) = self else { return nil }
        return season.serverID
    }

    var label: String {
        guard case .activeServer(let family, let season, let siblings) = self else { return "档案馆" }
        let name = family.name.isEmpty ? family.slug : family.name.trimmingCharacters(in: .whitespaces)
        let label = season.label.trimmingCharacters(in: .whitespaces)
        if !siblings.isEmpty || label.isEmpty || label.lowercased() == name.lowercased() ||
            (family.kind.lowercased() == "single" && family.aliveSeasons.count <= 1) {
            return name
        }
        var shortName = name
        if shortName.hasPrefix("IGNG") { shortName.removeFirst(4) }
        if shortName.hasSuffix("周目服") { shortName.removeLast(3) }
        if shortName.hasSuffix("服") { shortName.removeLast() }
        shortName = shortName.trimmingCharacters(in: .whitespaces)
        let shortLabel = label.hasPrefix("第") && label.count > 1 ? String(label.dropFirst()) : label
        return "\(shortName.isEmpty ? name : shortName) · \(shortLabel)"
    }

    var themeKey: ServerThemeKey {
        switch self {
        case .activeServer(let family, let season, _):
            ServerThemeKey.resolve(season.backgroundKey ?? family.themeKey ?? family.slug)
        case .archiveHub: .mcservers
        }
    }

    static func tabs(for families: [McServerFamilyDTO]) -> [Self] {
        guard !families.isEmpty else { return [] }
        let sorted = families.sorted { $0.sortOrder < $1.sortOrder }
        let playable = sorted.filter { !$0.isArchiveFamily }
        let grouped = playable.reduce(0) { $0 + $1.playableSeasons.count } > 6
        var targets: [Self] = []
        for family in playable {
            let alive = family.playableSeasons
            if grouped {
                guard let first = alive.first else { continue }
                let primary = alive.first { $0.slug == family.primarySeason?.slug } ?? first
                targets.append(.activeServer(family: family, season: primary, siblings: alive))
            } else {
                for season in alive {
                    targets.append(.activeServer(family: family, season: season, siblings: []))
                }
            }
        }
        return targets + [.archiveHub(families: sorted)]
    }

    static func resolve(_ tabs: [Self], selection: String?) -> Self? {
        guard let selection else { return tabs.first }
        // Existing iOS installs used "srv:<family>:<season>" and "archive_hub".
        let key = selection.hasPrefix("srv:") ? String(selection.dropFirst(4)) : selection
        if let exact = tabs.first(where: { $0.id == (key == "archive_hub" ? "archive" : key) }) { return exact }
        let family = key.prefix { $0 != ":" }
        return tabs.first { $0.id.prefix { $0 != ":" } == family } ?? tabs.first
    }
}
