package net.igng.ink.feature.reader

import android.graphics.Bitmap
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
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
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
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
import net.igng.core.model.MotionIntensity
import net.igng.core.model.ThemeMode
import net.igng.core.network.IgngJson
import net.igng.ink.core.data.InkAppContainer
import net.igng.ink.core.data.InkCacheKeys
import net.igng.ink.core.data.InkDiskCodecs
import net.igng.ink.core.data.InkNetworkInspector
import net.igng.ink.core.model.InkAppPreferences
import net.igng.ink.core.model.InkBodyBlockDto
import net.igng.ink.core.model.InkDirectoryNodeDto
import net.igng.ink.core.model.InkMediaDeliveryDto
import net.igng.ink.core.model.InkNodeDetailDto
import net.igng.ink.core.model.InkNodePayloadDto
import net.igng.ink.core.model.InkNodeReviewStatusDto
import net.igng.ink.core.model.InkNovelFlipMode
import net.igng.ink.core.model.InkSiteEndpoints
import net.igng.ink.core.model.InkTelemetryBatchRequest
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
    @Volatile private var multipageFirst = false
    @Volatile private var secondDirectoryWarning = false
    private val secondRequests = AtomicInteger()
    private val imageRequests = AtomicInteger()
    private val imageState = AtomicReference("IMAGE")
    private val chapterOpens = ConcurrentLinkedQueue<String>()
    private val releaseSecond = CountDownLatch(1)
    private val volumeBridge = InkVolumeKeyBridge()
    private lateinit var originalPreferences: InkAppPreferences
    private val workId = nextWorkId.incrementAndGet()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                "/api/v1/ink/works/$workId" -> json(IgngJson.instance.encodeToString(
                    InkWorkDetailDto.serializer(),
                    InkWorkDetailDto(
                        id = workId,
                        accessState = "ALLOW",
                        offlineAllowed = true,
                        reviews = listOf(FIRST, SECOND, THIRD).associateWith {
                            if (it == SECOND && secondDirectoryWarning) InkNodeReviewStatusDto("LIMITED", accessState = "WARNING")
                            else InkNodeReviewStatusDto("PASSED", null)
                        },
                        nodes = listOf(
                            InkDirectoryNodeDto(id = FIRST, name = "Alpha", order = 1),
                            InkDirectoryNodeDto(id = SECOND, name = "Beta", order = 2),
                            InkDirectoryNodeDto(id = THIRD, name = "Gamma", order = 3),
                        ),
                        readingSequence = listOf(FIRST, SECOND, THIRD),
                    ),
                ))
                "/api/v1/ink/works/$workId/media/panel" -> {
                    imageRequests.incrementAndGet()
                    val data = okio.Buffer()
                    Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                        .compress(Bitmap.CompressFormat.PNG, 100, data.outputStream())
                    MockResponse()
                        .setHeader("Content-Type", "image/png")
                        .setHeader("X-IGNG-Image-State", imageState.get())
                        .setHeader("X-IGNG-Cacheable", "0")
                        .setBody(data)
                }
                "/api/v1/ink/works/$workId/telemetry" -> {
                    val batch = IgngJson.instance.decodeFromString(InkTelemetryBatchRequest.serializer(), request.body.readUtf8())
                    batch.events.filter { it.type == "CHAPTER_OPEN" }.mapNotNullTo(chapterOpens) { it.targetId }
                    json("""{"ok":true}""")
                }
                "/api/v1/ink/works/$workId/nodes/$FIRST" -> json(IgngJson.instance.encodeToString(
                    InkNodeDetailDto.serializer(), payload(FIRST, "Alpha", "Fixture alpha", null, SECOND, extraBlocks = if (multipageFirst) 18 else 0),
                ))
                "/api/v1/ink/works/$workId/nodes/$SECOND" -> {
                    secondRequests.incrementAndGet()
                    when (secondChapter.get()) {
                        SecondChapter.READY -> chapter(SECOND, "Beta", "Fixture beta", FIRST, THIRD)
                        SecondChapter.DELAYED -> chapter(SECOND, "Beta", "Fixture beta", FIRST, THIRD)
                            .setBodyDelay(5, TimeUnit.SECONDS)
                        SecondChapter.BLOCKED, SecondChapter.BLOCKED_FAILURE -> {
                            if (!releaseSecond.await(15, TimeUnit.SECONDS)) error("Fixture gate never released")
                            if (secondChapter.get() == SecondChapter.BLOCKED_FAILURE) {
                                json("""{"message":"Fixture unavailable"}""").setResponseCode(503)
                            } else {
                                chapter(SECOND, "Beta", "Fixture beta", FIRST, THIRD)
                            }
                        }
                        SecondChapter.BANNED, SecondChapter.LIMITED -> {
                            val limited = secondChapter.get() == SecondChapter.LIMITED
                            val granted = limited && !request.getHeader("X-IGNG-Review-Session").isNullOrBlank() &&
                                request.getHeader("X-IGNG-Review-Ack") == "fixture-confirmation"
                            val node = if (granted) payload(SECOND, "Beta", "Fixture beta", FIRST, THIRD) else
                                payload(SECOND, "Beta", "", FIRST, THIRD)
                            json(IgngJson.instance.encodeToString(
                                InkNodeDetailDto.serializer(),
                                node.copy(
                                    review = InkNodeReviewStatusDto(requireNotNull(secondChapter.get()).name, null),
                                    accessState = if (granted) "ALLOW" else "WARNING",
                                    warningChallenge = if (limited && !granted) "fixture-confirmation" else null,
                                    limited = limited,
                                ),
                            ))
                        }
                        SecondChapter.REDIRECT -> json(IgngJson.instance.encodeToString(
                            InkNodeDetailDto.serializer(),
                            payload(SECOND, "Beta", "Fixture beta", FIRST, THIRD).copy(redirectNodeId = THIRD),
                        ))
                        SecondChapter.FAILED -> json("""{"message":"Fixture unavailable"}""").setResponseCode(503)
                        null -> error("The test response must be set")
                    }
                }
                "/api/v1/ink/works/$workId/nodes/$THIRD" -> chapter(THIRD, "Gamma", "Fixture gamma", SECOND, null)
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
        val base = server.url("/").toString()
        container = InkAppContainer(
            instrumentation.targetContext,
            endpoints = InkSiteEndpoints(apiBaseUrl = base, ssoBaseUrl = base, inkWebBaseUrl = base, bbsDashBaseUrl = base),
            networkInspector = object : InkNetworkInspector {
                override fun isConnected(): Boolean = true
                override fun isMetered(): Boolean = false
            },
        )
        runBlocking {
            originalPreferences = container.settingsRepository.preferences.first()
            container.settingsRepository.updatePreferences { InkAppPreferences() }
        }
    }

    @After
    fun cleanUp() {
        releaseSecond.countDown()
        try {
            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            runBlocking { container.settingsRepository.updatePreferences { originalPreferences } }
            compose.waitForIdle()
        } finally {
            try {
                runBlocking {
                    withTimeout(10_000) { container.appScope.coroutineContext.job.cancelAndJoin() }
                }
            } finally {
                server.shutdown()
            }
        }
    }

    @Test
    fun coverAndLightboxReuseOnlyConfirmedImagesAcrossBitmapEvictions() = runBlocking {
        val url = container.endpoints.workMediaUrl(workId, "panel") + "?v=3&g=2&a=1"
        val delivery = InkMediaDeliveryDto(display = "IMAGE", url = url, cacheable = false)
        assertNull(container.coverImages.model(workId, delivery.copy(display = "WARN_IMAGE")))
        suspend fun load(image: InkMediaDeliveryDto, full: Boolean = false): Boolean {
            val loader = if (full) container.imageLoader else container.coverImageLoader
            loader.memoryCache?.clear()
            val model = requireNotNull(container.coverImages.model(workId, image))
            return loader.execute(ImageRequest.Builder(container.appContext)
                .data(model).size(8, 8).build()) is SuccessResult
        }
        imageState.set("WARN_IMAGE")
        assertFalse(load(delivery))
        imageState.set("IMAGE")
        assertTrue(load(delivery))
        assertTrue(load(delivery, full = true))
        assertTrue(load(delivery))
        assertEquals(2, imageRequests.get())
        assertTrue(load(delivery.copy(url = url.replace("g=2", "g=3"))))
        assertEquals(3, imageRequests.get())
    }

    @Test
    fun downloadedPagesAndCoversWinEvenWhenConnected() = runBlocking {
        val cover = container.endpoints.workMediaUrl(workId, "panel") + "?v=3&g=2&a=1"
        val page = "$cover&nodeId=first"
        val file = java.io.File.createTempFile("saved", ".png", container.appContext.cacheDir)
        val images = container.readerImages.create(localCopy = false)
        container.readerImages.attach(images)
        try {
            file.outputStream().use {
                Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            for (url in listOf(cover, page)) {
                container.offlineStorage.mediaIndex.registerMedia(
                    workId, net.igng.ink.core.data.InkOfflineMediaKeys.variantKey(url), file,
                )
            }
            val delivery = InkMediaDeliveryDto(display = "IMAGE", url = cover)
            val model = requireNotNull(container.coverImages.model(workId, delivery))
            for (source in listOf(model, images.model(page), page)) {
                val request = ImageRequest.Builder(container.appContext).data(source).size(8, 8).build()
                assertTrue(container.imageLoader.execute(request) is SuccessResult)
            }
            assertEquals(0, imageRequests.get())
        } finally {
            container.readerImages.detach(images)
            container.offlineStorage.mediaIndex.removeWork(workId)
            file.delete()
        }
    }

    @Test
    fun gatewayImageSurvivesBitmapEvictionButNotReaderExit() = runBlocking {
        val url = container.endpoints.workMediaUrl(workId, "panel") + "?v=3&node=first"
        val visits = container.readerImages
        repeat(2) { visit ->
            val images = visits.create(localCopy = false)
            visits.attach(images)
            try {
                repeat(3) {
                    container.imageLoader.memoryCache?.clear()
                    val request = ImageRequest.Builder(container.appContext)
                        .data(images.model(url))
                        .size(8, 8)
                        .build()
                    val result = container.imageLoader.execute(request)
                    assertTrue(result.toString(), result is SuccessResult)
                }
                assertEquals(visit + 1, imageRequests.get())
            } finally {
                visits.detach(images)
            }
        }
    }

    @Test
    fun smallHorizontalJitterStillUsesTheDownRegion() {
        openReader()
        val slop = android.view.ViewConfiguration.get(instrumentation.targetContext).scaledTouchSlop
        for (factor in listOf(0f, 0.8f, 1.2f, 1.5f)) {
            jitterTap(0.5f, slop * factor)
            waitForText("目录")
            jitterTap(0.5f, -slop * factor)
            compose.onNodeWithText("目录").assertDoesNotExist()
            jitterTap(0.83f, -slop * factor)
            waitForText("Fixture beta")
            jitterTap(0.17f, slop * factor)
            waitForText("Fixture alpha")
        }
    }

    @Test
    fun fastDownswipeInSettingsKeepsTheSheetOpen() {
        openReader()
        jitterTap(0.5f, 0f)
        waitForText("设置")
        compose.onNodeWithText("设置").performClick()
        waitForText("亮度跟随系统")
        compose.onNodeWithText("亮度跟随系统").performTouchInput {
            swipe(center, center + Offset(0f, 720f), durationMillis = 130)
        }
        waitForText("阅读排版与偏好", timeoutMillis = 2_000)
    }

    @Test
    fun profileReaderDefaultsKeepTheSharedSheetDragToDismiss() {
        compose.setContent {
            IgngTheme(themeMode = ThemeMode.SYSTEM, hapticsEnabled = false) {
                var open by remember { mutableStateOf(true) }
                if (open) {
                    ReaderSettingsSheet(
                        prefs = InkAppPreferences(),
                        isGallery = null,
                        onUpdate = {},
                        onDismiss = { open = false },
                    )
                } else {
                    Text("Defaults closed")
                }
            }
        }
        waitForText("默认阅读偏好")
        compose.onNodeWithText("亮度跟随系统").performTouchInput {
            swipe(center, center + Offset(0f, 1000f), 130L)
        }
        waitForText("Defaults closed")
    }

    @Test
    fun scrollStopsBeforeAnIndependentWarningUntilTheReaderOpensIt() {
        secondDirectoryWarning = true
        secondChapter.set(SecondChapter.LIMITED)
        setFlipMode(InkNovelFlipMode.SCROLL)
        openReader()
        val open = "查看下一章的阅读提示"
        waitForText(open)
        compose.onNodeWithText("Fixture beta", substring = true).assertDoesNotExist()
        assertEquals(0, secondRequests.get())
        compose.onNodeWithText(open).performClick()
        val confirm = "我已知晓，继续阅读"
        waitForText(confirm)
        compose.onNodeWithText("Fixture beta", substring = true).assertDoesNotExist()
        compose.onNodeWithText(confirm).performClick()
        waitForText("Fixture beta")
    }

    @Test
    fun continuousScrollStillAppendsTheNextChapter() {
        setFlipMode(InkNovelFlipMode.SCROLL)
        openReader()
        compose.onRoot().performTouchInput {
            swipe(Offset(width * 0.6f, height * 0.8f), Offset(width * 0.6f, height * 0.28f), 300)
        }
        waitForText("Fixture beta")
    }

    @Test
    fun switchingFromCoverAndInstantToSimulationShowsIntermediateFramesInTheSameChapter() {
        multipageFirst = true
        openReader()
        for (initial in listOf(InkNovelFlipMode.COVER, InkNovelFlipMode.INSTANT)) {
            setFlipMode(initial)
            setFlipMode(InkNovelFlipMode.SIMULATION)
            compose.mainClock.autoAdvance = false
            try {
                val before = sampleReaderFrame()
                tapTurn(forward = true)
                compose.mainClock.advanceTimeBy(80)
                val first = sampleReaderFrame()
                compose.mainClock.advanceTimeBy(80)
                val second = sampleReaderFrame()
                compose.mainClock.advanceTimeBy(480)
                val after = sampleReaderFrame()
                assertTrue("The first transition frame is missing after $initial", first != before && first != after)
                assertTrue("The second curl frame is missing after $initial", second != first && second != after)
            } finally {
                compose.mainClock.autoAdvance = true
            }
            setFlipMode(initial)
            tapTurn(forward = false)
            waitForText("Fixture alpha")
        }
    }

    private fun setFlipMode(mode: InkNovelFlipMode) {
        runBlocking { container.settingsRepository.updatePreferences { it.copy(novelFlipMode = mode) } }
        compose.waitForIdle()
    }

    @Test
    fun settingsStaysOpenWhileScrollingAndFirstIndependentTapWorksAfterTwentyDismissals() {
        openReader()
        repeat(20) { round ->
            jitterTap(0.5f, 0f)
            waitForText("设置")
            compose.onNodeWithText("设置").performClick()
            waitForText("亮度跟随系统")
            val title = "阅读排版与偏好"
            val dialog = compose.onNode(isRoot() and hasAnyDescendant(hasText(title)), useUnmergedTree = true)
            repeat(round % 3) {
                dialog.performTouchInput {
                    swipe(Offset(width * 0.6f, height * 0.88f), Offset(width * 0.6f, height * 0.34f), 150)
                }
            }
            dialog.performTouchInput {
                swipe(Offset(width * 0.6f, height * 0.28f), Offset(width * 0.6f, height * 0.95f), 130)
            }
            waitForText(title, context = "downward fling in settings round ${round + 1}")
            if (round % 3 == 0) {
                runBlocking {
                    container.settingsRepository.updatePreferences {
                        it.copy(fontSizeSp = if (it.fontSizeSp < 20f) 21f else 17f, lineHeightMultiplier = 1.65f)
                    }
                }
            }
            // Finish processing the fling and any live text reflow before dispatching Back.
            compose.waitForIdle()
            when (round % 3) {
                0 -> compose.onNodeWithContentDescription("关闭").performClick()
                1 -> instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
                else -> dialog.performTouchInput { click(Offset(width * 0.50f, height * 0.047f)) }
            }
            try {
                compose.waitUntil(4_000) {
                    compose.onAllNodesWithText(title).fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty()
                }
            } catch (failure: androidx.compose.ui.test.ComposeTimeoutException) {
                val gesture = listOf("close", "back", "scrim")[round % 3]
                val tree = runCatching { dialog.printToString(maxDepth = 4) }.getOrNull()
                throw AssertionError("Settings stayed open after $gesture in round ${round + 1}\n$tree", failure)
            }
            compose.onNodeWithText("Fixture alpha", substring = true).assertExists()
            jitterTap(0.5f, 0f)
            waitForText("目录", context = "first tap after settings round ${round + 1}")
            jitterTap(0.5f, 0f)
            tapTurn(forward = true)
            waitForText("Fixture beta")
            tapTurn(forward = false)
            waitForText("Fixture alpha")
        }
    }

    @Test
    fun delayedNeighborSharesOneRequestAndCurlsBeforePublishingTheTarget() {
        secondChapter.set(SecondChapter.BLOCKED)
        runBlocking { container.settingsRepository.updatePreferences { it.copy(novelFlipMode = InkNovelFlipMode.SIMULATION) } }
        openReader()
        compose.waitUntil(5_000) { secondRequests.get() >= 1 }
        tapTurn(forward = true)
        waitForText("正在加载内容…")
        compose.onNodeWithText("Fixture alpha", substring = true).assertExists()
        compose.onNodeWithText("Fixture beta", substring = true).assertDoesNotExist()
        val before = sampleReaderFrame()
        compose.mainClock.autoAdvance = false
        try {
            releaseSecond.countDown()
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeBy(16)
                compose.onAllNodesWithText("正在加载内容…").fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty()
            }
            compose.mainClock.advanceTimeBy(64)
            val first = sampleReaderFrame()
            compose.mainClock.advanceTimeBy(80)
            val second = sampleReaderFrame()
            assertTrue(first != before)
            assertTrue(second != first && second != before)
            compose.onNodeWithText("Fixture alpha", substring = true).assertExists()
            compose.onNodeWithText("Fixture beta", substring = true).assertDoesNotExist()
            compose.mainClock.advanceTimeBy(600)
        } finally {
            compose.mainClock.autoAdvance = true
            releaseSecond.countDown()
        }
        waitForText("Fixture beta")
        assertEquals(1, secondRequests.get())
    }

    @Test
    fun onlyACommittedChapterUpdatesThePersistedReadingNode() {
        secondChapter.set(SecondChapter.BLOCKED)
        openReader()
        compose.waitUntil(10_000) { localReadingNode() == FIRST && FIRST in chapterOpens }
        tapTurn(forward = true)
        waitForText("正在加载内容…")
        assertEquals(FIRST, localReadingNode())
        jitterTap(0.5f, 0f)
        waitForText("目录")
        releaseSecond.countDown()
        jitterTap(0.5f, 0f)
        assertEquals(FIRST, localReadingNode())
        assertFalse(SECOND in chapterOpens)
        tapTurn(forward = true)
        waitForText("Fixture beta")
        compose.waitUntil(10_000) { localReadingNode() == SECOND && SECOND in chapterOpens }
        assertEquals(listOf(FIRST, SECOND), chapterOpens.toList())
    }

    @Test
    fun offlineNeighborStillAnimatesWhenTheSharedRevalidationFails() {
        secondChapter.set(SecondChapter.BLOCKED_FAILURE)
        container.workRepository.updateCachedNode(workId, SECOND, payload(SECOND, "Beta", "Fixture beta", FIRST, THIRD))
        container.swrCache.markKeyStale(InkCacheKeys.nodeDetail(workId, SECOND))
        setFlipMode(InkNovelFlipMode.SIMULATION)
        openReader()
        compose.waitUntil(5_000) { secondRequests.get() >= 1 }
        tapTurn(forward = true)
        waitForText("正在加载内容…")
        val source = sampleReaderFrame()
        compose.mainClock.autoAdvance = false
        try {
            releaseSecond.countDown()
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeBy(16)
                compose.onAllNodesWithText("正在加载内容…").fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty()
            }
            compose.mainClock.advanceTimeBy(80)
            assertTrue(source != sampleReaderFrame())
            compose.onNodeWithText("Fixture alpha", substring = true).assertExists()
            compose.onNodeWithText("Fixture beta", substring = true).assertDoesNotExist()
            compose.mainClock.advanceTimeBy(600)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        waitForText("Fixture beta")
    }

    @Test
    fun reflowKeepsTheOriginalTextAnchorAndTheFirstTapOpensTheMenu() {
        multipageFirst = true
        openReader(initialBlock = "end_$FIRST")
        jitterTap(0.5f, 0f)
        waitForText("设置")
        compose.onNodeWithText("设置").performClick()
        waitForText("阅读排版与偏好")
        runBlocking {
            container.settingsRepository.updatePreferences {
                it.copy(fontSizeSp = 25f, paragraphGapDp = 17f, horizontalMarginDp = 30f)
            }
        }
        compose.onNodeWithContentDescription("关闭").performClick()
        compose.waitUntil(4_000) {
            compose.onAllNodesWithText("阅读排版与偏好").fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty()
        }
        jitterTap(0.5f, 0f)
        waitForText("目录")
        waitForText("Fixture alpha end")
    }

    private fun localReadingNode(): String? = runBlocking {
        container.settingsRepository.snapshotLocalReadHistory().firstOrNull { it.workId == workId }?.effectiveEpisodeNodeId
    }

    @Test
    fun chapterButtonsLandAtTheStartAndVolumeBackLandsAtTheEnd() {
        multipageFirst = true
        runBlocking {
            container.settingsRepository.updatePreferences {
                it.copy(volumeKeyTurn = true, novelFlipMode = InkNovelFlipMode.SIMULATION)
            }
        }
        openReader()
        jitterTap(0.5f, 0f)
        waitForText("下一章")
        compose.onNodeWithText("下一章").performClick()
        waitForText("Fixture beta")
        jitterTap(0.5f, 0f)
        waitForText("上一章")
        compose.onNodeWithText("上一章").performClick()
        waitForText("Fixture alpha")

        jitterTap(0.5f, 0f)
        waitForText("下一章")
        compose.onNodeWithText("下一章").performClick()
        waitForText("Fixture beta")
        compose.waitUntil(4_000) { volumeBridge.interceptActive }
        assertTrue(volumeBridge.dispatch(-1))
        waitForText("Fixture alpha end")
        assertTrue(volumeBridge.dispatch(1))
        waitForText("Fixture beta")
        assertEquals(1, secondRequests.get())
    }

    @Test
    fun modeChangeCancelsThePendingTurnAndALateResponseCannotPublishIt() {
        secondChapter.set(SecondChapter.BLOCKED)
        openReader()
        tapTurn(forward = true)
        waitForText("正在加载内容…")
        setFlipMode(InkNovelFlipMode.SIMULATION)
        releaseSecond.countDown()
        compose.waitUntil(4_000) {
            compose.onAllNodesWithText("正在加载内容…").fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty()
        }
        compose.onNodeWithText("Fixture alpha", substring = true).assertExists()
        compose.onNodeWithText("Fixture beta", substring = true).assertDoesNotExist()
        tapTurn(forward = true)
        waitForText("Fixture beta")
    }

    @Test
    fun systemAnimationScaleZeroCommitsOnlyOnce() {
        multipageFirst = true
        val scale = shell("settings get global animator_duration_scale").trim()
        shell("settings put global animator_duration_scale 0")
        try {
            setFlipMode(InkNovelFlipMode.SIMULATION)
            openReader()
            val before = sampleReaderFrame()
            compose.mainClock.autoAdvance = false
            try {
                tapTurn(forward = true)
                compose.mainClock.advanceTimeBy(48)
                val first = sampleReaderFrame()
                compose.mainClock.advanceTimeBy(480)
                assertTrue(first != before)
                assertEquals(first, sampleReaderFrame())
                compose.onNodeWithText("全书 ", substring = true).assertExists()
                compose.onNodeWithText("· 2/", substring = true).assertExists()
            } finally {
                compose.mainClock.autoAdvance = true
            }
        } finally {
            shell(if (scale == "null") "settings delete global animator_duration_scale" else "settings put global animator_duration_scale $scale")
        }
    }

    private fun shell(command: String): String =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    @Test
    fun aBannedTargetCannotBeDrawnOrCommitted() {
        secondChapter.set(SecondChapter.BANNED)
        openReader()
        tapTurn(forward = true)
        waitForText("该章节当前禁止查看")
        compose.onNodeWithText("Fixture beta", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Fixture alpha", substring = true).assertExists()
    }

    @Test
    fun aReviewChangeDuringTheTurnRemovesThePreviewBeforeTheNextFrame() {
        secondChapter.set(SecondChapter.BLOCKED)
        setFlipMode(InkNovelFlipMode.SIMULATION)
        openReader()
        tapTurn(forward = true)
        waitForText("正在加载内容…")
        val source = sampleReaderFrame()
        compose.mainClock.autoAdvance = false
        try {
            releaseSecond.countDown()
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeBy(16)
                compose.onAllNodesWithText("正在加载内容…").fetchSemanticsNodes(atLeastOneRootRequired = false).isEmpty()
            }
            compose.mainClock.advanceTimeBy(80)
            assertTrue(source != sampleReaderFrame())
            compose.runOnIdle {
                container.workRepository.updateCachedNode(
                    workId,
                    SECOND,
                    payload(SECOND, "Beta", "Fixture beta", FIRST, THIRD).copy(
                        review = InkNodeReviewStatusDto("BANNED", null),
                    ),
                )
            }
            compose.mainClock.advanceTimeBy(48)
            assertTrue("The restricted preview is still being drawn", source == sampleReaderFrame())
            compose.mainClock.advanceTimeBy(600)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        waitForText("该章节当前禁止查看")
        compose.onNodeWithText("Fixture alpha", substring = true).assertExists()
        compose.onNodeWithText("Fixture beta", substring = true).assertDoesNotExist()
        assertFalse(SECOND in chapterOpens)
    }

    @Test
    fun aLimitedTargetIsHiddenUntilTheExistingConfirmationSucceeds() {
        secondChapter.set(SecondChapter.LIMITED)
        openReader()
        tapTurn(forward = true)
        val confirm = "我已知晓，继续阅读"
        waitForText(confirm)
        compose.onNodeWithText("Fixture beta", substring = true).assertDoesNotExist()
        compose.onNodeWithText(confirm).performClick()
        waitForText("Fixture beta")
    }

    @Test
    fun redirectPayloadIsNeverThePageThatOpens() {
        secondChapter.set(SecondChapter.REDIRECT)
        openReader()
        tapTurn(forward = true)
        waitForText("Fixture gamma")
        compose.onNodeWithText("Fixture beta", substring = true).assertDoesNotExist()
    }

    @Test
    fun bezierFallbackShowsTwoFramesInReducedMotion() {
        multipageFirst = true
        runBlocking { container.settingsRepository.updatePreferences { it.copy(novelFlipMode = InkNovelFlipMode.SIMULATION) } }
        openReader(forceBezier = true, motion = MotionIntensity.REDUCED)
        compose.mainClock.autoAdvance = false
        try {
            val before = sampleReaderFrame()
            tapTurn(forward = true)
            compose.mainClock.advanceTimeBy(48)
            val first = sampleReaderFrame()
            compose.mainClock.advanceTimeBy(32)
            val second = sampleReaderFrame()
            compose.mainClock.advanceTimeBy(240)
            val after = sampleReaderFrame()
            assertTrue(first != before && first != after)
            assertTrue(second != first && second != after)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    private fun sampleReaderFrame(): List<Int> {
        val bitmap = compose.onRoot().captureToImage().toPixelMap()
        return (bitmap.height / 5 until bitmap.height * 4 / 5 step 7).flatMap { y ->
            (0 until bitmap.width step 7).map { x -> bitmap[x, y].toArgb() }
        }
    }

    private fun jitterTap(fraction: Float, drift: Float) {
        compose.onRoot().performTouchInput {
            val start = Offset(width * fraction, height * 0.55f)
            down(start)
            moveTo(start + Offset(drift, 0f), delayMillis = 50)
            up()
        }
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
    fun reverseSwipeCancelsThePendingTurnAndTheNextRequestCanCommit() {
        secondChapter.set(SecondChapter.BLOCKED)
        openReader()
        tapTurn(forward = true)
        waitForText("正在加载内容…")
        compose.onRoot().performTouchInput {
            swipe(Offset(width * 0.25f, height * 0.55f), Offset(width * 0.8f, height * 0.55f), 240)
        }
        waitForText("已是第一章")
        compose.onNodeWithText("正在加载内容…").assertDoesNotExist()
        tapTurn(forward = true)
        releaseSecond.countDown()
        waitForText("Fixture beta")
    }

    @Test
    fun coldDiskLongChapterOpensWithoutANetworkResponse() {
        secondChapter.set(SecondChapter.FAILED)
        runBlocking {
            val writer = IgngSwrCache(contentDiskCache = container.contentDiskCache, cacheScope = this)
            writer.updateSessionStamp(container.swrCache.sessionStamp.value)
            writer.fetchConditional(
                key = InkCacheKeys.nodeDetail(workId, SECOND),
                diskCodec = InkDiskCodecs.chapterNode(workId, SECOND, writer.sessionStamp.value),
            ) {
                Result.success(IgngConditionalFetchResult.Modified(
                    payload(SECOND, "Beta", "Fixture beta", FIRST, THIRD, extraBlocks = 400),
                    etag = null,
                ))
            }.getOrThrow()
        }
        assertNull(container.workRepository.peekNode(workId, SECOND))
        openReader()
        tapTurn(forward = true)
        waitForText("Fixture beta", timeoutMillis = 15_000)
        assertEquals(0, secondRequests.get())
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
        waitForText("Reader closed")
    }

    private fun openReader(
        forceBezier: Boolean = false,
        motion: MotionIntensity = MotionIntensity.FULL,
        initialBlock: String? = null,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalInkVolumeKeyBridge provides volumeBridge, LocalForceBezierPageCurl provides forceBezier) {
                IgngTheme(themeMode = ThemeMode.SYSTEM, motionIntensity = motion, hapticsEnabled = false) {
                    var reading by remember { mutableStateOf(true) }
                    BackHandler(enabled = reading) { reading = false }
                    if (reading) {
                        InkReaderScreen(
                            container = container,
                            workId = workId,
                            initialNodeId = FIRST,
                            initialTargetBlockId = initialBlock,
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
        }
        waitForText(
            if (initialBlock == null) "Fixture alpha" else "Fixture alpha end",
            timeoutMillis = 15_000,
            context = "initial chapter render",
        )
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
        extraBlocks: Int = 0,
    ): InkNodeDetailDto = InkNodeDetailDto(
        accessState = "ALLOW",
        node = InkNodePayloadDto(
            id = id,
            name = name,
            blocks = buildList {
                add(InkBodyBlockDto(id = "paragraph_$id", type = "text", runs = listOf(InkTextRunDto(text))))
                repeat(extraBlocks) { index ->
                    add(InkBodyBlockDto(
                        id = "long_paragraph_$index",
                        type = "text",
                        runs = listOf(InkTextRunDto("合成段落 ${index + 1}。" + "这是用于分页测试的合成段落。".repeat(if (extraBlocks > 100) 4 else 34))),
                    ))
                }
                if (extraBlocks > 0) add(InkBodyBlockDto(
                    id = "end_$id", type = "text", runs = listOf(InkTextRunDto("$text end")),
                ))
            },
        ),
        previous = previous,
        next = next,
    )

    private fun json(body: String): MockResponse = MockResponse()
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private enum class SecondChapter { READY, DELAYED, BLOCKED, BLOCKED_FAILURE, BANNED, LIMITED, REDIRECT, FAILED }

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
