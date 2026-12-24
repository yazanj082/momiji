// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.SeekBar
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.TooltipCompat
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.metallic.chiaki.R
import com.metallic.chiaki.databinding.ViewControlsEditorBinding
import com.metallic.chiaki.touchcontrols.core.ControlElement
import com.metallic.chiaki.touchcontrols.core.ControlLayout
import com.metallic.chiaki.touchcontrols.core.ElementType
import com.metallic.chiaki.touchcontrols.core.LayoutEditor
import com.metallic.chiaki.touchcontrols.core.StickMode
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/** Keeps the layout being edited while the activity is made anew, e.g. for another font size */
class ControlsEditorViewModel : ViewModel()
{
	var editor: LayoutEditor? = null
	var selected: String? = null
}

/**
 * Edits a layout over the controls: the same over a running game and from the settings. A card in the
 * middle, which can be moved, has everything but the dragging.
 */
class ControlsEditorView @JvmOverloads constructor(
	context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr)
{
	private val binding = ViewControlsEditorBinding.inflate(LayoutInflater.from(context), this)
	private var controls: ControlsLayoutView? = null
	private var viewModel: ControlsEditorViewModel? = null
	private val editor get() = viewModel?.editor
	private var dialog: AlertDialog? = null

	/** Saves the layout and closes the editor; not called when a saved layout wasn't changed */
	var onSave: ((ControlLayout) -> Unit)? = null
	/** Closes the editor without saving */
	var onClose: (() -> Unit)? = null

	val isEditing get() = controls != null

	private val slidersMax = 200

	init
	{
		// One thing at a time: another finger belongs to what the first one holds
		isMotionEventSplittingEnabled = false
		binding.editOverlay.onSelected = { select(it) }
		binding.editOverlay.onChanged = { layoutChanged() }
		binding.editOverlay.onDragging = { dragging ->
			// Out of the way of what is dragged
			binding.card.animate().cancel()
			binding.card.animate().alpha(if(dragging) 0f else 1f).setDuration(120)
		}
		tooltip(binding.undoButton, R.string.controls_editor_undo) { editor?.undo(); layoutChanged() }
		tooltip(binding.redoButton, R.string.controls_editor_redo) { editor?.redo(); layoutChanged() }
		tooltip(binding.addButton, R.string.custom_button_add) { addCustom() }
		tooltip(binding.resetButton, R.string.controls_editor_reset) { editor?.reset(); layoutChanged() }
		tooltip(binding.closeButton, R.string.controls_editor_close) { requestClose() }
		tooltip(binding.visibleButton, R.string.controls_editor_hide) {
			selectedElement()?.let { editor?.setVisible(it.id, !it.visible) }
			layoutChanged()
		}
		tooltip(binding.editButton, R.string.custom_button_edit) { editCustom() }
		tooltip(binding.deleteButton, R.string.action_delete) {
			selectedElement()?.let { editor?.deleteCustom(it.id) }
			layoutChanged()
		}
		binding.saveButton.setOnClickListener { save() }
		binding.fixedSwitch.setOnClickListener {
			selectedElement()?.let {
				editor?.setStickMode(it.id, if(binding.fixedSwitch.isChecked) StickMode.FIXED else StickMode.FLOATING, binding.editOverlay.viewport)
			}
			layoutChanged()
		}
		slider(binding.sizeSeekBar, { sizeRange() }) { value ->
			val e = selectedElement()
			if(e == null)
				editor?.setLayoutScale(value)
			else
				editor?.setSize(e.id, value, binding.editOverlay.viewport)
		}
		slider(binding.opacitySeekBar, { OPACITY_RANGE }) { value ->
			val e = selectedElement()
			if(e == null)
				editor?.setLayoutOpacity(value)
			else
				editor?.setOpacity(e.id, value)
		}
		setUpCardDrag()
	}

	private fun tooltip(button: ImageButton, text: Int, action: () -> Unit)
	{
		button.contentDescription = context.getString(text)
		TooltipCompat.setTooltipText(button, context.getString(text))
		button.setOnClickListener { action() }
	}

	// ---- opening and closing ----

	/** Edits the view model's layout on [controls], which show it from now on */
	fun open(controls: ControlsLayoutView, viewModel: ControlsEditorViewModel)
	{
		this.controls = controls
		this.viewModel = viewModel
		// The view it was dragged in may be gone
		viewModel.editor?.endAll()
		binding.editOverlay.editor = viewModel.editor
		binding.card.animate().cancel()
		binding.card.alpha = 1f
		binding.card.translationX = 0f
		binding.card.translationY = 0f
		isVisible = true
		layoutChanged()
	}

	/** Ends editing; what isn't saved is lost */
	fun close()
	{
		dialog?.dismiss()
		dialog = null
		binding.editOverlay.endDrag()
		binding.editOverlay.editor = null
		viewModel?.editor = null
		viewModel?.selected = null
		viewModel = null
		controls = null
		isVisible = false
	}

	/** Back or the close button: asks before changes are lost */
	fun requestClose()
	{
		binding.editOverlay.endDrag()
		if(editor?.isChanged != true)
		{
			onClose?.invoke()
			return
		}
		show(MaterialAlertDialogBuilder(context)
			.setTitle(R.string.controls_editor_unsaved_title)
			.setPositiveButton(R.string.action_save) { _, _ -> save() }
			.setNegativeButton(R.string.controls_editor_discard) { _, _ -> onClose?.invoke() }
			.setNeutralButton(android.R.string.cancel, null)
			.create())
	}

	private fun save()
	{
		binding.editOverlay.endDrag()
		editor?.endAll()
		val layout = editor?.layout ?: return
		val repository = ControlsRepository.get(context)
		// Not another copy of the default one, for example
		if(editor?.isChanged == false && repository.current.layout(layout.id) != null)
		{
			onClose?.invoke()
			return
		}
		if(repository.hasNoRoomFor(layout))
		{
			show(MaterialAlertDialogBuilder(context)
				.setMessage(R.string.controls_layouts_full)
				.setPositiveButton(android.R.string.ok, null)
				.create())
			return
		}
		onSave?.invoke(layout)
	}

	private fun show(dialog: AlertDialog)
	{
		this.dialog?.dismiss()
		this.dialog = dialog
		if(!dialog.isShowing)
			dialog.showImmersive()
	}

	// ---- what is edited ----

	private fun selectedElement(): ControlElement? = viewModel?.selected?.let { editor?.layout?.element(it) }

	private fun select(id: String?)
	{
		viewModel?.selected = id
		updateCard()
	}

	private fun layoutChanged()
	{
		val layout = editor?.layout ?: return
		controls?.controlsLayout = layout
		updateCard()
	}

	private fun addCustom()
	{
		val editor = editor ?: return
		if(!editor.canAddCustom)
		{
			show(MaterialAlertDialogBuilder(context)
				.setMessage(R.string.custom_button_too_many)
				.setPositiveButton(android.R.string.ok, null)
				.create())
			return
		}
		show(showCustomButtonDialog(context, null) { config ->
			val v = binding.editOverlay.viewport
			val id = UUID.randomUUID().toString()
			// Beside each other above the card, not all at one place
			val x = v.width * (0.35f + 0.1f * (editor.customCount % 4))
			editor.addCustom(id, config, v, x, v.height * 0.18f)
			viewModel?.selected = id
			layoutChanged()
		})
	}

	private fun editCustom()
	{
		val e = selectedElement() ?: return
		show(showCustomButtonDialog(context, e.custom ?: return) { config ->
			editor?.setCustom(e.id, config, binding.editOverlay.viewport)
			layoutChanged()
		})
	}

	// ---- the card ----

	private fun updateCard()
	{
		val editor = editor ?: return
		val e = selectedElement()
		binding.editOverlay.selected = e?.id
		binding.editOverlay.invalidate()
		enable(binding.undoButton, editor.canUndo)
		enable(binding.redoButton, editor.canRedo)
		binding.nameTextView.text = e?.displayName(context)?.let(::readableSymbols) ?: context.getString(R.string.controls_editor_all)
		binding.hintTextView.isVisible = e == null
		binding.visibleButton.isVisible = e != null
		if(e != null)
		{
			binding.visibleButton.setImageResource(if(e.visible) R.drawable.ic_visibility else R.drawable.ic_visibility_off)
			val text = context.getString(if(e.visible) R.string.controls_editor_hide else R.string.controls_editor_show)
			binding.visibleButton.contentDescription = text
			TooltipCompat.setTooltipText(binding.visibleButton, text)
		}
		binding.editButton.isVisible = e?.type == ElementType.CUSTOM
		binding.deleteButton.isVisible = e?.type == ElementType.CUSTOM
		binding.fixedSwitch.isVisible = e?.type == ElementType.STICK
		binding.fixedSwitch.isChecked = e?.stick?.mode == StickMode.FIXED
		val size = if(e == null) editor.layout.scale else editor.size(e.id)
		val opacity = e?.opacity ?: editor.layout.opacity
		showValue(binding.sizeSeekBar, sizeRange(), size)
		showValue(binding.opacitySeekBar, OPACITY_RANGE, opacity)
		binding.sizeValueTextView.text = percent(size)
		binding.opacityValueTextView.text = percent(opacity)
	}

	private fun percent(value: Float) = context.getString(R.string.controls_editor_percent, (value * 100).roundToInt())

	private fun enable(button: ImageButton, enabled: Boolean)
	{
		button.isEnabled = enabled
		button.alpha = if(enabled) 1f else 0.35f
	}

	private fun sizeRange() = if(selectedElement() == null)
		ControlLayout.MIN_SCALE..ControlLayout.MAX_SCALE
	else
		LayoutEditor.MIN_SIZE..LayoutEditor.MAX_SIZE

	/** Moving by the same distance multiplies by the same factor: half and double are equally far from 100 % */
	private fun value(progress: Int, range: ClosedFloatingPointRange<Float>): Float
	{
		val v = range.start * (range.endInclusive / range.start).pow(progress.toFloat() / slidersMax)
		// 100 % exactly is easy to find again
		return if(abs(v - 1f) < 0.025f) 1f else (v * 100).roundToInt() / 100f
	}

	private fun progress(value: Float, range: ClosedFloatingPointRange<Float>) =
		(ln(value.coerceIn(range) / range.start) / ln(range.endInclusive / range.start) * slidersMax).roundToInt()

	private fun showValue(bar: SeekBar, range: ClosedFloatingPointRange<Float>, value: Float)
	{
		// While it is dragged, it stays under the finger
		if(!bar.isPressed)
			bar.progress = progress(value, range)
	}

	private fun slider(bar: SeekBar, range: () -> ClosedFloatingPointRange<Float>, change: (Float) -> Unit)
	{
		bar.max = slidersMax
		bar.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener
		{
			override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean)
			{
				if(!fromUser)
					return
				change(value(progress, range()))
				layoutChanged()
			}

			// One step to undo
			override fun onStartTrackingTouch(seekBar: SeekBar)
			{
				editor?.begin()
			}

			override fun onStopTrackingTouch(seekBar: SeekBar)
			{
				editor?.end()
				layoutChanged()
			}
		})
	}

	/** The card is moved by its handle, to get at the controls under it */
	@SuppressLint("ClickableViewAccessibility")
	private fun setUpCardDrag()
	{
		var startX = 0f
		var startY = 0f
		var fingerChanged = false
		binding.moveHandle.contentDescription = context.getString(R.string.controls_editor_move_card)
		binding.moveHandle.setOnTouchListener { _, event ->
			val card = binding.card
			when(event.actionMasked)
			{
				MotionEvent.ACTION_DOWN -> {
					startX = event.rawX - card.translationX
					startY = event.rawY - card.translationY
					fingerChanged = false
				}
				// rawX and rawY are the next finger's from now on
				MotionEvent.ACTION_POINTER_UP -> if(event.actionIndex == 0)
					fingerChanged = true
				MotionEvent.ACTION_MOVE -> {
					if(fingerChanged)
					{
						startX = event.rawX - card.translationX
						startY = event.rawY - card.translationY
						fingerChanged = false
					}
					card.translationX = event.rawX - startX
					card.translationY = event.rawY - startY
					keepCardVisible()
				}
			}
			true
		}
		addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> keepCardVisible() }
		binding.card.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> keepCardVisible() }
	}

	override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int)
	{
		// Narrower in a window that has less room than the card needs
		val cardWidth = minOf(resources.getDimensionPixelSize(R.dimen.controls_editor_card_width), MeasureSpec.getSize(widthMeasureSpec))
		if(binding.card.layoutParams.width != cardWidth)
			binding.card.layoutParams.width = cardWidth
		super.onMeasure(widthMeasureSpec, heightMeasureSpec)
	}

	private fun keepCardVisible()
	{
		val card = binding.card
		if(card.width == 0 || width == 0)
			return
		card.translationX = card.translationX.coerceIn(-card.left.toFloat(), maxOf(-card.left, width - card.right).toFloat())
		card.translationY = card.translationY.coerceIn(-card.top.toFloat(), maxOf(-card.top, height - card.bottom).toFloat())
	}

	override fun onDetachedFromWindow()
	{
		dialog?.dismiss()
		dialog = null
		super.onDetachedFromWindow()
	}

	companion object
	{
		private val OPACITY_RANGE = ControlLayout.MIN_OPACITY..ControlLayout.MAX_OPACITY
	}
}
