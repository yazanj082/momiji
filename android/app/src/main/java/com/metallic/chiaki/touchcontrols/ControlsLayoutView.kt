// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import com.metallic.chiaki.touchcontrols.core.Behaviour
import com.metallic.chiaki.touchcontrols.core.BuiltinButton
import com.metallic.chiaki.touchcontrols.core.ButtonBehaviour
import com.metallic.chiaki.touchcontrols.core.Cancellable
import com.metallic.chiaki.touchcontrols.core.ControlLayout
import com.metallic.chiaki.touchcontrols.core.ControlsEngine
import com.metallic.chiaki.touchcontrols.core.ControlsListener
import com.metallic.chiaki.touchcontrols.core.ControlsSnapshot
import com.metallic.chiaki.touchcontrols.core.CustomBehaviour
import com.metallic.chiaki.touchcontrols.core.DPadBehaviour
import com.metallic.chiaki.touchcontrols.core.DefaultLayout
import com.metallic.chiaki.touchcontrols.core.FaceBehaviour
import com.metallic.chiaki.touchcontrols.core.GestureConfig
import com.metallic.chiaki.touchcontrols.core.LayoutResolver
import com.metallic.chiaki.touchcontrols.core.PxRect
import com.metallic.chiaki.touchcontrols.core.Scheduler
import com.metallic.chiaki.touchcontrols.core.StickBehaviour
import com.metallic.chiaki.touchcontrols.core.TouchpadBehaviour
import com.metallic.chiaki.touchcontrols.core.Viewport

/** Timers on the main thread */
private class HandlerScheduler : Scheduler
{
	private val handler = Handler(Looper.getMainLooper())

	override fun schedule(delayMs: Long, task: () -> Unit): Cancellable
	{
		val runnable = Runnable { task() }
		handler.postDelayed(runnable, delayMs)
		return Cancellable { handler.removeCallbacks(runnable) }
	}
}

/**
 * The on-screen controls of a layout. All fingers come here (none reach the pictures, which only
 * draw), and the engine decides what each one presses.
 */
class ControlsLayoutView @JvmOverloads constructor(
	context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : ViewGroup(context, attrs, defStyleAttr)
{
	/** What the controls send, on every change */
	var snapshotCallback: ((ControlsSnapshot) -> Unit)? = null

	/** A double tap beside the controls */
	var onBackgroundDoubleTap: (() -> Unit)? = null

	var controlsLayout: ControlLayout = DefaultLayout.layout
		set(value)
		{
			if(field == value)
				return
			val old = field
			field = value
			if(!editing || !replaceChanged(old, value))
				rebuild()
		}

	/**
	 * The layout is being edited: every control is shown, also the hidden ones (fainter) and those that
	 * otherwise appear under a finger, and touches do nothing here.
	 */
	var editing = false
		set(value)
		{
			if(field == value)
				return
			engine.resetAll()
			field = value
			rebuild()
		}

	private val haptics = ButtonHaptics(context)

	private val listener = object : ControlsListener
	{
		override fun onSnapshot(snapshot: ControlsSnapshot)
		{
			snapshotCallback?.invoke(snapshot)
		}

		override fun onElementChanged(behaviour: Behaviour)
		{
			renderViews[behaviour.id]?.behaviourChanged()
		}

		override fun onHaptic(strong: Boolean) = haptics.trigger(strong)

		override fun onBackgroundDoubleTap()
		{
			this@ControlsLayoutView.onBackgroundDoubleTap?.invoke()
		}
	}

	private val engine = ControlsEngine(HandlerScheduler(), listener, gestureConfig())
	private val renderViews = mutableMapOf<String, ControlRenderView>()

	/** What is sent now */
	val snapshot: ControlsSnapshot get() = engine.snapshot

	init
	{
		// The controls stay where they are for right-to-left languages: thumbs don't change sides
		layoutDirection = LAYOUT_DIRECTION_LTR
		clipChildren = false
		isMotionEventSplittingEnabled = false
	}

	private fun gestureConfig(): GestureConfig
	{
		val vc = ViewConfiguration.get(context)
		return GestureConfig(
			density = resources.displayMetrics.density,
			touchSlopPx = vc.scaledTouchSlop.toFloat(),
			doubleTapSlopPx = vc.scaledDoubleTapSlop.toFloat(),
			doubleTapTimeoutMs = ViewConfiguration.getDoubleTapTimeout().toLong())
	}

	private val viewport get() = Viewport(width, height, resources.displayMetrics.density)

	private fun resolve() = LayoutResolver.resolve(
		if(editing) controlsLayout.copy(elements = controlsLayout.elements.map { it.copy(visible = true) }) else controlsLayout,
		viewport)

	private fun makeView(b: Behaviour): ControlRenderView?
	{
		var o = (controlsLayout.opacity * b.resolved.element.opacity).coerceIn(ControlLayout.MIN_OPACITY, ControlLayout.MAX_OPACITY)
		if(editing && controlsLayout.element(b.id)?.visible == false)
			o *= HIDDEN_OPACITY
		return when(b)
		{
			is ButtonBehaviour -> ButtonRenderView(context, b, o, BuiltinButton.forId(b.id) ?: return null)
			is FaceBehaviour -> FaceRenderView(context, b, o)
			is DPadBehaviour -> DPadRenderView(context, b, o)
			is StickBehaviour -> StickRenderView(context, b, o, editing) { PxRect(0f, 0f, width.toFloat(), height.toFloat()) }
			is TouchpadBehaviour -> TouchpadRenderView(context, b, o, editing)
			is CustomBehaviour -> CustomRenderView(context, b, o)
			else -> null
		}
	}

	/**
	 * Places the controls again and makes their pictures. [inLayout]: called while this view is being
	 * laid out (from onSizeChanged), where adding views must not ask for another layout pass.
	 */
	private fun rebuild(inLayout: Boolean = false)
	{
		builtDensity = resources.displayMetrics.density
		engine.gestures = gestureConfig()
		engine.setLayout(resolve())
		if(inLayout)
			removeAllViewsInLayout()
		else
			removeAllViews()
		renderViews.clear()
		for(b in engine.behaviours)
		{
			val view = makeView(b) ?: continue
			renderViews[b.id] = view
			if(inLayout)
				addViewInLayout(view, -1, generateDefaultLayoutParams(), true)
			else
				addView(view)
		}
		if(!inLayout)
			requestLayout()
	}

	/**
	 * While editing, only the pictures of the controls that changed are made again, as a drag changes
	 * the layout with every movement.
	 * @return false when everything has to be made again
	 */
	private fun replaceChanged(old: ControlLayout, new: ControlLayout): Boolean
	{
		if(old.scale != new.scale || old.opacity != new.opacity || old.elements.map { it.id } != new.elements.map { it.id })
			return false
		val changed = new.elements.filterIndexed { i, e -> e != old.elements[i] }.map { it.id }
		if(changed.any { it !in renderViews })
			return false
		engine.setLayout(resolve())
		for(b in engine.behaviours)
		{
			if(b.id !in changed)
				continue
			val view = makeView(b) ?: return false
			val index = indexOfChild(renderViews[b.id])
			removeViewAt(index)
			addView(view, index)
			renderViews[b.id] = view
		}
		return true
	}

	override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int)
	{
		super.onSizeChanged(w, h, oldw, oldh)
		// onLayout follows right away and places the new pictures
		rebuild(inLayout = true)
	}

	private var builtDensity = 0f

	override fun onConfigurationChanged(newConfig: Configuration?)
	{
		super.onConfigurationChanged(newConfig)
		// The density can change without a new activity (DeX), and the size may stay the same
		post {
			if(isAttachedToWindow && resources.displayMetrics.density != builtDensity)
				rebuild()
		}
	}

	override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int)
	{
		setMeasuredDimension(
			getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
			getDefaultSize(suggestedMinimumHeight, heightMeasureSpec))
	}

	/** The pictures' sizes come from the layout, so they are measured here, also when just made in onSizeChanged */
	override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int)
	{
		for(i in 0 until childCount)
		{
			val child = getChildAt(i) as ControlRenderView
			val f = child.frame
			val left = f.left.toInt()
			val top = f.top.toInt()
			val right = f.right.toInt()
			val bottom = f.bottom.toInt()
			child.measure(
				MeasureSpec.makeMeasureSpec((right - left).coerceAtLeast(0), MeasureSpec.EXACTLY),
				MeasureSpec.makeMeasureSpec((bottom - top).coerceAtLeast(0), MeasureSpec.EXACTLY))
			child.layout(left, top, right, bottom)
		}
	}

	override fun onInterceptTouchEvent(ev: MotionEvent) = true

	@SuppressLint("ClickableViewAccessibility")
	override fun onTouchEvent(event: MotionEvent): Boolean
	{
		if(editing)
			return true
		val time = event.eventTime
		when(event.actionMasked)
		{
			MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
				val i = event.actionIndex
				engine.pointerDown(event.getPointerId(i), event.getX(i), event.getY(i), time,
					first = event.actionMasked == MotionEvent.ACTION_DOWN)
			}
			MotionEvent.ACTION_MOVE -> {
				engine.pointersMoved(List(event.pointerCount) {
					ControlsEngine.Pointer(event.getPointerId(it), event.getX(it), event.getY(it))
				})
			}
			MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
				val i = event.actionIndex
				// A finger the system cancelled (e.g. a palm) isn't a tap
				val cancelled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && event.flags and MotionEvent.FLAG_CANCELED != 0
				engine.pointerUp(event.getPointerId(i), event.getX(i), event.getY(i), time, cancelled)
			}
			MotionEvent.ACTION_CANCEL -> engine.resetAll()
		}
		return true
	}

	override fun performClick(): Boolean
	{
		super.performClick()
		return true
	}

	/** Lets go of everything, for when the input is lost */
	fun releaseAll() = engine.resetAll()

	override fun onWindowFocusChanged(hasWindowFocus: Boolean)
	{
		super.onWindowFocusChanged(hasWindowFocus)
		// Split screen, DeX and dialogs take the input without pausing the activity
		if(!hasWindowFocus)
			engine.resetAll()
		else
			haptics.refresh()
	}

	override fun onVisibilityChanged(changedView: android.view.View, visibility: Int)
	{
		super.onVisibilityChanged(changedView, visibility)
		// Not attached: also called from View's constructor, before this class's fields exist
		if(visibility != VISIBLE && isAttachedToWindow)
			engine.resetAll()
	}

	override fun onAttachedToWindow()
	{
		super.onAttachedToWindow()
		haptics.refresh()
	}

	override fun onDetachedFromWindow()
	{
		engine.resetAll()
		super.onDetachedFromWindow()
	}

	companion object
	{
		/** How much fainter hidden controls are in the editor */
		private const val HIDDEN_OPACITY = 0.35f
	}
}
