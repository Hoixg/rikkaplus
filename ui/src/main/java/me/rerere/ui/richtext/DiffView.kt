package me.rerere.ui.richtext

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val DiffAddedColor = Color(0xFF4CAF50)
val DiffRemovedColor = Color(0xFFEF5350)

/** unified diff 的增删行数统计 */
data class DiffStats(val additions: Int, val deletions: Int)

fun parseDiffStats(diff: String): DiffStats {
    var additions = 0
    var deletions = 0
    diff.lineSequence().forEach { line ->
        when {
            line.startsWith("+++") || line.startsWith("---") -> {}
            line.startsWith("+") -> additions++
            line.startsWith("-") -> deletions++
        }
    }
    return DiffStats(additions, deletions)
}

/** 单行最多显示的字符数 */
internal const val DIFF_LINE_MAX_CHARS = 1000

/**
 * 截断超长行 (如 base64 资源、压缩过的 JS), 末尾标出省略的字符数
 *
 * Compose 的 Constraints 最多只能表示约 26 万像素的宽度, 整行渲染会在测量时崩溃
 */
internal fun truncateDiffLine(line: String, maxChars: Int = DIFF_LINE_MAX_CHARS): String {
    if (line.length <= maxChars) return line
    // 不从 surrogate pair 中间切开
    val end = if (line[maxChars - 1].isHighSurrogate()) maxChars - 1 else maxChars
    return "${line.substring(0, end)}… +${line.length - end} chars"
}

/**
 * 渲染 unified diff 文本, 按行前缀着色, 支持横向滚动; 纵向滚动由调用方容器提供
 *
 * 超过 [DIFF_LINE_MAX_CHARS] 的行只显示开头部分
 *
 * @param maxLines 最多渲染的行数, 超出部分折叠为一行提示
 * @param showFileHeader 是否渲染开头的 `---`/`+++` 文件头
 * @param wrapLines 让非代码预览在可用宽度内换行
 */
@Composable
fun DiffView(
    diff: String,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    showFileHeader: Boolean = true,
    wrapLines: Boolean = false,
) {
    val sourceLines = remember(diff) { diff.lines() }
    val hasFileHeader = sourceLines.hasFileHeader()
    val allLines = remember(sourceLines, showFileHeader) {
        if (hasFileHeader && !showFileHeader) sourceLines.drop(2) else sourceLines
    }
    val lines = remember(allLines, maxLines) { allLines.take(maxLines) }
    val truncated = allLines.size - lines.size

    val overflow = if (wrapLines) Modifier else Modifier.horizontalScroll(rememberScrollState()).width(IntrinsicSize.Max)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(overflow)
            .padding(vertical = if (wrapLines) 0.dp else 4.dp),
    ) {
        lines.forEachIndexed { index, line ->
            DiffLine(line, isFileHeader = hasFileHeader && showFileHeader && index < 2, wrapLines = wrapLines)
        }
        if (truncated > 0) {
            Text(
                text = "… +$truncated lines",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}

@Composable
private fun DiffLine(line: String, isFileHeader: Boolean, wrapLines: Boolean) {
    val (textColor, background) = when {
        isFileHeader -> MaterialTheme.colorScheme.onSurfaceVariant to Color.Transparent

        line.startsWith("@@") ->
            MaterialTheme.colorScheme.primary to Color.Transparent

        line.startsWith("+") ->
            DiffAddedColor to DiffAddedColor.copy(alpha = 0.12f)

        line.startsWith("-") ->
            DiffRemovedColor to DiffRemovedColor.copy(alpha = 0.12f)

        else ->
            MaterialTheme.colorScheme.onSurface to Color.Transparent
    }
    if (wrapLines && background != Color.Transparent) {
        Row(
            modifier = Modifier.fillMaxWidth().background(background).padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (line.startsWith('+')) "+" else "−",
                color = textColor,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = line.drop(1).ifEmpty { " " },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        return
    }
    Text(
        text = remember(line) { truncateDiffLine(line).ifEmpty { " " } },
        color = textColor,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        softWrap = wrapLines,
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .padding(horizontal = 8.dp),
    )
}

private fun List<String>.hasFileHeader(): Boolean =
    size >= 2 && this[0].startsWith("--- ") && this[1].startsWith("+++ ")
