package app.airhand.android.ui.session

import kotlin.math.min

/**
 * 用户选定的放大倍数和画面中心。键盘动画只重新投影这个取景，不把临时居中、贴边
 * 之后的坐标写回来。这样即使某个方向在动画中途完全放得下，收起后也能回到原位。
 */
internal data class VideoViewport(
    val zoom: Float = 1f,
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
) {
    data class Frame(val left: Float, val top: Float, val width: Float, val height: Float)

    fun frame(videoW: Int, videoH: Int, viewW: Int, viewH: Int, bottomInset: Float): Frame {
        val w = viewW.toFloat()
        val h = (viewH - bottomInset.coerceAtLeast(0f)).coerceAtLeast(1f)
        val scale = min(w / videoW, h / videoH) * zoom
        val cw = videoW * scale
        val ch = videoH * scale
        return Frame(
            alignedStart(w, cw, w / 2f - centerX * cw),
            alignedStart(h, ch, h / 2f - centerY * ch),
            cw, ch,
        )
    }

    companion object {
        /** 放得下时居中，放大后拖到边缘就停，不露出额外黑边。 */
        fun alignedStart(space: Float, extent: Float, start: Float): Float =
            if (extent <= space) (space - extent) / 2f else start.coerceIn(space - extent, 0f)
    }
}
