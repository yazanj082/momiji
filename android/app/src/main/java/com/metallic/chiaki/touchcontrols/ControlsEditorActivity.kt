// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.ViewModelProvider
import com.metallic.chiaki.common.isDesktopMode
import com.metallic.chiaki.databinding.ActivityControlsEditorBinding
import com.metallic.chiaki.touchcontrols.core.ControlLayout
import com.metallic.chiaki.touchcontrols.core.LayoutEditor

/** Edits a layout of the on-screen controls from the settings, in a window like the stream's */
class ControlsEditorActivity : AppCompatActivity()
{
	private lateinit var binding: ActivityControlsEditorBinding

	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		// As in the stream
		if(!isDesktopMode())
			requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
		if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
			window.attributes = window.attributes.also {
				it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
			}
		binding = ActivityControlsEditorBinding.inflate(layoutInflater)
		setContentView(binding.root)
		binding.pictureLayout.aspectRatio = 16f / 9f

		val repository = ControlsRepository.get(this)
		val viewModel = ViewModelProvider(this)[ControlsEditorViewModel::class.java]
		val layoutId = intent.getStringExtra(EXTRA_LAYOUT_ID)
		if(viewModel.editor == null)
		{
			val layout = if(layoutId == null)
				repository.newLayout(this, repository.current.layout(ControlLayout.DEFAULT_ID)!!)
			else
				repository.current.layout(layoutId)
			// Deleted meanwhile
			if(layout == null)
			{
				finish()
				return
			}
			viewModel.editor = LayoutEditor(layout)
		}
		binding.controlsLayoutView.editing = true
		binding.controlsEditorView.onClose = { finish() }
		binding.controlsEditorView.onSave = {
			// A new one is made to be used
			repository.save(this, it, activate = layoutId == null)
			finish()
		}
		binding.controlsEditorView.open(binding.controlsLayoutView, viewModel)
		onBackPressedDispatcher.addCallback(this) { binding.controlsEditorView.requestClose() }
	}

	override fun onWindowFocusChanged(hasFocus: Boolean)
	{
		super.onWindowFocusChanged(hasFocus)
		if(hasFocus)
			hideSystemUI()
	}

	/** The same flags as the stream, so that the controls get the same area */
	@Suppress("DEPRECATION")
	private fun hideSystemUI()
	{
		window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
				or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
				or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
				or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
				or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
				or View.SYSTEM_UI_FLAG_FULLSCREEN)
		window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
		if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
			window.insetsController?.hide(WindowInsets.Type.systemBars() or WindowInsets.Type.captionBar())
	}

	companion object
	{
		private const val EXTRA_LAYOUT_ID = "layout_id"

		/** Edits this layout, or a new one */
		fun intent(context: Context, layoutId: String?) =
			Intent(context, ControlsEditorActivity::class.java)
				.putExtra(EXTRA_LAYOUT_ID, layoutId)
				// Once, also for two quick taps
				.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
	}
}
