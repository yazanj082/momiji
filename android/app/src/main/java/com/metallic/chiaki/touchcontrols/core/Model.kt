// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

/*
 * The on-screen controls as data: what a layout is made of, independent of Android,
 * so it can be saved, edited and tested on its own.
 */

/** The controller's buttons, same bits as ControllerState (checked by a test) */
object Buttons
{
	const val CROSS = 1 shl 0
	const val MOON = 1 shl 1
	const val BOX = 1 shl 2
	const val PYRAMID = 1 shl 3
	const val DPAD_LEFT = 1 shl 4
	const val DPAD_RIGHT = 1 shl 5
	const val DPAD_UP = 1 shl 6
	const val DPAD_DOWN = 1 shl 7
	const val L1 = 1 shl 8
	const val R1 = 1 shl 9
	const val L3 = 1 shl 10
	const val R3 = 1 shl 11
	const val OPTIONS = 1 shl 12
	const val SHARE = 1 shl 13
	const val TOUCHPAD = 1 shl 14
	const val PS = 1 shl 15
	const val ALL = 0xffff
}

enum class ElementType(val json: String)
{
	BUTTON("button"),
	FACE("face"),
	DPAD("dpad"),
	STICK("stick"),
	TOUCHPAD("touchpad"),
	CUSTOM("custom");

	companion object
	{
		fun fromJson(s: String?) = values().firstOrNull { it.json == s }
	}
}

enum class StickMode(val json: String)
{
	FLOATING("floating"),
	FIXED("fixed");

	companion object
	{
		fun fromJson(s: String?) = values().firstOrNull { it.json == s }
	}
}

enum class CustomMode(val json: String)
{
	HOLD("hold"),
	TOGGLE("toggle"),
	TURBO("turbo");

	companion object
	{
		fun fromJson(s: String?) = values().firstOrNull { it.json == s }
	}
}

/** Insets in dp, at the element's default size */
data class InsetsDp(val left: Float, val top: Float, val right: Float, val bottom: Float)
{
	constructor(all: Float) : this(all, all, all, all)
	companion object { val ZERO = InsetsDp(0f) }
}

/**
 * The fixed buttons of the default controls: where their picture sits inside the touch area,
 * as in the old fragment_controls.xml paddings.
 */
enum class BuiltinButton(val id: String, val bits: Int, val l2: Boolean, val r2: Boolean, val widthDp: Float, val heightDp: Float, val insets: InsetsDp)
{
	L3("l3", Buttons.L3, false, false, 64f, 64f, InsetsDp.ZERO),
	R3("r3", Buttons.R3, false, false, 64f, 64f, InsetsDp.ZERO),
	PS("ps", Buttons.PS, false, false, 48f, 48f, InsetsDp(8f)),
	L2("l2", 0, true, false, 88f, 80f, InsetsDp(16f, 8f, 8f, 8f)),
	L1("l1", Buttons.L1, false, false, 80f, 80f, InsetsDp(8f)),
	SHARE("share", Buttons.SHARE, false, false, 48f, 48f, InsetsDp(8f)),
	R2("r2", 0, false, true, 88f, 80f, InsetsDp(8f, 8f, 16f, 8f)),
	R1("r1", Buttons.R1, false, false, 80f, 80f, InsetsDp(8f)),
	OPTIONS("options", Buttons.OPTIONS, false, false, 48f, 48f, InsetsDp(8f));

	companion object
	{
		fun forId(id: String) = values().firstOrNull { it.id == id }
	}
}

/** The four face buttons inside their cluster, in the old layout's order */
enum class FaceButton(val bits: Int)
{
	CROSS(Buttons.CROSS),
	MOON(Buttons.MOON),
	PYRAMID(Buttons.PYRAMID),
	BOX(Buttons.BOX);

	companion object
	{
		/** values() makes a new array on every call */
		val ALL: List<FaceButton> = values().toList()
	}
}

/**
 * A position on one axis: [fraction] of the screen (0 = start, 0.5 = middle, 1 = end) plus [offsetDp].
 * The element's own pivot is the same fraction of its size, so an element at fraction 1 keeps its
 * right (or bottom) edge [offsetDp] from the screen's right (or bottom) edge on any screen.
 */
data class Anchor(val fraction: Float, val offsetDp: Float)

/**
 * An area that fills part of the screen instead of having a size: from [xFrom] to [xTo] of the width,
 * and from the point [yFrom] down to the bottom. Only the default floating stick zones use it.
 */
data class Fill(val xFrom: Float, val xTo: Float, val yFrom: Anchor)

data class StickConfig(val mode: StickMode, val radiusDp: Float = DEFAULT_RADIUS_DP)
{
	companion object
	{
		const val DEFAULT_RADIUS_DP = 48f
		const val HANDLE_RATIO = 32f / 48f
		const val MIN_RADIUS_DP = 24f
		const val MAX_RADIUS_DP = 96f
		/** A fixed stick's radius and handle are these fractions of its size (160 dp → 48, 32) */
		const val FIXED_RADIUS_FRACTION = 0.3f
		const val FIXED_HANDLE_FRACTION = 0.2f
	}
}

data class CustomConfig(
	val buttons: Int,
	val l2: Boolean = false,
	val r2: Boolean = false,
	val mode: CustomMode = CustomMode.HOLD,
	val turboRate: Int = DEFAULT_TURBO_RATE,
	val label: String? = null)
{
	val isEmpty get() = buttons and Buttons.ALL == 0 && !l2 && !r2

	companion object
	{
		const val DEFAULT_TURBO_RATE = 10
		const val MIN_TURBO_RATE = 2
		const val MAX_TURBO_RATE = 15
		const val DEFAULT_SIZE_DP = 64f
		const val MAX_LABEL_LENGTH = 12
	}
}

data class ControlElement(
	val id: String,
	val type: ElementType,
	val x: Anchor,
	val y: Anchor,
	val widthDp: Float,
	val heightDp: Float,
	val fill: Fill? = null,
	val visible: Boolean = true,
	val opacity: Float = 1f,
	val stick: StickConfig? = null,
	val custom: CustomConfig? = null)

data class ControlLayout(
	val id: String,
	val name: String,
	val opacity: Float = 1f,
	val scale: Float = 1f,
	val elements: List<ControlElement>)
{
	fun element(id: String) = elements.firstOrNull { it.id == id }

	companion object
	{
		const val DEFAULT_ID = "default"
		const val MIN_OPACITY = 0.25f
		const val MAX_OPACITY = 3f
		const val MIN_SCALE = 0.6f
		const val MAX_SCALE = 1.6f
	}
}

/** Ids of the controls every layout has. They can be hidden, but not deleted. */
object ElementIds
{
	const val DPAD = "dpad"
	const val FACE = "face"
	const val STICK_LEFT = "stick_l"
	const val STICK_RIGHT = "stick_r"
	const val TOUCHPAD = "touchpad"

	val BUILTIN: List<String> = listOf(STICK_LEFT, STICK_RIGHT, TOUCHPAD, DPAD, FACE) + BuiltinButton.values().map { it.id }

	fun isBuiltin(id: String) = id in BUILTIN
}
