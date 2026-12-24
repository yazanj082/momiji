// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import com.metallic.chiaki.R
import com.metallic.chiaki.touchcontrols.core.BuiltinButton
import com.metallic.chiaki.touchcontrols.core.ButtonInput
import com.metallic.chiaki.touchcontrols.core.ControlElement
import com.metallic.chiaki.touchcontrols.core.CustomLabels
import com.metallic.chiaki.touchcontrols.core.ElementIds
import com.metallic.chiaki.touchcontrols.core.ElementType

/** What a control is called in the editor */
fun ControlElement.displayName(context: Context): String = when(type)
{
	ElementType.BUTTON -> BuiltinButton.forId(id)?.let {
		when(it)
		{
			BuiltinButton.PS -> context.getString(R.string.button_ps)
			BuiltinButton.SHARE -> context.getString(R.string.controls_button_share)
			BuiltinButton.OPTIONS -> context.getString(R.string.controls_button_options)
			else -> it.name
		}
	} ?: id
	ElementType.FACE -> context.getString(R.string.controls_face_buttons)
	ElementType.DPAD -> context.getString(R.string.controls_dpad)
	ElementType.STICK -> context.getString(if(id == ElementIds.STICK_LEFT) R.string.controls_stick_left else R.string.controls_stick_right)
	ElementType.TOUCHPAD -> context.getString(R.string.controls_touchpad)
	ElementType.CUSTOM -> custom?.let { CustomLabels.text(it) } ?: ""
}

/** For screen readers, which can't read the symbols */
fun ButtonInput.displayName(context: Context): String = when(this)
{
	ButtonInput.CROSS -> context.getString(R.string.controls_button_cross)
	ButtonInput.MOON -> context.getString(R.string.controls_button_circle)
	ButtonInput.BOX -> context.getString(R.string.controls_button_square)
	ButtonInput.PYRAMID -> context.getString(R.string.controls_button_triangle)
	ButtonInput.DPAD_UP -> context.getString(R.string.controls_button_up)
	ButtonInput.DPAD_DOWN -> context.getString(R.string.controls_button_down)
	ButtonInput.DPAD_LEFT -> context.getString(R.string.controls_button_left)
	ButtonInput.DPAD_RIGHT -> context.getString(R.string.controls_button_right)
	ButtonInput.SHARE -> context.getString(R.string.controls_button_share)
	ButtonInput.OPTIONS -> context.getString(R.string.controls_button_options)
	ButtonInput.PS -> context.getString(R.string.button_ps)
	ButtonInput.TOUCHPAD -> context.getString(R.string.controls_button_touchpad)
	else -> symbol
}

/** Fonts draw some of the symbols much smaller than letters: how much bigger they have to be */
fun symbolScale(symbol: String): Float = when(symbol)
{
	"○", "□", "△" -> 1.5f
	"↑", "↓", "←", "→" -> 1.3f
	else -> 1f
}

fun readableSymbols(text: String): CharSequence = SpannableString(text).also { s ->
	text.forEachIndexed { i, c ->
		val scale = symbolScale(c.toString())
		if(scale != 1f)
			s.setSpan(RelativeSizeSpan(scale), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
	}
}
