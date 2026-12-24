// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

/*
 * What can be done with the saved layouts. The default one is built in: it can be used and copied,
 * but not renamed, changed or deleted.
 */

val LayoutStore.isFull get() = layouts.size >= LayoutCodec.MAX_LAYOUTS

/** Adds the layout, or replaces the one with its id */
fun LayoutStore.withSaved(layout: ControlLayout, activate: Boolean): LayoutStore
{
	require(layout.id != ControlLayout.DEFAULT_ID)
	val exists = layouts.any { it.id == layout.id }
	if(!exists && isFull)
		return this
	return LayoutStore(
		activeId = if(activate) layout.id else activeId,
		layouts = if(exists) layouts.map { if(it.id == layout.id) layout else it } else layouts + layout)
}

/** Deletes a layout; the default is used when it was the one in use */
fun LayoutStore.without(id: String) = LayoutStore(
	activeId = if(activeId == id) ControlLayout.DEFAULT_ID else activeId,
	layouts = layouts.filter { it.id != id })

fun LayoutStore.withActive(id: String) = if(layout(id) != null) copy(activeId = id) else this

/** Renames a layout; a blank name changes nothing */
fun LayoutStore.withName(id: String, name: String): LayoutStore
{
	val clean = name.trim().take(LayoutCodec.MAX_NAME_LENGTH).trim()
	return if(clean.isEmpty()) this else copy(layouts = layouts.map { if(it.id == id) it.copy(name = clean) else it })
}

/** The first of "Layout 1", "Layout 2"… not taken yet; [name] makes the name of a number */
fun LayoutStore.freeName(name: (Int) -> String): String
{
	val taken = layouts.map { it.name }.toSet()
	return (1..layouts.size + 1).map(name).firstOrNull { it !in taken } ?: name(layouts.size + 1)
}
