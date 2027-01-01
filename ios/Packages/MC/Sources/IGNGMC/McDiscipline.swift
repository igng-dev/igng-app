import Foundation
import IGNGCore

public enum McDiscipline {
    static let player = "/mc/discipline"
    static let admin = "/mc/admin/discipline"

    static func label(_ status: String) -> String {
        switch status.lowercased() {
        case "draft": "取证中"
        case "evaluating": "评定中"
        case "pending_approval": "待服主审批"
        case "enforcing", "waiting": "等待游戏确认"
        case "enforced": "已裁决"
        case "appealing", "open", "ai_reviewed": "申诉中"
        case "modified", "reduced": "已减刑"
        case "expired": "已到期"
        case "voided": "已作废"
        case "overturned": "已撤销"
        case "pardoned": "已赦免"
        case "upheld": "维持原判"
        case "ban": "封禁"
        case "mute": "禁言"
        case "warn": "书面警告"
        case "none": "不予处罚"
        case "active": "生效中"
        case "confirmed", "synced": "游戏已确认"
        case "disabled": "执行已暂停"
        case "queued", "pending": "等待执行"
        case "not_required": "无需游戏执行"
        case "partial": "部分动作已确认"
        case "failed": "执行失败"
        case "drift": "游戏记录不符"
        case "needs_review": "待人工核验"
        case "retry": "等待恢复原动作"
        case "superseded": "已由新裁决取代"
        case "internal_note": "内部备注"
        case "internal_evidence": "内部证据"
        case "case_record": "公开说明"
        case "account_only": "仅账号"
        case "account_and_ip": "账号和 IP"
        case "account_perm_ip_timed": "账号永久，IP 限期"
        default: status
        }
    }

    struct Mine: Decodable, Sendable {
        struct Credit: Decodable, Sendable {
            let active_points, active_ban_count, active_mute_count: Int
            let next_point_decay_at: String?
        }
        let cases: [Record]
        let credit_summary: Credit
    }

    struct Access: Decodable, Sendable {
        let can_manage_discipline, can_manage_discipline_rules, can_approve_high_risk_verdict: Bool
        let is_owner: Bool
    }

    struct Queue: Decodable, Sendable {
        let access: Access?
        struct Counts: Decodable, Sendable {
            let todo_count, draft_count, pending_approval_count, sync_case_count, total_cases: Int
        }
        let summary: Counts
        let cases: [Record]
        let servers: [Server]
        let open_holds: [Hold]
        let page, page_size, total, total_pages: Int
    }

    public struct Hold: Decodable, Identifiable, Hashable, Sendable {
        let hold_code, target_name, status: String
        let server_id: Int?
        let reason_text: String?
        let verified: Bool?
        public var id: String { hold_code }
    }

    struct Server: Decodable, Identifiable, Sendable {
        let server_id: Int?
        let slug, name: String
        var id: String { slug }
    }

    struct Dossier: Decodable, Sendable {
        let record: Record
        let operator_id: Int?
        let access: Access?
        let recent_chatlogs: [Chat]?
        let chatlog_status: String?
        enum CodingKeys: String, CodingKey {
            case record = "case"
            case operator_id, recent_chatlogs, chatlog_status, access
        }
    }

    struct Chat: Decodable, Identifiable, Sendable {
        let id: Int
        let player_name, content: String
        let sent_at: String?
    }

    struct Record: Decodable, Identifiable, Sendable {
        let case_code, title, server_name, status: String
        let rulebook_version, source_ticket_id, enforced_by_user_id: Int?
        let creator_user_id: Int?
        let enforced_at: String?
        let sanctions: [Sanction]
        let groups: [Group]?
        let can_appeal: Bool?
        let appeal_choices: [Choice]?
        let messages: [Message]?
        let appeals: [Appeal]?
        let applicable_rules, cited_rules: [Rule]?
        let events: [Event]?
        let evaluations: [Evaluation]?
        let invalid_appeal_reasons: [String]?
        var id: String { case_code }
        var adminPath: String { "\(admin)/\(case_code)" }
        var isDraft: Bool { ["draft", "evaluating"].contains(status) }
    }

    struct Evaluation: Decodable, Identifiable, Sendable {
        let id: Int
        let status: String
        let degraded: Bool?
        let created_at: String?
    }

    struct Event: Decodable, Identifiable, Sendable {
        let id: Int
        let event_type: String
        let actor_name, reason, created_at: String?
    }

    struct Group: Decodable, Identifiable, Sendable {
        struct Suggestion: Decodable, Sendable {
            let base_punishment_type, base_duration_label, primary_rule_code: String?
        }
        let id: Int
        let name: String
        let subjects: [Subject]?
        let decisions: [Decision]?
        let ai_recommendation: Suggestion?
    }

    struct Subject: Decodable, Sendable, Identifiable {
        let id: Int
        let mc_username: String
        let prior_points, prior_ban_count, prior_mute_count: Int?
    }

    struct Decision: Decodable, Sendable {
        let mc_username, punishment_type: String
        let reason_text: String?
    }

    struct Sanction: Decodable, Identifiable, Sendable {
        struct Action: Decodable, Sendable {
            let action_type, status: String
            let queue_id, litebans_id, server_scope: String?
        }
        let id: Int
        let mc_username: String?
        let punishment_type, duration_label, lifecycle_status, sync_status: String
        let ends_at, starts_at, last_synced_at, appeal_status: String?
        let violation_points: Int?
        let points_waived, can_reconcile_execution, legacy_execution_review: Bool?
        var canSync: Bool {
            legacy_execution_review != true && (can_reconcile_execution == true || ["failed", "pending", "waiting"].contains(sync_status))
        }
        var adjustable: Bool { !["overturned", "pardoned"].contains(lifecycle_status) }
        let execution_actions: [Action]?

        func active(at date: Date = Date()) -> Bool {
            guard ["ban", "mute"].contains(punishment_type),
                  !["expired", "overturned", "pardoned"].contains(lifecycle_status) else { return false }
            return IgngFormatters.parseDate(ends_at).map { $0 > date } ?? true
        }
        var summary: String {
            [mc_username, label(punishment_type), duration_label, label(lifecycle_status)]
                .compactMap { $0 }.joined(separator: " · ")
        }
    }

    struct Message: Decodable, Sendable, Identifiable {
        struct File: Decodable, Sendable, Identifiable {
            let id, original_name, mime_type: String
            let transcript_text: String?
        }
        let id: Int
        let sender_label, sender_real_name, public_alias, content, created_at, visibility: String?
        let attachments: [File]
        let legacy_evidence_pending: Int?
    }

    struct Choice: Decodable, Sendable {
        let sanction_id, max_rounds, rounds_used: Int
        let can_appeal: Bool
    }

    struct Appeal: Decodable, Sendable, Identifiable {
        let id, round_no: Int
        let sanction_id, ai_evaluation_id: Int?
        let status, reason: String
        let resolution_note, created_at, resolved_at: String?
        var open: Bool { status == "open" || status == "ai_reviewed" }
    }

    struct Rule: Codable, Sendable {
        let code, rule_code: String?
        var title: String
        let category: String?
        let server_profiles: [String]?
        let punishment_type, severity: String?
        var points, decay_days: Int?
        let fixed_duration_seconds: Int?
        let proactive_allowed: Bool?
        var summary, true_criteria, false_criteria: String?
        let sort_order: Int?
        var enabled: Bool?
    }

    struct Rules: Decodable, Sendable {
        struct Config: Codable, Sendable {
            var max_appeal_rounds, admin_soft_cap_days: Int
            var require_approval_for_high_risk: Bool
        }
        struct Book: Decodable, Sendable {
            let config: Config
            let version: Int
            let title: String
            let summary: String?
            let rules: [Rule]
        }
        let rulebook: Book
        let access: Access?
    }

    struct Outcome: Decodable, Sendable {
        let ok: Bool
        let case_code: String?
        let pending_approval: Bool?
    }

    struct GroupInput: Encodable, Sendable {
        var name: String
        var players: [String]
    }

    struct Create: Encodable, Sendable {
        let title: String
        let server_id: Int
        let source_ticket_id: Int?
        let confirm_report_import: Bool
        let target_change_reason, source_hold_code: String?
        let archive_expired_hold: Bool
        let groups: [GroupInput]
        let initial_content: String
        let initial_attachments: [String]
        let trigger_evaluation: Bool
    }

    struct Verdict: Encodable, Sendable {
        struct Penalty: Encodable, Sendable {
            let group_id: Int
            var punishment_type = ""
            var duration_seconds = 0
            var apply_escalation = false
            var ip_enforcement_mode = "account_only"
            var rule_codes: [String] = []
            var reason_text = ""
            var override_reason = ""
        }
        struct Override: Encodable, Sendable {
            let subject_id: Int
            var punishment_type: String?
            var duration_seconds: Int?
            var override_reason: String?
        }
        var dry_run = true
        var groups: [Penalty] = []
        var subject_overrides: [Override] = []
        var public_verdict_summary = ""
        var plan_version, approve_version: String?
    }

    struct Preview: Decodable, Sendable {
        struct Plan: Decodable, Sendable {
            struct Person: Decodable, Sendable {
                let mc_username, punishment_type: String
                let server_scope, duration_label, ip_enforcement_mode, formula_label, subject_override_reason: String?
                let violation_points: Int?
            }
            let group_name, reason_text: String?
            let rule_codes: [String]?
            let subjects: [Person]
        }
        let groups: [Plan]
        let public_verdict_summary: String?
        let plan_version: String
        let waiting_approval, requires_approval: Bool?
        let warnings, blockers: [String]?

        func confirmation(_ draft: Verdict, mayApprove: Bool) -> Verdict? {
            guard !plan_version.isEmpty, blockers?.isEmpty != false,
                  waiting_approval != true || mayApprove else { return nil }
            var body = draft
            body.dry_run = false
            body.plan_version = plan_version
            body.approve_version = waiting_approval == true ? plan_version : nil
            return body
        }
    }
}

extension McPlayerRepository {
    func claim(code: String, username: String, password: String) async throws -> McDiscipline.Outcome {
        struct Body: Encodable {
            let case_code, mc_username: String
            let credential: SealedCredential
        }
        let challenge = try await accountRepository.fetchCryptoChallenge()
        let sealed = try CredentialEnvelopeSeal.seal(challenge: challenge, fields: ["mc_password": password])
        return try await http.post("\(McDiscipline.player)/claim", body: Body(
            case_code: code.mcTrimmed, mc_username: username.mcTrimmed, credential: sealed))
    }

    func cases(queue: String, profile: String = "", status: String = "", search: String = "", page: Int = 1) async throws -> McDiscipline.Queue {
        try await http.get(McDiscipline.admin, query: [
            "queue": queue, "rule_profile": profile, "status": status, "q": search, "page": String(page), "page_size": "25"
        ], requireAuth: true)
    }

    func myPunishments() async throws -> McDiscipline.Mine {
        try await http.get(McDiscipline.player, requireAuth: true)
    }
}
