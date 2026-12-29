package com.vian.agent.core.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiTreeParserTest {

    @Test
    fun parseBoundsParsesValidAndRejectsInvalid() {
        val b = UiTreeParser.parseBounds("[88,80][1920,992]")
        assertNotNull(b)
        assertEquals(88, b!!.left)
        assertEquals(80, b.top)
        assertEquals(1920, b.right)
        assertEquals(992, b.bottom)
        assertEquals(1832, b.width)
        assertEquals(912, b.height)
        assertEquals(1004, b.centerX)
        assertEquals(536, b.centerY)
        assertFalse(b.isEmpty)

        assertNull(UiTreeParser.parseBounds("invalid"))
        assertNull(UiTreeParser.parseBounds(""))
        assertTrue(UiBounds(100, 100, 100, 200).isEmpty)
    }

    @Test
    fun parseXmlPrunesContainersExcludesOwnPackageAndPromotesChildLabels() {
        val xml = """
            UI hierchary dumped to: /data/local/tmp/vian_ui_dump.xml
            <?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
            <hierarchy rotation="0">
              <node index="0" text="" resource-id="" class="android.widget.FrameLayout" package="com.sgmw.navi" content-desc="" checkable="false" checked="false" clickable="false" enabled="true" focusable="false" focused="false" scrollable="false" bounds="[0,0][1920,1080]" visible-to-user="true">
                <node index="0" text="" resource-id="com.sgmw.navi:id/btn_search_box" class="android.widget.LinearLayout" package="com.sgmw.navi" content-desc="" checkable="false" checked="false" clickable="true" enabled="true" focusable="true" focused="false" scrollable="false" bounds="[120,100][620,180]" visible-to-user="true">
                  <node index="0" text="去哪儿 &amp; 搜索" resource-id="com.sgmw.navi:id/tv_hint" class="android.widget.TextView" package="com.sgmw.navi" content-desc="" checkable="false" checked="false" clickable="false" enabled="true" focusable="false" focused="false" scrollable="false" bounds="[140,120][400,160]" visible-to-user="true" />
                </node>
                <node index="1" text="隐藏按钮" resource-id="" class="android.widget.Button" package="com.sgmw.navi" content-desc="" checkable="false" checked="false" clickable="true" enabled="true" focusable="false" focused="false" scrollable="false" bounds="[120,200][300,260]" visible-to-user="false" />
                <node index="2" text="零面积" resource-id="" class="android.widget.Button" package="com.sgmw.navi" content-desc="" checkable="false" checked="false" clickable="true" enabled="true" focusable="false" focused="false" scrollable="false" bounds="[120,300][120,300]" visible-to-user="true" />
                <node index="3" text="紧急停止" resource-id="" class="android.widget.Button" package="com.aos.agent" content-desc="" checkable="false" checked="false" clickable="true" enabled="true" focusable="false" focused="false" scrollable="false" bounds="[1600,900][1850,970]" visible-to-user="true" />
                <node index="4" text="请输入目的地" resource-id="com.sgmw.navi:id/et_dest" class="android.widget.EditText" package="com.sgmw.navi" content-desc="" checkable="false" checked="false" clickable="true" enabled="true" focusable="true" focused="true" scrollable="false" bounds="[120,220][820,300]" visible-to-user="true" />
              </node>
            </hierarchy>
        """.trimIndent()

        val snapshot = UiTreeParser.parseXml(
            xml = xml,
            displayWidth = 1920,
            displayHeight = 1080,
            excludePackage = "com.aos.agent",
            timestampMs = 1234L,
        )

        assertEquals("com.sgmw.navi", snapshot.topPackage)
        assertEquals(UiTreeSource.UIAUTOMATOR_ADB, snapshot.source)
        // Own package overlay, invisible node, zero-area node, and empty FrameLayout are pruned.
        assertTrue(snapshot.nodes.none { it.packageName == "com.aos.agent" })
        assertTrue(snapshot.nodes.none { it.text == "隐藏按钮" })
        assertTrue(snapshot.nodes.none { it.text == "零面积" })

        // Sequential 1-based IDs
        assertEquals((1..snapshot.nodes.size).toList(), snapshot.nodes.map { it.id })

        // Clickable container inherited decoded XML child text "去哪儿 & 搜索"
        val searchBox = snapshot.nodes.firstOrNull { it.shortResourceId == "btn_search_box" }
        assertNotNull(searchBox)
        assertEquals("去哪儿 & 搜索", searchBox!!.text)
        assertTrue(searchBox.clickable)

        // EditText automatically flagged as editable
        val editNode = snapshot.nodes.firstOrNull { it.shortResourceId == "et_dest" }
        assertNotNull(editNode)
        assertTrue(editNode!!.editable)
        assertTrue(editNode.focused)

        val formatted = snapshot.toCompactLlmText()
        assertTrue(formatted.contains("app=com.sgmw.navi"))
        assertTrue(formatted.contains("去哪儿 & 搜索"))
        assertTrue(formatted.contains("[click,edit,focus]"))
        assertEquals(snapshot.nodes.size, snapshot.toJson()["nodeCount"]?.toString()?.toInt())
    }

    @Test
    fun signatureStableAcrossMinorJitterAndChangesOnUiTransition() {
        val rawA = listOf(
            UiTreeParser.RawUiNode(
                className = "android.widget.Button",
                packageName = "com.sgmw.navi",
                text = "开始导航",
                bounds = UiBounds(100, 200, 300, 280),
                clickable = true,
            ),
        )
        val rawAJitter = listOf(
            rawA.first().copy(bounds = UiBounds(101, 201, 301, 281)),
        )
        val rawB = listOf(
            rawA.first().copy(text = "结束导航"),
        )

        val snapA = UiTreeParser.buildSnapshot(rawA, topPackage = "com.sgmw.navi")
        val snapAJitter = UiTreeParser.buildSnapshot(rawAJitter, topPackage = "com.sgmw.navi")
        val snapB = UiTreeParser.buildSnapshot(rawB, topPackage = "com.sgmw.navi")

        assertEquals(snapA.signature, snapAJitter.signature)
        assertNotEquals(snapA.signature, snapB.signature)
    }

    @Test
    fun rejectsXmlWithDoctypeEntityDeclaration() {
        val malicious = """
            <?xml version="1.0"?>
            <!DOCTYPE hierarchy [ <!ENTITY xxe "bad"> ]>
            <hierarchy><node text="&xxe;" bounds="[0,0][100,100]" clickable="true"/></hierarchy>
        """.trimIndent()
        val snap = UiTreeParser.parseXml(malicious)
        assertTrue(snap.nodes.isEmpty())
    }

    @Test
    fun mergeAccessibilityServicesPreservesExistingOemService() {
        val oem = "com.aispeech.lyra.daemon/com.aispeech.unit.smartapp.model.AccessibilityActionService"
        val vian = "com.aos.agent/com.vian.agent.system.control.VianAccessibilityService"

        // Appends without overwriting OEM assistant
        val merged = ControlShellUtils.mergeAccessibilityServices(oem, vian)
        assertEquals("$oem:$vian", merged)

        // Idempotent if already present
        assertEquals(merged, ControlShellUtils.mergeAccessibilityServices(merged, vian))

        // Handles null / empty cleanly
        assertEquals(vian, ControlShellUtils.mergeAccessibilityServices("null", vian))
        assertEquals(vian, ControlShellUtils.mergeAccessibilityServices("", vian))
    }

    @Test
    fun parseForegroundWindowExtractsPackageAndActivity() {
        val dump = """
              Display: mDisplayId=0
              mCurrentFocus=Window{dff7dda u0 com.sgmw.navi/com.sgmw.navi.activity.MainActivity}
              mFocusedApp=ActivityRecord{7cc5826 u0 com.sgmw.navi/.activity.MainActivity t416}
        """.trimIndent()

        val (pkg, act) = ControlShellUtils.parseForegroundWindow(dump)
        assertEquals("com.sgmw.navi", pkg)
        assertEquals("com.sgmw.navi.activity.MainActivity", act)
    }
}
