// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A rectangle in pixels; contains() is half-open like Android's views: [left, right) × [top, bottom) */
data class PxRect(val left: Float, val top: Float, val right: Float, val bottom: Float)
{
	val width get() = right - left
	val height get() = bottom - top
	val centerX get() = (left + right) * 0.5f
	val centerY get() = (top + bottom) * 0.5f
	val isEmpty get() = right <= left || bottom <= top

	fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom

	fun offset(dx: Float, dy: Float) = PxRect(left + dx, top + dy, right + dx, bottom + dy)

	fun inset(l: Float, t: Float, r: Float, b: Float) = PxRect(left + l, top + t, right - r, bottom - b)

	/** Squared distance from the centre, the old controls' rule for overlapping buttons */
	fun centerDistanceSq(x: Float, y: Float): Float
	{
		val dx = x - centerX
		val dy = y - centerY
		return dx * dx + dy * dy
	}

	companion object
	{
		val EMPTY = PxRect(0f, 0f, 0f, 0f)
	}
}

/** The screen area the controls are laid out in */
data class Viewport(val width: Int, val height: Int, val density: Float)

/** An element placed on the screen */
class ResolvedElement(
	val element: ControlElement,
	/** Where it reacts to touches */
	val rect: PxRect,
	/** Where its picture is drawn */
	val drawRect: PxRect,
	/** FACE: the touch areas of the four buttons, in FaceButton order */
	val faceRects: List<PxRect> = emptyList(),
	/** FACE: where the four pictures are drawn */
	val faceDrawRects: List<PxRect> = emptyList(),
	/** STICK: how far the handle goes, and its size */
	val stickRadius: Float = 0f,
	val handleRadius: Float = 0f)
{
	val id get() = element.id
	val type get() = element.type
}

object LayoutResolver
{
	/** Like Android's getDimensionPixelSize: rounded, and at least 1 px for anything not zero */
	internal fun sizePx(dp: Float, pxPerDp: Float): Float
	{
		if(!(dp > 0f) || !(pxPerDp > 0f))
			return 0f
		val v = (dp * pxPerDp + 0.5f).toInt()
		return if(v == 0) 1f else v.toFloat()
	}

	/** Rounds half up, as the layouts placed views */
	internal fun roundPx(v: Float) = floor(v + 0.5f)

	/**
	 * An anchor's offset in pixels: at the edges it was a margin (rounded like one), in the middle
	 * it was half of a margin on one side.
	 */
	internal fun offsetPx(anchor: Anchor, pxPerDp: Float): Float
	{
		val sign = if(anchor.offsetDp < 0f) -1f else 1f
		val magnitude = abs(anchor.offsetDp)
		return if(anchor.fraction == 0f || anchor.fraction == 1f)
			sign * sizePx(magnitude, pxPerDp)
		else
			sign * sizePx(magnitude * 2f, pxPerDp) * 0.5f
	}

	/** Start of an element of [size] px on an axis of [viewSize] px */
	private fun position(anchor: Anchor, size: Float, viewSize: Int, pxPerDp: Float): Float =
		roundPx(anchor.fraction * viewSize + offsetPx(anchor, pxPerDp) - anchor.fraction * size)

	fun resolve(layout: ControlLayout, viewport: Viewport): List<ResolvedElement> =
		layout.elements.map { resolve(it, layout.scale, viewport) }

	fun resolve(element: ControlElement, layoutScale: Float, viewport: Viewport): ResolvedElement
	{
		val pxPerDp = viewport.density * layoutScale
		val fill = element.fill
		val rect = if(viewport.width <= 0 || viewport.height <= 0 || !(pxPerDp > 0f))
			PxRect.EMPTY
		else if(fill != null)
			fillRect(fill, viewport, pxPerDp)
		else
			placedRect(element, viewport, pxPerDp)
		return when(element.type)
		{
			ElementType.FACE -> resolveFace(element, rect, pxPerDp)
			ElementType.STICK -> resolveStick(element, rect, pxPerDp)
			else -> ResolvedElement(element, rect, drawRect(element, rect, pxPerDp))
		}
	}

	private fun fillRect(fill: Fill, viewport: Viewport, pxPerDp: Float): PxRect
	{
		val left = roundPx(fill.xFrom * viewport.width)
		val right = roundPx(fill.xTo * viewport.width)
		val top = roundPx(fill.yFrom.fraction * viewport.height + offsetPx(fill.yFrom, pxPerDp))
			.coerceIn(0f, viewport.height.toFloat())
		val bottom = viewport.height.toFloat()
		if(right <= left || bottom <= top)
			return PxRect(left, top, left, top)
		return PxRect(left, top, right, bottom)
	}

	private fun placedRect(element: ControlElement, viewport: Viewport, pxPerDp: Float): PxRect
	{
		var width = sizePx(element.widthDp, pxPerDp)
		var height = when(element.type)
		{
			// The ratio follows the rounded width, as the old layout's dimension ratio did
			ElementType.TOUCHPAD -> roundPx(width * DefaultLayout.TOUCHPAD_RATIO)
			else -> sizePx(element.heightDp, pxPerDp)
		}
		if(width <= 0f || height <= 0f)
			return PxRect.EMPTY
		// Too big for the screen (a small window): smaller, same shape
		if(width > viewport.width || height > viewport.height)
		{
			val f = min(viewport.width / width, viewport.height / height)
			width = floor(width * f)
			height = floor(height * f)
		}
		val left = position(element.x, width, viewport.width, pxPerDp)
			.coerceIn(0f, viewport.width - width)
		val top = position(element.y, height, viewport.height, pxPerDp)
			.coerceIn(0f, viewport.height - height)
		return PxRect(left, top, left + width, top + height)
	}

	/** The element's size compared to its default size, which the picture's insets follow */
	private fun sizeRatio(element: ControlElement): Pair<Float, Float>
	{
		val default = DefaultLayout.element(element.id)
		if(default == null || default.fill != null || default.widthDp <= 0f || default.heightDp <= 0f)
			return 1f to 1f
		return element.widthDp / default.widthDp to element.heightDp / default.heightDp
	}

	private fun insetsPx(insets: InsetsDp, rx: Float, ry: Float, pxPerDp: Float) = floatArrayOf(
		sizePx(insets.left * rx, pxPerDp),
		sizePx(insets.top * ry, pxPerDp),
		sizePx(insets.right * rx, pxPerDp),
		sizePx(insets.bottom * ry, pxPerDp))

	private fun drawRect(element: ControlElement, rect: PxRect, pxPerDp: Float): PxRect
	{
		val insets = when(element.type)
		{
			ElementType.BUTTON -> BuiltinButton.forId(element.id)?.insets ?: InsetsDp.ZERO
			ElementType.DPAD -> DefaultLayout.DPAD_INSETS
			else -> InsetsDp.ZERO
		}
		val (rx, ry) = sizeRatio(element)
		val shrink = shrinkFactor(element, rect, pxPerDp)
		val i = insetsPx(insets, rx * shrink, ry * shrink, pxPerDp)
		return rect.inset(i[0], i[1], i[2], i[3])
	}

	/** How much a too big element was made smaller to fit the screen */
	private fun shrinkFactor(element: ControlElement, rect: PxRect, pxPerDp: Float): Float
	{
		val full = sizePx(element.widthDp, pxPerDp)
		if(full <= 0f || rect.width >= full)
			return 1f
		return rect.width / full
	}

	private fun resolveFace(element: ControlElement, rect: PxRect, pxPerDp: Float): ResolvedElement
	{
		val (rx, ry) = sizeRatio(element)
		val shrink = shrinkFactor(element, rect, pxPerDp)
		val sx = rx * shrink
		val sy = ry * shrink
		// Each button covers half of the cluster towards its side (88 of 176 dp), across the full other side
		// At least half of the cluster, so no line between them is left without a button (it could, by
		// rounding, at sizes the old layout never had)
		val halfW = max(sizePx(DefaultLayout.FACE_SIZE_DP * 0.5f * sx, pxPerDp), ceil(rect.width * 0.5f))
		val halfH = max(sizePx(DefaultLayout.FACE_SIZE_DP * 0.5f * sy, pxPerDp), ceil(rect.height * 0.5f))
		val l = rect.left
		val t = rect.top
		val r = rect.right
		val b = rect.bottom
		val touch = listOf(
			PxRect(l, b - halfH, r, b),     // cross: bottom
			PxRect(r - halfW, t, r, b),     // moon: right
			PxRect(l, t, r, t + halfH),     // pyramid: top
			PxRect(l, t, l + halfW, b))     // box: left
		val draw = FaceButton.values().mapIndexed { i, button ->
			val ins = insetsPx(DefaultLayout.faceInsets(button), sx, sy, pxPerDp)
			touch[i].inset(ins[0], ins[1], ins[2], ins[3])
		}
		return ResolvedElement(element, rect, rect, faceRects = touch, faceDrawRects = draw)
	}

	private fun resolveStick(element: ControlElement, rect: PxRect, pxPerDp: Float): ResolvedElement
	{
		val config = element.stick ?: StickConfig(StickMode.FLOATING)
		return when(config.mode)
		{
			StickMode.FLOATING -> {
				// Like the old stick: the sizes in dp, not rounded
				val radius = config.radiusDp * pxPerDp
				ResolvedElement(element, rect, rect, stickRadius = radius, handleRadius = radius * StickConfig.HANDLE_RATIO)
			}
			StickMode.FIXED -> {
				val size = min(rect.width, rect.height)
				ResolvedElement(element, rect, rect,
					stickRadius = size * StickConfig.FIXED_RADIUS_FRACTION,
					handleRadius = size * StickConfig.FIXED_HANDLE_FRACTION)
			}
		}
	}

	/**
	 * The anchors that put an element of this rect where it is, choosing for each axis the nearest of
	 * start, middle and end (by its centre), so it keeps its distance to that edge on other screens.
	 */
	fun anchorsFor(rect: PxRect, viewport: Viewport, layoutScale: Float): Pair<Anchor, Anchor>
	{
		val pxPerDp = viewport.density * layoutScale
		if(!(pxPerDp > 0f) || viewport.width <= 0 || viewport.height <= 0)
			return Anchor(0f, 0f) to Anchor(0f, 0f)
		fun axis(start: Float, size: Float, viewSize: Int): Anchor
		{
			val center = start + size * 0.5f
			val fraction = when
			{
				center < viewSize / 3f -> 0f
				center > viewSize * 2f / 3f -> 1f
				else -> 0.5f
			}
			val pivot = start + fraction * size
			return Anchor(fraction, (pivot - fraction * viewSize) / pxPerDp)
		}
		return axis(rect.left, rect.width, viewport.width) to axis(rect.top, rect.height, viewport.height)
	}
}
