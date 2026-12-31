package com.ambiance.hycross.ui.theme

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.min

/**
 * Corners that flow into their sides instead of starting at a point: the bend begins half a radius earlier and is
 * tightest in the middle, as on a pebble. Where a side is too short for that (a capsule), plain round ones.
 */
class Smooth(topStart: CornerSize, topEnd: CornerSize = topStart, bottomEnd: CornerSize = topStart, bottomStart: CornerSize = topStart) :
    CornerBasedShape(topStart, topEnd, bottomEnd, bottomStart) {

    constructor(r: Dp) : this(CornerSize(r))
    /** Round above, square below: a sheet. */
    constructor(top: Dp, bottom: Dp) : this(CornerSize(top), CornerSize(top), CornerSize(bottom), CornerSize(bottom))

    override fun copy(topStart: CornerSize, topEnd: CornerSize, bottomEnd: CornerSize, bottomStart: CornerSize) =
        Smooth(topStart, topEnd, bottomEnd, bottomStart)

    override fun createOutline(size: Size, topStart: Float, topEnd: Float, bottomEnd: Float, bottomStart: Float, layoutDirection: LayoutDirection): Outline {
        val most = maxOf(maxOf(topStart, topEnd), maxOf(bottomEnd, bottomStart))
        if (most * REACH > min(size.width, size.height) / 2) {
            fun r(v: Float) = CornerRadius(v, v)
            return Outline.Rounded(RoundRect(size.toRect(), r(topStart), r(topEnd), r(bottomEnd), r(bottomStart)))
        }
        val w = size.width
        val h = size.height
        val p = Path()
        // Each corner in radii from its own point, first along the side it comes from
        fun corner(r: Float, at: (Float, Float) -> Pair<Float, Float>) {
            fun x(a: Float, b: Float) = at(a * r, b * r).first
            fun y(a: Float, b: Float) = at(a * r, b * r).second
            fun curve(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) = p.cubicTo(x(a, b), y(a, b), x(c, d), y(c, d), x(e, f), y(e, f))
            p.lineTo(x(REACH, 0f), y(REACH, 0f))
            curve(1.0885f, 0f, 0.8684f, 0f, 0.6699f, 0.0655f)
            p.lineTo(x(0.6315f, 0.0749f), y(0.6315f, 0.0749f))
            curve(0.3728f, 0.1691f, 0.1691f, 0.3728f, 0.0749f, 0.6315f)
            curve(0f, 0.8684f, 0f, 1.0885f, 0f, REACH)
        }
        p.moveTo(topStart * REACH, 0f)
        corner(topEnd) { along, off -> w - along to off }
        corner(bottomEnd) { along, off -> w - off to h - along }
        corner(bottomStart) { along, off -> along to h - off }
        corner(topStart) { along, off -> off to along }
        p.close()
        return Outline.Generic(p)
    }

    private companion object {
        const val REACH = 1.5287f
    }
}
