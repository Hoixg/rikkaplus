package me.rerere.rikkahub.data.ai.tools

import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart
import me.rerere.rikkahub.data.ai.tools.local.buildPhoneUseTool
import me.rerere.rikkahub.data.ai.tools.local.phoneUseActionOf
import me.rerere.rikkahub.phoneuse.PhoneApp
import me.rerere.rikkahub.phoneuse.PhoneController
import me.rerere.rikkahub.phoneuse.PhoneElement
import me.rerere.rikkahub.phoneuse.PhoneKey
import me.rerere.rikkahub.phoneuse.PhoneScreen
import me.rerere.rikkahub.phoneuse.PhoneUseManager
import me.rerere.rikkahub.phoneuse.PhoneUseRecoveryResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val RIKKAPLUS_PACKAGE = "io.github.hoixg.rikkaplus"

class PhoneUseToolTest {
    private val manager = PhoneUseManager()
    private val controller = FakeController(manager)
    private var floatingWindowOn = true
    private var checkedInSystem = false
    private var recovery = PhoneUseRecoveryResult.Disabled
    private var recoveryCalls = 0
    private val tool: Tool = buildPhoneUseTool(
        manager = manager,
        saveScreenshot = { "file:///screenshot.jpg" },
        isFloatingWindowOn = { floatingWindowOn },
        isCheckedInSystem = { checkedInSystem },
        recoverService = {
            recoveryCalls++
            recovery
        },
    )

    private suspend fun call(build: JsonObjectBuilder.() -> Unit): String =
        tool.execute(buildJsonObject(build)).filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }

    @Test
    fun `fails with guidance when the accessibility service is off`() = runTest {
        val error = runCatching { call { put("action", "observe") } }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("not enabled"))
    }

    @Test
    fun `explains a service stopped by the system while still checked in settings`() = runTest {
        checkedInSystem = true
        val error = runCatching { call { put("action", "observe") } }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("turn it off and on again"))
    }

    @Test
    fun `waits for a service that is still connecting`() = runTest {
        checkedInSystem = true
        launch {
            delay(500)
            manager.attach(controller)
        }
        assertTrue(call { put("action", "observe") }.isNotEmpty())
    }

    @Test
    fun `restores a disabled service and runs the pending action after it attaches`() = runTest {
        recovery = PhoneUseRecoveryResult.Requested
        launch {
            delay(100)
            manager.attach(controller)
        }
        assertTrue(call { put("action", "observe") }.contains("App: Demo"))
        assertEquals(1, recoveryCalls)
        call { put("action", "observe") }
        assertEquals(1, recoveryCalls)
    }

    @Test
    fun `restarts a stopped service only after waiting for its normal connection`() = runTest {
        checkedInSystem = true
        recovery = PhoneUseRecoveryResult.Requested
        launch {
            delay(2500)
            manager.attach(controller)
        }
        assertTrue(call { put("action", "observe") }.contains("App: Demo"))
        assertEquals(1, recoveryCalls)
    }

    @Test
    fun `reports when Shizuku is unavailable or the restored service never attaches`() = runTest {
        recovery = PhoneUseRecoveryResult.ShizukuUnavailable
        var error = runCatching { call { put("action", "observe") } }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("needs Shizuku"))
        recovery = PhoneUseRecoveryResult.Requested
        error = runCatching { call { put("action", "observe") } }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("did not reconnect"))
        assertEquals(2, recoveryCalls)
    }

    @Test
    fun `refuses to run while the floating window is off`() = runTest {
        manager.attach(controller)
        floatingWindowOn = false
        val error = runCatching {
            call {
                put("action", "press")
                put("key", "home")
            }
        }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("floating window"))
        assertTrue(controller.keys.isEmpty())
        assertEquals(0, recoveryCalls)
    }

    @Test
    fun `observe lists elements on the grid`() = runTest {
        manager.attach(controller)
        val output = call { put("action", "observe") }
        assertTrue(output.contains("App: Demo (com.demo)"))
        // 中心 (540,1200) 在 1080x2400 的屏幕上是网格的 (500,500)
        assertTrue(output.contains("[0] Button \"Send\" clickable @(500,500)"))
        assertTrue(output.contains("[1] EditText \"Message\" editable focused @(250,900)"))
        // 没有文字的元素用资源 ID 说明用途，有文字的不带
        assertTrue(output.contains("[2] ImageView #btn_more clickable @(879,62)"))
        assertFalse(output.contains("ignored_when_labeled"))
    }

    @Test
    fun `tap on element hits its center in pixels while overlays yield`() = runTest {
        manager.attach(controller)
        call { put("action", "observe") }
        val output = call {
            put("action", "tap")
            put("element", 0)
        }
        assertEquals(listOf(540f, 1200f, 540f, 1200f), controller.gestures.single())
        assertEquals(listOf(true), controller.actingDuringGesture)
        assertFalse(manager.acting.value)
        // 结果直接带回操作后的界面
        assertTrue(output.startsWith("tap done."))
        assertTrue(output.contains("Elements"))
    }

    @Test
    fun `tap by grid coordinates converts to pixels`() = runTest {
        manager.attach(controller)
        // 模型有时把数字写成字符串
        call {
            put("action", "tap")
            put("x", "250")
            put("y", 750)
        }
        assertEquals(listOf(270f, 1800f, 270f, 1800f), controller.gestures.single())
    }

    @Test
    fun `scroll down moves the finger up`() = runTest {
        manager.attach(controller)
        call {
            put("action", "scroll")
            put("direction", "down")
        }
        val (fromX, fromY, toX, toY) = controller.gestures.single()
        assertEquals(fromX, toX)
        assertTrue(fromY > toY)
    }

    @Test
    fun `stale element index is rejected`() = runTest {
        manager.attach(controller)
        call { put("action", "observe") }
        val error = runCatching {
            call {
                put("action", "tap")
                put("element", 9)
            }
        }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("Observe the screen again"))
        assertTrue(controller.gestures.isEmpty())
    }

    @Test
    fun `can open read and operate RikkaPlus itself`() = runTest {
        manager.attach(controller)
        controller.visible = listOf(RIKKAPLUS_PACKAGE)
        assertTrue(call { put("action", "list_apps") }.contains("RikkaPlus ($RIKKAPLUS_PACKAGE)"))
        call {
            put("action", "open_app")
            put("app", RIKKAPLUS_PACKAGE)
        }
        assertEquals(listOf(RIKKAPLUS_PACKAGE), controller.opened)
        assertTrue(call { put("action", "observe") }.contains("App: RikkaPlus ($RIKKAPLUS_PACKAGE)"))
        val screenshot = tool.execute(buildJsonObject { put("action", "screenshot") })
        assertEquals("file:///screenshot.jpg", screenshot.filterIsInstance<UIMessagePart.Image>().single().url)
        call {
            put("action", "tap")
            put("element", 0)
        }
        assertEquals(1, controller.gestures.size)
        call {
            put("action", "type")
            put("element", 1)
            put("text", "test")
        }
        assertEquals(listOf(1 to "test"), controller.texts)
        call {
            put("action", "press")
            put("key", "back")
        }
        assertEquals(listOf(PhoneKey.BACK), controller.keys)
    }

    @Test
    fun `Alipay and WeChat can be listed opened read and operated while other blocked apps remain unavailable`() = runTest {
        manager.attach(controller)
        val apps = call { put("action", "list_apps") }
        assertTrue(apps.contains("Alipay"))
        assertTrue(apps.contains("WeChat"))
        assertFalse(apps.contains("UnionPay"))
        val allowedApps = listOf("Alipay" to "com.eg.android.AlipayGphone", "WeChat" to "com.tencent.mm")
        allowedApps.forEach { (name, packageName) ->
            call {
                put("action", "open_app")
                put("app", name)
            }
            assertEquals(packageName, controller.opened.last())
            controller.visible = listOf(packageName)
            assertTrue(call { put("action", "observe") }.contains("Send"))
            assertTrue(tool.execute(buildJsonObject { put("action", "screenshot") }).any { it is UIMessagePart.Image })
            call {
                put("action", "tap")
                put("element", 0)
            }
            call {
                put("action", "type")
                put("element", 1)
                put("text", "hi")
            }
        }
        assertEquals(2, controller.gestures.size)
        assertEquals(listOf(1 to "hi", 1 to "hi"), controller.texts)
        val error = runCatching {
            call {
                put("action", "open_app")
                put("app", "UnionPay")
            }
        }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("blocked"))
        assertEquals(allowedApps.map { it.second }, controller.opened)
    }

    @Test
    fun `inside a blocked app nothing is read or operated but leaving works`() = runTest {
        manager.attach(controller)
        call { put("action", "observe") }
        // 从别的应用跳转进了云闪付
        controller.visible = listOf("com.unionpay")
        listOf("observe", "screenshot", "tap").forEach { action ->
            val error = runCatching {
                call {
                    put("action", action)
                    put("element", 0)
                }
            }.exceptionOrNull()
            assertTrue(action, error!!.message!!.contains("blocked"))
        }
        assertTrue(controller.gestures.isEmpty())

        // 返回可以用，但结果里不带云闪付界面的内容
        val output = call {
            put("action", "press")
            put("key", "back")
        }
        assertEquals(listOf(PhoneKey.BACK), controller.keys)
        assertTrue(output.contains("blocked"))
        assertFalse(output.contains("Send"))
    }

    @Test
    fun `a blocked app that is visible but not on top still blocks everything`() = runTest {
        manager.attach(controller)
        // 分屏或下拉通知栏：最上层是别的应用，云闪付的界面还在屏幕上
        controller.visible = listOf("com.android.systemui", "com.unionpay")
        listOf("observe", "screenshot", "tap").forEach { action ->
            val error = runCatching {
                call {
                    put("action", action)
                    put("x", 500)
                    put("y", 500)
                }
            }.exceptionOrNull()
            assertTrue(action, error!!.message!!.contains("blocked"))
        }
        assertTrue(controller.gestures.isEmpty())

        // 操作之后才出现的也不把界面交给模型
        controller.visible = listOf("com.demo")
        controller.afterGesture = { controller.visible = listOf("com.demo", "com.unionpay") }
        val output = call {
            put("action", "tap")
            put("x", 500)
            put("y", 500)
        }
        assertTrue(output.contains("blocked"))
        assertFalse(output.contains("Send"))
    }

    @Test
    fun `type with submit sets text then presses enter`() = runTest {
        manager.attach(controller)
        call { put("action", "observe") }
        call {
            put("action", "type")
            put("element", 1)
            put("text", "hi")
            put("submit", true)
        }
        assertEquals(listOf(1 to "hi"), controller.texts)
        assertEquals(listOf(PhoneKey.ENTER), controller.keys)
    }

    @Test
    fun `action name is read from complete input only`() {
        assertEquals("tap", phoneUseActionOf("""{"action":"tap","element":3}"""))
        assertNull(phoneUseActionOf("""{"action":"ta"""))
        assertNull(phoneUseActionOf(""))
    }

    private class FakeController(private val manager: PhoneUseManager) : PhoneController {
        val gestures = mutableListOf<List<Float>>()
        val actingDuringGesture = mutableListOf<Boolean>()
        val keys = mutableListOf<PhoneKey>()
        val texts = mutableListOf<Pair<Int?, String>>()
        val opened = mutableListOf<String>()
        var afterGesture: () -> Unit = {}

        // 最上层的在前
        var visible = listOf("com.demo")

        override fun visiblePackages() = visible.toSet()

        override suspend fun captureScreen() = PhoneScreen(
            packageName = visible.first(),
            packages = visible.toSet(),
            appLabel = if (visible.first() == RIKKAPLUS_PACKAGE) "RikkaPlus" else "Demo",
            width = 1080,
            height = 2400,
            keyboardVisible = false,
            elements = listOf(
                element(0, "Button", "Send", 440, 1100, 640, 1300, clickable = true),
                element(1, "EditText", "Message", 0, 2100, 540, 2220, editable = true, focused = true),
                element(2, "ImageView", "", 900, 100, 1000, 200, clickable = true, resourceId = "btn_more"),
            ),
            truncated = false,
        )

        override suspend fun screenshot(maxSide: Int) = ByteArray(0)

        override suspend fun gesture(fromX: Float, fromY: Float, toX: Float, toY: Float, durationMs: Long): Boolean {
            gestures += listOf(fromX, fromY, toX, toY)
            afterGesture()
            actingDuringGesture += manager.acting.value
            return true
        }

        override suspend fun setText(elementIndex: Int?, text: String): Boolean {
            texts += elementIndex to text
            return true
        }

        override suspend fun pressKey(key: PhoneKey): Boolean {
            keys += key
            return true
        }

        override fun listApps() = listOf(
            PhoneApp("com.demo", "Demo App"),
            PhoneApp(RIKKAPLUS_PACKAGE, "RikkaPlus"),
            PhoneApp("com.eg.android.AlipayGphone", "Alipay"),
            PhoneApp("com.tencent.mm", "WeChat"),
            PhoneApp("com.unionpay", "UnionPay"),
        )

        override fun openApp(packageName: String): Boolean {
            opened += packageName
            return true
        }

        private fun element(
            index: Int,
            className: String,
            label: String,
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
            clickable: Boolean = false,
            editable: Boolean = false,
            focused: Boolean = false,
            resourceId: String? = "ignored_when_labeled",
        ) = PhoneElement(
            index, className, label, resourceId, left, top, right, bottom, clickable, editable, false, null, focused,
        )
    }
}
