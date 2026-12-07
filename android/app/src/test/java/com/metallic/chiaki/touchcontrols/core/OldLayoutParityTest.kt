// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor
import kotlin.math.min

/**
 * The old fragment_controls.xml, written out from its constraints, and the old touch dispatch
 * (ViewGroup order + ButtonView.bestFittingTouchView), compared with the new layout and engine.
 */
class OldLayoutParityTest
{
	private data class Screen(val widthPx: Int, val heightPx: Int, val density: Float)

	private val screens = listOf(
		Screen(2340, 1080, 2.625f),  // 20:9 phone, 411 dp high
		Screen(2400, 1080, 3f),      // 360 dp high: R1 overlaps △ and ○
		Screen(1600, 720, 2f),
		Screen(2560, 1600, 2f),      // tablet 16:10
		Screen(1920, 1080, 1.5f),
		Screen(3088, 1440, 3.5f),
		Screen(2992, 1344, 2.8125f), // 450 dpi
		Screen(1280, 800, 1f),       // DeX-like window
		Screen(2401, 1079, 2.75f))   // odd sizes

	/** getDimensionPixelSize */
	private fun dp(v: Float, d: Float): Float
	{
		val r = (v * d + 0.5f).toInt()
		return (if(r == 0 && v > 0f) 1 else r).toFloat()
	}

	private fun round(v: Float) = floor(v + 0.5f)

	private class OldView(val name: String, val rect: PxRect, val isButton: Boolean)

	/** The root's children in XML order (later = on top), and the face buttons inside their layout */
	private class OldLayout(val root: List<OldView>, val face: PxRect, val faceButtons: List<OldView>)

	private fun oldLayout(s: Screen): OldLayout
	{
		val d = s.density
		val w = s.widthPx.toFloat()
		val h = s.heightPx.toFloat()
		val guide = round(0.5f * w)

		val dpadSize = dp(160f, d)
		val dpadTop = round((h - dp(16f, d) - dpadSize) / 2f)
		val dpad = PxRect(dp(16f, d), dpadTop, dp(16f, d) + dpadSize, dpadTop + dpadSize)

		val faceSize = dp(176f, d)
		val faceTop = round((h - dp(32f, d) - faceSize) / 2f)
		val faceRight = w - dp(32f, d)
		val face = PxRect(faceRight - faceSize, faceTop, faceRight, faceTop + faceSize)

		val stickL = PxRect(0f, dpad.bottom, guide, h)
		val stickR = PxRect(guide, face.bottom, w, h)

		val tpWidth = min(w, dp(300f, d))
		val tpHeight = round(tpWidth * 942f / 1920f)
		val tpLeft = round((w - tpWidth) / 2f)
		val tpTop = dp(32f, d)
		val touchpad = PxRect(tpLeft, tpTop, tpLeft + tpWidth, tpTop + tpHeight)

		fun box(left: Float, top: Float, bw: Float, bh: Float) = PxRect(left, top, left + bw, top + bh)
		val s64 = dp(64f, d)
		val s48 = dp(48f, d)
		val l3 = box(0f, h - s64, s64, s64)
		val r3 = box(w - s64, h - s64, s64, s64)
		val ps = box(round((w - s48) / 2f), h - s48, s48, s48)
		val l2 = box(0f, 0f, dp(88f, d), dp(80f, d))
		val l1 = box(dp(40f, d), dp(32f, d), dp(80f, d), dp(80f, d))
		val share = box(l2.right + dp(32f, d), 0f, s48, s48)
		val r2 = box(w - dp(88f, d), 0f, dp(88f, d), dp(80f, d))
		val r1 = box(w - dp(40f, d) - dp(80f, d), dp(32f, d), dp(80f, d), dp(80f, d))
		val options = box(r2.left - dp(32f, d) - s48, 0f, s48, s48)

		val half = dp(88f, d)
		val faceButtons = listOf(
			OldView("cross", PxRect(face.left, face.bottom - half, face.right, face.bottom), true),
			OldView("moon", PxRect(face.right - half, face.top, face.right, face.bottom), true),
			OldView("pyramid", PxRect(face.left, face.top, face.right, face.top + half), true),
			OldView("box", PxRect(face.left, face.top, face.left + half, face.bottom), true))

		val root = listOf(
			OldView(ElementIds.STICK_LEFT, stickL, false),
			OldView(ElementIds.STICK_RIGHT, stickR, false),
			OldView(ElementIds.TOUCHPAD, touchpad, false),
			OldView(ElementIds.DPAD, dpad, false),
			OldView(ElementIds.FACE, face, false),
			OldView("l3", l3, true), OldView("r3", r3, true), OldView("ps", ps, true),
			OldView("l2", l2, true), OldView("l1", l1, true), OldView("share", share, true),
			OldView("r2", r2, true), OldView("r1", r1, true), OldView("options", options, true))
		return OldLayout(root, face, faceButtons)
	}

	/** ButtonView.bestFittingTouchView: the nearest centre among the sibling buttons containing the point */
	private fun bestFitting(siblings: List<OldView>, x: Float, y: Float): OldView? =
		siblings.filter { it.isButton && it.rect.contains(x, y) }.minByOrNull { it.rect.centerDistanceSq(x, y) }

	/** Old ViewGroup dispatch of a new finger: top child first; a button turns the finger away unless it fits best */
	private fun oldHit(layout: OldLayout, x: Float, y: Float): String?
	{
		for(view in layout.root.asReversed())
		{
			if(!view.rect.contains(x, y))
				continue
			when
			{
				view.isButton -> if(bestFitting(layout.root, x, y) === view) return view.name
				view.name == ElementIds.FACE -> {
					for(b in layout.faceButtons.asReversed())
						if(b.rect.contains(x, y) && bestFitting(layout.faceButtons, x, y) === b)
							return "${ElementIds.FACE}:${b.name}"
				}
				else -> return view.name
			}
		}
		return null
	}

	private fun newHit(engine: ControlsEngine, x: Float, y: Float): String?
	{
		val b = engine.hit(x, y) ?: return null
		if(b is FaceBehaviour)
			return "${ElementIds.FACE}:${FaceButton.values()[b.buttonAt(x, y)!!].name.lowercase()}"
		return b.id
	}

	private fun engine(): ControlsEngine = ControlsEngine(FakeScheduler(), RecordingListener(), GestureConfig(1f, 8f, 100f))

	@Test
	fun defaultLayoutPlacesEverythingWhereTheOldLayoutDid()
	{
		for(s in screens)
		{
			val old = oldLayout(s)
			val resolved = LayoutResolver.resolve(DefaultLayout.layout, Viewport(s.widthPx, s.heightPx, s.density))
			for(view in old.root)
			{
				val r = resolved.first { it.id == view.name }
				assertEquals("$s ${view.name}", view.rect, r.rect)
			}
			val face = resolved.first { it.id == ElementIds.FACE }
			old.faceButtons.forEachIndexed { i, b -> assertEquals("$s face ${b.name}", b.rect, face.faceRects[i]) }
		}
	}

	@Test
	fun defaultLayoutDrawsPicturesWhereTheOldPaddingsDid()
	{
		for(s in screens)
		{
			val d = s.density
			val resolved = LayoutResolver.resolve(DefaultLayout.layout, Viewport(s.widthPx, s.heightPx, s.density))
			fun check(id: String, l: Float, t: Float, r: Float, b: Float)
			{
				val e = resolved.first { it.id == id }
				assertEquals("$s $id", e.rect.inset(dp(l, d), dp(t, d), dp(r, d), dp(b, d)), e.drawRect)
			}
			check("dpad", 16f, 16f, 16f, 16f)
			check("l2", 16f, 8f, 8f, 8f)
			check("r2", 8f, 8f, 16f, 8f)
			listOf("l1", "r1", "ps", "share", "options").forEach { check(it, 8f, 8f, 8f, 8f) }
			check("l3", 0f, 0f, 0f, 0f)
			check("touchpad", 0f, 0f, 0f, 0f)
			val face = resolved.first { it.id == ElementIds.FACE }
			val insets = listOf(
				floatArrayOf(64f, 24f, 64f, 16f), floatArrayOf(24f, 64f, 16f, 64f),
				floatArrayOf(64f, 16f, 64f, 24f), floatArrayOf(16f, 64f, 24f, 64f))
			insets.forEachIndexed { i, ins ->
				assertEquals("$s face $i", face.faceRects[i].inset(dp(ins[0], d), dp(ins[1], d), dp(ins[2], d), dp(ins[3], d)), face.faceDrawRects[i])
			}
			val stick = resolved.first { it.id == ElementIds.STICK_LEFT }
			assertEquals(48f * d, stick.stickRadius, 0.0001f)
			assertEquals(32f * d, stick.handleRadius, 0.0001f)
		}
	}

	@Test
	fun everyTouchGoesWhereItWentBefore()
	{
		for(s in screens)
		{
			val old = oldLayout(s)
			val engine = engine()
			engine.setLayout(LayoutResolver.resolve(DefaultLayout.layout, Viewport(s.widthPx, s.heightPx, s.density)))
			var checked = 0
			var y = 0f
			while(y < s.heightPx)
			{
				var x = 0f
				while(x < s.widthPx)
				{
					// Pixel centres, like real touches between pixel edges
					val px = x + 0.5f
					val py = y + 0.5f
					assertEquals("$s at ($px, $py)", oldHit(old, px, py), newHit(engine, px, py))
					checked++
					x += 3f
				}
				y += 3f
			}
			assertTrue(checked > 100_000)
		}
	}

	@Test
	fun r1BeatsThePyramidOnShortPhones()
	{
		val s = Screen(2400, 1080, 3f)
		val engine = engine()
		engine.setLayout(LayoutResolver.resolve(DefaultLayout.layout, Viewport(s.widthPx, s.heightPx, s.density)))
		val r1 = engine.behaviour("r1")!!.resolved.rect
		val face = engine.behaviour(ElementIds.FACE)!!.resolved.rect
		// Where both are: the bottom left of R1 is inside the cluster's top
		assertTrue(face.top < r1.bottom)
		val x = r1.left + 4f
		val y = r1.bottom - 4f
		assertTrue(face.contains(x, y))
		assertEquals("r1", newHit(engine, x, y))
	}

	@Test
	fun bordersAndTiesGoWhereTheyWentBefore()
	{
		// Whole-pixel positions: exactly on the edges, where half-open bounds and ties decide
		for(s in listOf(Screen(2400, 1080, 3f), Screen(2340, 1080, 2.625f)))
		{
			val old = oldLayout(s)
			val engine = engine()
			engine.setLayout(LayoutResolver.resolve(DefaultLayout.layout, Viewport(s.widthPx, s.heightPx, s.density)))
			for(y in 0 until s.heightPx step 2)
				for(x in 0 until s.widthPx step 2)
					assertEquals("$s at ($x, $y)", oldHit(old, x.toFloat(), y.toFloat()), newHit(engine, x.toFloat(), y.toFloat()))
		}
	}
}
