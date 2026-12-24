// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

import com.metallic.chiaki.lib.ControllerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ControlsEngineTest
{
	private val density = 2.625f
	private val viewport = Viewport(2340, 1080, density)
	private lateinit var scheduler: FakeScheduler
	private lateinit var listener: RecordingListener
	private lateinit var engine: ControlsEngine

	private fun custom(id: String, buttons: Int, mode: CustomMode = CustomMode.HOLD, rate: Int = 10, x: Float = 300f, l2: Boolean = false) =
		ControlElement(id = id, type = ElementType.CUSTOM, x = Anchor(0f, x), y = Anchor(0.5f, 0f),
			widthDp = 64f, heightDp = 64f, custom = CustomConfig(buttons, l2 = l2, mode = mode, turboRate = rate))

	private fun load(layout: ControlLayout = DefaultLayout.layout) =
		engine.setLayout(LayoutResolver.resolve(LayoutCodec.sanitize(layout), viewport))

	private fun withCustoms(vararg c: ControlElement) =
		DefaultLayout.layout.copy(id = "t", elements = DefaultLayout.layout.elements + c)

	private fun center(id: String): Pair<Float, Float>
	{
		val r = engine.behaviour(id)!!.resolved.drawRect
		return r.centerX to r.centerY
	}

	/** As Android reports it: the only finger down is always the first of a gesture */
	private fun down(p: Int, at: Pair<Float, Float>) = engine.pointerDown(p, at.first, at.second, scheduler.now, first = !engine.hasPointers)
	private fun up(p: Int, at: Pair<Float, Float> = 0f to 0f, cancelled: Boolean = false) =
		engine.pointerUp(p, at.first, at.second, scheduler.now, cancelled)
	private fun move(p: Int, at: Pair<Float, Float>) = engine.pointersMoved(listOf(ControlsEngine.Pointer(p, at.first, at.second)))

	private val buttons get() = listener.last.buttons

	/** Nothing pressed or touched (a lifted touch slot keeps its last position, as before) */
	private fun assertReleased()
	{
		val s = listener.last
		assertEquals(ControlsSnapshot().copy(touches = s.touches), s)
		assertTrue(s.touches.all { it.id < 0 })
	}

	@Before
	fun setUp()
	{
		scheduler = FakeScheduler()
		listener = RecordingListener()
		engine = ControlsEngine(scheduler, listener, GestureConfig(density, 8f * density, 100f * density))
		load()
	}

	@Test
	fun buttonBitsAreTheControllersBits()
	{
		assertEquals(ControllerState.BUTTON_CROSS.toInt(), Buttons.CROSS)
		assertEquals(ControllerState.BUTTON_MOON.toInt(), Buttons.MOON)
		assertEquals(ControllerState.BUTTON_BOX.toInt(), Buttons.BOX)
		assertEquals(ControllerState.BUTTON_PYRAMID.toInt(), Buttons.PYRAMID)
		assertEquals(ControllerState.BUTTON_DPAD_LEFT.toInt(), Buttons.DPAD_LEFT)
		assertEquals(ControllerState.BUTTON_DPAD_RIGHT.toInt(), Buttons.DPAD_RIGHT)
		assertEquals(ControllerState.BUTTON_DPAD_UP.toInt(), Buttons.DPAD_UP)
		assertEquals(ControllerState.BUTTON_DPAD_DOWN.toInt(), Buttons.DPAD_DOWN)
		assertEquals(ControllerState.BUTTON_L1.toInt(), Buttons.L1)
		assertEquals(ControllerState.BUTTON_R1.toInt(), Buttons.R1)
		assertEquals(ControllerState.BUTTON_L3.toInt(), Buttons.L3)
		assertEquals(ControllerState.BUTTON_R3.toInt(), Buttons.R3)
		assertEquals(ControllerState.BUTTON_OPTIONS.toInt(), Buttons.OPTIONS)
		assertEquals(ControllerState.BUTTON_SHARE.toInt(), Buttons.SHARE)
		assertEquals(ControllerState.BUTTON_TOUCHPAD.toInt(), Buttons.TOUCHPAD)
		assertEquals(ControllerState.BUTTON_PS.toInt(), Buttons.PS)
		assertEquals(ControllerState.TOUCHPAD_WIDTH.toInt(), TouchpadBehaviour.WIDTH)
		assertEquals(ControllerState.TOUCHPAD_HEIGHT.toInt(), TouchpadBehaviour.HEIGHT)
	}

	@Test
	fun buttonPressAndRelease()
	{
		down(0, center("l1"))
		assertEquals(Buttons.L1, buttons)
		assertEquals(listOf(false), listener.haptics)
		up(0)
		assertEquals(0, buttons)
	}

	@Test
	fun triggersAreFullyPressed()
	{
		down(0, center("l2"))
		assertEquals(255, listener.last.l2)
		assertEquals(0, buttons)
		up(0)
		assertEquals(0, listener.last.l2)
	}

	@Test
	fun buttonHeldByTwoFingersStaysUntilTheLastLifts()
	{
		down(0, center("r1"))
		down(1, center("r1"))
		assertEquals(1, listener.haptics.size)
		up(0)
		assertEquals(Buttons.R1, buttons)
		up(1)
		assertEquals(0, buttons)
	}

	@Test
	fun faceButtonsRollFromOneToAnother()
	{
		val cross = engine.behaviour("face")!!.resolved.faceDrawRects[0].let { it.centerX to it.centerY }
		val moon = engine.behaviour("face")!!.resolved.faceDrawRects[1].let { it.centerX to it.centerY }
		down(0, cross)
		assertEquals(Buttons.CROSS, buttons)
		move(0, moon)
		assertEquals(Buttons.MOON, buttons)
		assertEquals(2, listener.haptics.size)
		// Off the cluster: the button stays
		move(0, 10f to 10f)
		assertEquals(Buttons.MOON, buttons)
		up(0)
		assertEquals(0, buttons)
	}

	@Test
	fun faceSlideNeedsToBeClearlyOnTheOtherButton()
	{
		val face = engine.behaviour("face")!!.resolved
		val crossC = face.faceRects[0]
		val moonC = face.faceRects[1]
		// On the line where both centres are equally far, then just past it
		val boundary = (crossC.centerX + moonC.centerX) / 2f to (crossC.centerY + moonC.centerY) / 2f
		down(0, crossC.centerX to crossC.centerY)
		move(0, boundary.first + 0.5f to boundary.second - 0.5f)
		assertEquals(Buttons.CROSS, buttons)
		move(0, boundary.first + 4f * density to boundary.second - 4f * density)
		assertEquals(Buttons.MOON, buttons)
	}

	@Test
	fun shouldersDoNotSlide()
	{
		down(0, center("l2"))
		move(0, center("l1"))
		assertEquals(255, listener.last.l2)
		assertEquals(0, buttons)
	}

	@Test
	fun dpadFollowsTheFinger()
	{
		val r = engine.behaviour("dpad")!!.resolved.rect
		down(0, r.centerX to r.top + 2f)
		assertEquals(Buttons.DPAD_UP, buttons)
		move(0, r.right - 2f to r.top + 2f)
		assertEquals(Buttons.DPAD_UP or Buttons.DPAD_RIGHT, buttons)
		// In the centre a held direction stays
		move(0, r.centerX + 1f to r.centerY + 1f)
		assertEquals(Buttons.DPAD_UP or Buttons.DPAD_RIGHT, buttons)
		up(0)
		assertEquals(0, buttons)
	}

	@Test
	fun dpadMatchesTheOldDirections()
	{
		// The old DPadView: atan2 sectors over the whole view
		val size = 420f
		assertEquals(DPadDirection.LEFT, DPadBehaviour.directionFor(0f, 210f, size, size))
		assertEquals(DPadDirection.RIGHT, DPadBehaviour.directionFor(419f, 210f, size, size))
		assertEquals(DPadDirection.DOWN, DPadBehaviour.directionFor(210f, 419f, size, size))
		assertEquals(DPadDirection.LEFT_UP, DPadBehaviour.directionFor(10f, 10f, size, size))
		// A first touch right in the middle still gives a direction (down, as atan2(0, 0) = 0 did)
		assertEquals(DPadDirection.DOWN, DPadBehaviour.stateFor(210f, 210f, size, size, null))
	}

	@Test
	fun secondFingerOnTheDpadIsIgnored()
	{
		val r = engine.behaviour("dpad")!!.resolved.rect
		down(0, r.left + 2f to r.centerY)
		down(1, r.right - 2f to r.centerY)
		assertEquals(Buttons.DPAD_LEFT, buttons)
		up(1)
		assertEquals(Buttons.DPAD_LEFT, buttons)
		up(0)
		assertEquals(0, buttons)
	}

	@Test
	fun floatingStickStartsWhereTheFingerLands()
	{
		val zone = engine.behaviour(ElementIds.STICK_LEFT)!!.resolved
		val start = zone.rect.centerX to zone.rect.centerY
		down(0, start)
		assertEquals(0.toShort(), listener.last.leftX)
		move(0, start.first + zone.stickRadius * 2f to start.second)
		assertEquals(Short.MAX_VALUE, listener.last.leftX)
		assertEquals(0.toShort(), listener.last.leftY)
		// Diagonal reaches the corner, like the old stick
		move(0, start.first + zone.stickRadius to start.second + zone.stickRadius)
		assertEquals(Short.MAX_VALUE, listener.last.leftX)
		assertEquals(Short.MAX_VALUE, listener.last.leftY)
		up(0)
		assertEquals(0.toShort(), listener.last.leftX)
		assertNull((engine.behaviour(ElementIds.STICK_LEFT) as StickBehaviour).center)
	}

	@Test
	fun rightStickIsTheRightOne()
	{
		val zone = engine.behaviour(ElementIds.STICK_RIGHT)!!.resolved
		val start = zone.rect.centerX to zone.rect.centerY
		down(0, start)
		move(0, start.first to start.second - zone.stickRadius)
		assertEquals((-Short.MAX_VALUE).toShort(), listener.last.rightY)
		assertEquals(0.toShort(), listener.last.leftY)
	}

	@Test
	fun fixedStickIsCentredInItsArea()
	{
		val stick = DefaultLayout.layout.element(ElementIds.STICK_LEFT)!!.copy(
			fill = null, x = Anchor(0f, 100f), y = Anchor(1f, -20f), widthDp = 160f, heightDp = 160f,
			stick = StickConfig(StickMode.FIXED))
		load(DefaultLayout.layout.copy(id = "t", elements = DefaultLayout.layout.elements.map { if(it.id == stick.id) stick else it }))
		val b = engine.behaviour(ElementIds.STICK_LEFT) as StickBehaviour
		val r = b.resolved.rect
		assertEquals(r.centerX to r.centerY, b.center)
		assertEquals(160f * density * 0.3f, b.resolved.stickRadius, 0.5f)
		// A touch off-centre moves the stick at once
		down(0, r.centerX + b.resolved.stickRadius * 1.5f to r.centerY)
		assertEquals(Short.MAX_VALUE, listener.last.leftX)
		up(0)
		assertEquals(r.centerX to r.centerY, b.center)
	}

	@Test
	fun touchpadTapIsAShortClick()
	{
		val tp = engine.behaviour(ElementIds.TOUCHPAD) as TouchpadBehaviour
		down(0, tp.resolved.rect.centerX to tp.resolved.rect.centerY)
		assertEquals(0, listener.last.touches[0].id)
		assertEquals(960, listener.last.touches[0].x)
		up(0)
		assertEquals(Buttons.TOUCHPAD, buttons)
		// The touch stays with the click
		assertEquals(0, listener.last.touches[0].id)
		scheduler.advance(199)
		assertEquals(Buttons.TOUCHPAD, buttons)
		scheduler.advance(1)
		assertEquals(0, buttons)
		assertEquals(-1, listener.last.touches[0].id)
		// The next touch gets a new id
		down(1, tp.resolved.rect.centerX to tp.resolved.rect.centerY)
		assertEquals(1, listener.last.touches[0].id)
	}

	@Test
	fun touchpadHoldIsAHeldClick()
	{
		val c = engine.behaviour(ElementIds.TOUCHPAD)!!.resolved.rect.let { it.centerX to it.centerY }
		down(0, c)
		scheduler.advance(500)
		assertEquals(Buttons.TOUCHPAD, buttons)
		assertEquals(listOf(false, true), listener.haptics)
		// Another finger touching and lifting doesn't end the hold
		down(1, c.first + 50f to c.second)
		up(1)
		assertEquals(Buttons.TOUCHPAD, buttons)
		up(0)
		assertEquals(0, buttons)
		assertTrue(listener.last.touches.all { it.id < 0 })
	}

	@Test
	fun touchpadMovingFingerIsNoClick()
	{
		val r = engine.behaviour(ElementIds.TOUCHPAD)!!.resolved.rect
		down(0, r.left + 10f to r.centerY)
		move(0, r.left + 10f + 40f * density to r.centerY)
		scheduler.advance(600)
		assertEquals(0, buttons)
		up(0)
		assertEquals(0, buttons)
		assertTrue(listener.last.touches.all { it.id < 0 })
	}

	@Test
	fun touchpadTracksBothFingersApart()
	{
		val r = engine.behaviour(ElementIds.TOUCHPAD)!!.resolved.rect
		down(0, r.left + 1f to r.top + 1f)
		down(1, r.right - 1f to r.bottom - 1f)
		engine.pointersMoved(listOf(
			ControlsEngine.Pointer(0, r.centerX, r.top + 1f),
			ControlsEngine.Pointer(1, r.centerX, r.bottom - 1f)))
		val t = listener.last.touches
		assertEquals(960, t[0].x)
		assertEquals(960, t[1].x)
		assertTrue(t[1].y > 930)
		assertTrue(t[0].y < 5)
		// A third finger is ignored, and lifting it changes nothing
		down(2, r.centerX to r.centerY)
		up(2)
		assertEquals(t, listener.last.touches)
	}

	@Test
	fun cancelledTouchpadFingerIsNoTap()
	{
		val c = engine.behaviour(ElementIds.TOUCHPAD)!!.resolved.rect.let { it.centerX to it.centerY }
		down(0, c)
		up(0, cancelled = true)
		assertEquals(0, buttons)
		assertTrue(listener.last.touches.all { it.id < 0 })
	}

	@Test
	fun comboReleaseKeepsAButtonHeldByAnotherFinger()
	{
		load(withCustoms(custom("c1", Buttons.CROSS or Buttons.R1)))
		val cross = engine.behaviour("face")!!.resolved.faceDrawRects[0].let { it.centerX to it.centerY }
		down(0, center("c1"))
		assertEquals(Buttons.CROSS or Buttons.R1, buttons)
		down(1, cross)
		up(0)
		assertEquals(Buttons.CROSS, buttons)
	}

	@Test
	fun toggleLatchesOnFreshPresses()
	{
		load(withCustoms(custom("t1", 0, CustomMode.TOGGLE, l2 = true)))
		down(0, center("t1"))
		up(0)
		assertEquals(255, listener.last.l2)
		down(0, center("t1"))
		assertEquals(0, listener.last.l2)
		up(0)
		assertEquals(0, listener.last.l2)
		assertEquals(2, listener.haptics.size)
	}

	@Test
	fun turboRepeatsWhileHeld()
	{
		load(withCustoms(custom("tb", Buttons.CROSS, CustomMode.TURBO, rate = 10)))
		val before = listener.snapshots.size
		down(0, center("tb"))
		assertEquals(Buttons.CROSS, buttons)
		scheduler.advance(50)
		assertEquals(0, buttons)
		scheduler.advance(50)
		assertEquals(Buttons.CROSS, buttons)
		scheduler.advance(900)
		// One second at 10 per second: 10 presses and releases
		val presses = listener.snapshots.drop(before).zipWithNext().count { (a, b) -> a.buttons == 0 && b.buttons == Buttons.CROSS } + 1
		assertEquals(11, presses)
		assertEquals(1, listener.haptics.size)
		up(0)
		assertEquals(0, buttons)
		assertEquals(0, scheduler.pending)
	}

	@Test
	fun resetLetsGoOfEverything()
	{
		load(withCustoms(custom("t1", Buttons.BOX, CustomMode.TOGGLE), custom("tb", Buttons.CROSS, CustomMode.TURBO, x = 400f)))
		down(0, center("t1"))
		up(0)
		down(1, center("tb"))
		down(2, center("l1"))
		val tp = engine.behaviour(ElementIds.TOUCHPAD)!!.resolved.rect
		down(3, tp.centerX to tp.centerY)
		engine.resetAll()
		assertReleased()
		assertEquals(0, scheduler.pending)
		assertFalse((engine.behaviour("t1") as CustomBehaviour).latched)
		// Lifts arriving afterwards change nothing
		up(1)
		up(2)
		up(3)
		assertReleased()
	}


	@Test
	fun staleFingerIsLiftedWhenItsIdComesBack()
	{
		down(0, center("l1"))
		// Its lift never came; the same id lands elsewhere
		down(0, center("r1"))
		assertEquals(Buttons.R1, buttons)
	}

	@Test
	fun hiddenControlsDoNothing()
	{
		load(DefaultLayout.layout.copy(id = "t", elements = DefaultLayout.layout.elements.map { if(it.id == "l1") it.copy(visible = false) else it }))
		assertNull(engine.behaviour("l1"))
		// L1 used to cover part of L2: now L2 takes it
		val l1 = LayoutResolver.resolve(DefaultLayout.layout, viewport).first { it.id == "l1" }.rect
		down(0, l1.left + 2f to l1.top + 2f)
		assertEquals(255, listener.last.l2)
	}

	@Test
	fun doubleTapBesideTheControls()
	{
		val spot = viewport.width / 2f to viewport.height / 2f
		assertNull(engine.hit(spot.first, spot.second))
		down(0, spot); scheduler.advance(80); up(0)
		scheduler.advance(100)
		down(0, spot)
		assertEquals(1, listener.doubleTaps)
		up(0)
		// A third tap starts anew
		scheduler.advance(100)
		down(0, spot); up(0)
		assertEquals(1, listener.doubleTaps)
	}

	@Test
	fun aStaleFingerBesideTheControlsIsNoTap()
	{
		val spot = viewport.width / 2f to viewport.height / 2f
		down(0, spot)
		// Its lift never came
		scheduler.advance(100)
		engine.pointerDown(0, spot.first, spot.second, scheduler.now, first = true)
		assertEquals(0, listener.doubleTaps)
	}

	@Test
	fun doubleTapWorksWhileAStickIsHeld()
	{
		val zone = engine.behaviour(ElementIds.STICK_LEFT)!!.resolved.rect
		down(5, zone.centerX to zone.centerY)
		val spot = viewport.width / 2f to viewport.height / 2f
		down(0, spot); scheduler.advance(80); up(0)
		scheduler.advance(100)
		down(0, spot)
		assertEquals(1, listener.doubleTaps)
	}

	@Test
	fun slowOrFarTapsAreNoDoubleTap()
	{
		val spot = viewport.width / 2f to viewport.height / 2f
		down(0, spot); scheduler.advance(80); up(0)
		scheduler.advance(400)
		down(0, spot); up(0)
		assertEquals(0, listener.doubleTaps)
		scheduler.advance(100)
		down(0, spot.first + 150f * density to spot.second)
		assertEquals(0, listener.doubleTaps)
	}

	@Test
	fun snapshotsAreNewObjects()
	{
		val tp = engine.behaviour(ElementIds.TOUCHPAD)!!.resolved.rect
		down(0, tp.centerX to tp.centerY)
		val first = listener.last
		move(0, tp.centerX + 30f to tp.centerY)
		assertTrue(listener.last !== first)
		assertTrue(listener.last.touches[0].x != first.touches[0].x)
	}

	@Test
	fun fixedStickReactsOnItsRoundBaseOnly()
	{
		val stick = DefaultLayout.layout.element(ElementIds.STICK_LEFT)!!.copy(
			fill = null, x = Anchor(0f, 200f), y = Anchor(1f, -20f), widthDp = 160f, heightDp = 160f,
			stick = StickConfig(StickMode.FIXED))
		load(DefaultLayout.layout.copy(id = "t", elements = DefaultLayout.layout.elements.map { if(it.id == stick.id) stick else it }))
		val r = engine.behaviour(ElementIds.STICK_LEFT)!!.resolved.rect
		// The corner of its square is outside the circle: nothing there
		assertNull(engine.hit(r.right - 2f, r.bottom - 2f))
		assertEquals(ElementIds.STICK_LEFT, engine.hit(r.centerX, r.centerY)?.id)
	}

	@Test
	fun resetEndsATouchpadClickInProgress()
	{
		val c = engine.behaviour(ElementIds.TOUCHPAD)!!.resolved.rect.let { it.centerX to it.centerY }
		down(0, c)
		up(0)
		assertEquals(Buttons.TOUCHPAD, buttons)
		engine.resetAll()
		assertReleased()
		assertEquals(0, scheduler.pending)
	}

	@Test
	fun resetAlsoEndsToggles()
	{
		load(withCustoms(custom("t1", Buttons.BOX, CustomMode.TOGGLE)))
		down(0, center("t1"))
		up(0)
		assertEquals(Buttons.BOX, buttons)
		engine.resetAll()
		assertEquals(0, buttons)
	}

	@Test
	fun newGestureLiftsFingersWhoseLiftWasLost()
	{
		down(1, center("l1"))
		engine.pointerDown(0, center("r1").first, center("r1").second, scheduler.now, first = true)
		assertEquals(Buttons.R1, buttons)
		up(1)
		assertEquals(Buttons.R1, buttons)
	}

	/** The old DPadView, as it was */
	private class OldDPad(val width: Float, val height: Float)
	{
		var state: DPadDirection? = null
		private fun directionForPosition(position: com.metallic.chiaki.touchcontrols.Vector): DPadDirection
		{
			val dir = (position / com.metallic.chiaki.touchcontrols.Vector(width, height) - 0.5f) * 2.0f
			val angleSection = kotlin.math.PI.toFloat() * 2.0f / 8.0f
			val angle = kotlin.math.atan2(dir.x, dir.y) + kotlin.math.PI + angleSection * 0.5f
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
		fun update(position: com.metallic.chiaki.touchcontrols.Vector?)
		{
			state = if(position == null) null else
			{
				val xFrac = 2.0f * (position.x / width - 0.5f)
				val yFrac = 2.0f * (position.y / height - 0.5f)
				val radiusSq = xFrac * xFrac + yFrac * yFrac
				if(radiusSq < 0.3f * 0.3f && state != null) state else directionForPosition(position)
			}
		}
	}

	@Test
	fun dpadMatchesTheOldViewEverywhere()
	{
		val r = engine.behaviour("dpad")!!.resolved.rect
		val old = OldDPad(r.width, r.height)
		var y = 0f
		while(y < r.height)
		{
			// A fresh touch at the left edge, then sliding across the row and beyond
			down(0, r.left + 1f to r.top + y)
			old.update(com.metallic.chiaki.touchcontrols.Vector(1f, y))
			var x = -20f
			while(x < r.width + 20f)
			{
				move(0, r.left + x to r.top + y)
				old.update(com.metallic.chiaki.touchcontrols.Vector(x, y))
				assertEquals("at $x,$y", old.state?.bits ?: 0, buttons)
				x += 3f
			}
			up(0)
			old.update(null)
			y += 7f
		}
	}

	@Test
	fun stickMatchesTheOldViewEverywhere()
	{
		val zone = engine.behaviour(ElementIds.STICK_LEFT)!!.resolved
		val radius = zone.stickRadius
		val start = zone.rect.centerX to zone.rect.centerY
		down(0, start)
		var dy = -2f * radius
		while(dy <= 2f * radius)
		{
			var dx = -2f * radius
			while(dx <= 2f * radius)
			{
				move(0, start.first + dx to start.second + dy)
				// The old AnalogStickView
				val length = kotlin.math.sqrt(dx * dx + dy * dy)
				var sx = 0f
				var sy = 0f
				if(length > 0)
				{
					val strength = if(length > radius) 1.0f else length / radius
					val nx = dx / length
					val ny = dy / length
					val box = if(kotlin.math.abs(nx) > kotlin.math.abs(ny)) kotlin.math.abs(nx) else kotlin.math.abs(ny)
					sx = nx / box * strength
					sy = ny / box * strength
				}
				assertEquals((Short.MAX_VALUE * sx).toInt().toShort(), listener.last.leftX)
				assertEquals((Short.MAX_VALUE * sy).toInt().toShort(), listener.last.leftY)
				dx += radius / 9f
			}
			dy += radius / 9f
		}
	}

	private fun tap(at: Pair<Float, Float>, holdMs: Long = 80, cancelled: Boolean = false)
	{
		down(0, at)
		scheduler.advance(holdMs)
		up(0, at, cancelled)
	}

	@Test
	fun doubleTapRules()
	{
		val spot = viewport.width / 2f to viewport.height / 2f
		// Too quick after the first lift
		tap(spot); scheduler.advance(30); down(0, spot); up(0, spot)
		assertEquals(0, listener.doubleTaps)
		scheduler.advance(1000)
		// The first finger wandered off
		down(0, spot); move(0, spot.first + 20f * density to spot.second); up(0, spot)
		scheduler.advance(100); down(0, spot); up(0, spot)
		assertEquals(0, listener.doubleTaps)
		scheduler.advance(1000)
		// The first one was cancelled
		tap(spot, cancelled = true); scheduler.advance(100); down(0, spot); up(0, spot)
		assertEquals(0, listener.doubleTaps)
		scheduler.advance(1000)
		// The first finger stayed down long: the second comes 300 ms after the first went down
		tap(spot, holdMs = 250); scheduler.advance(60); down(0, spot); up(0, spot)
		assertEquals(0, listener.doubleTaps)
		scheduler.advance(1000)
		// Two fingers at once beside the controls aren't taps
		down(0, spot); down(1, spot.first + 30f to spot.second); up(1); up(0)
		scheduler.advance(100); down(0, spot)
		assertEquals(0, listener.doubleTaps)
		up(0)
		scheduler.advance(1000)
		// And a real one
		tap(spot); scheduler.advance(100); down(0, spot)
		assertEquals(1, listener.doubleTaps)
	}

	@Test
	fun faceSlideOntoAButtonAnotherFingerHolds()
	{
		val face = engine.behaviour("face")!!.resolved
		val cross = face.faceDrawRects[0].let { it.centerX to it.centerY }
		val moon = face.faceDrawRects[1].let { it.centerX to it.centerY }
		down(0, cross)
		down(1, moon)
		assertEquals(Buttons.CROSS or Buttons.MOON, buttons)
		move(0, moon)
		assertEquals(Buttons.MOON, buttons)
		assertEquals(2, listener.haptics.size)
		up(0)
		assertEquals(Buttons.MOON, buttons)
		up(1)
		assertEquals(0, buttons)
	}

	@Test
	fun secondFingerOnAToggleDoesNotFlipIt()
	{
		load(withCustoms(custom("t1", Buttons.BOX, CustomMode.TOGGLE)))
		down(0, center("t1"))
		down(1, center("t1"))
		up(0)
		up(1)
		assertEquals(Buttons.BOX, buttons)
	}

	@Test
	fun turboKeepsGoingWhileAnotherFingerHoldsIt()
	{
		load(withCustoms(custom("tb", Buttons.CROSS, CustomMode.TURBO)))
		down(0, center("tb"))
		down(1, center("tb"))
		up(0)
		scheduler.advance(50)
		assertEquals(0, buttons)
		scheduler.advance(50)
		assertEquals(Buttons.CROSS, buttons)
		up(1)
		assertEquals(0, buttons)
		assertEquals(0, scheduler.pending)
	}

	@Test
	fun resettingFromAHapticCallbackLeavesNothingRunning()
	{
		load(withCustoms(custom("tb", Buttons.CROSS, CustomMode.TURBO)))
		val resetting = object : ControlsListener by listener
		{
			override fun onHaptic(strong: Boolean) = engine.resetAll()
		}
		engine = ControlsEngine(scheduler, resetting, GestureConfig(density, 8f * density, 100f * density))
		load(withCustoms(custom("tb", Buttons.CROSS, CustomMode.TURBO)))
		down(0, center("tb"))
		scheduler.advance(1000)
		assertEquals(0, buttons)
		assertEquals(0, scheduler.pending)
		val tp = engine.behaviour(ElementIds.TOUCHPAD)!!.resolved.rect
		down(1, tp.centerX to tp.centerY)
		assertReleased()
	}

	@Test
	fun noScreenNoControls()
	{
		engine.setLayout(LayoutResolver.resolve(DefaultLayout.layout, Viewport(0, 0, density)))
		assertTrue(engine.behaviours.isEmpty())
		down(0, 10f to 10f)
		assertEquals(0, buttons)
	}

	@Test
	fun faceClusterHasNoHoleBetweenItsButtons()
	{
		for(scale in listOf(0.6f, 0.83f, 1f, 1.1f, 1.37f, 1.6f))
			for(d in listOf(1f, 1.33125f, 2f, 2.54f, 2.625f, 3f))
			{
				val face = LayoutResolver.resolve(DefaultLayout.layout.copy(scale = scale), Viewport(2400, 1080, d)).first { it.id == "face" }
				val r = face.rect
				var y = r.top + 0.5f
				while(y < r.bottom)
				{
					var x = r.left + 0.5f
					while(x < r.right)
					{
						assertTrue("scale $scale d $d at $x,$y", face.faceRects.any { it.contains(x, y) })
						x += 1f
					}
					y += 1f
				}
			}
	}
}
