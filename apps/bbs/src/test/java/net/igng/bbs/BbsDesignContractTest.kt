package net.igng.bbs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Quiet Craft architecture & UI consistency guardrails for IGNG BBS.
 * Prevents regression back to MaterialTheme.typography splits, staggered list entrance delays,
 * clunky M3 search bars, or boxed-card feed bloat.
 */
class BbsDesignContractTest {

    private fun repoRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
        repeat(6) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile ?: return@repeat
        }
        error("Could not locate monorepo root containing settings.gradle.kts")
    }

    private fun bbsMainKotlinFiles(): List<File> {
        val root = repoRoot()
        val roots = buildList {
            add(File(root, "apps/bbs/src/main"))
            File(root, "features/bbs").listFiles()?.forEach { sub ->
                val mainDir = File(sub, "src/main")
                if (mainDir.isDirectory) add(mainDir)
            }
        }
        return roots.flatMap { dir ->
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        }
    }

    @Test
    fun allBbsScreensUseUnifiedIgngTypography() {
        val violations = bbsMainKotlinFiles().mapNotNull { file ->
            if (file.readText().contains("MaterialTheme.typography")) file.name else null
        }
        assertTrue("BBS screens must use IgngTheme.type instead of MaterialTheme.typography: $violations", violations.isEmpty())
    }

    @Test
    fun bbsScreensDoNotUseStaggeredListEntranceAnimations() {
        val forbidden = listOf("igngBentoEnter", "igngStaggeredReveal", "igngStaggeredEnter")
        val violations = bbsMainKotlinFiles().mapNotNull { file ->
            val src = file.readText()
            if (forbidden.any { src.contains(it) }) file.name else null
        }
        assertTrue("BBS data surfaces must not reintroduce staggered entrance animations: $violations", violations.isEmpty())
    }

    @Test
    fun bbsNavigationAndKeySurfacesConformToQuietCraft() {
        val root = repoRoot()

        val appRoot = File(root, "apps/bbs/src/main/java/net/igng/bbs/BbsAppRoot.kt").readText()
        assertTrue("BBS bottom bar must pair Outlined icons with Rounded selected icons", appRoot.contains("Icons.Outlined.") || appRoot.contains("icons.outlined."))

        val feedHome = File(root, "features/bbs/feed/src/main/java/net/igng/bbs/feature/feed/FeedHomeScreen.kt").readText()
        assertTrue("BBS home feed must render editorial hairline BbsPostRow", feedHome.contains("BbsPostRow("))
        assertTrue("BBS home feed must wrap post rows in rounded IgngGroupedListItem", feedHome.contains("IgngGroupedListItem("))
        assertFalse("BBS home feed should not regress to per-post BbsPostRowCard", feedHome.contains("BbsPostRowCard("))

        val filteredFeed = File(root, "features/bbs/feed/src/main/java/net/igng/bbs/feature/feed/CategoryTagSearchRulesScreens.kt").readText()
        assertTrue("BBS filtered category/tag feed must wrap post rows in rounded IgngGroupedListItem", filteredFeed.contains("IgngGroupedListItem("))

        val profile = File(root, "features/bbs/profile/src/main/java/net/igng/bbs/feature/profile/ProfileScreens.kt").readText()
        assertTrue("BBS profile must use unified IgngProfileTopBar", profile.contains("IgngProfileTopBar("))
        assertTrue("BBS profile must use unified IgngProfileHeaderCard", profile.contains("IgngProfileHeaderCard("))
        assertTrue("BBS profile must group menu items with IgngGroupedSection", profile.contains("IgngGroupedSection"))
        assertTrue("BBS profile article lists must use rounded IgngGroupedListItem", profile.contains("IgngGroupedListItem("))
        assertTrue("BBS profile must use monochrome IgngListRow entries", profile.contains("IgngListRow"))

        val postReader = File(root, "features/bbs/post/src/main/java/net/igng/bbs/feature/post/PostReaderScreen.kt").readText()
        assertTrue("BBS post reader must present comments via modal PostCommentsSheet", postReader.contains("PostCommentsSheet("))
        assertTrue("BBS post reader must provide lightweight PostCommentsEntryStrip at article end", postReader.contains("PostCommentsEntryStrip("))
        assertFalse("BBS post reader must not inline PostCommentsSection into article LazyColumn", postReader.contains("PostCommentsSection("))
        assertFalse("BBS post reader must not scroll article LazyColumn to commentsAnchorIndex", postReader.contains("commentsAnchorIndex"))

        val routes = File(root, "apps/bbs/src/main/java/net/igng/bbs/AppRoutes.kt").readText()
        assertTrue("BBS PostDetail route must support openComments deep-link flag", routes.contains("val openComments: Boolean = false"))

        val inbox = File(root, "features/bbs/inbox/src/main/java/net/igng/bbs/feature/inbox/InboxScreen.kt").readText()
        assertTrue("BBS inbox must route reply/mention notifications with openComments", inbox.contains("openComments"))

        val searchScreens = listOf(
            "features/bbs/column/src/main/java/net/igng/bbs/feature/column/ColumnScreens.kt",
            "features/bbs/feed/src/main/java/net/igng/bbs/feature/feed/CategoryTagSearchRulesScreens.kt",
            "features/bbs/inbox/src/main/java/net/igng/bbs/feature/inbox/InboxScreen.kt",
            "features/bbs/admin/src/main/java/net/igng/bbs/feature/admin/AdminConsoleScreen.kt",
        )
        searchScreens.forEach { rel ->
            val src = File(root, rel).readText()
            assertTrue("$rel must use unified IgngSearchField", src.contains("IgngSearchField("))
            assertFalse("$rel must not revert search bar to pill OutlinedTextField", src.contains("leadingIcon = { Icon(Icons.Rounded.Search"))
        }
    }

    @Test
    fun settingsDelegatesLoginDevicesToCompactEntryAndSecondaryScreen() {
        val root = repoRoot()
        val settings = File(root, "features/bbs/profile/src/main/java/net/igng/bbs/feature/profile/AccountAndSettingsScreens.kt").readText()
        assertTrue("BBS AppSettingsScreen must use unified IgngAppSettingsScaffold", settings.contains("IgngAppSettingsScaffold("))
        assertTrue("BBS profile must provide secondary IgngDevicesSecurityScreen host", settings.contains("IgngDevicesSecurityScreen("))
        assertFalse("BBS AppSettingsScreen must not inline-expand legacy IgngDevicesSecurityCard", settings.contains("IgngDevicesSecurityCard("))

        val routes = File(root, "apps/bbs/src/main/java/net/igng/bbs/AppRoutes.kt").readText()
        assertTrue("BBS BbsRoute must declare LoginDevices secondary route", routes.contains("data object LoginDevices : BbsRoute"))

        val appRoot = File(root, "apps/bbs/src/main/java/net/igng/bbs/BbsAppRoot.kt").readText()
        assertTrue("BBS NavHost must register BbsRoute.LoginDevices", appRoot.contains("igngComposable<BbsRoute.LoginDevices>"))
        assertTrue(
            "BBS CreatorEditor must use IgngPredictiveBackProfile.SurfaceSlide for WebView stability",
            appRoot.contains("igngComposable<BbsRoute.CreatorEditor>(\n                        predictiveBackProfile = IgngPredictiveBackProfile.SurfaceSlide"),
        )
    }

    @Test
    fun adaptiveReadingAndEditingKeepOneActiveDestination() {
        val root = repoRoot()
        val app = File(root, "apps/bbs/src/main/java/net/igng/bbs")
        val panes = File(app, "BbsPostPanes.kt").readText()
        assertTrue(panes.contains("IgngLocalBackHandler(enabled = selected != null"))
        assertTrue(panes.contains("rememberSaveable(stateSaver = PostSelectionSaver)"))
        assertTrue(panes.contains("LocalViewModelStoreOwner provides readerStore"))
        assertTrue(panes.contains("key(route.postId)"))
        assertTrue(File(app, "MainActivity.kt").readText().contains("if (savedInstanceState == null) handleIncomingIntent(intent)"))

        val comments = File(root, "features/bbs/post/src/main/java/net/igng/bbs/feature/post/PostCommentsSection.kt").readText()
        assertTrue(comments.contains("IgngAdaptiveSheet("))
        assertTrue(comments.contains("IgngSheetPresentation.Side"))
        assertFalse(comments.contains("ModalBottomSheet("))

        val creator = File(root, "features/bbs/creator/src/main/java/net/igng/bbs/feature/creator")
        listOf("CreatorUiComponents.kt", "CreatorMediaAndCommentsScreens.kt").forEach { name ->
            val grid = File(creator, name).readText()
            assertTrue(name, grid.contains("GridCells.Adaptive(minSize = 112.dp)"))
            assertFalse(name, grid.contains("GridCells.Fixed(3)"))
        }
        val editor = File(creator, "NativeWysiwygEditorScreen.kt").readText()
        assertEquals(1, editor.split("TiptapEditorWebCanvas(").size - 1)
        assertTrue(editor.contains("if (session.loaded) return@LaunchedEffect"))
    }

    @Test
    fun bbsEditorBundlesOfflineTiptapAssetsAndKeepRules() {
        val root = repoRoot()
        val assetsDir = File(root, "features/bbs/creator/src/main/assets/bbs_editor")
        assertTrue("Offline editor index.html must exist", File(assetsDir, "index.html").isFile)
        assertTrue("Offline editor editor.css must exist", File(assetsDir, "editor.css").isFile)
        assertTrue("Offline editor editor.js must exist", File(assetsDir, "editor.js").isFile)

        val consumerRules = File(root, "features/bbs/creator/consumer-rules.pro").readText()
        assertTrue(
            "Creator consumer proguard rules must keep TiptapEditorJsBridge @JavascriptInterface methods",
            consumerRules.contains("TiptapEditorJsBridge"),
        )
    }

    @Test
    fun creatorCenterEnforcesNamingAndUnifiedInteractionControls() {
        val root = repoRoot()
        val hub = File(root, "features/bbs/creator/src/main/java/net/igng/bbs/feature/creator/CreatorHubScreen.kt").readText()
        assertTrue("Creator hub must title posts entry as 文章管理", hub.contains("title = \"文章管理\""))
        assertTrue("Creator hub must title series entry as 系列管理", hub.contains("title = \"系列管理\""))

        val manage = File(root, "features/bbs/creator/src/main/java/net/igng/bbs/feature/creator/CreatorManageScreens.kt").readText()
        assertTrue("CreatorPostsScreen must use 文章管理 top bar title", manage.contains("title = \"文章管理\""))
        assertTrue("Collaborator invite must open dedicated user-search sheet", manage.contains("InviteCollaboratorSheet("))
        assertFalse("CreatorManageScreens must not revert to raw M3 AlertDialog", manage.contains("AlertDialog("))

        val series = File(root, "features/bbs/creator/src/main/java/net/igng/bbs/feature/creator/CreatorSeriesScreens.kt").readText()
        assertTrue("CreatorSeriesScreen must use 系列管理 top bar title", series.contains("title = \"系列管理\""))
        assertTrue("Series reorder sheet must support drag-to-reorder handles", series.contains("Icons.Rounded.DragHandle"))
        assertTrue("Series delete must confirm via IgngConfirmDialog", series.contains("IgngConfirmDialog("))

        val mediaComments = File(root, "features/bbs/creator/src/main/java/net/igng/bbs/feature/creator/CreatorMediaAndCommentsScreens.kt").readText()
        assertTrue("CreatorCommentsScreen must use 评论管理 top bar title", mediaComments.contains("title = \"评论管理\""))
        assertTrue("CreatorCommentsScreen must confirm deletion via IgngConfirmDialog", mediaComments.contains("IgngConfirmDialog("))
        assertTrue("CreatorMediaScreen must use 媒体资产 top bar title", mediaComments.contains("title = \"媒体资产\""))
        assertTrue("CreatorMediaScreen must support zoomable IgngImageLightbox", mediaComments.contains("IgngImageLightbox("))
    }
}
