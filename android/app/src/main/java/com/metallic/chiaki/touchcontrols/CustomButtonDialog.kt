// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.content.Context
import android.content.DialogInterface
import android.view.LayoutInflater
import android.widget.SeekBar
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.metallic.chiaki.R
import com.metallic.chiaki.databinding.DialogCustomButtonBinding
import com.metallic.chiaki.touchcontrols.core.ButtonInput
import com.metallic.chiaki.touchcontrols.core.CustomConfig
import com.metallic.chiaki.touchcontrols.core.CustomMode

/** Asks what a custom button presses and how; [config] is null for a new one */
fun showCustomButtonDialog(context: Context, config: CustomConfig?, onDone: (CustomConfig) -> Unit): AlertDialog
{
	val binding = DialogCustomButtonBinding.inflate(LayoutInflater.from(context))
	val start = config ?: CustomConfig(0)
	val chips = ButtonInput.ALL.map { input ->
		val chip = LayoutInflater.from(context).inflate(R.layout.item_button_chip, binding.buttonsChipGroup, false) as Chip
		chip.text = if(input == ButtonInput.SHARE || input == ButtonInput.OPTIONS || input == ButtonInput.TOUCHPAD)
			input.displayName(context)
		else
			readableSymbols(input.symbol)
		chip.contentDescription = input.displayName(context)
		chip.isChecked = input.isIn(start)
		binding.buttonsChipGroup.addView(chip)
		input to chip
	}
	val modes = mapOf(
		CustomMode.HOLD to binding.modeHoldButton,
		CustomMode.TOGGLE to binding.modeToggleButton,
		CustomMode.TURBO to binding.modeTurboButton)
	fun mode() = modes.entries.firstOrNull { it.value.isChecked }?.key ?: CustomMode.HOLD
	fun rate() = CustomConfig.MIN_TURBO_RATE + binding.turboSeekBar.progress
	fun update()
	{
		binding.modeHintTextView.setText(when(mode())
		{
			CustomMode.HOLD -> R.string.custom_button_mode_hold_hint
			CustomMode.TOGGLE -> R.string.custom_button_mode_toggle_hint
			CustomMode.TURBO -> R.string.custom_button_mode_turbo_hint
		})
		binding.turboGroup.isVisible = mode() == CustomMode.TURBO
		binding.turboTextView.text = context.getString(R.string.custom_button_turbo_rate, rate())
	}
	binding.turboSeekBar.max = CustomConfig.MAX_TURBO_RATE - CustomConfig.MIN_TURBO_RATE
	binding.turboSeekBar.progress = start.turboRate - CustomConfig.MIN_TURBO_RATE
	binding.turboSeekBar.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener
	{
		override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) = update()
		override fun onStartTrackingTouch(seekBar: SeekBar) {}
		override fun onStopTrackingTouch(seekBar: SeekBar) {}
	})
	binding.modeGroup.check(modes.getValue(start.mode).id)
	binding.modeGroup.setOnCheckedChangeListener { _, _ -> update() }
	binding.labelEditText.setText(start.label ?: "")
	binding.labelEditText.setSelection(binding.labelEditText.length())
	update()

	val dialog = MaterialAlertDialogBuilder(context)
		.setTitle(if(config == null) R.string.custom_button_add else R.string.custom_button_edit)
		.setView(binding.root)
		.setNegativeButton(android.R.string.cancel, null)
		.setPositiveButton(android.R.string.ok) { _, _ ->
			val inputs = chips.filter { it.second.isChecked }.map { it.first }
			if(inputs.isNotEmpty())
				onDone(ButtonInput.set(start, inputs).copy(
					mode = mode(),
					turboRate = rate(),
					label = binding.labelEditText.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }))
		}
		.create()
	// A button that presses nothing makes no sense
	fun updateOk()
	{
		dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = chips.any { it.second.isChecked }
	}
	chips.forEach { (_, chip) -> chip.setOnCheckedChangeListener { _, _ -> updateOk() } }
	dialog.setOnShowListener { updateOk() }
	dialog.showImmersive()
	return dialog
}
