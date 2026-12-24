// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.metallic.chiaki.R
import com.metallic.chiaki.lib.Codec
import com.metallic.chiaki.lib.ConnectInfo
import com.metallic.chiaki.lib.ConnectVideoProfile
import com.metallic.chiaki.stream.StreamActivity
import com.metallic.chiaki.touchcontrols.core.Anchor
import com.metallic.chiaki.touchcontrols.core.Buttons
import com.metallic.chiaki.touchcontrols.core.ControlElement
import com.metallic.chiaki.touchcontrols.core.ControlLayout
import com.metallic.chiaki.touchcontrols.core.CustomConfig
import com.metallic.chiaki.touchcontrols.core.CustomLabels
import com.metallic.chiaki.touchcontrols.core.CustomMode
import com.metallic.chiaki.touchcontrols.core.DefaultLayout
import com.metallic.chiaki.touchcontrols.core.ElementType
import com.metallic.chiaki.touchcontrols.core.LayoutResolver
import com.metallic.chiaki.touchcontrols.core.Viewport

/**
 * Debug builds only. Shows the old on-screen controls (the old layout file, `--es mode old`) or the
 * new ones (`--es mode new`) in a window set up like the stream's, to compare screenshots, and logs
 * where each control is. `--es mode custom` adds custom buttons of every kind.
 * `--es mode stream` opens the stream's screen for a console that doesn't exist, or for `--es host`.
 */
class ControlsParityActivity : AppCompatActivity()
{
	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		if(intent.getStringExtra("mode") == "stream")
		{
			// An address reserved for documentation, so that no real console is reached
			val connectInfo = ConnectInfo(true, intent.getStringExtra("host") ?: "192.0.2.101", ByteArray(16), ByteArray(16),
				ConnectVideoProfile(1280, 720, 60, 5000, Codec.CODEC_H264))
			startActivity(Intent(this, StreamActivity::class.java).putExtra(StreamActivity.EXTRA_CONNECT_INFO, connectInfo))
			finish()
			return
		}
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
				if(intent.getStringExtra("mode") == "custom")
					v.controlsLayout = withCustomButtons()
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

	private fun withCustomButtons(): ControlLayout
	{
		fun custom(i: Int, c: CustomConfig, opacity: Float = 1f) = ControlElement(
			id = "custom$i", type = ElementType.CUSTOM,
			x = Anchor(0.5f, (i % 4 - 1.5f) * 96f), y = Anchor(0.5f, (i / 4) * 56f - 24f),
			widthDp = CustomLabels.widthDpFor(c, 48f), heightDp = 48f, opacity = opacity, custom = c)
		return DefaultLayout.layout.let {
			it.copy(elements = it.elements + listOf(
				custom(0, CustomConfig(Buttons.CROSS)),
				custom(1, CustomConfig(Buttons.L1 or Buttons.R1)),
				custom(2, CustomConfig(Buttons.DPAD_UP, mode = CustomMode.TOGGLE)),
				custom(3, CustomConfig(Buttons.BOX, mode = CustomMode.TURBO, label = "Turbo")),
				custom(4, CustomConfig(0, l2 = true, r2 = true, label = "\u062d\u0631\u0643\u0629 \u062e\u0627\u0635\u0629"), 3f),
				custom(5, CustomConfig(Buttons.ALL, l2 = true)),
				custom(6, CustomConfig(Buttons.TOUCHPAD), 2f),
				custom(7, CustomConfig(Buttons.L1))))
		}
	}

	companion object
	{
		private const val TAG = "ControlsParity"
	}
}
