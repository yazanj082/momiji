// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

/** A clock the test moves by hand */
class FakeScheduler : Scheduler
{
	var now = 0L
		private set

	private class Task(val due: Long, val seq: Long, val run: () -> Unit) { var cancelled = false }
	private val tasks = mutableListOf<Task>()
	private var seq = 0L

	override fun schedule(delayMs: Long, task: () -> Unit): Cancellable
	{
		val t = Task(now + delayMs, seq++, task)
		tasks.add(t)
		return Cancellable { t.cancelled = true }
	}

	val pending get() = tasks.count { !it.cancelled }

	fun advance(ms: Long)
	{
		val end = now + ms
		while(true)
		{
			val next = tasks.filter { !it.cancelled && it.due <= end }.minWithOrNull(compareBy({ it.due }, { it.seq })) ?: break
			tasks.remove(next)
			now = next.due
			next.run()
		}
		tasks.removeAll { it.cancelled }
		now = end
	}
}

class RecordingListener : ControlsListener
{
	val snapshots = mutableListOf<ControlsSnapshot>()
	val haptics = mutableListOf<Boolean>()
	var doubleTaps = 0
	val changed = mutableListOf<String>()

	val last get() = snapshots.lastOrNull() ?: ControlsSnapshot()

	override fun onSnapshot(snapshot: ControlsSnapshot) { snapshots.add(snapshot) }
	override fun onElementChanged(behaviour: Behaviour) { changed.add(behaviour.id) }
	override fun onHaptic(strong: Boolean) { haptics.add(strong) }
	override fun onBackgroundDoubleTap() { doubleTaps++ }
}
