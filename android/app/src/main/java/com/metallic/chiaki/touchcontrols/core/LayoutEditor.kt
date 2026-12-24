// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Lines to show while an element snaps: x of vertical ones, y of horizontal ones */
data class SnapGuides(val x: Float?, val y: Float?)
{
	companion object { val NONE = SnapGuides(null, null) }
}

/** Which corner of an element is dragged; the opposite one stays */
enum class Corner(val right: Boolean, val bottom: Boolean)
{
	TOP_LEFT(false, false),
	TOP_RIGHT(true, false),
	BOTTOM_LEFT(false, true),
	BOTTOM_RIGHT(true, true)
}

/**
 * A layout being edited, with undo. A drag or a slider makes many changes, which are one step to undo:
 * between [begin] and [end], [layout] follows them, and only their result is remembered.
 */
class LayoutEditor(initial: ControlLayout)
{
	/** What was there when editing started */
	private val original = initial

	var layout: ControlLayout = initial
		private set

	private val undoSteps = ArrayDeque<ControlLayout>()
	private val redoSteps = ArrayDeque<ControlLayout>()
	private var base: ControlLayout? = null
	/** How many drags and sliders are held; together they are one step */
	private var held = 0

	// Not in the middle of a drag, which would go on from another layout
	val canUndo get() = held == 0 && undoSteps.isNotEmpty()
	val canRedo get() = held == 0 && redoSteps.isNotEmpty()
	val isChanged get() = layout != original

	fun begin()
	{
		if(held++ == 0)
			base = layout
	}

	fun end()
	{
		if(held == 0 || --held > 0)
			return
		val before = base ?: return
		base = null
		if(before == layout)
			return
		undoSteps.addLast(before)
		if(undoSteps.size > MAX_UNDO)
			undoSteps.removeFirst()
		redoSteps.clear()
	}

	/** Back to how it was at [begin], unless something else is held too, whose changes stay */
	fun cancel()
	{
		if(held == 1)
			base?.let { layout = it }
		end()
	}

	/** Ends whatever is still held, for when its end can't arrive any more */
	fun endAll()
	{
		held = min(held, 1)
		end()
	}

	private inline fun change(make: () -> ControlLayout)
	{
		begin()
		layout = make()
		end()
	}

	fun undo()
	{
		if(!canUndo)
			return
		val before = undoSteps.removeLast()
		redoSteps.addLast(layout)
		layout = before
	}

	fun redo()
	{
		if(!canRedo)
			return
		val after = redoSteps.removeLast()
		undoSteps.addLast(layout)
		layout = after
	}

	fun setElement(element: ControlElement) = change {
		layout.copy(elements = layout.elements.map { if(it.id == element.id) element else it })
	}

	private inline fun changeElement(id: String, make: (ControlElement) -> ControlElement)
	{
		setElement(make(layout.element(id) ?: return))
	}

	fun setVisible(id: String, visible: Boolean) = changeElement(id) { it.copy(visible = visible) }

	fun setOpacity(id: String, opacity: Float) =
		changeElement(id) { it.copy(opacity = opacity.coerceIn(ControlLayout.MIN_OPACITY, ControlLayout.MAX_OPACITY)) }

	fun setLayoutOpacity(opacity: Float) =
		change { layout.copy(opacity = opacity.coerceIn(ControlLayout.MIN_OPACITY, ControlLayout.MAX_OPACITY)) }

	fun setLayoutScale(scale: Float) =
		change { layout.copy(scale = scale.coerceIn(ControlLayout.MIN_SCALE, ControlLayout.MAX_SCALE)) }

	val customCount get() = layout.elements.count { it.type == ElementType.CUSTOM }
	val canAddCustom get() = customCount < LayoutCodec.MAX_CUSTOM_ELEMENTS

	/** A new button at [centerX], [centerY]; the caller makes sure there is room for one ([canAddCustom]) */
	fun addCustom(id: String, config: CustomConfig, viewport: Viewport, centerX: Float, centerY: Float)
	{
		require(!config.isEmpty)
		if(!canAddCustom || layout.element(id) != null)
			return
		val pxPerDp = viewport.density * layout.scale
		val widthDp = CustomLabels.widthDpFor(config)
		val heightDp = CustomConfig.DEFAULT_SIZE_DP
		val w = widthDp * pxPerDp
		val h = heightDp * pxPerDp
		val rect = clamp(PxRect(centerX - w / 2, centerY - h / 2, centerX + w / 2, centerY + h / 2), viewport)
		val (x, y) = LayoutResolver.anchorsFor(rect, viewport, layout.scale)
		change {
			layout.copy(elements = layout.elements + ControlElement(
				id = id, type = ElementType.CUSTOM, x = x, y = y, widthDp = widthDp, heightDp = heightDp, custom = config))
		}
	}

	/** Changes what a custom button does. Its width follows its text, unless the player gave it another. */
	fun setCustom(id: String, config: CustomConfig, viewport: Viewport)
	{
		require(!config.isEmpty)
		val e = layout.element(id) ?: return
		val old = e.custom ?: return
		val ownWidth = abs(e.widthDp - CustomLabels.widthDpFor(old, e.heightDp)) > 1f
		if(ownWidth)
		{
			setElement(e.copy(custom = config))
			return
		}
		val rect = LayoutResolver.resolve(e, layout.scale, viewport).rect
		val w = CustomLabels.widthDpFor(config, e.heightDp) * viewport.density * layout.scale
		val wider = PxRect(rect.centerX - w / 2, rect.top, rect.centerX + w / 2, rect.bottom)
		setElement(placed(e.copy(custom = config), wider, viewport))
	}

	/** Only the player's own buttons can be deleted; the others can be hidden */
	fun deleteCustom(id: String)
	{
		if(layout.element(id)?.type != ElementType.CUSTOM)
			return
		change { layout.copy(elements = layout.elements.filter { it.id != id }) }
	}

	/** The built-in controls and the layout's size and opacity as they are by default; own buttons stay */
	fun reset() = change {
		layout.copy(opacity = 1f, scale = 1f,
			elements = DefaultLayout.layout.elements + layout.elements.filter { it.type == ElementType.CUSTOM })
	}

	// ---- placing ----

	private fun clamp(r: PxRect, viewport: Viewport): PxRect
	{
		val left = r.left.coerceIn(0f, max(0f, viewport.width - r.width))
		val top = r.top.coerceIn(0f, max(0f, viewport.height - r.height))
		return PxRect(left, top, left + r.width, top + r.height)
	}

	/** The element at [rect], keeping its size in dp where that didn't change */
	private fun placed(e: ControlElement, rect: PxRect, viewport: Viewport): ControlElement
	{
		val pxPerDp = viewport.density * layout.scale
		if(!(pxPerDp > 0f))
			return e
		val old = LayoutResolver.resolve(e, layout.scale, viewport).rect
		val r = clamp(rect, viewport)
		val (x, y) = LayoutResolver.anchorsFor(r, viewport, layout.scale)
		return e.copy(
			x = x, y = y, fill = null,
			widthDp = if(e.fill == null && abs(r.width - old.width) < 0.5f) e.widthDp else r.width / pxPerDp,
			heightDp = if(e.fill == null && abs(r.height - old.height) < 0.5f) e.heightDp else r.height / pxPerDp)
	}

	fun rect(id: String, viewport: Viewport): PxRect? =
		layout.element(id)?.let { LayoutResolver.resolve(it, layout.scale, viewport).rect }

	/**
	 * Moves an element so that its top left corner is at [left], [top], or a little beside it where it
	 * lines up with something: the middle of the screen, another control's edge or middle, or the grid.
	 * @return the lines it snapped to
	 */
	fun moveTo(id: String, left: Float, top: Float, viewport: Viewport, snap: Boolean = true): SnapGuides
	{
		val e = layout.element(id) ?: return SnapGuides.NONE
		val r = LayoutResolver.resolve(e, layout.scale, viewport).rect
		if(r.isEmpty)
			return SnapGuides.NONE
		var target = clamp(PxRect(left, top, left + r.width, top + r.height), viewport)
		var guides = SnapGuides.NONE
		if(snap)
		{
			val others = layout.elements
				.filter { it.id != id && it.visible && it.fill == null }
				.map { LayoutResolver.resolve(it, layout.scale, viewport).rect }
			val (dx, gx) = snapAxis(target.left, r.width, viewport.width.toFloat(), viewport.density,
				others.flatMap { listOf(it.left, it.centerX, it.right) })
			val (dy, gy) = snapAxis(target.top, r.height, viewport.height.toFloat(), viewport.density,
				others.flatMap { listOf(it.top, it.centerY, it.bottom) })
			val snapped = target.offset(dx, dy)
			target = clamp(snapped, viewport)
			// No line where the edge of the screen was in the way
			guides = SnapGuides(gx?.takeIf { target.left == snapped.left }, gy?.takeIf { target.top == snapped.top })
		}
		setElement(placed(e, target, viewport))
		return guides
	}

	/** How far to move an axis to line up, and the line; to the grid without a line otherwise */
	private fun snapAxis(start: Float, size: Float, viewSize: Float, density: Float, lines: List<Float>): Pair<Float, Float?>
	{
		val reach = SNAP_DP * density
		var best: Pair<Float, Float>? = null
		// The middle of the screen counts for the element's middle only
		val middle = viewSize / 2 - (start + size / 2)
		if(abs(middle) <= reach)
			best = middle to viewSize / 2
		for(line in lines)
			for(own in floatArrayOf(start, start + size / 2, start + size))
			{
				val d = line - own
				if(abs(d) <= reach && (best == null || abs(d) < abs(best.first)))
					best = d to line
			}
		best?.let { return it.first to it.second }
		// The grid starts at the nearer edge, so both sides can be made the same
		val grid = GRID_DP * density
		val fromEnd = start + size / 2 > viewSize / 2
		val distance = if(fromEnd) viewSize - (start + size) else start
		val snapped = Math.round(distance / grid) * grid
		return (if(fromEnd) distance - snapped else snapped - distance) to null
	}

	/** Smallest and largest size in dp (the layout's own size aside) that an element can be given */
	private fun sizeRange(e: ControlElement): ClosedFloatingPointRange<Float> = when(e.type)
	{
		ElementType.BUTTON, ElementType.CUSTOM -> 32f..400f
		ElementType.FACE, ElementType.DPAD -> 80f..600f
		ElementType.TOUCHPAD -> 96f..1200f
		ElementType.STICK -> 64f..2000f
	}

	/** Height for a width, for the elements with a fixed shape; null when both are free */
	private fun ratio(e: ControlElement): Float? = when(e.type)
	{
		ElementType.TOUCHPAD -> DefaultLayout.TOUCHPAD_RATIO
		ElementType.CUSTOM -> null
		ElementType.STICK -> if(e.stick?.mode == StickMode.FIXED) 1f else null
		else -> e.heightDp / e.widthDp
	}

	/** Drags a corner to [x], [y]; the opposite corner stays where it is */
	fun resizeTo(id: String, corner: Corner, x: Float, y: Float, viewport: Viewport)
	{
		val e = layout.element(id) ?: return
		val r = LayoutResolver.resolve(e, layout.scale, viewport).rect
		if(r.isEmpty)
			return
		val pxPerDp = viewport.density * layout.scale
		val range = sizeRange(e)
		val fixedX = if(corner.right) r.left else r.right
		val fixedY = if(corner.bottom) r.top else r.bottom
		// Not past the edge of the screen
		val smallest = range.start * pxPerDp - 0.5f
		val roomX = if(corner.right) viewport.width - fixedX else fixedX
		val roomY = if(corner.bottom) viewport.height - fixedY else fixedY
		var w = if(corner.right) x - fixedX else fixedX - x
		var h = if(corner.bottom) y - fixedY else fixedY - y
		val ratio = ratio(e)
		if(ratio != null)
		{
			w = max(w, h / ratio)
				.coerceIn(range.start * pxPerDp, range.endInclusive * pxPerDp)
			w = min(w, min(roomX, roomY / ratio))
			// No room for the smallest size there
			if(w < smallest)
				return
			h = w * ratio
		}
		else
		{
			w = min(w.coerceIn(range.start * pxPerDp, range.endInclusive * pxPerDp), roomX)
			h = min(h.coerceIn(range.start * pxPerDp, range.endInclusive * pxPerDp), roomY)
			if(w < smallest || h < smallest)
				return
			// A round button is easier to get than by eye; and not taller than wide, its text wouldn't fit
			if(e.type == ElementType.CUSTOM && (h > w || abs(w - h) < SNAP_DP * viewport.density))
			{
				w = min(w, h)
				h = w
			}
		}
		if(w < 1f || h < 1f)
			return
		val left = if(corner.right) fixedX else fixedX - w
		val top = if(corner.bottom) fixedY else fixedY - h
		setElement(placed(e, PxRect(left, top, left + w, top + h), viewport))
	}

	/** Size against the default one, for the slider: 1 = as it is by default. Floating sticks: the stick. */
	fun size(id: String): Float
	{
		val e = layout.element(id) ?: return 1f
		return when(e.type)
		{
			ElementType.CUSTOM -> e.heightDp / CustomConfig.DEFAULT_SIZE_DP
			ElementType.STICK -> if(e.stick?.mode == StickMode.FIXED)
				e.widthDp / FIXED_STICK_DP
			else
				(e.stick?.radiusDp ?: StickConfig.DEFAULT_RADIUS_DP) / StickConfig.DEFAULT_RADIUS_DP
			else -> DefaultLayout.element(id)?.let { e.widthDp / it.widthDp } ?: 1f
		}
	}

	/** Makes an element [size] times its default size, around its middle */
	fun setSize(id: String, size: Float, viewport: Viewport)
	{
		val e = layout.element(id) ?: return
		val s = size.coerceIn(MIN_SIZE, MAX_SIZE)
		if(e.type == ElementType.STICK && e.stick?.mode != StickMode.FIXED)
		{
			val radius = (s * StickConfig.DEFAULT_RADIUS_DP).coerceIn(StickConfig.MIN_RADIUS_DP, StickConfig.MAX_RADIUS_DP)
			setElement(e.copy(stick = StickConfig(StickMode.FLOATING, radius)))
			return
		}
		val r = LayoutResolver.resolve(e, layout.scale, viewport).rect
		val current = size(id)
		if(r.isEmpty || !(current > 0f))
			return
		// From the size in dp, as the rect may have been made smaller to fit
		val pxPerDp = viewport.density * layout.scale
		var w = e.widthDp * s / current * pxPerDp
		var h = (if(e.type == ElementType.TOUCHPAD) e.widthDp * DefaultLayout.TOUCHPAD_RATIO else e.heightDp) * s / current * pxPerDp
		val fit = min(1f, min(viewport.width / w, viewport.height / h))
		w *= fit
		h *= fit
		setElement(placed(e, PxRect(r.centerX - w / 2, r.centerY - h / 2, r.centerX + w / 2, r.centerY + h / 2), viewport))
	}

	/** A floating stick appears where the finger lands in its zone, a fixed one stays in its place */
	fun setStickMode(id: String, mode: StickMode, viewport: Viewport)
	{
		val e = layout.element(id) ?: return
		val stick = e.stick ?: return
		if(stick.mode == mode)
			return
		val r = LayoutResolver.resolve(e, layout.scale, viewport).rect
		if(r.isEmpty)
			return
		when(mode)
		{
			StickMode.FIXED -> {
				val size = min(FIXED_STICK_DP * viewport.density * layout.scale, min(viewport.width, viewport.height).toFloat())
				setElement(placed(e.copy(stick = StickConfig(StickMode.FIXED, stick.radiusDp)),
					PxRect(r.centerX - size / 2, r.centerY - size / 2, r.centerX + size / 2, r.centerY + size / 2), viewport))
			}
			StickMode.FLOATING -> {
				val radius = (StickConfig.FIXED_RADIUS_FRACTION * min(e.widthDp, e.heightDp))
					.coerceIn(StickConfig.MIN_RADIUS_DP, StickConfig.MAX_RADIUS_DP)
				setElement(placed(e.copy(stick = StickConfig(StickMode.FLOATING, radius)), r, viewport))
			}
		}
	}

	// ---- choosing ----

	/**
	 * What a tap selects: the smallest control there, so that a button inside a stick's zone can be
	 * chosen. Another tap at the same place goes on to the next one under it.
	 */
	fun pick(x: Float, y: Float, selected: String?, viewport: Viewport): String?
	{
		val there = layout.elements
			.map { it.id to LayoutResolver.resolve(it, layout.scale, viewport).rect }
			.filter { (_, r) -> r.contains(x, y) }
			.sortedBy { (_, r) -> r.width * r.height }
			.map { it.first }
		val i = there.indexOf(selected)
		return if(i < 0) there.firstOrNull() else there[(i + 1) % there.size]
	}

	companion object
	{
		const val MAX_UNDO = 100
		const val GRID_DP = 8f
		const val SNAP_DP = 6f
		const val FIXED_STICK_DP = 160f
		/** The size slider's range */
		const val MIN_SIZE = 0.5f
		const val MAX_SIZE = 2f
	}
}
