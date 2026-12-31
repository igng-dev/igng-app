package net.igng.ink

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Quiet Craft architecture, domain isolation & UI consistency guardrails for IGNG Ink.
 * Mirrors BbsDesignContractTest so all IGNG family Android apps uphold identical standards.
 */
class InkDesignContractTest {

    private fun repoRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
        repeat(6) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile ?: return@repeat
        }
        error("Could not locate monorepo root containing settings.gradle.kts")
    }

    private fun inkMainKotlinFiles(): List<File> {
        val root = repoRoot()
        val roots = buildList {
            add(File(root, "apps/ink/src/main"))
            File(root, "features/ink").listFiles()?.forEach { sub ->
                val mainDir = File(sub, "src/main")
                if (mainDir.isDirectory) add(mainDir)
            }
        }
        return roots.flatMap { dir ->
            dir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        }
    }

    @Test
    fun allInkScreensUseUnifiedIgngTypography() {
        val violations = inkMainKotlinFiles().mapNotNull { file ->
            if (file.readText().contains("MaterialTheme.typography")) file.name else null
        }
        assertTrue("Ink screens must use IgngTheme.type instead of MaterialTheme.typography: $violations", violations.isEmpty())
    }

    @Test
    fun inkScreensDoNotUseStaggeredListEntranceAnimations() {
        val forbidden = listOf("igngBentoEnter", "igngStaggeredReveal", "igngStaggeredEnter")
        val violations = inkMainKotlinFiles().mapNotNull { file ->
            val src = file.readText()
            if (forbidden.any { src.contains(it) }) file.name else null
        }
        assertTrue("Ink surfaces must not introduce staggered entrance animations: $violations", violations.isEmpty())
    }

    @Test
    fun inkModulesNeverReferenceBbsOrMcDomains() {
        val violations = inkMainKotlinFiles().mapNotNull { file ->
            val src = file.readText()
            if (src.contains("net.igng.bbs") || src.contains("net.igng.mcstatus")) file.name else null
        }
        assertTrue("Ink modules must remain strictly isolated from BBS and MC domains: $violations", violations.isEmpty())
    }

    @Test
    fun inkNavigationAndKeySurfacesConformToQuietCraft() {
        val root = repoRoot()

        val appRoot = File(root, "apps/ink/src/main/java/net/igng/ink/InkAppRoot.kt").readText()
        assertTrue("Ink bottom bar must pair Outlined icons with Rounded selected icons", appRoot.contains("Icons.Outlined.") || appRoot.contains("icons.outlined."))
        assertTrue("Ink startDestination must be InkRoute.Shelf (Bookshelf)", appRoot.contains("startDestination = InkRoute.Shelf"))

        val profile = File(root, "features/ink/profile/src/main/java/net/igng/ink/feature/profile/InkProfileScreens.kt").readText()
        val profileCenterBlock = profile.substringAfter("fun InkProfileCenterScreen(")
            .substringBefore("fun FollowedAuthorsScreen(")
        assertTrue("Ink profile must use unified top-right settings IgngProfileTopBar", profileCenterBlock.contains("IgngProfileTopBar("))
        assertTrue("Ink profile must use unified BBS-style IgngProfileHeaderCard", profileCenterBlock.contains("IgngProfileHeaderCard("))
        assertTrue("Ink profile must group menu items with IgngGroupedSection", profileCenterBlock.contains("IgngGroupedSection"))
        assertTrue("Ink profile must use monochrome IgngListRow entries", profileCenterBlock.contains("IgngListRow"))
        assertFalse("Ink profile must not regress to list-embedded settings row", profileCenterBlock.contains("账户、安全与应用设置"))
        assertFalse("Ink profile must not duplicate default reader prefs row outside Settings", profileCenterBlock.contains("默认阅读偏好"))
        assertFalse("Ink profile must not stack standalone IgngStatTile cards under header", profileCenterBlock.contains("IgngStatTile("))
        assertFalse("Ink profile must use indented IgngListRow showDivider instead of raw IgngHairlineDivider", profileCenterBlock.contains("IgngHairlineDivider("))
        assertFalse("Ink profile must keep single-line BBS list rows without subtitles", profileCenterBlock.contains("subtitle ="))

        val searchScreens = listOf(
            "features/ink/explore/src/main/java/net/igng/ink/feature/explore/SearchAndAuthorScreens.kt",
            "features/ink/shelf/src/main/java/net/igng/ink/feature/shelf/ShelfHistoryAndStatsScreens.kt",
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
        val settings = File(root, "features/ink/profile/src/main/java/net/igng/ink/feature/profile/InkProfileScreens.kt").readText()
        val settingsBlock = settings.substringAfter("fun InkSettingsScreen(")
            .substringBefore("fun InkLoginDevicesScreen(")
        assertTrue("Ink SettingsScreen must use unified IgngAppSettingsScaffold", settingsBlock.contains("IgngAppSettingsScaffold("))
        assertTrue("Ink SettingsScreen must resolve avatarUrl via endpoints.resolveMediaUrl", settingsBlock.contains("resolveMediaUrl("))
        assertTrue("Ink profile must provide secondary IgngDevicesSecurityScreen host", settings.contains("IgngDevicesSecurityScreen("))
        assertFalse("Ink SettingsScreen must not inline-expand legacy IgngDevicesSecurityCard", settings.contains("IgngDevicesSecurityCard("))

        val routes = File(root, "apps/ink/src/main/java/net/igng/ink/AppRoutes.kt").readText()
        assertTrue("Ink InkRoute must declare LoginDevices secondary route", routes.contains("data object LoginDevices : InkRoute"))

        val appRoot = File(root, "apps/ink/src/main/java/net/igng/ink/InkAppRoot.kt").readText()
        assertTrue("Ink NavHost must register InkRoute.LoginDevices", appRoot.contains("igngComposable<InkRoute.LoginDevices>"))
    }

    @Test
    fun novelReaderPreservesInvariantInsetsAndCleanTapZones() {
        val root = repoRoot()
        val novelStage = File(root, "features/ink/reader/src/main/java/net/igng/ink/feature/reader/NovelStage.kt").readText()
        assertFalse(
            "NovelStage must use layout-invariant ReaderSafeInsets rather than dynamic statusBarsPadding()",
            novelStage.contains("statusBarsPadding()"),
        )
        assertFalse(
            "NovelStage must not attach combinedClickable to prose paragraphs (causes border ripples & blocks page taps)",
            novelStage.contains("combinedClickable"),
        )
        val insetsFile = File(root, "features/ink/reader/src/main/java/net/igng/ink/feature/reader/ReaderInsetsAndMetrics.kt").readText()
        assertTrue(
            "ReaderInsetsAndMetrics must derive stable top/bottom insets ignoring transient visibility",
            insetsFile.contains("statusBarsIgnoringVisibility") && insetsFile.contains("navigationBarsIgnoringVisibility"),
        )
    }

    @Test
    fun readerUsesSeamlessChapterTransitionsAndViewModelStateRetention() {
        val root = repoRoot()
        val novelStage = File(root, "features/ink/reader/src/main/java/net/igng/ink/feature/reader/NovelStage.kt").readText()
        assertFalse(
            "NovelStage must not render intrusive end-of-chapter next-chapter button cards",
            novelStage.contains("ChapterEndFooter") || novelStage.contains("\"下一章\""),
        )
        val comicStage = File(root, "features/ink/reader/src/main/java/net/igng/ink/feature/reader/ComicStage.kt").readText()
        assertFalse(
            "ComicStage single-page pager must not append a trailing +1 navigation button slide",
            comicStage.contains("pages.size + 1") || comicStage.contains("\"下一话\""),
        )
        val readerScreen = File(root, "features/ink/reader/src/main/java/net/igng/ink/feature/reader/InkReaderScreen.kt").readText()
        assertTrue(
            "InkReaderScreen must retain reading session state in a ViewModel-backed holder across child navigation",
            readerScreen.contains("rememberScreenHolder("),
        )
        assertTrue(
            "Only scoped coordinates may survive child navigation, never a previously authorized body",
            readerScreen.contains("rememberScreenHolder(key = positionKey) { ReaderSavedPositionState() }") &&
                readerScreen.contains("remember(container, workId, scopedUserId, epoch, localCopy)") &&
                readerScreen.contains("saved.firstOrNull() != scope"),
        )
        assertFalse(
            "InkReaderScreen must use IgngLocalBackHandler instead of raw BackHandler so IgngPredictiveNavHost never shows a fake peel",
            readerScreen.contains("BackHandler(") && !readerScreen.contains("IgngLocalBackHandler("),
        )
        assertFalse(
            "NovelStage must use IgngLocalBackHandler instead of raw BackHandler",
            novelStage.contains("androidx.activity.compose.BackHandler"),
        )
        assertFalse(
            "InkReaderScreen must not import raw BackHandler",
            readerScreen.contains("androidx.activity.compose.BackHandler"),
        )
    }

    @Test
    fun readerTopBarManagesPositionBookmarksWhileShelfLivesInWorkDetail() {
        val root = repoRoot()
        val chrome = File(root, "features/ink/reader/src/main/java/net/igng/ink/feature/reader/ReaderChromeAndSettings.kt").readText()
        assertFalse("ReaderTopChrome must not toggle bookshelf", chrome.contains("onToggleFavorite") || chrome.contains("加入书架") || chrome.contains("移出书架"))
        assertTrue("ReaderTopChrome must manage current-position bookmarks", chrome.contains("onToggleBookmark") && chrome.contains("当前位置书签"))

        val reader = File(root, "features/ink/reader/src/main/java/net/igng/ink/feature/reader/InkReaderScreen.kt").readText()
        assertFalse("InkReaderScreen must not call setFavorite during reading", reader.contains("setFavorite("))
        assertTrue("InkReaderScreen must wire cloud/local bookmarks", reader.contains("createBookmark(") && reader.contains("deleteBookmark("))

        val detail = File(root, "features/ink/work/src/main/java/net/igng/ink/feature/work/WorkDetailScreen.kt").readText()
        assertTrue("WorkDetailScreen must host bookshelf toggle with bookshelf iconography", detail.contains("CollectionsBookmark") && detail.contains("加入书架"))
        assertTrue("WorkDetailScreen TOC must expose bookmarks tab", detail.contains("showBookmarksTab = true"))
    }

    @Test
    fun paragraphCommentsAnchorWholeParagraphsInsteadOfSelectedSlices() {
        val root = repoRoot()
        val forbidden = listOf(
            "本章说",
            "plainText().take(120)",
            "plainText().take(90)",
            "selectedText.take(140)",
        )
        val violations = inkMainKotlinFiles().mapNotNull { file ->
            val src = file.readText()
            forbidden.firstOrNull { src.contains(it) }?.let { "${file.name}: $it" }
        }
        assertTrue(
            "Ink 段评必须锚定段落并引用整段原文（对齐站点），选区不得成为评论原文: $violations",
            violations.isEmpty(),
        )

        val readerScreen = File(root, "features/ink/reader/src/main/java/net/igng/ink/feature/reader/InkReaderScreen.kt").readText()
        assertTrue(
            "InkReaderScreen must derive paragraph comment title/quote from the whole block",
            readerScreen.contains("blockCommentTitle(block)") && readerScreen.contains("blockCommentQuote(block)"),
        )
    }
}
