package net.igng.ink.feature.reader

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlin.random.Random
import net.igng.core.data.IgngConditionalFetchResult
import net.igng.core.data.IgngSwrCache
import net.igng.core.designsystem.IgngLocalBackHandler
import net.igng.core.designsystem.IgngPredictiveBackPhase
import net.igng.core.designsystem.IgngPredictiveBackState
import net.igng.core.designsystem.IgngPredictiveNavHost
import net.igng.core.designsystem.IgngTheme
import net.igng.core.designsystem.igngComposable
import net.igng.core.designsystem.rememberIgngPredictiveBackState
import net.igng.core.model.ThemeMode
import net.igng.core.network.IgngJson
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNodePayloadDto
import net.igng.ink.core.model.InkNovelFlipMode
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkTextRunDto
import net.igng.ink.core.model.InkWorkDetailDto
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ReaderChapterDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val server = MockWebServer()
    private lateinit var container: InkAppContainer
    private val secondChapter = AtomicReference(SecondChapter.READY)
    private val workId = nextWorkId.incrementAndGet()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                "/api/v1/ink/works/$workId" -> json(IgngJson.instance.encodeToString(
                    InkWorkDetailDto.serializer(),
                    InkWorkDetailDto(
                        id = workId,
                        nodes = listOf(
                            InkDirectoryNodeDto(id = FIRST, name = "Alpha", order = 1),
                            InkDirectoryNodeDto(id = SECOND, name = "Beta", order = 2),
                            InkDirectoryNodeDto(id = THIRD, name = "Gamma", order = 3),
                        ),
                        readingSequence = listOf(FIRST, SECOND, THIRD),
                    ),
                ))
                "/api/v1/ink/works/$workId/nodes/$FIRST" -> chapter(FIRST, "Alpha", "Fixture alpha", null, SECOND)
                "/api/v1/ink/works/$workId/nodes/$SECOND" -> when (secondChapter.get()) {
                    SecondChapter.READY -> chapter(SECOND, "Beta", "Fixture beta", FIRST, THIRD)
                    SecondChapter.DELAYED -> chapter(SECOND, "Beta", "Fixture beta", FIRST, THIRD)
                        .setBodyDelay(5, TimeUnit.SECONDS)
                    SecondChapter.FAILED -> json("""{"message":"Fixture unavailable"}""").setResponseCode(503)
                    null -> error("The test response must be set")
                }
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val base = server.url("/").toString()
        container = InkAppContainer(
            instrumentation.targetContext,
            endpoints = InkSiteEndpoints(apiBaseUrl = base, ssoBaseUrl = base, inkWebBaseUrl = base, bbsDashBaseUrl = base),
        )
    }

    @After
    fun cleanUp() {
        runBlocking {
            container.settingsRepository.updatePreferences { it.copy(novelFlipMode = InkNovelFlipMode.COVER) }
        }
        container.appScope.cancel()
        server.shutdown()
    }

    @Test
    fun fiftyTurnsUseTheTargetChapterAndKeepTheButtonsResponsive() {
        openReader()
        repeat(25) { cycle ->
            tapTurn(forward = true)
            waitForText("Fixture beta", context = "forward turn ${cycle + 1}")
            tapTurn(forward = false)
            waitForText("Fixture alpha", context = "backward turn ${cycle + 1}")
        }
    }

    @Test
    fun shortSlowDragAtChapterEndTurnsToTheNextChapter() {
        openReader()
        compose.onRoot().performTouchInput {
            // ~11% of the stage width: below the old 15% commit threshold, above the new 10% one.
            swipeLeft(startX = width * 0.62f, endX = width * 0.51f, durationMillis = 400L)
        }
        waitForText("Fixture beta", timeoutMillis = 15_000)
    }

    @Test
    fun simulationModeTurnsForwardAndBackwardWith360DragAndTap() {
        runBlocking {
            container.settingsRepository.updatePreferences { it.copy(novelFlipMode = InkNovelFlipMode.SIMULATION) }
        }
        openReader()
        // 360-degree diagonal drag from bottom-right toward upper-left across chapter boundary
        compose.onRoot().performTouchInput {
            swipe(
                start = Offset(width * 0.86f, height * 0.80f),
                end = Offset(width * 0.28f, height * 0.36f),
                durationMillis = 360L,
            )
        }
        waitForText("Fixture beta", timeoutMillis = 15_000)

        // 360-degree diagonal backward unroll drag from left toward lower-right
        compose.onRoot().performTouchInput {
            swipe(
                start = Offset(width * 0.16f, height * 0.32f),
                end = Offset(width * 0.78f, height * 0.72f),
                durationMillis = 360L,
            )
        }
        waitForText("Fixture alpha", timeoutMillis = 15_000)

        // Upper-right tap triggers TOP_CORNER curl arc; lower-left tap triggers BOTTOM_CORNER backward arc
        compose.onRoot().performTouchInput {
            click(Offset(width * 0.84f, height * 0.24f))
        }
        waitForText("Fixture beta", timeoutMillis = 15_000)
        compose.onRoot().performTouchInput {
            click(Offset(width * 0.16f, height * 0.78f))
        }
        waitForText("Fixture alpha", timeoutMillis = 15_000)
    }

    @Test
    fun failureKeepsTheOldPageAndRetryCommitsTheNewOne() {
        secondChapter.set(SecondChapter.FAILED)
        openReader()
        tapTurn(forward = true)
        waitForText("重试")
        compose.onNodeWithText("Fixture alpha", substring = true).assertExists()
        secondChapter.set(SecondChapter.READY)
        compose.onNodeWithText("重试").performClick()
        waitForText("Fixture beta")
    }

    @Test
    fun reversingAtTheFirstChapterCancelsThePendingNextChapter() {
        secondChapter.set(SecondChapter.DELAYED)
        openReader()
        tapTurn(forward = true)
        waitForText("正在加载内容…")
        tapTurn(forward = false)
        waitForText("已是第一章")
        compose.onNodeWithText("Fixture alpha", substring = true).assertExists()
        compose.onNodeWithText("正在加载内容…").assertDoesNotExist()
    }

    @Test
    fun coldDiskLongChapterOpensWithoutANetworkResponse() {
        secondChapter.set(SecondChapter.FAILED)
        runBlocking {
            val writer = IgngSwrCache(contentDiskCache = container.contentDiskCache, cacheScope = this)
            writer.updateSessionStamp(container.swrCache.sessionStamp.value)
            writer.fetchConditional(
                key = InkCacheKeys.nodeDetail(workId, SECOND),
                diskCodec = InkDiskCodecs.chapterNode(workId, SECOND),
            ) {
                Result.success(IgngConditionalFetchResult.Modified(
                    payload(SECOND, "Beta", "Fixture beta", FIRST, THIRD, long = true),
                    etag = null,
                ))
            }.getOrThrow()
        }
        assertNull(container.workRepository.peekNode(workId, SECOND))
        openReader()
        tapTurn(forward = true)
        waitForText("Fixture beta", timeoutMillis = 15_000)
    }

    @Test
    fun leftSystemEdgeReturnsDuringChapterLoad() = assertBackDuringLoad(left = true)

    @Test
    fun rightSystemEdgeReturnsDuringChapterLoad() = assertBackDuringLoad(left = false)

    @Test
    fun predictiveBackWithChromeOpenPreviewsShelfAndReturnsToShelf() {
        var dispatcher: OnBackPressedDispatcher? = null
        var navController: NavHostController? = null
        var backState: IgngPredictiveBackState? = null

        compose.setContent {
            IgngTheme(themeMode = ThemeMode.SYSTEM, hapticsEnabled = false) {
                dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                val nav = rememberNavController().also { navController = it }
                val state = rememberIgngPredictiveBackState().also { backState = it }
                IgngPredictiveNavHost(
                    navController = nav,
                    startDestination = TestShelfRoute,
                    isTopLevelTab = { it?.hasRoute<TestShelfRoute>() == true },
                    resolveTabId = { if (it?.hasRoute<TestShelfRoute>() == true) "shelf" else null },
                    predictiveBackState = state,
                ) {
                    igngComposable<TestShelfRoute> {
                        Text("Shelf screen")
                    }
                    igngComposable<TestReaderRoute> {
                        InkReaderScreen(
                            container = container,
                            workId = workId,
                            initialNodeId = FIRST,
                            explicitNode = true,
                            onBack = { nav.popBackStack() },
                            onOpenWorkDetail = {},
                            onOpenEssays = {},
                            onRequireLogin = {},
                            onShowMessage = {},
                        )
                    }
                }
                LaunchedEffect(nav) {
                    nav.navigate(TestReaderRoute)
                }
            }
        }

        waitForText("Fixture alpha")
        // Open top/bottom reader chrome via center tap.
        compose.onRoot().performTouchInput {
            click(Offset(width * 0.50f, height * 0.50f))
        }
        waitForText("目录")

        compose.runOnUiThread {
            val d = requireNotNull(dispatcher)
            d.dispatchOnBackStarted(BackEventCompat(20f, 600f, 0.05f, BackEventCompat.EDGE_LEFT))
            d.dispatchOnBackProgressed(BackEventCompat(180f, 600f, 0.45f, BackEventCompat.EDGE_LEFT))
        }
        compose.waitForIdle()

        assertEquals(IgngPredictiveBackPhase.Dragging, backState?.phase)
        waitForText("Shelf screen", context = "predictive back preview with chrome open")

        compose.runOnUiThread {
            requireNotNull(dispatcher).onBackPressed()
        }
        compose.waitUntil(5_000) {
            navController?.currentBackStackEntry?.destination?.hasRoute<TestShelfRoute>() == true
        }
        waitForText("Shelf screen", context = "predictive back commit to shelf")
    }

    @Test
    fun localBackInterceptorSuppressesFakePeelAndHandlesBackLocally() {
        var dispatcher: OnBackPressedDispatcher? = null
        var navController: NavHostController? = null
        var backState: IgngPredictiveBackState? = null
        val localInterceptorEnabled = mutableStateOf(true)

        compose.setContent {
            IgngTheme(themeMode = ThemeMode.SYSTEM, hapticsEnabled = false) {
                dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                val nav = rememberNavController().also { navController = it }
                val state = rememberIgngPredictiveBackState().also { backState = it }
                IgngPredictiveNavHost(
                    navController = nav,
                    startDestination = TestShelfRoute,
                    isTopLevelTab = { it?.hasRoute<TestShelfRoute>() == true },
                    resolveTabId = { if (it?.hasRoute<TestShelfRoute>() == true) "shelf" else null },
                    predictiveBackState = state,
                ) {
                    igngComposable<TestShelfRoute> {
                        Text("Shelf screen")
                    }
                    igngComposable<TestReaderRoute> {
                        IgngLocalBackHandler(enabled = localInterceptorEnabled.value) {
                            localInterceptorEnabled.value = false
                        }
                        Text("Reader local mode")
                    }
                }
                LaunchedEffect(nav) {
                    nav.navigate(TestReaderRoute)
                }
            }
        }

        waitForText("Reader local mode")

        compose.runOnUiThread {
            val d = requireNotNull(dispatcher)
            d.dispatchOnBackStarted(BackEventCompat(20f, 600f, 0.05f, BackEventCompat.EDGE_LEFT))
            d.dispatchOnBackProgressed(BackEventCompat(180f, 600f, 0.45f, BackEventCompat.EDGE_LEFT))
        }
        compose.waitForIdle()

        assertEquals(IgngPredictiveBackPhase.Idle, backState?.phase)
        assertTrue(compose.onAllNodesWithText("Shelf screen").fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty())

        compose.runOnUiThread {
            requireNotNull(dispatcher).onBackPressed()
        }
        compose.waitForIdle()

        assertFalse(localInterceptorEnabled.value)
        assertTrue(navController?.currentBackStackEntry?.destination?.hasRoute<TestReaderRoute>() == true)

        // Next back swipe now previews Shelf and pops cleanly.
        compose.runOnUiThread {
            val d = requireNotNull(dispatcher)
            d.dispatchOnBackStarted(BackEventCompat(20f, 600f, 0.05f, BackEventCompat.EDGE_LEFT))
            d.dispatchOnBackProgressed(BackEventCompat(180f, 600f, 0.45f, BackEventCompat.EDGE_LEFT))
        }
        compose.waitForIdle()
        assertEquals(IgngPredictiveBackPhase.Dragging, backState?.phase)
        waitForText("Shelf screen")

        compose.runOnUiThread {
            requireNotNull(dispatcher).onBackPressed()
        }
        compose.waitUntil(5_000) {
            navController?.currentBackStackEntry?.destination?.hasRoute<TestShelfRoute>() == true
        }
    }

    private fun assertBackDuringLoad(left: Boolean) {
        val mode = instrumentation.uiAutomation.executeShellCommand("settings get secure navigation_mode")
            .let { android.os.ParcelFileDescriptor.AutoCloseInputStream(it) }
            .bufferedReader().use { it.readText().trim() }
        assertTrue("This device test requires gesture navigation", mode == "2")
        secondChapter.set(SecondChapter.DELAYED)
        openReader()
        tapTurn(forward = true)
        waitForText("正在加载内容…")
        val metrics = instrumentation.targetContext.resources.displayMetrics
        val x = if (left) 1 else metrics.widthPixels - 2
        val y = (metrics.heightPixels * 0.62f).toInt()
        instrumentation.uiAutomation.executeShellCommand("input swipe $x $y ${metrics.widthPixels / 2} $y 360")
            .let { android.os.ParcelFileDescriptor.AutoCloseInputStream(it) }
            .use { it.readBytes() }
        waitForText("Reader closed", timeoutMillis = 3_000)
    }

    private fun openReader() {
        compose.setContent {
            IgngTheme(themeMode = ThemeMode.SYSTEM, hapticsEnabled = false) {
                var reading by remember { mutableStateOf(true) }
                BackHandler(enabled = reading) { reading = false }
                if (reading) {
                    InkReaderScreen(
                        container = container,
                        workId = workId,
                        initialNodeId = FIRST,
                        explicitNode = true,
                        onBack = { reading = false },
                        onOpenWorkDetail = {},
                        onOpenEssays = {},
                        onRequireLogin = {},
                        onShowMessage = {},
                    )
                } else {
                    Text("Reader closed")
                }
            }
        }
        waitForText("Fixture alpha")
    }

    private fun tapTurn(forward: Boolean) {
        compose.onRoot().performTouchInput {
            val x = width * if (forward) 0.83f else 0.17f
            click(Offset(x, height * 0.55f))
        }
    }

    private fun waitForText(text: String, timeoutMillis: Long = 8_000, context: String = "") {
        try {
            compose.waitUntil(timeoutMillis) {
                compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()
            }
        } catch (failure: androidx.compose.ui.test.ComposeTimeoutException) {
            val viewport = runCatching { compose.onRoot().printToString(maxDepth = 5) }.getOrNull()
            throw AssertionError("Missing '$text' after $context\n$viewport", failure)
        }
    }

    private fun chapter(id: String, name: String, text: String, previous: String?, next: String?): MockResponse =
        json(IgngJson.instance.encodeToString(InkNodeDetailDto.serializer(), payload(id, name, text, previous, next)))

    private fun payload(
        id: String,
        name: String,
        text: String,
        previous: String?,
        next: String?,
        long: Boolean = false,
    ): InkNodeDetailDto = InkNodeDetailDto(
        node = InkNodePayloadDto(
            id = id,
            name = name,
            blocks = buildList {
                add(InkBodyBlockDto(id = "paragraph_$id", type = "text", runs = listOf(InkTextRunDto(text))))
                if (long) repeat(180) { index ->
                    add(InkBodyBlockDto(
                        id = "long_paragraph_$index",
                        type = "text",
                        runs = listOf(InkTextRunDto("这是用于分页测试的合成段落。".repeat(34))),
                    ))
                }
            },
        ),
        previous = previous,
        next = next,
    )

    private fun json(body: String): MockResponse = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private enum class SecondChapter { READY, DELAYED, FAILED }

    @Serializable
    private data object TestShelfRoute

    @Serializable
    private data object TestReaderRoute

    private companion object {
        const val FIRST = "chapter_a"
        const val SECOND = "chapter_b"
        const val THIRD = "chapter_c"
        val nextWorkId = AtomicInteger(Random.nextInt(1_000_000, 2_000_000_000))
    }
}
