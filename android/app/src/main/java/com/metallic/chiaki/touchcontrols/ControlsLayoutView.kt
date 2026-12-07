// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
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
			renderViews[behaviour.id]?.invalidate()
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

	private fun rebuild()
	{
		builtDensity = resources.displayMetrics.density
		engine.gestures = gestureConfig()
		engine.setLayout(LayoutResolver.resolve(controlsLayout, viewport))
		removeAllViews()
		renderViews.clear()
		val opacity = controlsLayout.opacity
		val parentRect = { PxRect(0f, 0f, width.toFloat(), height.toFloat()) }
		for(b in engine.behaviours)
		{
			val o = opacity * b.resolved.element.opacity
			val view = when(b)
			{
				is ButtonBehaviour -> ButtonRenderView(context, b, o, BuiltinButton.forId(b.id) ?: continue)
				is FaceBehaviour -> FaceRenderView(context, b, o)
				is DPadBehaviour -> DPadRenderView(context, b, o)
				is StickBehaviour -> StickRenderView(context, b, o, parentRect)
				is TouchpadBehaviour -> TouchpadRenderView(context, b, o)
				else -> continue
			}
			renderViews[b.id] = view
			addView(view)
		}
		requestLayout()
	}

	override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int)
	{
		super.onSizeChanged(w, h, oldw, oldh)
		rebuild()
	}

	private var builtDensity = 0f

	override fun onConfigurationChanged(newConfig: Configuration?)
	{
		super.onConfigurationChanged(newConfig)
		// The density can change without a new activity (DeX), and the size may stay the same
		post {
			if(resources.displayMetrics.density != builtDensity)
				rebuild()
		}
	}

	override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int)
	{
		val w = getDefaultSize(suggestedMinimumWidth, widthMeasureSpec)
		val h = getDefaultSize(suggestedMinimumHeight, heightMeasureSpec)
		setMeasuredDimension(w, h)
		for(i in 0 until childCount)
		{
			val child = getChildAt(i) as ControlRenderView
			val f = child.frame
			child.measure(
				MeasureSpec.makeMeasureSpec(f.width.toInt().coerceAtLeast(0), MeasureSpec.EXACTLY),
				MeasureSpec.makeMeasureSpec(f.height.toInt().coerceAtLeast(0), MeasureSpec.EXACTLY))
		}
	}

	override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int)
	{
		for(i in 0 until childCount)
		{
			val child = getChildAt(i) as ControlRenderView
			val f = child.frame
			child.layout(f.left.toInt(), f.top.toInt(), f.right.toInt(), f.bottom.toInt())
		}
	}

	override fun onInterceptTouchEvent(ev: MotionEvent) = true

	@SuppressLint("ClickableViewAccessibility")
	override fun onTouchEvent(event: MotionEvent): Boolean
	{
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
				val cancelled = event.flags and MotionEvent.FLAG_CANCELED != 0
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
	}

	override fun onVisibilityChanged(changedView: android.view.View, visibility: Int)
	{
		super.onVisibilityChanged(changedView, visibility)
		if(visibility != VISIBLE)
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
}
