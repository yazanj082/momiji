// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

/**
 * The controls as they always were (the old fragment_controls.xml), as a layout.
 * The order is the old drawing order: later elements are drawn on top.
 */
object DefaultLayout
{
	/** The touchpad's shape, the same as the controller's */
	const val TOUCHPAD_RATIO = 942f / 1920f
	const val TOUCHPAD_WIDTH_DP = 300f
	const val DPAD_SIZE_DP = 160f
	const val FACE_SIZE_DP = 176f
	val DPAD_INSETS = InsetsDp(16f)

	/** Where each face button's picture sits in its touch area, at the cluster's default size */
	fun faceInsets(button: FaceButton): InsetsDp = when(button)
	{
		FaceButton.CROSS -> InsetsDp(64f, 24f, 64f, 16f)
		FaceButton.MOON -> InsetsDp(24f, 64f, 16f, 64f)
		FaceButton.PYRAMID -> InsetsDp(64f, 16f, 64f, 24f)
		FaceButton.BOX -> InsetsDp(16f, 64f, 24f, 64f)
	}

	/** Where the sticks' zones start: below the D-pad (centred 8 dp above the middle, 160 dp high) */
	private val stickZoneTop = Anchor(0.5f, 72f)

	private fun button(b: BuiltinButton, x: Anchor, y: Anchor) =
		ControlElement(id = b.id, type = ElementType.BUTTON, x = x, y = y, widthDp = b.widthDp, heightDp = b.heightDp)

	fun element(id: String): ControlElement? = layout.element(id)

	val layout = ControlLayout(
		id = ControlLayout.DEFAULT_ID,
		name = "",
		elements = listOf(
			ControlElement(
				id = ElementIds.STICK_LEFT, type = ElementType.STICK,
				x = Anchor(0f, 0f), y = Anchor(0f, 0f), widthDp = 0f, heightDp = 0f,
				fill = Fill(0f, 0.5f, stickZoneTop),
				stick = StickConfig(StickMode.FLOATING)),
			ControlElement(
				id = ElementIds.STICK_RIGHT, type = ElementType.STICK,
				x = Anchor(0f, 0f), y = Anchor(0f, 0f), widthDp = 0f, heightDp = 0f,
				fill = Fill(0.5f, 1f, stickZoneTop),
				stick = StickConfig(StickMode.FLOATING)),
			ControlElement(
				id = ElementIds.TOUCHPAD, type = ElementType.TOUCHPAD,
				x = Anchor(0.5f, 0f), y = Anchor(0f, 32f),
				widthDp = TOUCHPAD_WIDTH_DP, heightDp = TOUCHPAD_WIDTH_DP * TOUCHPAD_RATIO),
			ControlElement(
				id = ElementIds.DPAD, type = ElementType.DPAD,
				x = Anchor(0f, 16f), y = Anchor(0.5f, -8f),
				widthDp = DPAD_SIZE_DP, heightDp = DPAD_SIZE_DP),
			ControlElement(
				id = ElementIds.FACE, type = ElementType.FACE,
				x = Anchor(1f, -32f), y = Anchor(0.5f, -16f),
				widthDp = FACE_SIZE_DP, heightDp = FACE_SIZE_DP),
			button(BuiltinButton.L3, Anchor(0f, 0f), Anchor(1f, 0f)),
			button(BuiltinButton.R3, Anchor(1f, 0f), Anchor(1f, 0f)),
			button(BuiltinButton.PS, Anchor(0.5f, 0f), Anchor(1f, 0f)),
			button(BuiltinButton.L2, Anchor(0f, 0f), Anchor(0f, 0f)),
			button(BuiltinButton.L1, Anchor(0f, 40f), Anchor(0f, 32f)),
			// Right of L2 (88 dp) with 32 dp between them
			button(BuiltinButton.SHARE, Anchor(0f, 120f), Anchor(0f, 0f)),
			button(BuiltinButton.R2, Anchor(1f, 0f), Anchor(0f, 0f)),
			button(BuiltinButton.R1, Anchor(1f, -40f), Anchor(0f, 32f)),
			button(BuiltinButton.OPTIONS, Anchor(1f, -120f), Anchor(0f, 0f))))
}
