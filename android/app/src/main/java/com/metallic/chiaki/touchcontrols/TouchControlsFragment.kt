// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.LiveData
import androidx.lifecycle.Observer
import com.metallic.chiaki.lib.ControllerState
import com.metallic.chiaki.lib.ControllerTouch
import com.metallic.chiaki.touchcontrols.core.ControlLayout
import com.metallic.chiaki.touchcontrols.core.ControlsSnapshot
import io.reactivex.Observable
import io.reactivex.subjects.BehaviorSubject
import io.reactivex.subjects.Subject

abstract class TouchControlsFragment : Fragment()
{
	protected var ownControllerState = ControllerState()
		set(value)
		{
			val diff = field != value
			field = value
			if(diff)
				ownControllerStateSubject.onNext(ownControllerState)
		}

	protected val ownControllerStateSubject: Subject<ControllerState>
			= BehaviorSubject.create<ControllerState>().also { it.onNext(ownControllerState) }

	// to delay attaching to the touchpadView until it's available
	protected val controllerStateProxy: Subject<Observable<ControllerState>>
			= BehaviorSubject.create<Observable<ControllerState>>().also { it.onNext(ownControllerStateSubject) }
	val controllerState: Observable<ControllerState> get() =
		controllerStateProxy.flatMap { it }

	var onScreenControlsEnabled: LiveData<Boolean>? = null

	/** A double tap beside the controls */
	var onBackgroundDoubleTap: (() -> Unit)? = null

	/** Lets go of every button, stick and touch, for when the stream loses the input */
	open fun releaseAll() {}

	/** The controls, for the editor */
	open val controlsLayoutView: ControlsLayoutView? get() = null

	/** The layout is being edited: the controls are shown whether they are turned on or not, and send nothing */
	open var editing = false

	/** Shows or hides the controls as they should be now, e.g. after picture-in-picture */
	open fun updateVisibility() {}
}

class DefaultTouchControlsFragment : TouchControlsFragment()
{
	private var controlsView: ControlsLayoutView? = null

	override val controlsLayoutView get() = controlsView

	override var editing = false
		set(value)
		{
			field = value
			controlsView?.editing = value
			if(!value)
				activeLayout?.let { controlsView?.controlsLayout = it }
			updateVisibility()
		}

	private var activeLayout: ControlLayout? = null

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
		ControlsLayoutView(inflater.context).also {
			controlsView = it
			it.snapshotCallback = { snapshot -> ownControllerState = snapshot.toControllerState() }
			it.editing = editing
		}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?)
	{
		super.onViewCreated(view, savedInstanceState)
		controlsView?.onBackgroundDoubleTap = { onBackgroundDoubleTap?.invoke() }
		// Also changes made in the settings while the stream is in the small window
		ControlsRepository.get(view.context).active.observe(viewLifecycleOwner, Observer {
			activeLayout = it
			if(!editing)
				controlsView?.controlsLayout = it
		})
		onScreenControlsEnabled?.observe(viewLifecycleOwner, Observer { updateVisibility() })
	}

	override fun updateVisibility()
	{
		// Nothing but the picture in the small window, even when a controller is disconnected there
		val inPictureInPicture = activity?.isInPictureInPictureMode == true
		view?.visibility = if((onScreenControlsEnabled?.value == true || editing) && !inPictureInPicture) View.VISIBLE else View.GONE
	}

	override fun onDestroyView()
	{
		controlsView?.let {
			it.releaseAll()
			it.snapshotCallback = null
			it.onBackgroundDoubleTap = null
		}
		controlsView = null
		super.onDestroyView()
	}

	/** Lets go of every button, stick and touch, for when the stream loses the input */
	override fun releaseAll()
	{
		controlsView?.releaseAll()
	}
}

/** What the on-screen controls send, as the controller state for the session */
fun ControlsSnapshot.toControllerState() = ControllerState(
	buttons = buttons.toUInt(),
	l2State = l2.toUByte(),
	r2State = r2.toUByte(),
	leftX = leftX,
	leftY = leftY,
	rightX = rightX,
	rightY = rightY,
	touches = Array(touches.size) { ControllerTouch(touches[it].x.toUShort(), touches[it].y.toUShort(), touches[it].id.toByte()) })
