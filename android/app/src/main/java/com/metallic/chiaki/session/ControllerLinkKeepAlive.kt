// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.session

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.InputDevice
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * Keeps the Bluetooth link of game controllers out of its power saving mode while streaming, on Fire TV devices.
 *
 * On Fire OS 7 (Android 9), a DualSense only gets to report its input every 112.5 ms once nothing is
 * sent to it for a while. Asking for its HID protocol mode once per second brings that down to 1-4 ms.
 * The answer doesn't matter, only that something is sent.
 *
 * The HID host profile isn't part of the public API, so this does nothing where it can't be used.
 */
class ControllerLinkKeepAlive(context: Context)
{
	companion object
	{
		private const val TAG = "ControllerLink"
		private const val FEATURE_FIRE_TV = "amazon.hardware.fire_tv"
		private const val PROFILE_HID_HOST = 4
		private const val INTERVAL_MS = 1000L
		private const val METHOD = "getProtocolMode"
	}

	private val context = context.applicationContext
	private var worker: Worker? = null

	/** Newer versions of Android don't let apps use the method */
	private val supported get() = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P
		&& context.packageManager.hasSystemFeature(FEATURE_FIRE_TV)

	/** Main thread only, like [stop] */
	fun start()
	{
		if(worker != null || !supported)
			return
		worker = Worker().also { it.start() }
	}

	fun stop()
	{
		worker?.stop()
		worker = null
	}

	private inner class Worker: BluetoothProfile.ServiceListener
	{
		private val adapter: BluetoothAdapter? = BluetoothAdapter.getDefaultAdapter()
		private val thread = HandlerThread(TAG)
		private lateinit var handler: Handler
		// Only used on the worker's thread
		private var proxy: BluetoothProfile? = null
		private var method: Method? = null
		private var stopped = false
		private var logged = false

		fun start()
		{
			thread.start()
			handler = Handler(thread.looper)
			try
			{
				if(adapter?.getProfileProxy(context, this, PROFILE_HID_HOST) != true)
					Log.w(TAG, "The Bluetooth HID host profile isn't available")
			}
			catch(e: RuntimeException)
			{
				Log.w(TAG, "Getting the Bluetooth HID host profile failed", e)
			}
		}

		fun stop()
		{
			handler.post {
				stopped = true
				handler.removeCallbacks(tick)
				closeProxy()
				// Late enough for a proxy that is still on its way
				handler.postDelayed({ thread.quitSafely() }, 5000)
			}
		}

		override fun onServiceConnected(profile: Int, proxy: BluetoothProfile)
		{
			handler.post {
				this.proxy = proxy
				if(stopped)
				{
					closeProxy()
					return@post
				}
				method = findMethod(proxy.javaClass)
				if(method == null)
					Log.w(TAG, "$METHOD can't be used on this device")
				else
				{
					handler.removeCallbacks(tick)
					handler.post(tick)
				}
			}
		}

		override fun onServiceDisconnected(profile: Int)
		{
			handler.post {
				handler.removeCallbacks(tick)
				proxy = null
			}
		}

		private fun closeProxy()
		{
			proxy?.let { adapter?.closeProfileProxy(PROFILE_HID_HOST, it) }
			proxy = null
		}

		private val tick = object: Runnable
		{
			override fun run()
			{
				val proxy = proxy ?: return
				val method = method ?: return
				try
				{
					val controllers = controllerNames()
					for(device in proxy.connectedDevices)
					{
						if(device.name !in controllers)
							continue
						val accepted = method.invoke(proxy, device)
						if(!logged)
						{
							logged = true
							Log.i(TAG, "Keeping the link of ${device.name} active, accepted: $accepted")
						}
					}
				}
				catch(e: InvocationTargetException)
				{
					Log.w(TAG, "$METHOD failed, giving up", e.cause)
					return
				}
				catch(e: RuntimeException)
				{
					Log.w(TAG, "$METHOD failed, giving up", e)
					return
				}
				handler.postDelayed(this, INTERVAL_MS)
			}
		}
	}

	private fun controllerNames() = InputDevice.getDeviceIds().toList()
		.mapNotNull { InputDevice.getDevice(it) }
		.filter { !it.isVirtual && it.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD }
		.map { it.name }
		.toSet()

	/**
	 * Android 9 hides the method from apps that look it up themselves, depending on their target SDK,
	 * so the lookup itself goes through reflection.
	 */
	private fun findMethod(start: Class<*>): Method?
	{
		val lookup = Class::class.java.getDeclaredMethod("getDeclaredMethod", String::class.java, arrayOf<Class<*>>()::class.java)
		var type: Class<*>? = start
		while(type != null)
		{
			try
			{
				return (lookup.invoke(type, METHOD, arrayOf<Class<*>>(BluetoothDevice::class.java)) as Method)
					.also { it.isAccessible = true }
			}
			catch(e: InvocationTargetException)
			{
				type = type.superclass
			}
		}
		return null
	}
}
