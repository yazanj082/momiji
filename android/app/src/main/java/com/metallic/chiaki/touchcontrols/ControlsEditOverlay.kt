// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.os.Build
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.google.android.material.color.MaterialColors
import com.metallic.chiaki.touchcontrols.core.Corner
import com.metallic.chiaki.touchcontrols.core.LayoutEditor
import com.metallic.chiaki.touchcontrols.core.LayoutResolver
import com.metallic.chiaki.touchcontrols.core.PxRect
import com.metallic.chiaki.touchcontrols.core.SnapGuides
import com.metallic.chiaki.touchcontrols.core.StickMode
import com.metallic.chiaki.touchcontrols.core.Viewport
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * Lies over the controls while their layout is edited: outlines them and takes the touches.
 * A tap selects, a drag moves, and dragging a corner of the selected control resizes it.
 */
class ControlsEditOverlay @JvmOverloads constructor(
	context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr)
{
	var editor: LayoutEditor? = null
		set(value)
		{
			field = value
			gesture = null
			guides = SnapGuides.NONE
			invalidate()
		}

	var selected: String? = null
		set(value)
		{
			field = value
			invalidate()
		}

	/** A tap selected this control, or null beside all of them */
	var onSelected: ((String?) -> Unit)? = null
	/** The layout changed under the finger */
	var onChanged: (() -> Unit)? = null
	/** A drag started or ended */
	var onDragging: ((Boolean) -> Unit)? = null

	val viewport get() = Viewport(width, height, resources.displayMetrics.density)

	private val haptics = ButtonHaptics(context)
	private val slop = ViewConfiguration.get(context).scaledTouchSlop

	init
	{
		// Left stays left for right-to-left languages, as in the controls
		layoutDirection = LAYOUT_DIRECTION_LTR
	}

	// ---- drawing ----

	private fun dp(v: Float) = v * resources.displayMetrics.density

	private val accent = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary)

	private fun linePaint(color: Int, width: Float, dashed: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		this.color = color
		style = Paint.Style.STROKE
		strokeWidth = dp(width)
		if(dashed)
			pathEffect = DashPathEffect(floatArrayOf(dp(5f), dp(5f)), 0f)
	}

	private val outline = linePaint(0x55ffffff, 1f)
	private val hiddenOutline = linePaint(0x55ffffff, 1f, dashed = true)
	private val selectedOutline = linePaint(accent, 2f)
	private val selectedHiddenOutline = linePaint(accent, 2f, dashed = true)
	private val guideLine = linePaint(accent, 1f)
	private val zoneFill = Paint().apply { color = 0x0dffffff }
	private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
	private val handleBorder = linePaint(0xff000000.toInt(), 1.5f)
	private val cutoutFill = Paint().apply { color = 0x66ff5252 }

	private var guides = SnapGuides.NONE

	override fun onDraw(canvas: Canvas)
	{
		super.onDraw(canvas)
		val editor = editor ?: return
		if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
			rootWindowInsets?.displayCutout?.boundingRects?.forEach { canvas.drawRect(it, cutoutFill) }
		val v = viewport
		val radius = dp(8f)
		for(e in editor.layout.elements)
		{
			val r = LayoutResolver.resolve(e, editor.layout.scale, v).rect
			if(r.isEmpty)
				continue
			if(e.stick?.mode == StickMode.FLOATING)
				canvas.drawRoundRect(r.left, r.top, r.right, r.bottom, radius, radius, zoneFill)
			if(e.id != selected)
				drawOutline(canvas, r, radius, if(e.visible) outline else hiddenOutline)
		}
		guides.x?.let { canvas.drawLine(it, 0f, it, height.toFloat(), guideLine) }
		guides.y?.let { canvas.drawLine(0f, it, width.toFloat(), it, guideLine) }
		// On top of the others
		val e = selected?.let { editor.layout.element(it) } ?: return
		val r = LayoutResolver.resolve(e, editor.layout.scale, v).rect
		if(r.isEmpty)
			return
		drawOutline(canvas, r, radius, if(e.visible) selectedOutline else selectedHiddenOutline)
		for(corner in Corner.values())
		{
			canvas.drawCircle(corner.x(r), corner.y(r), dp(HANDLE_DP), handleFill)
			canvas.drawCircle(corner.x(r), corner.y(r), dp(HANDLE_DP), handleBorder)
		}
	}

	/** Inside the rect, so that it can be seen at the edge of the screen */
	private fun drawOutline(canvas: Canvas, r: PxRect, radius: Float, paint: Paint)
	{
		val half = paint.strokeWidth / 2
		canvas.drawRoundRect(r.left + half, r.top + half, r.right - half, r.bottom - half, radius, radius, paint)
	}

	private fun Corner.x(r: PxRect) = if(right) r.right else r.left
	private fun Corner.y(r: PxRect) = if(bottom) r.bottom else r.top

	// ---- touch ----

	private class Gesture(val pointerId: Int, val startX: Float, val startY: Float, val target: String?, val corner: Corner?)
	{
		var dragging = false
		/** From the finger to the control's top left, or to the corner that is dragged */
		var offsetX = 0f
		var offsetY = 0f
	}

	private var gesture: Gesture? = null

	/** The selected control's corner at this place. Inside a small control, only a drag from the very corner resizes. */
	private fun cornerAt(x: Float, y: Float): Corner?
	{
		val r = selected?.let { editor?.rect(it, viewport) }?.takeIf { !it.isEmpty } ?: return null
		val corner = Corner.values().minByOrNull { hypot(x - it.x(r), y - it.y(r)) } ?: return null
		if(hypot(x - corner.x(r), y - corner.y(r)) > dp(HANDLE_REACH_DP))
			return null
		val inset = min(dp(HANDLE_REACH_DP), min(r.width, r.height) * 0.25f)
		return if(r.inset(inset, inset, inset, inset).contains(x, y)) null else corner
	}

	override fun onTouchEvent(event: MotionEvent): Boolean
	{
		val editor = editor ?: return true
		when(event.actionMasked)
		{
			MotionEvent.ACTION_DOWN -> {
				haptics.refresh()
				val corner = cornerAt(event.x, event.y)
				val selectedHere = selected?.takeIf { editor.rect(it, viewport)?.contains(event.x, event.y) == true }
				val target = if(corner != null) selected else selectedHere ?: editor.pick(event.x, event.y, null, viewport)
				gesture = Gesture(event.getPointerId(0), event.x, event.y, target, corner)
			}
			MotionEvent.ACTION_MOVE -> {
				val g = gesture ?: return true
				val i = event.findPointerIndex(g.pointerId)
				if(i >= 0)
					drag(editor, g, event.getX(i), event.getY(i))
			}
			// Only the finger that started it counts
			MotionEvent.ACTION_POINTER_UP -> {
				if(event.getPointerId(event.actionIndex) == gesture?.pointerId)
					finish(editor, cancelled = false)
			}
			MotionEvent.ACTION_UP -> {
				val g = gesture ?: return true
				if(g.dragging)
					finish(editor, cancelled = false)
				else
				{
					gesture = null
					performClick()
					onSelected?.invoke(editor.pick(g.startX, g.startY, selected, viewport))
				}
			}
			MotionEvent.ACTION_CANCEL -> finish(editor, cancelled = true)
		}
		return true
	}

	private fun drag(editor: LayoutEditor, g: Gesture, x: Float, y: Float)
	{
		val id = g.target ?: return
		if(!g.dragging)
		{
			if(abs(x - g.startX) < slop && abs(y - g.startY) < slop)
				return
			val r = editor.rect(id, viewport) ?: return
			g.dragging = true
			// From here on, so that it doesn't jump by the distance it took to notice the drag
			g.offsetX = (g.corner?.x(r) ?: r.left) - x
			g.offsetY = (g.corner?.y(r) ?: r.top) - y
			editor.begin()
			if(selected != id)
				onSelected?.invoke(id)
			onDragging?.invoke(true)
		}
		val before = guides
		if(g.corner != null)
			editor.resizeTo(id, g.corner, x + g.offsetX, y + g.offsetY, viewport)
		else
			guides = editor.moveTo(id, x + g.offsetX, y + g.offsetY, viewport)
		if(guides.x != null && guides.x != before.x || guides.y != null && guides.y != before.y)
			haptics.trigger()
		invalidate()
		onChanged?.invoke()
	}

	private fun finish(editor: LayoutEditor, cancelled: Boolean)
	{
		val g = gesture ?: return
		gesture = null
		guides = SnapGuides.NONE
		invalidate()
		if(!g.dragging)
			return
		if(cancelled)
			editor.cancel()
		else
			editor.end()
		onDragging?.invoke(false)
		onChanged?.invoke()
	}

	/** Ends a drag as it is, for when the editor is closed under it */
	fun endDrag()
	{
		editor?.let { finish(it, cancelled = false) }
	}

	override fun performClick(): Boolean
	{
		super.performClick()
		return true
	}

	companion object
	{
		private const val HANDLE_DP = 6f
		private const val HANDLE_REACH_DP = 24f
	}
}
