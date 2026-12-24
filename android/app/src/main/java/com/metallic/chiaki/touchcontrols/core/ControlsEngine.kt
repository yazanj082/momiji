// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

import kotlin.math.abs

/** What the on-screen controls send, made fresh on every change */
data class ControlsSnapshot(
	val buttons: Int = 0,
	val l2: Int = 0,
	val r2: Int = 0,
	val leftX: Short = 0,
	val leftY: Short = 0,
	val rightX: Short = 0,
	val rightY: Short = 0,
	val touches: List<TouchSlot> = List(TouchpadBehaviour.SLOTS) { TouchSlot(-1, 0, 0) })
{
	companion object
	{
		fun quantizeStick(f: Float): Short = (Short.MAX_VALUE * f.coerceIn(-1f, 1f)).toInt().toShort()
	}
}

interface ControlsListener
{
	fun onSnapshot(snapshot: ControlsSnapshot)
	/** An element looks different now */
	fun onElementChanged(behaviour: Behaviour)
	fun onHaptic(strong: Boolean)
	/** A double tap beside the controls */
	fun onBackgroundDoubleTap()
}

/** Gesture settings, from Android's ViewConfiguration on the device */
data class GestureConfig(
	val density: Float,
	val touchSlopPx: Float,
	val doubleTapSlopPx: Float,
	val doubleTapTimeoutMs: Long = 300,
	val doubleTapMinTimeMs: Long = 40)

/**
 * The on-screen controls without the screen: takes the fingers, decides which control each one is on
 * (with the old layout's rules), and puts together what is sent to the console.
 */
class ControlsEngine(private val scheduler0: Scheduler, private val listener: ControlsListener, gestures: GestureConfig)
{
	var gestures: GestureConfig = gestures
		set(value)
		{
			field = value
			background.cancelTaps()
		}

	/** Timers of the elements: what they change is sent right after they run */
	private val timers = object : Scheduler
	{
		override fun schedule(delayMs: Long, task: () -> Unit): Cancellable =
			scheduler0.schedule(delayMs) {
				task()
				emit()
			}
	}

	private val host = object : BehaviourHost
	{
		override val scheduler: Scheduler get() = timers
		override val density get() = gestures.density
		override fun haptic(strong: Boolean) = listener.onHaptic(strong)
		override fun changed(behaviour: Behaviour)
		{
			dirty.add(behaviour)
		}
	}

	var behaviours: List<Behaviour> = emptyList()
		private set

	private val owners = mutableMapOf<Int, Behaviour>()
	private val dirty = linkedSetOf<Behaviour>()
	private val background = BackgroundTaps()
	private var lastSnapshot = ControlsSnapshot()

	val snapshot get() = lastSnapshot
	val hasPointers get() = owners.isNotEmpty() || background.hasPointers

	fun behaviour(id: String) = behaviours.firstOrNull { it.id == id }

	/** Puts the controls on the screen anew, letting go of everything first */
	fun setLayout(resolved: List<ResolvedElement>)
	{
		resetAll()
		dirty.clear()
		generation++
		behaviours = resolved.filter { it.element.visible && !it.rect.isEmpty }.mapNotNull { r ->
			when(r.type)
			{
				ElementType.BUTTON -> BuiltinButton.forId(r.id)?.let { ButtonBehaviour(r, host, it) }
				ElementType.FACE -> FaceBehaviour(r, host)
				ElementType.DPAD -> DPadBehaviour(r, host)
				ElementType.STICK -> StickBehaviour(r, host, isLeft = r.id == ElementIds.STICK_LEFT)
				ElementType.TOUCHPAD -> TouchpadBehaviour(r, host)
				ElementType.CUSTOM -> r.element.custom?.takeIf { !it.isEmpty }?.let { CustomBehaviour(r, host, it) }
			}
		}
		emit()
	}

	/**
	 * The control a new finger at (x, y) goes to, in the old layout's order: the buttons, then the
	 * face buttons, the D-pad, the touchpad and the sticks. Among overlapping buttons, the one whose
	 * centre is nearest (the first one on a tie).
	 */
	internal fun hit(x: Float, y: Float): Behaviour?
	{
		var best: Behaviour? = null
		var bestDist = Float.MAX_VALUE
		for(b in behaviours)
		{
			if((b is ButtonBehaviour || b is CustomBehaviour) && b.resolved.rect.contains(x, y))
			{
				val d = b.resolved.rect.centerDistanceSq(x, y)
				if(d < bestDist)
				{
					best = b
					bestDist = d
				}
			}
		}
		if(best != null)
			return best
		// Later elements were on top
		val reversed = behaviours.asReversed()
		reversed.firstOrNull { it is FaceBehaviour && it.resolved.rect.contains(x, y) && it.buttonAt(x, y) != null }?.let { return it }
		reversed.firstOrNull { it is DPadBehaviour && it.resolved.rect.contains(x, y) }?.let { return it }
		reversed.firstOrNull { it is TouchpadBehaviour && it.resolved.rect.contains(x, y) }?.let { return it }
		reversed.firstOrNull { it is StickBehaviour && it.hitBy(x, y) }?.let { return it }
		return null
	}

	/**
	 * @param first the first finger of a new gesture (ACTION_DOWN): any finger still held is one
	 * whose lift never arrived
	 */
	fun pointerDown(pointerId: Int, x: Float, y: Float, timeMs: Long, first: Boolean = false)
	{
		if(first)
			releasePointers()
		else
		{
			owners.remove(pointerId)?.up(pointerId, x, y, true)
			background.up(pointerId, timeMs, cancelled = true)
		}
		val target = hit(x, y)
		var doubleTap = false
		if(target != null)
		{
			owners[pointerId] = target
			target.down(pointerId, x, y)
		}
		else
			doubleTap = background.down(pointerId, x, y, timeMs)
		emit()
		if(doubleTap)
			listener.onBackgroundDoubleTap()
	}

	/** Lifts all fingers as cancelled, without touching toggles and timers */
	private fun releasePointers()
	{
		val held = owners.entries.toList()
		owners.clear()
		held.forEach { (id, owner) -> owner.up(id, 0f, 0f, true) }
		// The tap before this one stays: this may be the second of a double tap
		if(background.hasPointers)
			background.cancelTaps()
	}

	data class Pointer(val id: Int, val x: Float, val y: Float)

	fun pointersMoved(pointers: List<Pointer>)
	{
		for(p in pointers)
		{
			val owner = owners[p.id]
			if(owner != null)
				owner.move(p.id, p.x, p.y)
			else
				background.move(p.id, p.x, p.y)
		}
		// Every change of what is drawn or sent marks its control as changed
		if(dirty.isNotEmpty())
			emit()
	}

	fun pointerUp(pointerId: Int, x: Float, y: Float, timeMs: Long, cancelled: Boolean)
	{
		val owner = owners.remove(pointerId)
		if(owner != null)
			owner.up(pointerId, x, y, cancelled)
		else
			background.up(pointerId, timeMs, cancelled)
		emit()
	}

	/**
	 * Lets go of everything: fingers, toggles, repeating buttons, the touchpad's timers. For when the
	 * input is lost (the system took the touches away, the stream was left or paused, the menu opened).
	 */
	fun resetAll()
	{
		owners.clear()
		background.cancelTaps()
		behaviours.forEach { it.reset() }
		emit()
	}

	/** Changes with every layout, so notifications for a replaced layout stop */
	private var generation = 0

	private fun emit()
	{
		if(dirty.isNotEmpty())
		{
			val changed = dirty.toList()
			dirty.clear()
			val gen = generation
			for(b in changed)
			{
				if(gen != generation)
					return
				listener.onElementChanged(b)
			}
			if(gen != generation)
				return
		}
		val s = computeSnapshot()
		if(s != lastSnapshot)
		{
			lastSnapshot = s
			listener.onSnapshot(s)
		}
	}

	private fun computeSnapshot(): ControlsSnapshot
	{
		val c = Contribution()
		behaviours.forEach { it.contribute(c) }
		val touchpad = behaviours.firstOrNull { it is TouchpadBehaviour } as TouchpadBehaviour?
		return ControlsSnapshot(
			buttons = c.buttons and Buttons.ALL,
			l2 = c.l2,
			r2 = c.r2,
			leftX = ControlsSnapshot.quantizeStick(c.leftX),
			leftY = ControlsSnapshot.quantizeStick(c.leftY),
			rightX = ControlsSnapshot.quantizeStick(c.rightX),
			rightY = ControlsSnapshot.quantizeStick(c.rightY),
			touches = touchpad?.slots ?: ControlsSnapshot().touches)
	}

	/**
	 * Taps beside the controls, with Android's GestureDetector rules for a double tap: the second
	 * finger down within the timeout of the first one down, 40..300 ms after it lifted, near it, and
	 * the first one didn't wander. Two fingers at once beside the controls aren't taps.
	 */
	private inner class BackgroundTaps
	{
		private val down = mutableMapOf<Int, Pair<Float, Float>>()
		private var currentDownTime = 0L
		private var currentDownPos: Pair<Float, Float>? = null
		private var inTapRegion = false
		private var previousDownTime = 0L
		private var previousDownPos: Pair<Float, Float>? = null
		private var previousUpTime: Long? = null

		val hasPointers get() = down.isNotEmpty()

		fun cancelTaps()
		{
			down.clear()
			currentDownPos = null
			inTapRegion = false
			previousUpTime = null
			previousDownPos = null
		}

		/** Returns true for a double tap */
		fun down(pointerId: Int, x: Float, y: Float, timeMs: Long): Boolean
		{
			if(down.isNotEmpty())
			{
				down[pointerId] = x to y
				currentDownPos = null
				inTapRegion = false
				previousUpTime = null
				return false
			}
			down[pointerId] = x to y
			val prevUp = previousUpTime
			val prevPos = previousDownPos
			val isDoubleTap = prevUp != null && prevPos != null &&
				timeMs - previousDownTime < gestures.doubleTapTimeoutMs &&
				timeMs - prevUp in gestures.doubleTapMinTimeMs..gestures.doubleTapTimeoutMs &&
				distSq(prevPos, x, y) < gestures.doubleTapSlopPx * gestures.doubleTapSlopPx
			currentDownTime = timeMs
			currentDownPos = x to y
			inTapRegion = true
			if(isDoubleTap)
			{
				// The next tap starts counting anew
				previousUpTime = null
				previousDownPos = null
				inTapRegion = false
				currentDownPos = null
			}
			return isDoubleTap
		}

		fun move(pointerId: Int, x: Float, y: Float)
		{
			if(!down.containsKey(pointerId))
				return
			val start = currentDownPos ?: return
			if(distSq(start, x, y) > gestures.touchSlopPx * gestures.touchSlopPx)
				inTapRegion = false
		}

		fun up(pointerId: Int, timeMs: Long, cancelled: Boolean)
		{
			if(down.remove(pointerId) == null)
				return
			val start = currentDownPos
			if(!cancelled && inTapRegion && start != null && down.isEmpty())
			{
				previousUpTime = timeMs
				previousDownTime = currentDownTime
				previousDownPos = start
			}
			else
			{
				previousUpTime = null
				previousDownPos = null
			}
			currentDownPos = null
			inTapRegion = false
		}

		private fun distSq(a: Pair<Float, Float>, x: Float, y: Float): Float
		{
			val dx = abs(a.first - x)
			val dy = abs(a.second - y)
			return dx * dx + dy * dy
		}
	}
}
