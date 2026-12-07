// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.touchcontrols.core

import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import okio.Buffer

/** The saved layouts and the one in use */
data class LayoutStore(val activeId: String = ControlLayout.DEFAULT_ID, val layouts: List<ControlLayout> = emptyList())
{
	val active: ControlLayout get() = layouts.firstOrNull { it.id == activeId } ?: DefaultLayout.layout

	fun layout(id: String): ControlLayout? =
		if(id == ControlLayout.DEFAULT_ID) DefaultLayout.layout else layouts.firstOrNull { it.id == id }
}

/**
 * Reads and writes the layouts file. Anything it doesn't know or can't use is left out or put
 * right, never failing the whole file: an element of a newer kind is skipped, a value out of range
 * is brought into it, a missing control is put back where it was by default.
 */
object LayoutCodec
{
	const val FORMAT = "momiji-controls"
	const val VERSION = 1
	const val MAX_LAYOUTS = 50
	const val MAX_CUSTOM_ELEMENTS = 32
	const val MAX_NAME_LENGTH = 40
	private const val MAX_OFFSET_DP = 4000f
	private const val MAX_SIZE_DP = 2000f
	private const val MIN_SIZE_DP = 16f

	class FormatException(message: String) : Exception(message)

	// ---- writing ----

	/** Writes the layouts, put right first, so what is written can always be read back */
	fun encode(store: LayoutStore): String = encodeClean(sanitize(store) { java.util.UUID.randomUUID().toString() })

	private fun encodeClean(store: LayoutStore): String
	{
		val buffer = Buffer()
		JsonWriter.of(buffer).use { w ->
			w.indent = " "
			w.beginObject()
			w.name("format").value(FORMAT)
			w.name("version").value(VERSION.toLong())
			w.name("activeId").value(store.activeId)
			w.name("layouts").beginArray()
			store.layouts.forEach { writeLayout(w, it) }
			w.endArray()
			w.endObject()
		}
		return buffer.readUtf8()
	}

	private fun writeAnchor(w: JsonWriter, name: String, a: Anchor)
	{
		w.name(name).beginObject()
		w.name("fraction").value(a.fraction.toDouble())
		w.name("offset").value(a.offsetDp.toDouble())
		w.endObject()
	}

	private fun writeLayout(w: JsonWriter, layout: ControlLayout)
	{
		w.beginObject()
		w.name("id").value(layout.id)
		w.name("name").value(layout.name)
		w.name("opacity").value(layout.opacity.toDouble())
		w.name("scale").value(layout.scale.toDouble())
		w.name("elements").beginArray()
		layout.elements.forEach { e ->
			w.beginObject()
			w.name("id").value(e.id)
			w.name("type").value(e.type.json)
			writeAnchor(w, "x", e.x)
			writeAnchor(w, "y", e.y)
			w.name("width").value(e.widthDp.toDouble())
			w.name("height").value(e.heightDp.toDouble())
			e.fill?.let { f ->
				w.name("fill").beginObject()
				w.name("xFrom").value(f.xFrom.toDouble())
				w.name("xTo").value(f.xTo.toDouble())
				writeAnchor(w, "yFrom", f.yFrom)
				w.endObject()
			}
			w.name("visible").value(e.visible)
			w.name("opacity").value(e.opacity.toDouble())
			e.stick?.let { s ->
				w.name("stick").beginObject()
				w.name("mode").value(s.mode.json)
				w.name("radius").value(s.radiusDp.toDouble())
				w.endObject()
			}
			e.custom?.let { c ->
				w.name("custom").beginObject()
				w.name("buttons").value(c.buttons.toLong())
				w.name("l2").value(c.l2)
				w.name("r2").value(c.r2)
				w.name("mode").value(c.mode.json)
				w.name("turboRate").value(c.turboRate.toLong())
				c.label?.let { w.name("label").value(it) }
				w.endObject()
			}
			w.endObject()
		}
		w.endArray()
		w.endObject()
	}

	// ---- reading ----

	/**
	 * @param newId makes ids for layouts that need a new one
	 * @throws FormatException when this isn't a layouts file at all (or one from a newer version)
	 */
	fun decode(json: String, newId: () -> String): LayoutStore
	{
		val root = try
		{
			JsonReader.of(Buffer().writeUtf8(json)).use {
				val value = it.readJsonValue()
				if(it.peek() != JsonReader.Token.END_DOCUMENT)
					throw FormatException("Text after the end")
				value
			}
		}
		catch(e: FormatException)
		{
			throw e
		}
		catch(e: Exception)
		{
			throw FormatException("Not JSON: ${e.message}")
		}
		val map = root as? Map<*, *> ?: throw FormatException("Not an object")
		if(map["format"] != FORMAT)
			throw FormatException("Unknown format")
		val version = (map["version"] as? Number)?.toDouble() ?: throw FormatException("No version")
		if(version != Math.floor(version) || version < 1 || version > VERSION)
			throw FormatException("Unknown version $version")
		val rawLayouts = map["layouts"] as? List<*> ?: throw FormatException("No layouts")
		val layouts = mutableListOf<ControlLayout>()
		rawLayouts.forEach { l ->
			if(layouts.size >= MAX_LAYOUTS)
				return@forEach
			val layout = readLayout(l as? Map<*, *> ?: return@forEach) ?: return@forEach
			layouts.add(layout)
		}
		return sanitize(LayoutStore(map["activeId"] as? String ?: ControlLayout.DEFAULT_ID, layouts), newId)
	}

	private fun float(v: Any?): Float? = (v as? Number)?.toFloat()?.takeIf { it.isFinite() }

	private fun readAnchor(v: Any?): Anchor?
	{
		val m = v as? Map<*, *> ?: return null
		val fraction = float(m["fraction"]) ?: return null
		val offset = float(m["offset"]) ?: return null
		return Anchor(fraction, offset)
	}

	private fun readLayout(m: Map<*, *>): ControlLayout?
	{
		val elements = (m["elements"] as? List<*>)?.mapNotNull { readElement(it as? Map<*, *> ?: return@mapNotNull null) } ?: emptyList()
		return ControlLayout(
			id = m["id"] as? String ?: "",
			name = m["name"] as? String ?: "",
			opacity = float(m["opacity"]) ?: 1f,
			scale = float(m["scale"]) ?: 1f,
			elements = elements)
	}

	private fun readElement(m: Map<*, *>): ControlElement?
	{
		val id = m["id"] as? String ?: return null
		val type = ElementType.fromJson(m["type"] as? String) ?: return null
		val fill = (m["fill"] as? Map<*, *>)?.let { f ->
			val xFrom = float(f["xFrom"])
			val xTo = float(f["xTo"])
			val yFrom = readAnchor(f["yFrom"])
			if(xFrom != null && xTo != null && yFrom != null) Fill(xFrom, xTo, yFrom) else null
		}
		val stick = (m["stick"] as? Map<*, *>)?.let { s ->
			StickConfig(
				mode = StickMode.fromJson(s["mode"] as? String) ?: StickMode.FLOATING,
				radiusDp = float(s["radius"]) ?: StickConfig.DEFAULT_RADIUS_DP)
		}
		val custom = (m["custom"] as? Map<*, *>)?.let { c ->
			CustomConfig(
				buttons = (c["buttons"] as? Number)?.toLong()?.toInt() ?: 0,
				l2 = c["l2"] as? Boolean ?: false,
				r2 = c["r2"] as? Boolean ?: false,
				mode = CustomMode.fromJson(c["mode"] as? String) ?: CustomMode.HOLD,
				turboRate = (c["turboRate"] as? Number)?.toInt() ?: CustomConfig.DEFAULT_TURBO_RATE,
				label = c["label"] as? String)
		}
		return ControlElement(
			id = id,
			type = type,
			x = readAnchor(m["x"]) ?: Anchor(Float.NaN, 0f),
			y = readAnchor(m["y"]) ?: Anchor(Float.NaN, 0f),
			widthDp = float(m["width"]) ?: Float.NaN,
			heightDp = float(m["height"]) ?: Float.NaN,
			fill = fill,
			visible = m["visible"] as? Boolean ?: true,
			opacity = float(m["opacity"]) ?: 1f,
			stick = stick,
			custom = custom)
	}

	// ---- putting right ----

	private fun snapFraction(f: Float) = when
	{
		f < 0.25f -> 0f
		f > 0.75f -> 1f
		else -> 0.5f
	}

	private fun sanitizeAnchor(a: Anchor) =
		Anchor(snapFraction(a.fraction), a.offsetDp.coerceIn(-MAX_OFFSET_DP, MAX_OFFSET_DP))

	private fun validAnchor(a: Anchor) = a.fraction.isFinite() && a.offsetDp.isFinite()

	private fun validFill(f: Fill) =
		f.xFrom.isFinite() && f.xTo.isFinite() && f.xFrom >= 0f && f.xFrom < f.xTo && f.xTo <= 1f && validAnchor(f.yFrom)

	private fun validSize(e: ControlElement) =
		e.widthDp.isFinite() && e.heightDp.isFinite() && e.widthDp > 0f && e.heightDp > 0f

	private fun opacity(v: Float) = if(v.isFinite()) v.coerceIn(ControlLayout.MIN_OPACITY, ControlLayout.MAX_OPACITY) else 1f

	/** A built-in control as saved, put right; its default when it can't be used */
	private fun sanitizeBuiltin(e: ControlElement, default: ControlElement): ControlElement
	{
		if(e.type != default.type)
			return default
		// Only stick zones fill an area
		val fill = e.fill?.takeIf { e.type == ElementType.STICK && validFill(it) }?.let { Fill(it.xFrom, it.xTo, sanitizeAnchor(it.yFrom)) }
		val placed = fill == null
		if(placed && (!validAnchor(e.x) || !validAnchor(e.y) || !validSize(e)))
			return default.copy(visible = e.visible, opacity = opacity(e.opacity))
		val stick = if(e.type == ElementType.STICK)
			StickConfig(
				mode = e.stick?.mode ?: StickMode.FLOATING,
				radiusDp = (e.stick?.radiusDp?.takeIf { it.isFinite() } ?: StickConfig.DEFAULT_RADIUS_DP)
					.coerceIn(StickConfig.MIN_RADIUS_DP, StickConfig.MAX_RADIUS_DP))
		else
			null
		// A fixed stick needs a place of its own, not a zone
		if(stick?.mode == StickMode.FIXED && !placed)
			return default.copy(visible = e.visible, opacity = opacity(e.opacity))
		return ControlElement(
			id = default.id,
			type = default.type,
			x = if(placed) sanitizeAnchor(e.x) else default.x,
			y = if(placed) sanitizeAnchor(e.y) else default.y,
			widthDp = if(placed) e.widthDp.coerceIn(MIN_SIZE_DP, MAX_SIZE_DP) else default.widthDp,
			heightDp = if(placed) e.heightDp.coerceIn(MIN_SIZE_DP, MAX_SIZE_DP) else default.heightDp,
			fill = fill,
			visible = e.visible,
			opacity = opacity(e.opacity),
			stick = stick)
	}

	private fun sanitizeCustom(e: ControlElement): ControlElement?
	{
		val c = e.custom ?: return null
		if(!validAnchor(e.x) || !validAnchor(e.y) || !validSize(e))
			return null
		val config = CustomConfig(
			buttons = c.buttons and Buttons.ALL,
			l2 = c.l2,
			r2 = c.r2,
			mode = c.mode,
			turboRate = c.turboRate.coerceIn(CustomConfig.MIN_TURBO_RATE, CustomConfig.MAX_TURBO_RATE),
			label = c.label?.trim()?.take(CustomConfig.MAX_LABEL_LENGTH)?.trim()?.takeIf { it.isNotEmpty() })
		if(config.isEmpty)
			return null
		return ControlElement(
			id = e.id,
			type = ElementType.CUSTOM,
			x = sanitizeAnchor(e.x),
			y = sanitizeAnchor(e.y),
			widthDp = e.widthDp.coerceIn(MIN_SIZE_DP, MAX_SIZE_DP),
			heightDp = e.heightDp.coerceIn(MIN_SIZE_DP, MAX_SIZE_DP),
			visible = e.visible,
			opacity = opacity(e.opacity),
			custom = config)
	}

	/**
	 * Every built-in control once, in the default drawing order, then the player's own buttons.
	 * Unknown or broken elements are dropped; missing built-ins come back as they are by default.
	 */
	fun sanitize(layout: ControlLayout): ControlLayout
	{
		val seen = mutableSetOf<String>()
		val unique = layout.elements.filter { e -> e.id.isNotEmpty() && seen.add(e.id) }
		val builtins = DefaultLayout.layout.elements.map { default ->
			unique.firstOrNull { it.id == default.id }?.let { sanitizeBuiltin(it, default) } ?: default
		}
		val customs = unique
			.filter { !ElementIds.isBuiltin(it.id) && it.type == ElementType.CUSTOM }
			.mapNotNull { sanitizeCustom(it) }
			.take(MAX_CUSTOM_ELEMENTS)
		return ControlLayout(
			id = layout.id,
			name = layout.name.trim().take(MAX_NAME_LENGTH).trim(),
			opacity = opacity(layout.opacity),
			scale = if(layout.scale.isFinite()) layout.scale.coerceIn(ControlLayout.MIN_SCALE, ControlLayout.MAX_SCALE) else 1f,
			elements = builtins + customs)
	}

	fun sanitize(store: LayoutStore, newId: () -> String): LayoutStore
	{
		val ids = mutableSetOf(ControlLayout.DEFAULT_ID)
		val layouts = store.layouts.take(MAX_LAYOUTS).map { l ->
			val id = if(l.id.isEmpty() || l.id in ids) generateSequence { newId() }.first { it.isNotEmpty() && it !in ids } else l.id
			ids.add(id)
			sanitize(l.copy(id = id))
		}
		val activeId = store.activeId.takeIf { it == ControlLayout.DEFAULT_ID || layouts.any { l -> l.id == it } } ?: ControlLayout.DEFAULT_ID
		return LayoutStore(activeId, layouts)
	}
}
