// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.app.Dialog
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager

/**
 * Shows a dialog over a full screen window without the system bars coming up behind it, as a window
 * of its own otherwise brings them back.
 *
 * The stream's theme lets windows go under the bars, which pads a dialog by as much of the bars as it
 * overlaps. A tall one in landscape then has another size at another place, and is touched beside
 * where it's drawn. So dialogs here ignore the bars altogether.
 */
@Suppress("DEPRECATION")
fun Dialog.showImmersive()
{
	val window = window ?: return show()
	window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
	// The bars follow the window that has the focus, so it gets it after they are hidden there too
	window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
	window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
			or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
			or View.SYSTEM_UI_FLAG_FULLSCREEN)
	show()
	if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
	{
		window.setDecorFitsSystemWindows(false)
		window.insetsController?.hide(WindowInsets.Type.systemBars())
	}
	window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
}
