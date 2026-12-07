package com.metallic.chiaki.touchcontrols

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.appcompat.app.AppCompatActivity
import com.metallic.chiaki.common.Preferences

class ButtonHaptics(val context: Context)
{
	private var enabled = Preferences(context).buttonHapticEnabled
	private val vibrator by lazy { context.getSystemService(AppCompatActivity.VIBRATOR_SERVICE) as Vibrator? }

	/** Reads the setting again (it may have changed in Settings meanwhile) */
	fun refresh()
	{
		enabled = Preferences(context).buttonHapticEnabled
	}

	fun trigger(harder: Boolean = false)
	{
		if(!enabled)
			return
		val vibrator = vibrator ?: return
		if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
			vibrator.vibrate(
				if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
					VibrationEffect.createPredefined(if(harder) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_TICK)
				else
					VibrationEffect.createOneShot(10, if(harder) 200 else 100)
			)
		else
			@Suppress("DEPRECATION")
			vibrator.vibrate(10)
	}
}
