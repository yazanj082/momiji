// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.math.abs

class LayoutCodecTest
{
	private var ids = 0
	private val newId = { "gen${ids++}" }

	private fun sample(): ControlLayout
	{
		val elements = DefaultLayout.layout.elements.map {
			when(it.id)
			{
				"l1" -> it.copy(x = Anchor(0f, 60f), y = Anchor(0.5f, -10f), widthDp = 96f, heightDp = 96f, opacity = 2f)
				"ps" -> it.copy(visible = false)
				ElementIds.STICK_RIGHT -> it.copy(fill = null, x = Anchor(1f, -40f), y = Anchor(1f, -40f), widthDp = 180f, heightDp = 180f, stick = StickConfig(StickMode.FIXED, 60f))
				else -> it
			}
		} + ControlElement(id = "c1", type = ElementType.CUSTOM, x = Anchor(0.5f, 20f), y = Anchor(1f, -100f),
			widthDp = 72f, heightDp = 64f, opacity = 0.5f,
			custom = CustomConfig(Buttons.CROSS or Buttons.R1, r2 = true, mode = CustomMode.TURBO, turboRate = 12, label = "Jump"))
		return ControlLayout(id = "a", name = "My layout", opacity = 1.5f, scale = 1.2f, elements = elements)
	}

	@Test
	fun roundTrip()
	{
		val store = LayoutStore(activeId = "a", layouts = listOf(sample()))
		val decoded = LayoutCodec.decode(LayoutCodec.encode(store), newId)
		assertEquals(store, decoded)
	}

	@Test
	fun defaultLayoutIsAlreadyClean()
	{
		assertEquals(DefaultLayout.layout, LayoutCodec.sanitize(DefaultLayout.layout))
	}

	@Test
	fun unknownElementTypeIsSkippedNotTheFile()
	{
		val json = LayoutCodec.encode(LayoutStore("a", listOf(sample())))
			.replace("\"type\": \"custom\"", "\"type\": \"hologram\"")
		val decoded = LayoutCodec.decode(json, newId)
		val layout = decoded.layouts.single()
		assertFalse(layout.elements.any { it.id == "c1" })
		assertEquals(ElementIds.BUILTIN.size, layout.elements.size)
		assertEquals(96f, layout.element("l1")!!.widthDp)
	}

	@Test
	fun unknownModesFallBack()
	{
		val json = LayoutCodec.encode(LayoutStore("a", listOf(sample())))
			.replace("\"mode\": \"turbo\"", "\"mode\": \"warp\"")
			.replace("\"mode\": \"fixed\"", "\"mode\": \"orbit\"")
		val layout = LayoutCodec.decode(json, newId).layouts.single()
		assertEquals(CustomMode.HOLD, layout.element("c1")!!.custom!!.mode)
		assertEquals(StickMode.FLOATING, layout.element(ElementIds.STICK_RIGHT)!!.stick!!.mode)
	}

	@Test
	fun valuesOutOfRangeAreBroughtIn()
	{
		val bad = sample().copy(opacity = 99f, scale = 0f, elements = sample().elements.map {
			when(it.id)
			{
				"l1" -> it.copy(widthDp = 1e9f, opacity = -3f, x = Anchor(0.9f, 1e7f))
				"c1" -> it.copy(custom = it.custom!!.copy(turboRate = 0, buttons = -1, label = "   a very long label here  "))
				ElementIds.STICK_RIGHT -> it.copy(stick = StickConfig(StickMode.FIXED, 5f))
				else -> it
			}
		})
		val layout = LayoutCodec.decode(LayoutCodec.encode(LayoutStore("a", listOf(bad))), newId).layouts.single()
		assertEquals(ControlLayout.MAX_OPACITY, layout.opacity)
		assertEquals(ControlLayout.MIN_SCALE, layout.scale)
		val l1 = layout.element("l1")!!
		assertEquals(2000f, l1.widthDp)
		assertEquals(ControlLayout.MIN_OPACITY, l1.opacity)
		assertEquals(1f, l1.x.fraction)
		assertEquals(4000f, l1.x.offsetDp)
		val c1 = layout.element("c1")!!.custom!!
		assertEquals(CustomConfig.MIN_TURBO_RATE, c1.turboRate)
		assertEquals(Buttons.ALL, c1.buttons)
		assertEquals("a very long", c1.label)
		assertEquals(StickConfig.MIN_RADIUS_DP, layout.element(ElementIds.STICK_RIGHT)!!.stick!!.radiusDp)
	}

	@Test
	fun brokenAndNonNumbersAreRepaired()
	{
		val json = LayoutCodec.encode(LayoutStore("a", listOf(sample())))
			.replace(Regex("\"width\": 96\\.0"), "\"width\": \"wide\"")
		val layout = LayoutCodec.decode(json, newId).layouts.single()
		// L1 without a usable size goes back to its default place, keeping its visibility and opacity
		assertEquals(DefaultLayout.element("l1")!!.copy(opacity = 2f), layout.element("l1"))
	}

	@Test
	fun missingBuiltinsComeBackAndDuplicatesGo()
	{
		val l = sample()
		val messy = l.copy(elements = l.elements.filter { it.id != "dpad" } + l.element("l1")!!.copy(widthDp = 50f))
		val layout = LayoutCodec.sanitize(messy)
		assertEquals(DefaultLayout.element("dpad"), layout.element("dpad"))
		assertEquals(96f, layout.element("l1")!!.widthDp)
		assertEquals(ElementIds.BUILTIN.size + 1, layout.elements.size)
		// Default drawing order, then the player's buttons
		assertEquals(DefaultLayout.layout.elements.map { it.id } + "c1", layout.elements.map { it.id })
	}

	@Test
	fun builtinTypesCannotBeFaked()
	{
		val l = sample()
		val faked = l.copy(elements = l.elements + ControlElement(id = "extra", type = ElementType.DPAD, x = Anchor(0f, 0f), y = Anchor(0f, 0f), widthDp = 100f, heightDp = 100f))
		val layout = LayoutCodec.sanitize(faked)
		assertFalse(layout.elements.any { it.id == "extra" })
		// A fill on something other than a stick is dropped
		val filledDpad = l.copy(elements = l.elements.map { if(it.id == "dpad") it.copy(fill = Fill(0f, 1f, Anchor(0f, 0f))) else it })
		assertEquals(null, LayoutCodec.sanitize(filledDpad).element("dpad")!!.fill)
	}

	@Test
	fun emptyCustomButtonsAreDropped()
	{
		val l = sample()
		val empty = l.copy(elements = l.elements.map { if(it.id == "c1") it.copy(custom = CustomConfig(0)) else it })
		assertFalse(LayoutCodec.sanitize(empty).elements.any { it.id == "c1" })
	}

	@Test
	fun layoutIdsAreUniqueAndNeverDefault()
	{
		val store = LayoutStore(activeId = "missing", layouts = listOf(
			sample().copy(id = ControlLayout.DEFAULT_ID),
			sample().copy(id = "a"),
			sample().copy(id = "a"),
			sample().copy(id = "")))
		val clean = LayoutCodec.sanitize(store, newId)
		val idList = clean.layouts.map { it.id }
		assertEquals(idList.toSet().size, idList.size)
		assertFalse(ControlLayout.DEFAULT_ID in idList)
		assertTrue("a" in idList)
		assertEquals(ControlLayout.DEFAULT_ID, clean.activeId)
	}

	@Test
	fun notALayoutsFileIsRefused()
	{
		for(json in listOf("", "{", "[]", "{\"format\":\"other\",\"version\":1}", "{\"format\":\"momiji-controls\",\"version\":2,\"layouts\":[]}"))
		{
			try
			{
				LayoutCodec.decode(json, newId)
				fail("accepted: $json")
			}
			catch(e: LayoutCodec.FormatException) {}
		}
	}

	@Test
	fun anchorsForPutTheElementBackWhereItWas()
	{
		val viewport = Viewport(2340, 1080, 2.625f)
		for(scale in listOf(0.6f, 1f, 1.37f, 1.6f))
		{
			for(px in listOf(0f, 37f, 300f, 1000f, 1169f, 1700f, 2200f))
			{
				for(py in listOf(0f, 13f, 400f, 900f, 1000f))
				{
					val element = ControlElement(id = "c", type = ElementType.CUSTOM, x = Anchor(0f, 0f), y = Anchor(0f, 0f),
						widthDp = 64f, heightDp = 64f, custom = CustomConfig(Buttons.CROSS))
					val size = LayoutResolver.resolve(element, scale, viewport).rect
					val wanted = PxRect(px, py, px + size.width, py + size.height)
					if(wanted.right > viewport.width || wanted.bottom > viewport.height)
						continue
					val (ax, ay) = LayoutResolver.anchorsFor(wanted, viewport, scale)
					val placed = LayoutResolver.resolve(element.copy(x = ax, y = ay), scale, viewport).rect
					assertTrue("scale $scale at $px,$py: $placed", abs(placed.left - wanted.left) <= 1f && abs(placed.top - wanted.top) <= 1f)
				}
			}
		}
	}

	@Test
	fun scaleKeepsNeighboursTogether()
	{
		val viewport = Viewport(2400, 1080, 3f)
		for(scale in listOf(0.6f, 1.6f))
		{
			val r = LayoutResolver.resolve(DefaultLayout.layout.copy(scale = scale), viewport).associateBy { it.id }
			// Share stays 32 dp right of L2
			assertEquals(r.getValue("l2").rect.right + LayoutResolver.sizePx(32f, 3f * scale), r.getValue("share").rect.left, 1f)
			// The sticks start right under the D-pad and the face buttons
			assertEquals(r.getValue("dpad").rect.bottom, r.getValue(ElementIds.STICK_LEFT).rect.top, 1f)
			assertEquals(r.getValue("face").rect.bottom, r.getValue(ElementIds.STICK_RIGHT).rect.top, 1f)
		}
	}

	@Test
	fun tooBigForTheWindowShrinksAndStaysInside()
	{
		val viewport = Viewport(600, 300, 1f)
		val r = LayoutResolver.resolve(DefaultLayout.layout.copy(scale = 1.6f), viewport)
		for(e in r)
		{
			assertTrue("${e.id} ${e.rect}", e.rect.left >= 0f && e.rect.top >= 0f && e.rect.right <= 600f && e.rect.bottom <= 300f)
		}
		val tp = r.first { it.id == ElementIds.TOUCHPAD }.rect
		assertEquals(942f / 1920f, tp.height / tp.width, 0.01f)
		assertNotEquals(0f, tp.width)
	}

	@Test
	fun nonFiniteValuesNeverReachTheFile()
	{
		val l = sample()
		val broken = l.copy(opacity = Float.NaN, elements = l.elements.map {
			if(it.id == ElementIds.STICK_RIGHT) it.copy(stick = StickConfig(StickMode.FIXED, Float.NaN)) else it
		})
		val clean = LayoutCodec.sanitize(broken)
		assertEquals(StickConfig.DEFAULT_RADIUS_DP, clean.element(ElementIds.STICK_RIGHT)!!.stick!!.radiusDp)
		assertEquals(1f, clean.opacity)
		// Writing never fails, even given a broken layout
		val json = LayoutCodec.encode(LayoutStore("a", listOf(broken.copy(elements = broken.elements.map { if(it.id == "l1") it.copy(widthDp = Float.POSITIVE_INFINITY) else it }))))
		assertTrue(LayoutCodec.decode(json, newId).layouts.size == 1)
	}

	@Test
	fun badVersionsMissingLayoutsAndTrailingTextAreRefused()
	{
		val good = LayoutCodec.encode(LayoutStore("a", listOf(sample())))
		for(json in listOf(
			good.replace("\"version\": 1", "\"version\": 0"),
			good.replace("\"version\": 1", "\"version\": 1.5"),
			"{\"format\":\"momiji-controls\",\"version\":1}",
			"{\"format\":\"momiji-controls\",\"version\":1,\"layouts\":null}",
			good + " trailing"))
		{
			try
			{
				LayoutCodec.decode(json, newId)
				fail("accepted: ${json.take(80)}")
			}
			catch(e: LayoutCodec.FormatException) {}
		}
		assertEquals(1, LayoutCodec.decode(good, newId).layouts.size)
	}
}
