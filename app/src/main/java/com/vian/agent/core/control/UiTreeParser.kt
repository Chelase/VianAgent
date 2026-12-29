package com.vian.agent.core.control

import java.io.StringReader
import java.security.MessageDigest
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/**
 * Pure-Kotlin UI hierarchy parser & semantic pruner shared by both:
 * - `uiautomator dump` XML over Local ADB ([parseXml])
 * - Live in-process `VianAccessibilityService` traversal ([buildSnapshot])
 */
object UiTreeParser {

    data class RawUiNode(
        val className: String = "",
        val packageName: String = "",
        val text: String = "",
        val contentDesc: String = "",
        val resourceId: String = "",
        val bounds: UiBounds,
        val clickable: Boolean = false,
        val editable: Boolean = false,
        val scrollable: Boolean = false,
        val checkable: Boolean = false,
        val checked: Boolean = false,
        val enabled: Boolean = true,
        val focused: Boolean = false,
        val visibleToUser: Boolean = true,
    )

    private val BOUNDS_REGEX = Regex("""\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]""")
    private val EDITABLE_CLASS_HINTS = listOf(
        "EditText",
        "AutoCompleteTextView",
        "SearchAutoComplete",
        "TextInputEditText",
    )

    fun parseBounds(raw: String?): UiBounds? {
        if (raw.isNullOrBlank()) return null
        val m = BOUNDS_REGEX.find(raw) ?: return null
        val left = m.groupValues[1].toIntOrNull() ?: return null
        val top = m.groupValues[2].toIntOrNull() ?: return null
        val right = m.groupValues[3].toIntOrNull() ?: return null
        val bottom = m.groupValues[4].toIntOrNull() ?: return null
        return UiBounds(left = left, top = top, right = right, bottom = bottom)
    }

    fun parseXml(
        xml: String,
        topPackage: String = "",
        topActivity: String = "",
        displayWidth: Int = 1920,
        displayHeight: Int = 1080,
        excludePackage: String? = null,
        timestampMs: Long = System.currentTimeMillis(),
    ): UiTreeSnapshot {
        val trimmed = extractHierarchyXml(xml)
        if (trimmed.isBlank()) {
            return emptySnapshot(
                topPackage = topPackage,
                topActivity = topActivity,
                displayWidth = displayWidth,
                displayHeight = displayHeight,
                source = UiTreeSource.UIAUTOMATOR_ADB,
                timestampMs = timestampMs,
            )
        }
        // Reject DTD/entity declarations defensively before XML parsing.
        val upper = trimmed.uppercase()
        if (upper.contains("<!DOCTYPE") || upper.contains("<!ENTITY")) {
            return emptySnapshot(
                topPackage = topPackage,
                topActivity = topActivity,
                displayWidth = displayWidth,
                displayHeight = displayHeight,
                source = UiTreeSource.UIAUTOMATOR_ADB,
                timestampMs = timestampMs,
            )
        }

        val rawNodes = mutableListOf<RawUiNode>()
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }

        runCatching {
            val parser = factory.newSAXParser()
            parser.parse(
                InputSource(StringReader(trimmed)),
                object : DefaultHandler() {
                    override fun startElement(
                        uri: String?,
                        localName: String?,
                        qName: String?,
                        attributes: Attributes?,
                    ) {
                        if (qName != "node" || attributes == null) return
                        val bounds = parseBounds(attributes.getValue("bounds")) ?: return
                        val className = attributes.getValue("class").orEmpty()
                        val editableAttr = attributes.getValue("editable")
                        val editable = editableAttr == "true" ||
                            EDITABLE_CLASS_HINTS.any { className.contains(it, ignoreCase = true) }
                        val visibleAttr = attributes.getValue("visible-to-user")
                        val visibleToUser = visibleAttr == null || visibleAttr != "false"

                        rawNodes.add(
                            RawUiNode(
                                className = className,
                                packageName = attributes.getValue("package").orEmpty(),
                                text = attributes.getValue("text").orEmpty().trim(),
                                contentDesc = attributes.getValue("content-desc").orEmpty().trim(),
                                resourceId = attributes.getValue("resource-id").orEmpty().trim(),
                                bounds = bounds,
                                clickable = attributes.getValue("clickable") == "true",
                                editable = editable,
                                scrollable = attributes.getValue("scrollable") == "true",
                                checkable = attributes.getValue("checkable") == "true",
                                checked = attributes.getValue("checked") == "true",
                                enabled = attributes.getValue("enabled") != "false",
                                focused = attributes.getValue("focused") == "true",
                                visibleToUser = visibleToUser,
                            ),
                        )
                    }
                },
            )
        }

        return buildSnapshot(
            rawNodes = rawNodes,
            topPackage = topPackage,
            topActivity = topActivity,
            displayWidth = displayWidth,
            displayHeight = displayHeight,
            source = UiTreeSource.UIAUTOMATOR_ADB,
            excludePackage = excludePackage,
            timestampMs = timestampMs,
        )
    }

    fun buildSnapshot(
        rawNodes: List<RawUiNode>,
        topPackage: String = "",
        topActivity: String = "",
        displayWidth: Int = 1920,
        displayHeight: Int = 1080,
        source: UiTreeSource = UiTreeSource.ACCESSIBILITY,
        excludePackage: String? = null,
        timestampMs: Long = System.currentTimeMillis(),
    ): UiTreeSnapshot {
        val visible = rawNodes.filter { node ->
            if (!node.visibleToUser) return@filter false
            if (!excludePackage.isNullOrBlank() && node.packageName == excludePackage) return@filter false
            if (node.bounds.isEmpty) return@filter false
            if (displayWidth > 0 && displayHeight > 0) {
                val overlapsScreen = node.bounds.right > 0 &&
                    node.bounds.bottom > 0 &&
                    node.bounds.left < displayWidth &&
                    node.bounds.top < displayHeight
                if (!overlapsScreen) return@filter false
            }
            true
        }

        // Promote child text/desc into unlabeled clickable containers so tap_element(id) targets clearly.
        val nonInteractiveLabels = visible.filter {
            !it.clickable && !it.editable && (it.text.isNotBlank() || it.contentDesc.isNotBlank())
        }
        val clickableBounds = visible.filter { it.clickable || it.editable }.map { it.bounds }

        val enriched = visible.map { node ->
            if ((node.clickable || node.checkable) && node.text.isBlank() && node.contentDesc.isBlank()) {
                val childTexts = nonInteractiveLabels
                    .asSequence()
                    .filter { child ->
                        node.bounds.contains(child.bounds) &&
                            clickableBounds.none { inner ->
                                inner != node.bounds &&
                                    node.bounds.contains(inner) &&
                                    inner.contains(child.bounds)
                            }
                    }
                    .map { it.text.ifBlank { it.contentDesc } }
                    .distinct()
                    .take(3)
                    .toList()
                if (childTexts.isNotEmpty()) {
                    node.copy(text = childTexts.joinToString(" / ").take(60))
                } else {
                    node
                }
            } else {
                node
            }
        }

        val kept = mutableListOf<UiTreeNode>()
        val seenKeys = HashSet<String>()

        for (node in enriched) {
            val isInteractive = node.clickable || node.editable || node.scrollable || node.checkable || node.focused
            val hasLabel = node.text.isNotBlank() || node.contentDesc.isNotBlank()
            if (!isInteractive && !hasLabel) continue

            // Filter giant root scrollable containers that carry no label when child items exist.
            val coversAlmostFullScreen = displayWidth > 0 && displayHeight > 0 &&
                node.bounds.width >= (displayWidth * 0.92).toInt() &&
                node.bounds.height >= (displayHeight * 0.92).toInt()
            if (coversAlmostFullScreen && !hasLabel && !node.editable && !node.clickable && !node.scrollable) {
                continue
            }

            val dedupKey = buildString {
                append(node.bounds.left).append(',').append(node.bounds.top).append(',')
                append(node.bounds.right).append(',').append(node.bounds.bottom).append('|')
                append(node.text).append('|').append(node.contentDesc).append('|')
                append(node.clickable).append(',').append(node.editable).append(',')
                append(node.scrollable).append(',').append(node.checkable)
            }
            if (!seenKeys.add(dedupKey)) continue

            kept.add(
                UiTreeNode(
                    id = kept.size + 1,
                    className = node.className,
                    packageName = node.packageName,
                    text = node.text,
                    contentDesc = node.contentDesc,
                    resourceId = node.resourceId,
                    bounds = node.bounds,
                    clickable = node.clickable,
                    editable = node.editable,
                    scrollable = node.scrollable,
                    checkable = node.checkable,
                    checked = node.checked,
                    enabled = node.enabled,
                    focused = node.focused,
                ),
            )
        }

        val resolvedPackage = topPackage.ifBlank {
            kept.asSequence()
                .map { it.packageName }
                .filter { it.isNotBlank() && it != "com.android.systemui" }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
                .orEmpty()
        }

        val signature = computeSignature(resolvedPackage, kept)
        return UiTreeSnapshot(
            topPackage = resolvedPackage,
            topActivity = topActivity,
            displayWidth = displayWidth,
            displayHeight = displayHeight,
            nodes = kept,
            source = source,
            timestampMs = timestampMs,
            signature = signature,
        )
    }

    fun emptySnapshot(
        topPackage: String = "",
        topActivity: String = "",
        displayWidth: Int = 1920,
        displayHeight: Int = 1080,
        source: UiTreeSource = UiTreeSource.NONE,
        timestampMs: Long = System.currentTimeMillis(),
    ): UiTreeSnapshot = UiTreeSnapshot(
        topPackage = topPackage,
        topActivity = topActivity,
        displayWidth = displayWidth,
        displayHeight = displayHeight,
        nodes = emptyList(),
        source = source,
        timestampMs = timestampMs,
        signature = computeSignature(topPackage, emptyList()),
    )

    fun formatForLlm(snapshot: UiTreeSnapshot, maxNodes: Int = 80): String {
        val sb = StringBuilder()
        sb.append("app=").append(snapshot.topPackage.ifBlank { "unknown" })
        if (snapshot.topActivity.isNotBlank()) {
            sb.append(" activity=").append(snapshot.topActivity)
        }
        sb.append(" screen=").append(snapshot.displayWidth).append('x').append(snapshot.displayHeight)
        sb.append(" source=").append(snapshot.source.name)
        sb.append(" nodes=").append(snapshot.nodes.size)
        if (snapshot.nodes.isEmpty()) {
            sb.append("\n(no interactive or labeled UI nodes)")
            return sb.toString()
        }

        val shown = snapshot.nodes.take(maxNodes)
        for (node in shown) {
            sb.append('\n')
            sb.append('#').append(node.id)
            sb.append(" [").append(node.shortClassName).append(']')
            if (node.text.isNotBlank()) {
                sb.append(" \"").append(node.text.replace('\n', ' ').take(60)).append('"')
            }
            if (node.contentDesc.isNotBlank() && node.contentDesc != node.text) {
                sb.append(" desc=\"").append(node.contentDesc.replace('\n', ' ').take(48)).append('"')
            }
            if (node.shortResourceId.isNotBlank()) {
                sb.append(" id=").append(node.shortResourceId.take(40))
            }
            sb.append(" (").append(node.bounds.left).append(',').append(node.bounds.top)
                .append(")-(").append(node.bounds.right).append(',').append(node.bounds.bottom).append(')')
            val flags = buildList {
                if (node.clickable) add("click")
                if (node.editable) add("edit")
                if (node.scrollable) add("scroll")
                if (node.checkable) add(if (node.checked) "checked" else "check")
                if (node.focused) add("focus")
                if (!node.enabled) add("disabled")
            }
            if (flags.isNotEmpty()) {
                sb.append(" [").append(flags.joinToString(",")).append(']')
            }
        }
        if (snapshot.nodes.size > shown.size) {
            sb.append("\n... (").append(snapshot.nodes.size - shown.size).append(" more nodes omitted)")
        }
        return sb.toString()
    }

    internal fun computeSignature(topPackage: String, nodes: List<UiTreeNode>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(topPackage.toByteArray(Charsets.UTF_8))
        digest.update(':'.code.toByte())
        digest.update(nodes.size.toString().toByteArray(Charsets.UTF_8))
        for (node in nodes.take(60)) {
            val line = buildString {
                append('|').append(node.shortClassName)
                append('|').append(node.text.take(32))
                append('|').append(node.contentDesc.take(32))
                append('|').append(node.shortResourceId.take(24))
                // Quantize bounds to 8px buckets to ignore minor 1-2px layout jitter.
                append('|').append(node.bounds.left / 8).append(',').append(node.bounds.top / 8)
                append(',').append(node.bounds.right / 8).append(',').append(node.bounds.bottom / 8)
                if (node.checked) append("|chk")
                if (node.focused) append("|foc")
            }
            digest.update(line.toByteArray(Charsets.UTF_8))
        }
        val bytes = digest.digest()
        val hex = StringBuilder(16)
        for (i in 0 until 8) {
            val v = bytes[i].toInt() and 0xFF
            hex.append(HEX_CHARS[v ushr 4]).append(HEX_CHARS[v and 0x0F])
        }
        return hex.toString()
    }

    private fun extractHierarchyXml(raw: String): String {
        val start = raw.indexOf("<?xml").takeIf { it >= 0 } ?: raw.indexOf("<hierarchy")
        if (start < 0) return ""
        val end = raw.lastIndexOf("</hierarchy>")
        return if (end >= start) {
            raw.substring(start, end + "</hierarchy>".length)
        } else {
            raw.substring(start).trim()
        }
    }

    private const val HEX_CHARS = "0123456789abcdef"
}
