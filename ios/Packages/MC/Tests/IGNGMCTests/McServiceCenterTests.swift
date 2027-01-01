import Foundation
import IGNGCore
import Testing
@testable import IGNGMC

@Test func mcTicketActorAllowsHiddenIdentity() throws {
    let actor = try JSONDecoder().decode(McTicketActorDTO.self, from: Data(#"{"id":null,"display_name":"匿名"}"#.utf8))
    #expect(actor.id == nil)
    #expect(actor.displayName == "匿名")
}

@Test func mcParallelRolesAndExplicitDenials() throws {
    let viewer = McBootstrapViewerDTO(authenticated: true, adminRole: "DISCIPLINE",
        adminRoles: ["DISCIPLINE", "TECHADMIN"], capabilities: [
            "canAccessDiscipline": true, "canManageDiscipline": true, "canAccessHealth": false
        ], isMcAdmin: true, isElevatedAdmin: true)
    #expect(viewer.resolvedAdminRole == .discipline)
    #expect(viewer.roleNames == "裁决管理 · 技术管理员")
    #expect(viewer.allows(.handleCases))
    #expect(!viewer.allows(.approve))
    #expect(!viewer.allows(.ops))
    #expect(!viewer.allows(.health))
    let legacy = McBootstrapViewerDTO(authenticated: true, adminRole: "CHAT")
    #expect(legacy.resolvedAdminRole == .chat)
    #expect(legacy.allows(.tickets))
    #expect(!legacy.allows(.discipline))
    #expect(!legacy.allows(.ops))
    #expect(!McBootstrapViewerDTO(authenticated: false, adminRole: "SUPERADMIN").allows(.tickets))
}

@Test func mcTicketQueriesDoNotMixRelationsWithAdmin() throws {
    let query = McTicketQuery(scope: .management, relation: "participated", type: "report", server: "srv_3",
                              player: "Test", creatorID: "usr_1")
    #expect(query.scope.path == "/mc/admin/tickets")
    let params = query.params(page: 4).compactMapValues { $0 }
    #expect(params["include_closed"] == "true")
    #expect(params["relation"] == nil)
    #expect(params["page"] == "4")
    #expect(params["server_id"] == "srv_3")
    #expect(params["creator_id"] == "usr_1")
    let pending = McTicketQuery(scope: .management, status: "pending").params(page: 1)
    #expect(pending["pending_reply"] == "true")
    #expect(pending["ticket_status"] == "open")
    let eligible = McTicketQuery(scope: .eligible).params(page: 1)
    #expect(eligible["relation"] == "eligible")
    #expect(McTicketQuery(scope: .hall).scope.path == "/mc/hall/tickets")
}

@Test func mcTicketPagingReportsTotalsAndDeduplicatesReorderedRows() throws {
    var pages = McTicketPages()
    for page in 1...5 {
        let ids = (0..<25).map { (page - 1) * 24 + $0 + 1 }
        let json = try JSONSerialization.data(withJSONObject: [
            "data": ids.map { ["id": "tk_\($0)"] },
            "pagination": ["page": page, "total": 121, "page_size": 25, "total_pages": 5]
        ])
        pages.append(try JSONDecoder().decode(McTicketListResponse.self, from: json))
        #expect(pages.page == page)
        #expect(pages.hasMore == (page < 5))
    }
    #expect(pages.total == 121)
    #expect(pages.rows.map(\.id) == Array(1...121))
}

@Test func mcPolicyRequiresNestedAudiencesAndTargets() throws {
    var policy = McTicketAccessPolicy.owner
    #expect(policy.error(hasTargets: false) == nil)
    policy.manage = .staff(["mc.chat.admin"])
    #expect(policy.error(hasTargets: true) != nil)
    policy.participate = .staff(["mc.chat.admin", "mc.tech.admin"])
    policy.view = .staff()
    #expect(policy.error(hasTargets: true) == nil)
    policy.participate.targetGroupEnabled = true
    #expect(policy.error(hasTargets: true) != nil)
    policy.view.targetGroupEnabled = true
    #expect(policy.error(hasTargets: false) != nil)
    #expect(policy.error(hasTargets: true) == nil)
    let bytes = try JSONEncoder().encode(policy)
    #expect(try JSONDecoder().decode(McTicketAccessPolicy.self, from: bytes) == policy)
}

@Test func mcVerdictBindsConfirmationToPreviewAndOwner() throws {
    let plan = try JSONDecoder().decode(McDiscipline.Preview.self, from: Data(
        #"{"groups":[],"plan_version":"test-version","waiting_approval":true}"#.utf8))
    #expect(plan.confirmation(.init(), mayApprove: false) == nil)
    let approval = try #require(plan.confirmation(.init(), mayApprove: true))
    #expect(!approval.dry_run)
    #expect(approval.approve_version == "test-version")
    #expect(approval.plan_version == approval.approve_version)
    let blocked = try JSONDecoder().decode(McDiscipline.Preview.self, from: Data(
        #"{"groups":[],"plan_version":"second","blockers":["review"]}"#.utf8))
    #expect(blocked.confirmation(.init(), mayApprove: true) == nil)
}
