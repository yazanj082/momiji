// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.metallic.chiaki.R
import com.metallic.chiaki.touchcontrols.core.DefaultLayout
import com.metallic.chiaki.touchcontrols.core.LayoutResolver
import com.metallic.chiaki.touchcontrols.core.Viewport

/**
 * Debug builds only. Shows the old on-screen controls (the old layout file, `--es mode old`) or the
 * new ones (`--es mode new`) in a window set up like the stream's, to compare screenshots, and logs
 * where each control is.
 */
class ControlsParityActivity : AppCompatActivity()
{
	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
			window.attributes = window.attributes.also {
				it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
			}
		window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
		val view = if(intent.getStringExtra("mode") == "old")
			layoutInflater.inflate(R.layout.fragment_controls, null)
		else
			ControlsLayoutView(this).also { v ->
				v.snapshotCallback = { Log.i(TAG, "snapshot $it") }
			}
		setContentView(view)
		view.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
			Log.i(TAG, "size ${v.width}x${v.height} density ${resources.displayMetrics.density}")
			LayoutResolver.resolve(DefaultLayout.layout, Viewport(v.width, v.height, resources.displayMetrics.density)).forEach {
				Log.i(TAG, "element ${it.id} rect ${it.rect} draw ${it.drawRect}")
			}
		}
	}

	override fun onWindowFocusChanged(hasFocus: Boolean)
	{
		super.onWindowFocusChanged(hasFocus)
		if(!hasFocus)
			return
		@Suppress("DEPRECATION")
		window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE
				or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
				or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
				or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
				or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
				or View.SYSTEM_UI_FLAG_FULLSCREEN)
		@Suppress("DEPRECATION")
		window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
		if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
			window.insetsController?.hide(WindowInsets.Type.systemBars())
	}

	companion object
	{
		private const val TAG = "ControlsParity"
	}
}
