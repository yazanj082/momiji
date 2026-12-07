// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.drawable.Drawable
import android.view.View
import androidx.core.content.ContextCompat
import com.metallic.chiaki.R
import com.metallic.chiaki.touchcontrols.core.Behaviour
import com.metallic.chiaki.touchcontrols.core.BuiltinButton
import com.metallic.chiaki.touchcontrols.core.ButtonBehaviour
import com.metallic.chiaki.touchcontrols.core.DPadBehaviour
import com.metallic.chiaki.touchcontrols.core.DPadDirection
import com.metallic.chiaki.touchcontrols.core.FaceBehaviour
import com.metallic.chiaki.touchcontrols.core.FaceButton
import com.metallic.chiaki.touchcontrols.core.PxRect
import com.metallic.chiaki.touchcontrols.core.StickBehaviour
import com.metallic.chiaki.touchcontrols.core.TouchpadBehaviour

/**
 * Draws one control. Touches never reach it: ControlsLayoutView takes them all.
 * Each control is a view of its own so that a moving stick redraws only itself.
 */
@SuppressLint("ViewConstructor")
abstract class ControlRenderView(context: Context, val behaviour: Behaviour, private val opacity: Float) : View(context)
{
	init
	{
		isClickable = false
		isFocusable = false
		importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
	}

	/** Where this view is put in its parent */
	open val frame: PxRect get() = behaviour.resolved.rect

	protected fun load(id: Int): Drawable =
		ContextCompat.getDrawable(context, id)!!.mutate().also { applyOpacity(it) }

	/**
	 * The pictures carry their transparency in their colours; this scales it. Exactly 1 changes
	 * nothing, so the default looks as it always did.
	 */
	private fun applyOpacity(d: Drawable)
	{
		if(opacity == 1f)
			return
		d.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(1f, 1f, 1f, opacity) })
	}

	/** A rect of the layout, in this view's coordinates, as the old views' integer bounds */
	protected fun Drawable.place(r: PxRect)
	{
		val f = frame
		setBounds((r.left - f.left).toInt(), (r.top - f.top).toInt(), (r.right - f.left).toInt(), (r.bottom - f.top).toInt())
	}

	override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int)
	{
		super.onSizeChanged(w, h, oldw, oldh)
		placeDrawables()
	}

	/** Sets the pictures' bounds, once per layout (never while drawing) */
	protected abstract fun placeDrawables()

	/** The control's state changed; redraws if that changes the picture */
	open fun behaviourChanged() = invalidate()
}

class ButtonRenderView(context: Context, private val button: ButtonBehaviour, opacity: Float, builtin: BuiltinButton) : ControlRenderView(context, button, opacity)
{
	private val idle: Drawable
	private val pressed: Drawable

	init
	{
		val (idleId, pressedId) = when(builtin)
		{
			BuiltinButton.L3 -> R.drawable.control_button_l3 to R.drawable.control_button_l3_pressed
			BuiltinButton.R3 -> R.drawable.control_button_r3 to R.drawable.control_button_r3_pressed
			BuiltinButton.PS -> R.drawable.control_button_home to R.drawable.control_button_home_pressed
			BuiltinButton.L2 -> R.drawable.control_button_l2 to R.drawable.control_button_l2_pressed
			BuiltinButton.L1 -> R.drawable.control_button_l1 to R.drawable.control_button_l1_pressed
			BuiltinButton.SHARE -> R.drawable.control_button_share to R.drawable.control_button_share_pressed
			BuiltinButton.R2 -> R.drawable.control_button_r2 to R.drawable.control_button_r2_pressed
			BuiltinButton.R1 -> R.drawable.control_button_r1 to R.drawable.control_button_r1_pressed
			BuiltinButton.OPTIONS -> R.drawable.control_button_options to R.drawable.control_button_options_pressed
		}
		idle = load(idleId)
		pressed = load(pressedId)
	}

	override fun placeDrawables()
	{
		idle.place(behaviour.resolved.drawRect)
		pressed.place(behaviour.resolved.drawRect)
	}

	override fun onDraw(canvas: Canvas)
	{
		super.onDraw(canvas)
		(if(button.pressed) pressed else idle).draw(canvas)
	}
}

class FaceRenderView(context: Context, private val face: FaceBehaviour, opacity: Float) : ControlRenderView(context, face, opacity)
{
	private val idle: List<Drawable>
	private val pressed: List<Drawable>

	init
	{
		idle = listOf(
			load(R.drawable.control_button_cross), load(R.drawable.control_button_moon),
			load(R.drawable.control_button_pyramid), load(R.drawable.control_button_box))
		pressed = listOf(
			load(R.drawable.control_button_cross_pressed), load(R.drawable.control_button_moon_pressed),
			load(R.drawable.control_button_pyramid_pressed), load(R.drawable.control_button_box_pressed))
	}

	override fun placeDrawables()
	{
		behaviour.resolved.faceDrawRects.forEachIndexed { i, r ->
			idle[i].place(r)
			pressed[i].place(r)
		}
	}

	override fun onDraw(canvas: Canvas)
	{
		super.onDraw(canvas)
		// The old order: cross, moon, pyramid, box
		FaceButton.ALL.forEachIndexed { i, b ->
			(if(face.pressed(b)) pressed[i] else idle[i]).draw(canvas)
		}
	}
}

class DPadRenderView(context: Context, private val dpad: DPadBehaviour, opacity: Float) : ControlRenderView(context, dpad, opacity)
{
	private val idle = load(R.drawable.control_dpad_idle)
	private val left = load(R.drawable.control_dpad_left)
	private val leftUp = load(R.drawable.control_dpad_left_up)

	override fun placeDrawables()
	{
		listOf(idle, left, leftUp).forEach { it.place(behaviour.resolved.drawRect) }
	}

	override fun onDraw(canvas: Canvas)
	{
		super.onDraw(canvas)
		val state = dpad.direction
		val drawable: Drawable
		if(state != null)
		{
			drawable = if(state.isDiagonal) leftUp else left
			val cx = width.toFloat() * 0.5f
			val cy = height.toFloat() * 0.5f
			when(state)
			{
				DPadDirection.UP, DPadDirection.RIGHT_UP -> canvas.rotate(90f, cx, cy)
				DPadDirection.DOWN, DPadDirection.LEFT_DOWN -> canvas.rotate(90f * 3f, cx, cy)
				DPadDirection.LEFT, DPadDirection.LEFT_UP -> {}
				DPadDirection.RIGHT, DPadDirection.RIGHT_DOWN -> canvas.rotate(90f * 2f, cx, cy)
			}
		}
		else
			drawable = idle
		drawable.draw(canvas)
	}
}

/**
 * A stick. A floating one is drawn wherever the finger landed, also past its zone, so this view
 * covers the whole controls area instead of relying on unclipped drawing.
 */
class StickRenderView(context: Context, private val stick: StickBehaviour, opacity: Float, private val parentSize: () -> PxRect) : ControlRenderView(context, stick, opacity)
{
	private val base = load(R.drawable.control_analog_stick_base)
	private val handle = load(R.drawable.control_analog_stick_handle)

	override val frame: PxRect get() = parentSize()

	override fun placeDrawables() {}

	/** The base's and the handle's bounds, in the zone's coordinates; null when nothing is drawn */
	private var drawn: IntArray? = null

	private fun bounds(): IntArray?
	{
		val center = stick.center ?: return null
		val zone = behaviour.resolved.rect
		val radius = behaviour.resolved.stickRadius
		val handleRadius = behaviour.resolved.handleRadius
		// As the old view did, in its zone's coordinates (the integer conversion rounds towards zero)
		val cx = center.first - zone.left
		val cy = center.second - zone.top
		val circleRadius = radius + handleRadius
		val hx = cx + stick.handleX * radius
		val hy = cy + stick.handleY * radius
		return intArrayOf(
			(cx - circleRadius).toInt(), (cy - circleRadius).toInt(), (cx + circleRadius).toInt(), (cy + circleRadius).toInt(),
			(hx - handleRadius).toInt(), (hy - handleRadius).toInt(), (hx + handleRadius).toInt(), (hy + handleRadius).toInt())
	}

	override fun behaviourChanged()
	{
		// It covers the whole screen, so only when a picture moved by a pixel or more
		if(!bounds().contentEquals(drawn))
			invalidate()
	}

	override fun onDraw(canvas: Canvas)
	{
		super.onDraw(canvas)
		val b = bounds()
		drawn = b
		if(b == null)
			return
		val zone = behaviour.resolved.rect
		canvas.translate(zone.left, zone.top)
		base.setBounds(b[0], b[1], b[2], b[3])
		base.draw(canvas)
		handle.setBounds(b[4], b[5], b[6], b[7])
		handle.draw(canvas)
	}
}

class TouchpadRenderView(context: Context, private val touchpad: TouchpadBehaviour, opacity: Float) : ControlRenderView(context, touchpad, opacity)
{
	private val idle = load(R.drawable.control_touchpad)
	private val pressed = load(R.drawable.control_touchpad_pressed)

	override fun placeDrawables()
	{
		idle.place(behaviour.resolved.drawRect)
		pressed.place(behaviour.resolved.drawRect)
	}

	/** What is drawn: nothing, idle or pressed. The fingers' positions aren't drawn. */
	private var drawn = 0

	private fun picture() = if(!touchpad.touched) 0 else if(touchpad.clicked) 2 else 1

	override fun behaviourChanged()
	{
		if(picture() != drawn)
			invalidate()
	}

	override fun onDraw(canvas: Canvas)
	{
		super.onDraw(canvas)
		drawn = picture()
		// Only while a finger is on it, as before
		when(drawn)
		{
			1 -> idle.draw(canvas)
			2 -> pressed.draw(canvas)
		}
	}
}
