// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import androidx.annotation.MainThread
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.metallic.chiaki.R
import com.metallic.chiaki.touchcontrols.core.ControlLayout
import com.metallic.chiaki.touchcontrols.core.LayoutCodec
import com.metallic.chiaki.touchcontrols.core.LayoutStore
import com.metallic.chiaki.touchcontrols.core.freeName
import com.metallic.chiaki.touchcontrols.core.isFull
import com.metallic.chiaki.touchcontrols.core.withSaved
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.util.UUID
import java.util.concurrent.Executors

/** The saved layouts of the on-screen controls, one for the whole app, so that a running stream follows the settings */
class ControlsRepository private constructor(context: Context)
{
	private val file = File(File(context.filesDir, "controls"), "layouts.json")
	private val atomicFile = AtomicFile(file)
	/** One thread, so that the last change is the one that stays */
	private val writer = Executors.newSingleThreadExecutor()

	private val _store = MutableLiveData(load())
	val store: LiveData<LayoutStore> get() = _store
	val current: LayoutStore get() = _store.value!!

	private val _active = MutableLiveData(current.active)
	/** The layout in use */
	val active: LiveData<ControlLayout> get() = _active

	private fun newId() = UUID.randomUUID().toString()

	private fun load(): LayoutStore
	{
		val json = try
		{
			atomicFile.openRead().use { it.readBytes().toString(Charsets.UTF_8) }
		}
		catch(e: FileNotFoundException)
		{
			return LayoutStore()
		}
		catch(e: IOException)
		{
			Log.e(TAG, "The controls layouts can't be read", e)
			return LayoutStore()
		}
		return try
		{
			LayoutCodec.decode(json, ::newId)
		}
		catch(e: LayoutCodec.FormatException)
		{
			// Kept, as it may be from a newer version. AtomicFile has uses of its own for .bak and .new.
			Log.e(TAG, "Unusable controls layouts, using the default", e)
			if(!file.renameTo(File(file.parentFile, "layouts-unreadable.json")))
				Log.e(TAG, "The unusable layouts couldn't be kept")
			LayoutStore()
		}
	}

	@MainThread
	fun update(change: (LayoutStore) -> LayoutStore)
	{
		val store = LayoutCodec.sanitize(change(current), ::newId)
		if(store == current)
			return
		_store.value = store
		if(_active.value != store.active)
			_active.value = store.active
		writer.execute { write(LayoutCodec.encode(store)) }
	}

	private fun write(json: String)
	{
		try
		{
			file.parentFile?.mkdirs()
			val out = atomicFile.startWrite()
			try
			{
				out.write(json.toByteArray(Charsets.UTF_8))
				atomicFile.finishWrite(out)
			}
			catch(e: IOException)
			{
				atomicFile.failWrite(out)
				throw e
			}
		}
		catch(e: IOException)
		{
			Log.e(TAG, "Saving the controls layouts failed", e)
		}
	}

	/** Whether saving this layout needs a place for one more, and there is none */
	fun hasNoRoomFor(layout: ControlLayout) =
		current.isFull && (layout.id == ControlLayout.DEFAULT_ID || current.layouts.none { it.id == layout.id })

	/**
	 * Saves an edited layout. The default one can't be changed: its edited version becomes a layout of
	 * its own, which is used from then on.
	 */
	@MainThread
	fun save(context: Context, layout: ControlLayout, activate: Boolean)
	{
		val new = layout.id == ControlLayout.DEFAULT_ID
		val saved = if(new) layout.copy(id = newId(), name = freeName(context)) else layout
		update { it.withSaved(saved, activate || new) }
	}

	/** "Layout N" with the first free number */
	fun freeName(context: Context) = current.freeName { context.getString(R.string.controls_layout_name, it) }

	/** A copy of a layout to edit, which isn't saved yet */
	fun newLayout(context: Context, from: ControlLayout) = from.copy(id = newId(), name = freeName(context))

	companion object
	{
		private const val TAG = "ControlsRepository"

		@Volatile
		private var instance: ControlsRepository? = null

		fun get(context: Context): ControlsRepository = instance ?: synchronized(this) {
			instance ?: ControlsRepository(context.applicationContext).also { instance = it }
		}
	}
}

fun ControlLayout.displayName(context: Context): String =
	if(id == ControlLayout.DEFAULT_ID || name.isEmpty()) context.getString(R.string.controls_layout_default) else name
