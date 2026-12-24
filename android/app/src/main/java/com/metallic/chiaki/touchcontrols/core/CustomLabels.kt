// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

/** The inputs a custom button can press, in the order they are listed and written on it */
enum class ButtonInput(val bits: Int, val l2: Boolean, val r2: Boolean, val symbol: String)
{
	L1(Buttons.L1, false, false, "L1"),
	R1(Buttons.R1, false, false, "R1"),
	L2(0, true, false, "L2"),
	R2(0, false, true, "R2"),
	L3(Buttons.L3, false, false, "L3"),
	R3(Buttons.R3, false, false, "R3"),
	CROSS(Buttons.CROSS, false, false, "✕"),
	MOON(Buttons.MOON, false, false, "○"),
	BOX(Buttons.BOX, false, false, "□"),
	PYRAMID(Buttons.PYRAMID, false, false, "△"),
	DPAD_UP(Buttons.DPAD_UP, false, false, "↑"),
	DPAD_DOWN(Buttons.DPAD_DOWN, false, false, "↓"),
	DPAD_LEFT(Buttons.DPAD_LEFT, false, false, "←"),
	DPAD_RIGHT(Buttons.DPAD_RIGHT, false, false, "→"),
	SHARE(Buttons.SHARE, false, false, "SH"),
	OPTIONS(Buttons.OPTIONS, false, false, "OP"),
	PS(Buttons.PS, false, false, "PS"),
	TOUCHPAD(Buttons.TOUCHPAD, false, false, "TP");

	fun isIn(c: CustomConfig) = c.buttons and bits != 0 || l2 && c.l2 || r2 && c.r2

	companion object
	{
		val ALL: List<ButtonInput> = values().toList()

		/** What a custom button presses */
		fun of(c: CustomConfig): List<ButtonInput> = ALL.filter { it.isIn(c) }

		/** The same button, pressing [inputs] */
		fun set(c: CustomConfig, inputs: Collection<ButtonInput>) = c.copy(
			buttons = inputs.fold(0) { bits, i -> bits or i.bits },
			l2 = inputs.any { it.l2 },
			r2 = inputs.any { it.r2 })
	}
}

object CustomLabels
{
	/** What is written on the button: its own label as one piece, or the symbols of what it presses */
	fun symbols(c: CustomConfig): List<String> =
		c.label?.takeIf { it.isNotBlank() }?.let { listOf(it) }
			?: ButtonInput.of(c).flatMapIndexed { i, input -> if(i == 0) listOf(input.symbol) else listOf("+", input.symbol) }

	fun text(c: CustomConfig): String = symbols(c).joinToString("")

	/** The one input whose picture the button shows: only without a label of its own */
	fun iconInput(c: CustomConfig): ButtonInput? =
		if(c.label.isNullOrBlank()) ButtonInput.of(c).singleOrNull() else null

	/** A round button for short texts, wider for longer ones, so they stay readable */
	fun widthDpFor(c: CustomConfig, heightDp: Float = CustomConfig.DEFAULT_SIZE_DP): Float
	{
		if(iconInput(c) != null)
			return heightDp
		val text = text(c)
		val length = text.codePointCount(0, text.length)
		return heightDp * (1f + 0.17f * (length - 3).coerceIn(0, 9))
	}
}
