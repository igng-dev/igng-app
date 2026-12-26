#if os(iOS)
import IGNGCore
import SwiftUI

// MARK: - Player Center Root ("我的" Tab)

public struct McPlayerCenterRootView: View {
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var accounts: [McBoundAccountDTO] = []
    @State private var openTicketsCount = 0

    public init(services: McServices) {
        self.services = services
    }

    public var body: some View {
        BentoAccountPreferencesPage {
            if let active = session.activeAccount {
                McRouteLink(route: .playerPassport(igngID: Int(active.userID))) {
                    BentoCard {
                        HStack {
                            VStack(alignment: .leading, spacing: BentoSpacing.tight) {
                                Text("我的玩家名片").bentoType(.cardTitle)
                                Text("查看对外展示的绑定角色、统计与勋章")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                            Spacer(minLength: 0)
                            if let role = services.bootstrapStore.adminRole {
                                McBadge(role.label, tone: .accent)
                            }
                            Image(systemName: "chevron.right").foregroundStyle(palette.textMuted.color)
                        }
                    }
                }

                if session.isSignedIn {
                    BentoCard {
                        HStack {
                            Text("角色与服务").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                            Spacer()
                            NavigationLink(value: McRoute.createTicket(initialServerID: nil)) {
                                Text("+ 创建工单").bentoType(.badge).foregroundStyle(palette.accent.color)
                            }
                            .buttonStyle(.plain)
                        }
                        playerNavRow("我的工单", symbol: "ticket", badge: openTicketsCount > 0 ? "\(openTicketsCount) 进行中" : nil, route: .tickets)
                        BentoDivider()
                        playerNavRow("我的角色", symbol: "person.badge.shield.checkmark", value: accounts.isEmpty ? nil : "\(accounts.count) 个", route: .characters)
                        BentoDivider()
                        playerNavRow("跨服仓库", symbol: "shippingbox", route: .vault)
                        BentoDivider()
                        playerNavRow("登录与活动", symbol: "clock.arrow.circlepath", route: .loginActivity)
                    }

                    BentoCard {
                        Text("世界与建造").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                        playerNavRow("我的领地", symbol: "map", route: .lands(initialServerID: nil))
                        BentoDivider()
                        playerNavRow("传送点", symbol: "location", route: .teleports(initialServerID: nil))
                        BentoDivider()
                        playerNavRow("我的假人", symbol: "cpu", route: .fakePlayers(initialServerID: nil))
                        BentoDivider()
                        playerNavRow("原版统计", symbol: "chart.bar.xaxis", route: .vanillaStats(initialServerID: nil))
                    }

                    BentoCard {
                        Text("荣誉与权限").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                        playerNavRow("我的勋章", symbol: "medal", route: .medals)
                        BentoDivider()
                        playerNavRow("Perfect 资格", symbol: "rosette", route: .personalPerfect)
                        BentoDivider()
                        playerNavRow("权限与身份", symbol: "key", route: .permissions)
                    }

                    BentoCard {
                        Text("安全与管理").bentoType(.sectionLabel).foregroundStyle(palette.textSecondary.color)
                        if services.bootstrapStore.isMcAdmin {
                            playerNavRow("管理控制台", symbol: "shield.lefthalf.filled", badge: services.bootstrapStore.adminRole?.label, route: .adminConsole)
                            BentoDivider()
                        }
                        playerNavRow("登录设备管理", symbol: "iphone.and.arrow.forward", route: .loginDevices)
                    }
                }
            }
        }
        .task(id: session.activeAccount?.userID) {
            await loadSummary()
        }
    }

    private func playerNavRow(
        _ title: String,
        symbol: String,
        value: String? = nil,
        badge: String? = nil,
        route: McRoute
    ) -> some View {
        NavigationLink(value: route) {
            HStack(spacing: BentoSpacing.gap) {
                Image(systemName: symbol)
                    .foregroundStyle(palette.accent.color)
                    .frame(width: 24)
                Text(title).bentoType(.bodyMedium)
                Spacer(minLength: 0)
                if let badge {
                    McBadge(badge, tone: .accent)
                } else if let value {
                    Text(value).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                }
                Image(systemName: "chevron.right").font(.caption).foregroundStyle(palette.textMuted.color)
            }
            .frame(minHeight: 40)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func loadSummary() async {
        guard session.isSignedIn else {
            accounts = []
            openTicketsCount = 0
            return
        }
        async let accs = try? services.player.fetchBoundAccounts()
        async let tks = try? services.ticket.fetchList(relation: "all", includeClosed: false, page: 1)
        accounts = (await accs) ?? []
        if let list = await tks {
            openTicketsCount = max(list.pagination.total, list.data.count)
        }
    }
}

// MARK: - Bound Characters & Step-Up Encrypted Game Password Reset

public struct McCharactersView: View {
    @Environment(\.bentoPalette) private var palette
    @Environment(\.openURL) private var openURL
    let services: McServices

    @State private var accounts: [McBoundAccountDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var toastMessage: String?

    @State private var detailTarget: McBoundAccountDTO?
    @State private var detailData: McCharacterDetailsResponse?
    @State private var detailLoading = false

    @State private var resetTarget: McBoundAccountDTO?
    @State private var oldPassword = ""
    @State private var newPassword = ""
    @State private var resetting = false
    @State private var resetError: String?

    @State private var unbindTarget: McBoundAccountDTO?

    public var body: some View {
        McSubpageScaffold(
            title: "我的角色",
            subtitle: "管理绑定的 Minecraft 角色、游戏密码与公开性",
            onRefresh: { await load(force: true) },
            trailing: {
                if let url = services.endpoints.dashCharactersURL {
                    Button("绑定新角色") { openURL(url) }
                        .bentoType(.badge)
                        .foregroundStyle(palette.accent.color)
                }
            }
        ) {
            if let toastMessage {
                BentoCard(soft: true) {
                    Text(toastMessage).bentoType(.caption).foregroundStyle(palette.success.color)
                }
            }
            if loading && accounts.isEmpty {
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, accounts.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load(force: true) } }
            } else if accounts.isEmpty {
                BentoEmptyState(
                    symbol: "person.crop.circle.badge.plus",
                    title: "还没有绑定 Minecraft 角色",
                    message: "前往网页端完成人机验证并验证游戏密码即可绑定。",
                    actionTitle: "前往网页端绑定",
                    action: {
                        if let url = services.endpoints.dashCharactersURL { openURL(url) }
                    }
                )
            } else {
                ForEach(accounts) { acc in
                    BentoCard {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(acc.username).bentoType(.sectionTitle)
                                if let boundAt = acc.boundAt {
                                    Text("绑定于 \(IgngFormatters.shortDateTime(boundAt))")
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.textSecondary.color)
                                }
                            }
                            Spacer(minLength: 0)
                            Toggle(acc.isPublic ? "公开" : "私密", isOn: Binding(
                                get: { acc.isPublic },
                                set: { next in
                                    Task {
                                        do {
                                            let res = try await services.player.toggleAccountPublic(mcUsername: acc.username, isPublic: next)
                                            toastMessage = res.message ?? "已更新公开状态"
                                            await load(force: true)
                                        } catch {
                                            toastMessage = McErrorMapper.message(for: error)
                                        }
                                    }
                                }
                            ))
                            .labelsHidden()
                        }

                        HStack(spacing: BentoSpacing.small) {
                            McBadge(acc.verified ? "已核验 UUID" : "待核验", tone: acc.verified ? .success : .warning)
                            if acc.isBanned == true { McBadge("封禁中", tone: .danger) }
                            if acc.isMuted == true { McBadge("禁言中", tone: .warning) }
                        }

                        BentoDivider()
                        HStack(spacing: BentoSpacing.small) {
                            Button("登录与处罚") {
                                detailTarget = acc
                                Task {
                                    detailLoading = true
                                    detailData = try? await services.player.fetchAccountDetails(username: acc.username)
                                    detailLoading = false
                                }
                            }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))

                            Button("修改游戏密码") {
                                resetTarget = acc
                                oldPassword = ""
                                newPassword = ""
                                resetError = nil
                            }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))

                            Button("解绑") {
                                unbindTarget = acc
                            }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        }
                    }
                }
            }
        }
        .task { await load(force: false) }
        .sheet(item: $detailTarget) { acc in
            characterDetailSheet(acc)
        }
        .sheet(item: $resetTarget) { acc in
            passwordResetSheet(acc)
        }
        .confirmationDialog(
            "确定要解绑 \(unbindTarget?.username ?? "") 吗？",
            isPresented: Binding(get: { unbindTarget != nil }, set: { if !$0 { unbindTarget = nil } }),
            titleVisibility: .visible
        ) {
            Button("确认解绑", role: .destructive) {
                guard let target = unbindTarget else { return }
                Task {
                    do {
                        try await services.player.unbindAccount(mcUsername: target.username)
                        toastMessage = "已解绑 \(target.username)"
                        await load(force: true)
                    } catch {
                        toastMessage = McErrorMapper.message(for: error)
                    }
                    unbindTarget = nil
                }
            }
            Button("取消", role: .cancel) { unbindTarget = nil }
        }
    }

    private func characterDetailSheet(_ acc: McBoundAccountDTO) -> some View {
        NavigationStack {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: BentoSpacing.gap) {
                    if detailLoading {
                        BentoLoadingView("加载角色详情…")
                    } else if let info = detailData {
                        BentoCard {
                            if let uuid = info.account?.uuid {
                                Text("UUID：\(uuid)").bentoType(.mono).foregroundStyle(palette.textSecondary.color)
                            }
                            if info.loginHistoryAvailable {
                                Text(info.account?.lastLoginAt.map { "最近进服：\(IgngFormatters.fullDateTime($0))" } ?? "暂无进服记录")
                                    .bentoType(.body)
                            } else {
                                Text("未完成游戏内 /igng verify 核验或当前暂未启用登录历史。")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                        }
                        ForEach(info.penalties.data) { p in
                            BentoCard {
                                HStack {
                                    Text("\(p.type == "mute" ? "禁言" : "封禁") · \(p.reason ?? "无理由")").bentoType(.bodyMedium)
                                    Spacer()
                                    if p.isActive { McBadge("生效中", tone: .danger) }
                                }
                                Text("操作人：\(p.adminName ?? "控制台") · \(IgngFormatters.shortDateTime(p.startedAt))")
                                    .bentoType(.meta)
                                    .foregroundStyle(palette.textMuted.color)
                            }
                        }
                    }
                }
                .padding(BentoSpacing.inset)
            }
            .background(palette.canvas.color.ignoresSafeArea())
            .navigationTitle(acc.username)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("关闭") { detailTarget = nil }
                }
            }
        }
    }

    private func passwordResetSheet(_ acc: McBoundAccountDTO) -> some View {
        NavigationStack {
            Form {
                Section("角色：\(acc.username)") {
                    SecureField("当前游戏密码", text: $oldPassword)
                    SecureField("新游戏密码（至少 6 位）", text: $newPassword)
                }
                if let resetError {
                    Section {
                        Text(resetError).foregroundStyle(palette.danger.color)
                    }
                }
                Section {
                    Button(resetting ? "加密提交中…" : "提交修改（端到端加密）") {
                        Task {
                            guard !oldPassword.isEmpty, newPassword.count >= 6 else {
                                resetError = "请输入原密码以及至少 6 位的新密码"
                                return
                            }
                            resetting = true
                            resetError = nil
                            do {
                                let res = try await services.player.resetGamePassword(
                                    mcUsername: acc.username,
                                    currentCredential: oldPassword,
                                    nextCredential: newPassword
                                )
                                toastMessage = res.message ?? "游戏密码修改成功"
                                resetTarget = nil
                            } catch {
                                resetError = McErrorMapper.message(for: error)
                            }
                            resetting = false
                        }
                    }
                    .disabled(resetting)
                }
            }
            .navigationTitle("修改游戏密码")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) {
                    Button("取消") { resetTarget = nil }
                }
            }
        }
    }

    private func load(force: Bool) async {
        loading = accounts.isEmpty
        errorMessage = nil
        do {
            accounts = try await services.player.fetchBoundAccounts(force: force)
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

// MARK: - Vault, Lands, Teleports, Fake Players, Stats, Medals, Perfect, Permissions, Activity, Devices

public struct McVaultView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var overview: McVaultOverviewResponse?
    @State private var selectedVaultID: String?
    @State private var items: [McVaultItemGroupDTO] = []
    @State private var operations: [McVaultOperationDTO] = []
    @State private var searchQuery = ""
    @State private var tabMode = "items"
    @State private var traceEvents: McVaultTraceResponse?
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(
            title: "跨服仓库",
            subtitle: "OneWayVault 跨周目暂存物资",
            onRefresh: { await load() },
            header: {
                VStack(spacing: BentoSpacing.small) {
                    Picker("视图", selection: $tabMode) {
                        Text("仓库物品").tag("items")
                        Text("存取流水").tag("ops")
                    }
                    .pickerStyle(.segmented)

                    if tabMode == "items" {
                        McSearchField($searchQuery, placeholder: "搜索物品名称或材料 ID…") {
                            Task { await loadVaultContent() }
                        }
                    }
                }
                .padding(.horizontal, BentoSpacing.inset)
                .padding(.bottom, BentoSpacing.small)
            }
        ) {
            if loading && overview == nil {
                BentoSkeletonCard(lines: 3)
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, overview == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let overview {
                if !overview.available || overview.vaults.isEmpty {
                    BentoEmptyState(symbol: "shippingbox", title: "暂无跨服仓库数据", message: "当您在游戏内向跨服仓库存入物资后，可在此查看明细与审计流水。")
                } else {
                    BentoCard {
                        Text("共有 \(overview.totals.vaultCount) 个仓库 · \(overview.totals.materialCount) 种材料 · 共 \(McFormatters.number64(overview.totals.itemAmount)) 件")
                            .bentoType(.bodyMedium)
                    }

                    if tabMode == "items" {
                        if items.isEmpty {
                            BentoEmptyState(symbol: "tray", title: "没有匹配的物品")
                        } else {
                            ForEach(items) { item in
                                BentoCard {
                                    HStack {
                                        VStack(alignment: .leading, spacing: 2) {
                                            Text(item.title).bentoType(.cardTitle)
                                            Text(item.material).bentoType(.meta).foregroundStyle(palette.textMuted.color)
                                        }
                                        Spacer()
                                        Text("×\(item.totalAmount)").bentoType(.metricMedium).foregroundStyle(palette.accent.color)
                                    }
                                    if !item.enchantmentLabels.isEmpty {
                                        Text(item.enchantmentLabels.joined(separator: " · "))
                                            .bentoType(.caption)
                                            .foregroundStyle(palette.textSecondary.color)
                                    }
                                }
                            }
                        }
                    } else {
                        ForEach(operations) { op in
                            Button {
                                Task {
                                    traceEvents = try? await services.player.fetchVaultTrace(operationID: op.operationID)
                                }
                            } label: {
                                BentoCard {
                                    HStack {
                                        Text("\(op.kind) · \(op.material ?? "多物品")").bentoType(.bodyMedium)
                                        Spacer()
                                        McBadge(op.state, tone: op.state == "completed" ? .success : .neutral)
                                    }
                                    if let created = op.createdAt {
                                        Text("\(op.sourceServer ?? "") · \(IgngFormatters.shortDateTime(created))")
                                            .bentoType(.meta)
                                            .foregroundStyle(palette.textMuted.color)
                                    }
                                }
                            }
                            .buttonStyle(BentoCardButtonStyle())
                        }
                    }
                }
            }
        }
        .task { await load() }
        .onChange(of: tabMode) { _, _ in
            Task { await loadVaultContent() }
        }
        .sheet(item: Binding(
            get: { traceEvents.map { VaultTraceBox(trace: $0) } },
            set: { if $0 == nil { traceEvents = nil } }
        )) { box in
            NavigationStack {
                List(box.trace.events) { ev in
                    VStack(alignment: .leading, spacing: 4) {
                        Text("\(ev.eventType ?? "") · \(ev.toState ?? "")").bentoType(.bodyMedium)
                        if let detail = ev.detail { Text(detail).bentoType(.caption) }
                        if let ts = ev.createdAt { Text(IgngFormatters.shortDateTime(ts)).bentoType(.meta) }
                    }
                }
                .navigationTitle("流水追踪")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("关闭") { traceEvents = nil } } }
            }
        }
    }

    private func load() async {
        loading = overview == nil
        errorMessage = nil
        do {
            let ov = try await services.player.fetchVaultOverview()
            overview = ov
            if selectedVaultID == nil { selectedVaultID = ov.vaults.first?.vaultID }
            await loadVaultContent()
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }

    private func loadVaultContent() async {
        guard let vid = selectedVaultID else { return }
        if tabMode == "items" {
            items = (try? await services.player.fetchVaultItems(vaultID: vid, query: searchQuery).data) ?? []
        } else {
            operations = (try? await services.player.fetchVaultHistory(vaultID: vid).data) ?? []
        }
    }
}

private struct VaultTraceBox: Identifiable {
    let trace: McVaultTraceResponse
    var id: String { trace.operationID }
}

public struct McLandsView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices
    let initialServerID: Int?

    @State private var lands: [McPlayerLandDTO] = []
    @State private var query = ""
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var editingLand: McPlayerLandDTO?
    @State private var editPublic = false
    @State private var editDesc = ""

    public var body: some View {
        McSubpageScaffold(
            title: "我的领地",
            onRefresh: { await load() },
            header: {
                McSearchField($query, placeholder: "搜索领地名称…") { Task { await load() } }
                    .padding(.horizontal, BentoSpacing.inset)
                    .padding(.bottom, BentoSpacing.small)
            }
        ) {
            if loading && lands.isEmpty {
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, lands.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if lands.isEmpty {
                BentoEmptyState(symbol: "map", title: "暂无领地记录")
            } else {
                ForEach(lands) { land in
                    BentoCard {
                        HStack {
                            Text(land.landName ?? "未命名领地").bentoType(.cardTitle)
                            Spacer()
                            McBadge(land.isPublic ? "已公开" : "私密", tone: land.isPublic ? .success : .neutral)
                        }
                        Text("\(land.serverName ?? "服务器") · \(land.world ?? "")")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                        if let coords = McFormatters.coordinates(x: land.x, y: land.y, z: land.z) {
                            Text("坐标：\(coords)").bentoType(.mono).foregroundStyle(palette.textMuted.color)
                        }
                        if !land.description.isEmpty {
                            Text(land.description).bentoType(.body)
                        }
                        if land.canEdit {
                            Button("编辑公开性与简介") {
                                editingLand = land
                                editPublic = land.isPublic
                                editDesc = land.description
                            }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        }
                    }
                }
            }
        }
        .task { await load() }
        .sheet(item: $editingLand) { land in
            NavigationStack {
                Form {
                    Toggle("在大厅公开展示", isOn: $editPublic)
                    Section("领地简介") {
                        TextEditor(text: $editDesc).frame(minHeight: 100)
                    }
                }
                .navigationTitle(land.landName ?? "编辑领地")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { Button("取消") { editingLand = nil } }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("保存") {
                            Task {
                                _ = try? await services.player.updateLand(landID: land.id, isPublic: editPublic, description: editDesc)
                                editingLand = nil
                                await load()
                            }
                        }
                    }
                }
            }
        }
    }

    private func load() async {
        loading = lands.isEmpty
        errorMessage = nil
        do {
            lands = try await services.player.fetchLands(serverID: initialServerID, keyword: query).data
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McTeleportsView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices
    let initialServerID: Int?

    @State private var items: [McPlayerTeleportDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: "传送点", onRefresh: { await load() }) {
            if loading && items.isEmpty {
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, items.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if items.isEmpty {
                BentoEmptyState(symbol: "location", title: "暂无传送点")
            } else {
                ForEach(items) { tp in
                    BentoCard {
                        HStack {
                            Text(tp.pointName ?? "Home").bentoType(.cardTitle)
                            Spacer()
                            McBadge(tp.serverName ?? "服务器", tone: .accent)
                        }
                        if let coords = McFormatters.coordinates(x: tp.x, y: tp.y, z: tp.z) {
                            Text("\(tp.world ?? "world") · \(coords)").bentoType(.mono).foregroundStyle(palette.textSecondary.color)
                        }
                    }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        loading = items.isEmpty
        errorMessage = nil
        do {
            items = try await services.player.fetchTeleports(serverID: initialServerID)
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McFakePlayersView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices
    let initialServerID: Int?

    @State private var items: [McPlayerFakePlayerDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: "我的假人", onRefresh: { await load() }) {
            if loading && items.isEmpty {
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, items.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if items.isEmpty {
                BentoEmptyState(symbol: "cpu", title: "暂无在线假人")
            } else {
                ForEach(items) { item in
                    BentoCard {
                        HStack {
                            Text(item.fakeName ?? "假人").bentoType(.cardTitle)
                            Spacer()
                            McBadge(item.serverName ?? "服务器", tone: .success)
                        }
                        if let coords = McFormatters.coordinates(x: item.x, y: item.y, z: item.z) {
                            Text("\(item.world ?? "world") · \(coords)").bentoType(.mono).foregroundStyle(palette.textSecondary.color)
                        }
                    }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        loading = items.isEmpty
        errorMessage = nil
        do {
            items = try await services.player.fetchFakePlayers(serverID: initialServerID)
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McVanillaStatsView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices
    let initialServerID: Int?

    @State private var stats: McVanillaStatsResponse?
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: "原版统计", onRefresh: { await load() }) {
            if loading && stats == nil {
                BentoSkeletonCard(lines: 4)
            } else if let errorMessage, stats == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let stats {
                BentoCard {
                    Text("统计概览").bentoType(.sectionTitle)
                    let ov = stats.overview
                    Text("总时长：\(ov.playTimeFormatted.isEmpty ? McFormatters.playTime(seconds: ov.playTimeSeconds) : ov.playTimeFormatted)")
                        .bentoType(.bodyMedium)
                    Text("挖掘 \(McFormatters.number64(ov.blocksMined)) · 合成 \(McFormatters.number64(ov.itemsCrafted)) · 击杀 \(McFormatters.number64(ov.mobKills)) · 死亡 \(ov.deaths)")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                }

                ForEach(stats.servers) { srv in
                    BentoCard {
                        HStack {
                            Text(srv.serverName).bentoType(.cardTitle)
                            Spacer()
                            Text(srv.playTimeFormatted.isEmpty ? McFormatters.playTime(seconds: srv.playTimeSeconds) : srv.playTimeFormatted)
                                .bentoType(.mono)
                        }
                        Text("挖掘 \(McFormatters.number64(srv.blocksMined)) · 击杀 \(McFormatters.number64(srv.mobKills)) · 死亡 \(srv.deaths)")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                    }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        loading = stats == nil
        errorMessage = nil
        do {
            stats = try await services.player.fetchVanillaStats(serverID: initialServerID)
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McMedalsView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var profile: McMedalProfileDTO?
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var renameTarget: McCustomMedalSlotDTO?
    @State private var customName = ""

    public var body: some View {
        McSubpageScaffold(title: "我的勋章", onRefresh: { await load() }) {
            if loading && profile == nil {
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, profile == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let profile {
                BentoCard {
                    Text("已获得 \(profile.summary.medalCount) 枚勋章")
                        .bentoType(.sectionTitle)
                    Text("全局 \(profile.summary.globalCount) · 分服 \(profile.summary.serverMedalCount)")
                        .bentoType(.caption)
                        .foregroundStyle(palette.textSecondary.color)
                }

                ForEach(profile.customMedals) { slot in
                    BentoCard {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("自定义称号 · \(slot.ownerName)").bentoType(.cardTitle)
                                Text(slot.customName ?? "未设置").bentoType(.body).foregroundStyle(palette.accent.color)
                            }
                            Spacer()
                            Button("改名") {
                                renameTarget = slot
                                customName = slot.customName ?? ""
                            }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                        }
                    }
                }

                ForEach(profile.medals) { m in
                    BentoCard {
                        HStack {
                            Text(m.name).bentoType(.cardTitle)
                            Spacer()
                            McBadge(m.serverName ?? "全服", tone: .accent)
                        }
                        if let desc = m.description {
                            Text(desc).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                        }
                    }
                }
            }
        }
        .task { await load() }
        .sheet(item: $renameTarget) { slot in
            NavigationStack {
                Form {
                    TextField("输入自定义称号", text: $customName)
                }
                .navigationTitle("修改自定义称号")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { Button("取消") { renameTarget = nil } }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("保存") {
                            Task {
                                _ = try? await services.player.renameCustomMedal(mcUsername: slot.ownerName, customName: customName)
                                renameTarget = nil
                                await load()
                            }
                        }
                    }
                }
            }
        }
    }

    private func load() async {
        loading = profile == nil
        errorMessage = nil
        do {
            profile = try await services.player.fetchMedals()
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McPersonalPerfectView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var data: McPersonalPerfectResponse?
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: "Perfect 资格", onRefresh: { await load() }) {
            if loading && data == nil {
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, data == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let data {
                BentoCard {
                    HStack {
                        Text(data.hasPerfect ? "已持有 Perfect 资格" : "尚未持有 Perfect 资格")
                            .bentoType(.sectionTitle)
                        Spacer()
                        McBadge(data.hasPerfect ? "已激活" : "未持有", tone: data.hasPerfect ? .success : .neutral)
                    }
                    ForEach(data.holders) { holder in
                        Text("\(holder.username) · \(holder.qualificationLabel ?? (holder.isHolder ? "持有者" : "未持有"))")
                            .bentoType(.caption)
                            .foregroundStyle(palette.textSecondary.color)
                    }
                }

                ForEach(data.benefits) { b in
                    BentoCard {
                        Text(b.title).bentoType(.cardTitle)
                        Text(b.summary).bentoType(.caption).foregroundStyle(palette.textSecondary.color)
                    }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        loading = data == nil
        errorMessage = nil
        do {
            data = try await services.player.fetchPersonalPerfect()
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McPermissionsView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var perms: McPlayerPermissionsResponse?
    @State private var insights: McPermissionInsightsResponse?
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: "权限与身份", onRefresh: { await load() }) {
            if loading && perms == nil {
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, perms == nil {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if let perms {
                BentoCard {
                    Text("共 \(perms.summary.groupCount) 个权限组 · \(perms.summary.permissionNodeCount) 个权限节点")
                        .bentoType(.bodyMedium)
                }
                ForEach(perms.accounts) { acc in
                    BentoCard {
                        HStack {
                            Text(acc.username).bentoType(.cardTitle)
                            Spacer()
                            McBadge(acc.primaryGroup ?? "default", tone: .accent)
                        }
                        if !acc.groups.isEmpty {
                            Text("权限组：\(acc.groups.map { $0.displayName ?? $0.name }.joined(separator: "、"))")
                                .bentoType(.caption)
                                .foregroundStyle(palette.textSecondary.color)
                        }
                    }
                }
                if let insights {
                    ForEach(insights.accounts) { acc in
                        if !acc.expiring.isEmpty {
                            BentoCard {
                                Text("\(acc.username) 即将过期权限").bentoType(.cardTitle)
                                ForEach(acc.expiring) { exp in
                                    Text("• \(exp.displayName ?? exp.label) · \(exp.contextLabel)")
                                        .bentoType(.caption)
                                        .foregroundStyle(palette.warning.color)
                                }
                            }
                        }
                    }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        loading = perms == nil
        errorMessage = nil
        do {
            async let p = services.player.fetchPermissions()
            async let i = services.player.fetchPermissionInsights()
            perms = try await p
            insights = try? await i
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McLoginActivityView: View {
    @Environment(\.bentoPalette) private var palette
    let services: McServices

    @State private var records: [McLoginRecordDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?

    public var body: some View {
        McSubpageScaffold(title: "登录与活动", subtitle: "Minecraft 角色入服记录", onRefresh: { await load() }) {
            if loading && records.isEmpty {
                BentoSkeletonCard(lines: 3)
            } else if let errorMessage, records.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if records.isEmpty {
                BentoEmptyState(symbol: "clock", title: "暂无登录记录", message: "核验游戏角色后的进服记录会展示在这里。")
            } else {
                ForEach(records) { rec in
                    BentoCard {
                        HStack {
                            Text("\(rec.username) · \(rec.serverName ?? "服务器")").bentoType(.cardTitle)
                            Spacer()
                            McBadge(rec.isSuccess ? "成功" : "失败", tone: rec.isSuccess ? .success : .danger)
                        }
                        if let recordedAt = rec.recordedAt {
                            Text(IgngFormatters.fullDateTime(recordedAt))
                                .bentoType(.meta)
                                .foregroundStyle(palette.textMuted.color)
                        }
                    }
                }
            }
        }
        .task { await load() }
    }

    private func load() async {
        loading = records.isEmpty
        errorMessage = nil
        do {
            records = try await services.player.fetchLoginRecords().data
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}

public struct McLoginDevicesView: View {
    @Environment(IgngSessionManager.self) private var session
    @Environment(\.bentoPalette) private var palette

    @State private var devices: [CoreDeviceSessionDTO] = []
    @State private var loading = true
    @State private var errorMessage: String?
    @State private var renameTarget: CoreDeviceSessionDTO?
    @State private var newDeviceName = ""
    @State private var changingID: String?
    @State private var success: String?
    @State private var requestID = UUID()

    public var body: some View {
        McSubpageScaffold(title: "登录设备管理", onRefresh: { await load() }) {
            if let success { Text(success).bentoType(.caption) }
            if let errorMessage, !devices.isEmpty {
                BentoErrorBanner(message: errorMessage, onDismiss: { self.errorMessage = nil })
            }
            if loading && devices.isEmpty {
                BentoSkeletonCard(lines: 2)
            } else if let errorMessage, devices.isEmpty {
                BentoErrorState(message: errorMessage) { Task { await load() } }
            } else if devices.isEmpty {
                BentoEmptyState(symbol: "iphone", title: "暂无在线设备记录")
            } else {
                ForEach(devices) { dev in
                    BentoCard {
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(dev.deviceName.isEmpty ? "未知设备" : dev.deviceName).bentoType(.cardTitle)
                                Text(dev.lastActiveAt.map { "最近活跃：\(IgngFormatters.relativeTime($0))" } ?? "")
                                    .bentoType(.caption)
                                    .foregroundStyle(palette.textSecondary.color)
                            }
                            Spacer()
                            if changingID == dev.id { ProgressView() }
                            if dev.isCurrent { McBadge("当前设备", tone: .success) }
                        }
                        HStack(spacing: BentoSpacing.small) {
                            Button("重命名") {
                                errorMessage = nil
                                renameTarget = dev
                                newDeviceName = dev.deviceName
                            }
                            .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            if !dev.isCurrent {
                                Button("下线") {
                                    Task {
                                        await mutate(device: dev, name: nil)
                                    }
                                }
                                .buttonStyle(BentoSecondaryButtonStyle(compact: true))
                            }
                        }
                    }
                    .disabled(changingID != nil)
                }
            }
        }
        .task { await load() }
        .sheet(item: $renameTarget) { dev in
            NavigationStack {
                Form {
                    if let errorMessage { Text(errorMessage).foregroundStyle(.red) }
                    TextField("设备名称", text: $newDeviceName).disabled(changingID != nil)
                }
                .navigationTitle("重命名设备")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { Button("取消") { renameTarget = nil } }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("保存") {
                            Task {
                                await mutate(device: dev, name: newDeviceName)
                            }
                        }
                        .disabled(changingID != nil)
                    }
                }
            }
        }
    }

    private func mutate(device: CoreDeviceSessionDTO, name: String?) async {
        guard changingID == nil else { return }
        changingID = device.id
        defer { changingID = nil }
        success = nil
        errorMessage = nil
        do {
            if let name {
                let renamed = try await session.accountRepository.renameDevice(deviceID: device.id, newName: name)
                devices = devices.map { $0.id == device.id ? renamed : $0 }
                renameTarget = nil
                success = "已重命名设备"
            } else {
                try await session.accountRepository.revokeDevice(deviceID: device.id)
                devices.removeAll { $0.id == device.id }
                success = "设备已下线"
            }
            await load()
        } catch {
            errorMessage = McErrorMapper.message(for: error)
        }
    }

    private func load() async {
        let request = UUID()
        requestID = request
        loading = devices.isEmpty
        errorMessage = nil
        do {
            let refreshed = try await session.accountRepository.listDevices().data
            guard request == requestID else { return }
            devices = refreshed
        } catch {
            guard request == requestID else { return }
            errorMessage = McErrorMapper.message(for: error)
        }
        loading = false
    }
}
#endif
