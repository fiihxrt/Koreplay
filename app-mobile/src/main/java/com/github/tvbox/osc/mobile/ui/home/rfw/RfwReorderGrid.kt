package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * PeekReorderGrid（壳子扩展）：可长按拖动换位置的瓷砖网格，个人中枢抽屉快捷入口用。
 *
 *   PeekReorderGrid(
 *     columns: 4,
 *     onReorder: event "quickReorder" {},   // 松手派发，带 from / to 两个下标参数
 *     children: [ ...for entry in data.home.quickEntries: HubQuickTile(entry: entry) ],
 *   )
 *
 * 孩子按 columns 列等宽排满（最后一行不满不留空位给假瓷砖，行高按该行最高孩子）；
 * 点按照常落到孩子自己的 GestureDetector，长按后拖动瓷砖跟手浮起放大，
 * 松手按瓷砖中心落在哪一格派发 onReorder，宿主改顺序落盘后 data 重算、网格重排。
 */
@Composable
internal fun RfwReorderGrid(e: RfwElement, modifier: Modifier) {
    val columns = (e.int("columns") ?: 4).coerceAtLeast(1)
    val children = e.children()
    val ignore = LocalRfwIgnorePointer.current || LocalRfwInspector.current != null || LocalRfwStatic.current
    val dispatch by rememberUpdatedState(LocalRfwEvents.current)
    val onReorder by rememberUpdatedState(e.event("onReorder"))
    val haptic = LocalHapticFeedback.current

    var dragging by remember { mutableIntStateOf(-1) }
    var dragOffset by remember { androidx.compose.runtime.mutableStateOf(Offset.Zero) }
    // 孩子尺寸在布局阶段量出来，拖动算落点要用；瓷砖等高时就是一行高。
    // 用普通数组存，不在布局阶段写 snapshot 状态免得触发重组循环
    val cellSizePx = remember { FloatArray(2) }
    val count by rememberUpdatedState(children.size)

    BoxWithConstraints(modifier) {
        val cellWidth = maxWidth / columns
        Layout(
            contents = children.mapIndexed { index, child ->
                @Composable {
                    val isDragging = dragging == index
                    Box(
                        Modifier
                            .width(cellWidth)
                            .zIndex(if (isDragging) 1f else 0f)
                            .offset {
                                if (isDragging) IntOffset(dragOffset.x.roundToInt(), dragOffset.y.roundToInt())
                                else IntOffset.Zero
                            }
                            .graphicsLayer {
                                if (isDragging) {
                                    scaleX = 1.08f
                                    scaleY = 1.08f
                                    alpha = 0.95f
                                    shadowElevation = 12f
                                }
                            }
                            .then(
                                if (ignore || onReorder == null) Modifier
                                else Modifier.pointerInput(index, columns) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            dragging = index
                                            dragOffset = Offset.Zero
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragOffset += amount
                                        },
                                        onDragEnd = {
                                            val to = rfwReorderTarget(
                                                from = index,
                                                offsetX = dragOffset.x,
                                                offsetY = dragOffset.y,
                                                cellWidth = cellSizePx[0],
                                                cellHeight = cellSizePx[1],
                                                columns = columns,
                                                count = count,
                                            )
                                            dragging = -1
                                            dragOffset = Offset.Zero
                                            if (to != index) {
                                                onReorder?.let {
                                                    dispatch(
                                                        it.copy(
                                                            arguments = it.arguments + mapOf(
                                                                "from" to index.toLong(),
                                                                "to" to to.toLong(),
                                                            ),
                                                        ),
                                                    )
                                                }
                                            }
                                        },
                                        onDragCancel = {
                                            dragging = -1
                                            dragOffset = Offset.Zero
                                        },
                                    )
                                },
                            ),
                    ) {
                        RfwNode(child)
                    }
                }
            },
        ) { groups, constraints ->
            val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
            val cellW = if (columns > 0) width / columns else width
            val placeables = groups.map { group ->
                group.firstOrNull()?.measure(
                    androidx.compose.ui.unit.Constraints(
                        minWidth = cellW, maxWidth = cellW,
                        minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity,
                    ),
                )
            }
            val rows = if (placeables.isEmpty()) 0 else (placeables.size + columns - 1) / columns
            val rowHeights = IntArray(rows) { row ->
                (row * columns until minOf((row + 1) * columns, placeables.size))
                    .maxOfOrNull { placeables[it]?.height ?: 0 } ?: 0
            }
            cellSizePx[0] = cellW.toFloat()
            cellSizePx[1] = (rowHeights.maxOrNull() ?: 0).toFloat()
            layout(width, rowHeights.sum()) {
                var y = 0
                for (row in 0 until rows) {
                    for (col in 0 until columns) {
                        val index = row * columns + col
                        if (index >= placeables.size) break
                        placeables[index]?.place(col * cellW, y)
                    }
                    y += rowHeights[row]
                }
            }
        }
    }
}

/** 拖动落点：以瓷砖中心（原格中心 + 拖动偏移）落在哪一格为准，夹在现有瓷砖范围内 */
internal fun rfwReorderTarget(
    from: Int,
    offsetX: Float,
    offsetY: Float,
    cellWidth: Float,
    cellHeight: Float,
    columns: Int,
    count: Int,
): Int {
    if (count <= 0 || columns <= 0 || cellWidth <= 0f || cellHeight <= 0f) return from
    val fromCol = from % columns
    val fromRow = from / columns
    val centerX = (fromCol + 0.5f) * cellWidth + offsetX
    val centerY = (fromRow + 0.5f) * cellHeight + offsetY
    val col = floor(centerX / cellWidth).toInt().coerceIn(0, columns - 1)
    val maxRow = (count - 1) / columns
    val row = floor(centerY / cellHeight).toInt().coerceIn(0, maxRow)
    return (row * columns + col).coerceIn(0, count - 1)
}
