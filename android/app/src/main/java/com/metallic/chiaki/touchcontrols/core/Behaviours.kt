// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sqrt

/** Runs code later on the thread of the touches (the main thread on Android) */
interface Scheduler
{
	fun schedule(delayMs: Long, task: () -> Unit): Cancellable
}

fun interface Cancellable
{
	fun cancel()
}

/** What the elements give to the controller state, collected over all of them */
class Contribution
{
	var buttons = 0
	var l2 = 0
	var r2 = 0
	var leftX = 0f
	var leftY = 0f
	var rightX = 0f
	var rightY = 0f

	fun press(bits: Int, l2: Boolean, r2: Boolean)
	{
		buttons = buttons or bits
		if(l2)
			this.l2 = 255
		if(r2)
			this.r2 = 255
	}
}

/** Services the engine gives the elements */
internal interface BehaviourHost
{
	val scheduler: Scheduler
	val density: Float
	fun haptic(strong: Boolean)
	fun changed(behaviour: Behaviour)
}

/** One element's reaction to the fingers it owns */
abstract class Behaviour internal constructor(val resolved: ResolvedElement, internal val host: BehaviourHost)
{
	val id get() = resolved.id

	internal abstract fun down(pointerId: Int, x: Float, y: Float)
	internal open fun move(pointerId: Int, x: Float, y: Float) {}
	internal abstract fun up(pointerId: Int, x: Float, y: Float, cancelled: Boolean)
	internal abstract fun contribute(c: Contribution)
	/** Lets go of everything, also latched toggles and running timers */
	internal abstract fun reset()

	protected fun changed() = host.changed(this)
}

/** A fixed controller button (L1, PS, ...) */
class ButtonBehaviour internal constructor(resolved: ResolvedElement, host: BehaviourHost, private val button: BuiltinButton) : Behaviour(resolved, host)
{
	private val pointers = mutableSetOf<Int>()
	val pressed get() = pointers.isNotEmpty()

	override fun down(pointerId: Int, x: Float, y: Float)
	{
		val wasPressed = pressed
		pointers.add(pointerId)
		if(!wasPressed)
		{
			changed()
			host.haptic(false)
		}
	}

	override fun up(pointerId: Int, x: Float, y: Float, cancelled: Boolean)
	{
		if(pointers.remove(pointerId) && !pressed)
			changed()
	}

	override fun contribute(c: Contribution)
	{
		if(pressed)
			c.press(button.bits, button.l2, button.r2)
	}

	override fun reset()
	{
		if(pointers.isEmpty())
			return
		pointers.clear()
		changed()
	}
}

/**
 * ✕ ○ △ □ in their cluster. A finger may roll from one to another (the nearest centre wins, with a
 * little margin so a finger resting between two doesn't flicker); off the cluster it keeps its button.
 */
class FaceBehaviour internal constructor(resolved: ResolvedElement, host: BehaviourHost) : Behaviour(resolved, host)
{
	companion object
	{
		const val SLIDE_HYSTERESIS_DP = 3f
	}

	private val pointerButton = mutableMapOf<Int, Int>()
	private val buttonPointers = Array(4) { mutableSetOf<Int>() }

	fun pressed(button: FaceButton) = buttonPointers[button.ordinal].isNotEmpty()

	/** The button for a touch here, by the old rule: nearest centre of the areas that contain it */
	internal fun buttonAt(x: Float, y: Float): Int?
	{
		var best: Int? = null
		var bestDist = Float.MAX_VALUE
		resolved.faceRects.forEachIndexed { i, r ->
			if(r.contains(x, y))
			{
				val d = r.centerDistanceSq(x, y)
				if(d < bestDist)
				{
					best = i
					bestDist = d
				}
			}
		}
		return best
	}

	private fun press(pointerId: Int, button: Int)
	{
		pointerButton[pointerId] = button
		val set = buttonPointers[button]
		val was = set.isNotEmpty()
		set.add(pointerId)
		if(!was)
		{
			changed()
			host.haptic(false)
		}
	}

	private fun release(pointerId: Int)
	{
		val button = pointerButton.remove(pointerId) ?: return
		val set = buttonPointers[button]
		if(set.remove(pointerId) && set.isEmpty())
			changed()
	}

	override fun down(pointerId: Int, x: Float, y: Float)
	{
		val button = buttonAt(x, y) ?: return
		press(pointerId, button)
	}

	override fun move(pointerId: Int, x: Float, y: Float)
	{
		val current = pointerButton[pointerId] ?: return
		val best = buttonAt(x, y) ?: return
		if(best == current)
			return
		val rects = resolved.faceRects
		val margin = SLIDE_HYSTERESIS_DP * host.density
		val dCurrent = sqrt(rects[current].centerDistanceSq(x, y))
		val dBest = sqrt(rects[best].centerDistanceSq(x, y))
		if(dCurrent - dBest <= margin)
			return
		release(pointerId)
		press(pointerId, best)
	}

	override fun up(pointerId: Int, x: Float, y: Float, cancelled: Boolean) = release(pointerId)

	override fun contribute(c: Contribution)
	{
		FaceButton.ALL.forEach {
			if(pressed(it))
				c.buttons = c.buttons or it.bits
		}
	}

	override fun reset()
	{
		if(pointerButton.isEmpty())
			return
		pointerButton.clear()
		buttonPointers.forEach { it.clear() }
		changed()
	}
}

/** Follows one finger, like the old TouchTracker: others landing on the same element are ignored */
abstract class SinglePointerBehaviour internal constructor(resolved: ResolvedElement, host: BehaviourHost) : Behaviour(resolved, host)
{
	private var pointerId: Int? = null
	protected val tracking get() = pointerId != null

	internal abstract fun position(x: Float, y: Float)
	internal abstract fun released()

	override fun down(pointerId: Int, x: Float, y: Float)
	{
		if(this.pointerId != null)
			return
		this.pointerId = pointerId
		position(x, y)
	}

	override fun move(pointerId: Int, x: Float, y: Float)
	{
		if(pointerId == this.pointerId)
			position(x, y)
	}

	override fun up(pointerId: Int, x: Float, y: Float, cancelled: Boolean)
	{
		if(pointerId != this.pointerId)
			return
		this.pointerId = null
		released()
	}

	override fun reset()
	{
		if(pointerId == null)
			return
		pointerId = null
		released()
	}
}

enum class DPadDirection(val bits: Int)
{
	LEFT(Buttons.DPAD_LEFT),
	RIGHT(Buttons.DPAD_RIGHT),
	UP(Buttons.DPAD_UP),
	DOWN(Buttons.DPAD_DOWN),
	LEFT_UP(Buttons.DPAD_LEFT or Buttons.DPAD_UP),
	RIGHT_UP(Buttons.DPAD_RIGHT or Buttons.DPAD_UP),
	LEFT_DOWN(Buttons.DPAD_LEFT or Buttons.DPAD_DOWN),
	RIGHT_DOWN(Buttons.DPAD_RIGHT or Buttons.DPAD_DOWN);

	val isDiagonal get() = when(this) {
		LEFT_UP, RIGHT_UP, LEFT_DOWN, RIGHT_DOWN -> true
		else -> false
	}
}

/** The old DPadView's rules, over the whole touch area (with its padding) */
class DPadBehaviour internal constructor(resolved: ResolvedElement, host: BehaviourHost) : SinglePointerBehaviour(resolved, host)
{
	companion object
	{
		/** Radius (as a fraction of the D-pad's) in the centre where a held direction stays */
		const val DEADZONE_RADIUS = 0.3f

		fun directionFor(x: Float, y: Float, width: Float, height: Float): DPadDirection
		{
			val dirX = (x / width - 0.5f) * 2.0f
			val dirY = (y / height - 0.5f) * 2.0f
			val angleSection = PI.toFloat() * 2.0f / 8.0f
			val angle = atan2(dirX, dirY) + PI.toFloat() + angleSection * 0.5f
			return when
			{
				angle < 1.0f * angleSection -> DPadDirection.UP
				angle < 2.0f * angleSection -> DPadDirection.LEFT_UP
				angle < 3.0f * angleSection -> DPadDirection.LEFT
				angle < 4.0f * angleSection -> DPadDirection.LEFT_DOWN
				angle < 5.0f * angleSection -> DPadDirection.DOWN
				angle < 6.0f * angleSection -> DPadDirection.RIGHT_DOWN
				angle < 7.0f * angleSection -> DPadDirection.RIGHT
				angle < 8.0f * angleSection -> DPadDirection.RIGHT_UP
				else -> DPadDirection.UP
			}
		}

		/** The direction for a touch at (x, y) inside a D-pad of this size, given the one held now */
		fun stateFor(x: Float, y: Float, width: Float, height: Float, current: DPadDirection?): DPadDirection
		{
			val xFrac = 2.0f * (x / width - 0.5f)
			val yFrac = 2.0f * (y / height - 0.5f)
			val radiusSq = xFrac * xFrac + yFrac * yFrac
			return if(radiusSq < DEADZONE_RADIUS * DEADZONE_RADIUS && current != null)
				current
			else
				directionFor(x, y, width, height)
		}
	}

	var direction: DPadDirection? = null
		private set

	private fun set(newDirection: DPadDirection?)
	{
		if(newDirection == direction)
			return
		direction = newDirection
		changed()
		if(newDirection != null)
			host.haptic(false)
	}

	override fun position(x: Float, y: Float)
	{
		val r = resolved.rect
		set(stateFor(x - r.left, y - r.top, r.width, r.height, direction))
	}

	override fun released() = set(null)

	override fun contribute(c: Contribution)
	{
		direction?.let { c.buttons = c.buttons or it.bits }
	}
}

/** An analog stick: floating (starts where the finger lands) or fixed (centred in its area) */
class StickBehaviour internal constructor(resolved: ResolvedElement, host: BehaviourHost, val isLeft: Boolean) : SinglePointerBehaviour(resolved, host)
{
	val mode get() = resolved.element.stick?.mode ?: StickMode.FLOATING

	/** Where the stick is drawn, null while a floating stick isn't touched */
	var center: Pair<Float, Float>? = idleCenter()
		private set
	/** The handle's offset from the centre, as a fraction of the radius (a circle) */
	var handleX = 0f
		private set
	var handleY = 0f
		private set
	/** What the console gets, -1..1 on each axis, reaching the corners on diagonals */
	var stateX = 0f
		private set
	var stateY = 0f
		private set

	/** A fixed stick reacts on its round base only, a floating one in its whole zone */
	internal fun hitBy(x: Float, y: Float): Boolean
	{
		val r = resolved.rect
		if(!r.contains(x, y))
			return false
		if(mode == StickMode.FLOATING)
			return true
		val baseRadius = resolved.stickRadius + resolved.handleRadius
		return r.centerDistanceSq(x, y) <= baseRadius * baseRadius
	}

	private fun idleCenter(): Pair<Float, Float>? =
		if(mode == StickMode.FIXED) resolved.rect.centerX to resolved.rect.centerY else null

	override fun position(x: Float, y: Float)
	{
		val radius = resolved.stickRadius
		if(radius <= 0f)
			return
		val newCenter = center == null
		val c = center ?: (x to y).also { center = it }
		val dirX = x - c.first
		val dirY = y - c.second
		val length = sqrt(dirX * dirX + dirY * dirY)
		val oldHandleX = handleX
		val oldHandleY = handleY
		val oldStateX = stateX
		val oldStateY = stateY
		if(length > 0f)
		{
			val strength = if(length > radius) 1.0f else length / radius
			val nx = dirX / length
			val ny = dirY / length
			handleX = nx * strength
			handleY = ny * strength
			val box = if(abs(nx) > abs(ny)) abs(nx) else abs(ny)
			stateX = nx / box * strength
			stateY = ny / box * strength
		}
		else
		{
			handleX = 0f
			handleY = 0f
			stateX = 0f
			stateY = 0f
		}
		// A finger that moves without changing anything (e.g. a pegged stick moved along its
		// direction) redraws nothing
		if(newCenter || handleX != oldHandleX || handleY != oldHandleY || stateX != oldStateX || stateY != oldStateY)
			changed()
	}

	override fun released()
	{
		center = idleCenter()
		handleX = 0f
		handleY = 0f
		stateX = 0f
		stateY = 0f
		changed()
	}

	override fun contribute(c: Contribution)
	{
		if(isLeft)
		{
			c.leftX = maxAbs(c.leftX, stateX)
			c.leftY = maxAbs(c.leftY, stateY)
		}
		else
		{
			c.rightX = maxAbs(c.rightX, stateX)
			c.rightY = maxAbs(c.rightY, stateY)
		}
	}

	private fun maxAbs(a: Float, b: Float) = if(abs(a) >= abs(b)) a else b
}

/** A touch slot on the controller's touchpad: id -1 when nobody touches */
data class TouchSlot(val id: Int, val x: Int, val y: Int)

/**
 * The touchpad: up to two fingers, a short tap is a 200 ms click, a finger held still for 500 ms
 * holds the click until it lifts. The rules of the old TouchpadView, with its bugs fixed.
 */
class TouchpadBehaviour internal constructor(resolved: ResolvedElement, host: BehaviourHost) : Behaviour(resolved, host)
{
	companion object
	{
		const val WIDTH = 1920
		const val HEIGHT = 942
		const val BUTTON_PRESS_MAX_MOVE_DIST_DP = 32f
		const val SHORT_BUTTON_PRESS_DURATION_MS = 200L
		const val BUTTON_HOLD_DELAY_MS = 500L
		const val SLOTS = 2
	}

	private inner class Touch(val slotId: Int, val startX: Float, val startY: Float)
	{
		var maxDistDp = 0f
		val moveInsignificant get() = maxDistDp < BUTTON_PRESS_MAX_MOVE_DIST_DP
		var holdTimer: Cancellable? = null

		fun moved(x: Float, y: Float)
		{
			val dx = x - startX
			val dy = y - startY
			maxDistDp = max(maxDistDp, sqrt(dx * dx + dy * dy) / host.density)
		}
	}

	private val slotIds = IntArray(SLOTS) { -1 }
	private val slotX = IntArray(SLOTS)
	private val slotY = IntArray(SLOTS)
	private var touchIdNext = 0
	private val touches = mutableMapOf<Int, Touch>()
	private var holdOwner: Touch? = null
	private var shortPressing = listOf<Touch>()
	private var shortPressTimer: Cancellable? = null
	private var shortPressActive = false

	val slots: List<TouchSlot> get() = List(SLOTS) { TouchSlot(slotIds[it], slotX[it], slotY[it]) }
	/** Drawn while a finger is on it */
	val touched get() = touches.isNotEmpty()
	val clicked get() = holdOwner != null || shortPressActive

	private fun touchX(x: Float): Int =
		((WIDTH * (x - resolved.rect.left) / resolved.rect.width).toInt()).coerceIn(0, WIDTH - 1)

	private fun touchY(y: Float): Int =
		((HEIGHT * (y - resolved.rect.top) / resolved.rect.height).toInt()).coerceIn(0, HEIGHT - 1)

	private fun startTouch(x: Int, y: Int): Int?
	{
		val slot = slotIds.indexOfFirst { it < 0 }
		if(slot < 0)
			return null
		val id = touchIdNext
		slotIds[slot] = id
		slotX[slot] = x
		slotY[slot] = y
		touchIdNext = (touchIdNext + 1) and 0x7f
		return id
	}

	private fun stopTouch(id: Int)
	{
		val slot = slotIds.indexOfFirst { it >= 0 && it == id }
		if(slot >= 0)
			slotIds[slot] = -1
	}

	private fun setTouchPos(id: Int, x: Int, y: Int): Boolean
	{
		val slot = slotIds.indexOfFirst { it >= 0 && it == id }
		if(slot < 0)
			return false
		val r = slotX[slot] != x || slotY[slot] != y
		slotX[slot] = x
		slotY[slot] = y
		return r
	}

	override fun down(pointerId: Int, x: Float, y: Float)
	{
		val slotId = startTouch(touchX(x), touchY(y)) ?: return // a third finger: ignored
		val touch = Touch(slotId, x, y)
		touches[pointerId] = touch
		if(holdOwner == null)
			touch.holdTimer = host.scheduler.schedule(BUTTON_HOLD_DELAY_MS) {
				touch.holdTimer = null
				if(touches[pointerId] !== touch || !touch.moveInsignificant || holdOwner != null)
					return@schedule
				holdOwner = touch
				changed()
				host.haptic(true)
			}
		changed()
		host.haptic(false)
	}

	override fun move(pointerId: Int, x: Float, y: Float)
	{
		val touch = touches[pointerId] ?: return
		touch.moved(x, y)
		if(setTouchPos(touch.slotId, touchX(x), touchY(y)))
			changed()
	}

	override fun up(pointerId: Int, x: Float, y: Float, cancelled: Boolean)
	{
		val touch = touches.remove(pointerId) ?: return
		touch.holdTimer?.cancel()
		touch.holdTimer = null
		when
		{
			holdOwner === touch -> {
				holdOwner = null
				stopTouch(touch.slotId)
			}
			// While another finger holds the click, or a cancelled finger (a palm): no tap
			holdOwner != null || cancelled -> stopTouch(touch.slotId)
			touch.moveInsignificant -> shortPress(touch)
			else -> stopTouch(touch.slotId)
		}
		changed()
	}

	/** The click of a tap, held for a moment with the touch, so the console sees both */
	private fun shortPress(touch: Touch)
	{
		shortPressing = shortPressing + touch
		shortPressTimer?.cancel()
		shortPressActive = true
		shortPressTimer = host.scheduler.schedule(SHORT_BUTTON_PRESS_DURATION_MS) {
			shortPressTimer = null
			shortPressActive = false
			shortPressing.forEach { stopTouch(it.slotId) }
			shortPressing = listOf()
			changed()
		}
	}

	override fun contribute(c: Contribution)
	{
		if(clicked)
			c.buttons = c.buttons or Buttons.TOUCHPAD
	}

	override fun reset()
	{
		if(touches.isEmpty() && shortPressing.isEmpty() && holdOwner == null && !shortPressActive)
			return
		touches.values.forEach { it.holdTimer?.cancel() }
		touches.clear()
		shortPressTimer?.cancel()
		shortPressTimer = null
		shortPressActive = false
		shortPressing = listOf()
		holdOwner = null
		for(i in 0 until SLOTS)
		{
			slotIds[i] = -1
			slotX[i] = 0
			slotY[i] = 0
		}
		changed()
	}
}

/** A button the player made: several buttons at once, held, toggled or repeated */
class CustomBehaviour internal constructor(resolved: ResolvedElement, host: BehaviourHost, val config: CustomConfig) : Behaviour(resolved, host)
{
	private val pointers = mutableSetOf<Int>()
	/** TOGGLE: switched on */
	var latched = false
		private set
	/** TURBO: in the pressed half of a repeat */
	private var turboOn = false
	private var turboTimer: Cancellable? = null

	/** Drawn pressed: a finger on it, or a toggle switched on */
	val pressed get() = if(config.mode == CustomMode.TOGGLE) latched else pointers.isNotEmpty()

	private val halfPeriodMs get() =
		(500L / config.turboRate.coerceIn(CustomConfig.MIN_TURBO_RATE, CustomConfig.MAX_TURBO_RATE)).coerceAtLeast(1L)

	private fun scheduleTurbo()
	{
		var timer: Cancellable? = null
		timer = host.scheduler.schedule(halfPeriodMs) {
			// Stopped meanwhile
			if(turboTimer !== timer || pointers.isEmpty())
				return@schedule
			// Only what is sent changes: the button stays drawn pressed while held
			turboOn = !turboOn
			scheduleTurbo()
		}
		turboTimer = timer
	}

	private fun stopTurbo()
	{
		turboTimer?.cancel()
		turboTimer = null
		turboOn = false
	}

	override fun down(pointerId: Int, x: Float, y: Float)
	{
		val wasPressed = pointers.isNotEmpty()
		pointers.add(pointerId)
		if(wasPressed)
			return
		when(config.mode)
		{
			CustomMode.HOLD -> {}
			CustomMode.TOGGLE -> latched = !latched
			CustomMode.TURBO -> {
				turboOn = true
				scheduleTurbo()
			}
		}
		changed()
		host.haptic(false)
	}

	override fun up(pointerId: Int, x: Float, y: Float, cancelled: Boolean)
	{
		if(!pointers.remove(pointerId) || pointers.isNotEmpty())
			return
		when(config.mode)
		{
			CustomMode.HOLD -> changed()
			// Stays as it is until the next press
			CustomMode.TOGGLE -> {}
			CustomMode.TURBO -> {
				stopTurbo()
				changed()
			}
		}
	}

	override fun contribute(c: Contribution)
	{
		val active = when(config.mode)
		{
			CustomMode.HOLD -> pointers.isNotEmpty()
			CustomMode.TOGGLE -> latched
			CustomMode.TURBO -> pointers.isNotEmpty() && turboOn
		}
		if(active)
			c.press(config.buttons and Buttons.ALL, config.l2, config.r2)
	}

	override fun reset()
	{
		if(pointers.isEmpty() && !latched && turboTimer == null)
			return
		pointers.clear()
		latched = false
		stopTurbo()
		changed()
	}
}
