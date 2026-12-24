// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomLabelsTest
{
	@Test
	fun everyInputIsListedOnce()
	{
		assertEquals(Buttons.ALL, ButtonInput.ALL.fold(0) { bits, i ->
			assertEquals("${i.name} shares a button", 0, bits and i.bits)
			bits or i.bits
		})
		assertEquals(1, ButtonInput.ALL.count { it.l2 })
		assertEquals(1, ButtonInput.ALL.count { it.r2 })
		assertEquals(ButtonInput.ALL.size, ButtonInput.ALL.map { it.symbol }.toSet().size)
	}

	@Test
	fun inputsRoundTrip()
	{
		val inputs = listOf(ButtonInput.R1, ButtonInput.L2, ButtonInput.CROSS, ButtonInput.TOUCHPAD)
		val config = ButtonInput.set(CustomConfig(Buttons.PS, r2 = true, mode = CustomMode.TURBO, label = "x"), inputs)
		assertEquals(inputs, ButtonInput.of(config))
		assertEquals(CustomMode.TURBO, config.mode)
		assertEquals("x", config.label)
		assertTrue(ButtonInput.set(config, emptyList()).isEmpty)
	}

	@Test
	fun textIsTheLabelOrWhatItPresses()
	{
		assertEquals("L1+R1", CustomLabels.text(CustomConfig(Buttons.R1 or Buttons.L1)))
		assertEquals("Jump", CustomLabels.text(CustomConfig(Buttons.R1, label = "Jump")))
		assertEquals("L2+✕", CustomLabels.text(CustomConfig(Buttons.CROSS, l2 = true, label = " ")))
	}

	@Test
	fun onlyOneButtonWithoutLabelHasAPicture()
	{
		assertEquals(ButtonInput.R2, CustomLabels.iconInput(CustomConfig(0, r2 = true)))
		assertNull(CustomLabels.iconInput(CustomConfig(0, r2 = true, label = "Fire")))
		assertNull(CustomLabels.iconInput(CustomConfig(Buttons.CROSS, r2 = true)))
	}

	@Test
	fun longerTextsAreWider()
	{
		assertEquals(64f, CustomLabels.widthDpFor(CustomConfig(Buttons.OPTIONS)), 0f)
		assertEquals(64f, CustomLabels.widthDpFor(CustomConfig(Buttons.L1, label = "Run")), 0f)
		val five = CustomLabels.widthDpFor(CustomConfig(Buttons.L1 or Buttons.R1))
		val twelve = CustomLabels.widthDpFor(CustomConfig(Buttons.L1, label = "123456789012"))
		assertTrue(five > 64f && twelve > five)
		assertEquals(twelve, CustomLabels.widthDpFor(CustomConfig(Buttons.ALL)), 0f)
	}
}
