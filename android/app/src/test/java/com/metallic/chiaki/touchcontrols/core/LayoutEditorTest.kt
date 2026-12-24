// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutEditorTest
{
	private val phone = Viewport(2400, 1080, 2.625f)
	private val viewports = listOf(phone, Viewport(1280, 720, 2f), Viewport(1920, 1200, 1.5f), Viewport(2340, 1080, 3f), Viewport(640, 360, 1f))

	private fun editor(scale: Float = 1f) = LayoutEditor(DefaultLayout.layout.copy(id = "a", name = "A", scale = scale))

	private fun assertRect(expected: PxRect, actual: PxRect, tolerance: Float = 1.01f)
	{
		assertEquals("left of $actual", expected.left, actual.left, tolerance)
		assertEquals("top of $actual", expected.top, actual.top, tolerance)
		assertEquals("right of $actual", expected.right, actual.right, tolerance)
		assertEquals("bottom of $actual", expected.bottom, actual.bottom, tolerance)
	}

	@Test
	fun aDragIsOneStepToUndo()
	{
		val e = editor()
		val before = e.layout
		e.begin()
		for(i in 0..20)
			e.moveTo("l1", 300f + i * 10, 400f, phone, snap = false)
		e.end()
		val after = e.layout
		assertNotEquals(before, after)
		e.undo()
		assertEquals(before, e.layout)
		assertFalse(e.canUndo)
		assertFalse(e.isChanged)
		e.redo()
		assertEquals(after, e.layout)
		assertFalse(e.canRedo)
	}

	@Test
	fun undoWaitsForTheEndOfADrag()
	{
		val e = editor()
		e.setLayoutScale(1.1f)
		e.begin()
		e.moveTo("l1", 300f, 400f, phone, snap = false)
		val dragged = e.layout
		assertFalse(e.canUndo)
		e.undo()
		assertEquals(dragged, e.layout)
		for(i in 1..20)
			e.moveTo("l1", 300f + i * 10, 400f, phone, snap = false)
		e.end()
		// The drag and the size, not every move
		e.undo()
		assertEquals(1.1f, e.layout.scale, 0f)
		assertTrue(e.canUndo)
		e.undo()
		assertFalse(e.canUndo || e.isChanged)
	}

	@Test
	fun aSliderDuringADragIsTheSameStep()
	{
		val e = editor()
		e.begin()
		e.moveTo("l1", 300f, 400f, phone, snap = false)
		e.begin()
		e.setLayoutOpacity(0.5f)
		e.end()
		for(i in 1..20)
			e.moveTo("l1", 300f + i * 10, 400f, phone, snap = false)
		e.end()
		assertTrue(e.canUndo)
		e.undo()
		assertFalse(e.canUndo || e.isChanged)
	}

	@Test
	fun cancelGoesBackAndLostEndsAreMadeUpFor()
	{
		val e = editor()
		val before = e.layout
		e.begin()
		e.moveTo("l1", 300f, 400f, phone, snap = false)
		e.cancel()
		assertEquals(before, e.layout)
		assertFalse(e.canUndo)
		e.cancel()
		e.end()
		e.begin()
		e.begin()
		e.moveTo("l1", 300f, 400f, phone, snap = false)
		e.endAll()
		e.endAll()
		assertTrue(e.canUndo)
		e.undo()
		assertEquals(before, e.layout)
	}

	@Test
	fun resizingNeverMakesASizeThatSavingWouldChange()
	{
		// In a window so small that controls are shown smaller than their own smallest size
		val tiny = Viewport(60, 40, 1f)
		for(id in DefaultLayout.layout.elements.map { it.id })
			for(corner in Corner.values())
				for(x in listOf(-50f, 5f, 30f, 59f, 200f))
				{
					val e = editor()
					e.moveTo(id, 10f, 10f, tiny, snap = false)
					e.resizeTo(id, corner, x, x / 2, tiny)
					assertEquals("$id $corner $x", e.layout, LayoutCodec.sanitize(e.layout))
				}
	}

	@Test
	fun undoWithNothingToUndoChangesNothing()
	{
		val e = editor()
		e.undo()
		e.redo()
		assertFalse(e.canUndo || e.canRedo || e.isChanged)
	}

	@Test
	fun aNewChangeForgetsRedo()
	{
		val e = editor()
		e.setVisible("l1", false)
		e.undo()
		assertTrue(e.canRedo)
		e.setVisible("r1", false)
		assertFalse(e.canRedo)
	}

	@Test
	fun aDragThatEndsWhereItBeganIsNoStep()
	{
		val e = editor()
		e.begin()
		e.setOpacity("l1", 2f)
		e.setOpacity("l1", 1f)
		e.end()
		assertFalse(e.canUndo)
	}

	@Test
	fun undoStepsAreLimited()
	{
		val e = editor()
		for(i in 0 until LayoutEditor.MAX_UNDO + 20)
			e.setVisible("l1", i % 2 == 0)
		var steps = 0
		while(e.canUndo)
		{
			e.undo()
			steps++
		}
		assertEquals(LayoutEditor.MAX_UNDO, steps)
	}

	@Test
	fun everyElementGoesWhereItIsMoved()
	{
		for(v in viewports)
			for(scale in listOf(0.6f, 1f, 1.6f))
				for(element in DefaultLayout.layout.elements)
				{
					val e = editor(scale)
					val r = e.rect(element.id, v)!!
					if(r.isEmpty)
						continue
					for(fx in listOf(0f, 0.2f, 0.5f, 0.77f, 1f))
						for(fy in listOf(0f, 0.4f, 1f))
						{
							val left = LayoutResolver.roundPx((v.width - r.width) * fx)
							val top = LayoutResolver.roundPx((v.height - r.height) * fy)
							e.moveTo(element.id, left, top, v, snap = false)
							assertRect(PxRect(left, top, left + r.width, top + r.height), e.rect(element.id, v)!!)
						}
				}
	}

	@Test
	fun movingDoesNotChangeTheSize()
	{
		val e = editor(1.3f)
		repeat(200) { e.moveTo("face", it * 7f, it * 3f, phone) }
		val face = e.layout.element("face")!!
		assertEquals(DefaultLayout.FACE_SIZE_DP, face.widthDp, 0f)
		assertEquals(DefaultLayout.FACE_SIZE_DP, face.heightDp, 0f)
	}

	@Test
	fun staysOnTheScreen()
	{
		val e = editor()
		e.moveTo("l1", -500f, 5000f, phone)
		val r = e.rect("l1", phone)!!
		assertEquals(0f, r.left, 0f)
		assertEquals(phone.height.toFloat(), r.bottom, 0f)
	}

	@Test
	fun snapsToTheMiddleAndToOtherControls()
	{
		val e = editor()
		val w = e.rect("l1", phone)!!.width
		var g = e.moveTo("l1", (phone.width - w) / 2 + 8f, 700f, phone)
		assertEquals(phone.width / 2f, g.x!!, 0f)
		assertEquals(phone.width / 2f, e.rect("l1", phone)!!.centerX, 1f)
		// R1's top
		val r1 = e.rect("r1", phone)!!
		g = e.moveTo("l1", 900f, r1.top + 5f, phone)
		assertEquals(r1.top, e.rect("l1", phone)!!.top, 1f)
		assertNotNull(g.y)
	}

	@Test
	fun doesNotSnapToHiddenControls()
	{
		val e = LayoutEditor(DefaultLayout.layout.copy(elements = DefaultLayout.layout.elements.map { it.copy(visible = it.id == "l1") }))
		val g = e.moveTo("l1", 900f, 90f, phone)
		assertNull(g.x)
		assertNull(g.y)
		// The grid instead
		val r = e.rect("l1", phone)!!
		assertEquals(0f, (r.left / (LayoutEditor.GRID_DP * phone.density)).let { it - Math.round(it) }, 0.05f)
	}

	@Test
	fun resizingKeepsTheOppositeCornerAndTheShape()
	{
		for(corner in Corner.values())
			for(id in listOf("l2", "face", "dpad", "touchpad"))
			{
				val e = editor()
				e.moveTo(id, 800f, 300f, phone, snap = false)
				val r = e.rect(id, phone)!!
				val x = if(corner.right) r.right + 60 else r.left - 60
				val y = if(corner.bottom) r.bottom + 10 else r.top - 10
				e.resizeTo(id, corner, x, y, phone)
				val n = e.rect(id, phone)!!
				assertEquals("$id $corner", r.width + 60, n.width, 1.5f)
				assertEquals("$id $corner", r.height / r.width, n.height / n.width, 0.01f)
				assertEquals("$id $corner", if(corner.right) r.left else r.right, if(corner.right) n.left else n.right, 1.5f)
				assertEquals("$id $corner", if(corner.bottom) r.top else r.bottom, if(corner.bottom) n.top else n.bottom, 1.5f)
			}
	}

	@Test
	fun resizingStopsAtTheLimits()
	{
		val e = editor()
		e.moveTo("l1", 800f, 300f, phone, snap = false)
		e.resizeTo("l1", Corner.BOTTOM_RIGHT, 0f, 0f, phone)
		assertEquals(32f, e.layout.element("l1")!!.widthDp, 0.5f)
		e.resizeTo("l1", Corner.BOTTOM_RIGHT, 9999f, 9999f, phone)
		val r = e.rect("l1", phone)!!
		assertTrue("$r", r.right <= phone.width && r.bottom <= phone.height && r.left >= 799f && r.top >= 299f)
	}

	@Test
	fun aStickZoneIsResizedFreely()
	{
		val e = editor()
		val r = e.rect("stick_l", phone)!!
		e.resizeTo("stick_l", Corner.TOP_RIGHT, 700f, r.top - 100, phone)
		val s = e.layout.element("stick_l")!!
		assertNull(s.fill)
		assertRect(PxRect(0f, r.top - 100, 700f, phone.height.toFloat()), e.rect("stick_l", phone)!!)
		// Survives saving
		assertEquals(e.layout, LayoutCodec.sanitize(e.layout))
	}

	@Test
	fun stickModesConvertBothWays()
	{
		val e = editor()
		val zone = e.rect("stick_r", phone)!!
		e.setStickMode("stick_r", StickMode.FIXED, phone)
		var r = e.rect("stick_r", phone)!!
		assertEquals(160f * phone.density, r.width, 1f)
		assertEquals(zone.centerX, r.centerX, 1f)
		assertNull(e.layout.element("stick_r")!!.fill)
		assertEquals(1f, e.size("stick_r"), 0.01f)
		e.setSize("stick_r", 1.5f, phone)
		assertEquals(240f, e.layout.element("stick_r")!!.widthDp, 1f)
		e.setStickMode("stick_r", StickMode.FLOATING, phone)
		r = e.rect("stick_r", phone)!!
		assertEquals(240f * phone.density, r.width, 2f)
		assertEquals(72f, e.layout.element("stick_r")!!.stick!!.radiusDp, 0.5f)
		assertEquals(e.layout, LayoutCodec.sanitize(e.layout))
	}

	@Test
	fun sizeSliderKeepsTheMiddle()
	{
		val e = editor()
		for(id in listOf("dpad", "face", "touchpad"))
		{
			e.moveTo(id, 700f, 250f, phone, snap = false)
			val r = e.rect(id, phone)!!
			for(size in listOf(0.5f, 0.8f, 1.2f, 1f))
			{
				e.setSize(id, size, phone)
				assertEquals(size, e.size(id), 0.01f)
				val n = e.rect(id, phone)!!
				assertEquals(r.centerX, n.centerX, 2f)
				assertEquals(r.centerY, n.centerY, 2f)
			}
		}
	}

	@Test
	fun customButtons()
	{
		val e = editor()
		e.addCustom("c1", CustomConfig(Buttons.L1 or Buttons.R1), phone, 1200f, 600f)
		val c = e.layout.element("c1")!!
		assertEquals(CustomLabels.widthDpFor(c.custom!!), c.widthDp, 0f)
		assertEquals(1200f, e.rect("c1", phone)!!.centerX, 1f)
		// Its width follows its text
		e.setCustom("c1", CustomConfig(Buttons.CROSS), phone)
		assertEquals(64f, e.layout.element("c1")!!.widthDp, 0.5f)
		assertEquals(1200f, e.rect("c1", phone)!!.centerX, 1.5f)
		// but not once the player chose one
		e.resizeTo("c1", Corner.BOTTOM_RIGHT, 1700f, 700f, phone)
		val width = e.layout.element("c1")!!.widthDp
		e.setCustom("c1", CustomConfig(Buttons.CROSS, label = "Long label"), phone)
		assertEquals(width, e.layout.element("c1")!!.widthDp, 0f)
		assertEquals(e.layout, LayoutCodec.sanitize(e.layout))
		// Only these can be deleted
		e.deleteCustom("l1")
		assertNotNull(e.layout.element("l1"))
		e.reset()
		assertNotNull(e.layout.element("c1"))
		e.deleteCustom("c1")
		assertNull(e.layout.element("c1"))
		e.undo()
		assertNotNull(e.layout.element("c1"))
	}

	@Test
	fun customButtonsAreLimited()
	{
		val e = editor()
		repeat(LayoutCodec.MAX_CUSTOM_ELEMENTS + 5) { e.addCustom("c$it", CustomConfig(Buttons.PS), phone, 500f, 500f) }
		assertEquals(LayoutCodec.MAX_CUSTOM_ELEMENTS, e.customCount)
		assertFalse(e.canAddCustom)
	}

	@Test
	fun resetIsTheDefaultAndCanBeUndone()
	{
		val e = editor(1.4f)
		e.setOpacity("l1", 2f)
		e.moveTo("dpad", 900f, 100f, phone)
		val before = e.layout
		e.reset()
		assertEquals(DefaultLayout.layout.elements, e.layout.elements)
		assertEquals(1f, e.layout.scale, 0f)
		assertEquals("a", e.layout.id)
		e.undo()
		assertEquals(before, e.layout)
	}

	@Test
	fun tapsPickTheSmallestThenGoOn()
	{
		val e = editor()
		val l3 = e.rect("l3", phone)!!
		assertEquals("l3", e.pick(l3.centerX, l3.centerY, null, phone))
		assertEquals("stick_l", e.pick(l3.centerX, l3.centerY, "l3", phone))
		assertEquals("l3", e.pick(l3.centerX, l3.centerY, "stick_l", phone))
		assertEquals("l3", e.pick(l3.centerX, l3.centerY, "face", phone))
		assertNull(e.pick(phone.width / 2f, phone.height / 2f, "face", phone))
	}

	@Test
	fun storeEdits()
	{
		val a = DefaultLayout.layout.copy(id = "a", name = "Layout 1")
		var s = LayoutStore().withSaved(a, activate = true)
		assertEquals("a", s.activeId)
		assertEquals("Layout 2", s.freeName { "Layout $it" })
		s = s.withSaved(a.copy(id = "b", name = "Layout 2"), activate = false)
		assertEquals("a", s.activeId)
		s = s.withSaved(a.copy(scale = 1.2f), activate = false)
		assertEquals(listOf("a", "b"), s.layouts.map { it.id })
		assertEquals(1.2f, s.active.scale, 0f)
		assertEquals("a", s.withActive("nothing").activeId)
		assertEquals("b", s.withActive("b").activeId)
		assertEquals("Mine", s.withName("a", "  Mine ").layout("a")!!.name)
		assertEquals("Layout 1", s.withName("a", "  ").layout("a")!!.name)
		s = s.without("a")
		assertEquals(ControlLayout.DEFAULT_ID, s.activeId)
		assertEquals("Layout 1", s.freeName { "Layout $it" })
		repeat(LayoutCodec.MAX_LAYOUTS + 3) { s = s.withSaved(a.copy(id = "x$it"), activate = false) }
		assertEquals(LayoutCodec.MAX_LAYOUTS, s.layouts.size)
	}
}
