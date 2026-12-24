// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.settings

import android.content.res.Resources
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import androidx.fragment.app.Fragment
import androidx.lifecycle.Observer
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.metallic.chiaki.R
import com.metallic.chiaki.databinding.DialogLayoutNameBinding
import com.metallic.chiaki.databinding.FragmentSettingsControlsBinding
import com.metallic.chiaki.databinding.ItemControlsLayoutBinding
import com.metallic.chiaki.touchcontrols.ControlsEditorActivity
import com.metallic.chiaki.touchcontrols.ControlsRepository
import com.metallic.chiaki.touchcontrols.core.ControlLayout
import com.metallic.chiaki.touchcontrols.core.DefaultLayout
import com.metallic.chiaki.touchcontrols.core.LayoutStore
import com.metallic.chiaki.touchcontrols.core.isFull
import com.metallic.chiaki.touchcontrols.core.withActive
import com.metallic.chiaki.touchcontrols.core.withName
import com.metallic.chiaki.touchcontrols.core.withSaved
import com.metallic.chiaki.touchcontrols.core.without
import com.metallic.chiaki.touchcontrols.displayName

/** The layouts of the on-screen controls: which one is used, and making, copying, renaming and deleting them */
class SettingsControlsFragment : Fragment(), TitleFragment
{
	private val repository by lazy { ControlsRepository.get(requireContext()) }

	override fun getTitle(resources: Resources): String = resources.getString(R.string.preferences_controls_title)

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View
	{
		val binding = FragmentSettingsControlsBinding.inflate(inflater, container, false)
		val adapter = Adapter()
		binding.layoutsRecyclerView.layoutManager = LinearLayoutManager(inflater.context)
		binding.layoutsRecyclerView.adapter = adapter
		repository.store.observe(viewLifecycleOwner, Observer { adapter.show(it) })
		binding.newLayoutButton.setOnClickListener {
			if(hasRoom())
				startActivity(ControlsEditorActivity.intent(requireContext(), null))
		}
		return binding.root
	}

	private fun hasRoom(): Boolean
	{
		if(!repository.current.isFull)
			return true
		MaterialAlertDialogBuilder(requireContext())
			.setMessage(R.string.controls_layouts_full)
			.setPositiveButton(android.R.string.ok, null)
			.show()
		return false
	}

	private fun edit(layout: ControlLayout)
	{
		// The default one becomes a new layout when it's saved
		if(layout.id != ControlLayout.DEFAULT_ID || hasRoom())
			startActivity(ControlsEditorActivity.intent(requireContext(), layout.id))
	}

	private fun showOptions(layout: ControlLayout, anchor: View)
	{
		val options = mutableListOf<Pair<Int, () -> Unit>>(
			R.string.controls_layout_duplicate to { duplicate(layout) })
		if(layout.id != ControlLayout.DEFAULT_ID)
		{
			options += R.string.controls_layout_rename to { rename(layout) }
			options += R.string.action_delete to { delete(layout) }
		}
		PopupMenu(anchor.context, anchor).apply {
			options.forEachIndexed { i, option -> menu.add(0, i, i, option.first) }
			setOnMenuItemClickListener {
				options[it.itemId].second()
				true
			}
		}.show()
	}

	private fun duplicate(layout: ControlLayout)
	{
		if(hasRoom())
			repository.update { it.withSaved(repository.newLayout(requireContext(), layout), activate = false) }
	}

	private fun rename(layout: ControlLayout)
	{
		val binding = DialogLayoutNameBinding.inflate(layoutInflater)
		binding.nameEditText.setText(layout.name)
		binding.nameEditText.setSelection(binding.nameEditText.length())
		MaterialAlertDialogBuilder(requireContext())
			.setTitle(R.string.controls_layout_rename)
			.setView(binding.root)
			.setNegativeButton(android.R.string.cancel, null)
			.setPositiveButton(android.R.string.ok) { _, _ ->
				repository.update { it.withName(layout.id, binding.nameEditText.text?.toString() ?: "") }
			}
			.show()
	}

	private fun delete(layout: ControlLayout)
	{
		MaterialAlertDialogBuilder(requireContext())
			.setMessage(getString(R.string.controls_layout_delete_message, layout.displayName(requireContext())))
			.setNegativeButton(android.R.string.cancel, null)
			.setPositiveButton(R.string.action_delete) { _, _ -> repository.update { it.without(layout.id) } }
			.show()
	}

	private class ViewHolder(val binding: ItemControlsLayoutBinding) : RecyclerView.ViewHolder(binding.root)

	private inner class Adapter : RecyclerView.Adapter<ViewHolder>()
	{
		private var layouts = listOf<ControlLayout>()
		private var activeId = ControlLayout.DEFAULT_ID

		init
		{
			// The rows stay the same views, so a remote's or controller's focus stays on its row
			setHasStableIds(true)
		}

		fun show(store: LayoutStore)
		{
			layouts = listOf(DefaultLayout.layout) + store.layouts
			activeId = store.activeId
			notifyDataSetChanged()
		}

		override fun getItemCount() = layouts.size
		override fun getItemId(position: Int) = layouts[position].id.hashCode().toLong()

		override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
			ViewHolder(ItemControlsLayoutBinding.inflate(LayoutInflater.from(parent.context), parent, false))

		override fun onBindViewHolder(holder: ViewHolder, position: Int)
		{
			val layout = layouts[position]
			val active = layout.id == activeId
			holder.binding.nameTextView.text = layout.displayName(holder.itemView.context)
			holder.binding.activeRadioButton.isChecked = active
			// The radio button isn't read, so the row says which one is used
			holder.itemView.isSelected = active
			holder.itemView.setOnClickListener { repository.update { it.withActive(layout.id) } }
			holder.binding.editButton.setOnClickListener { edit(layout) }
			holder.binding.moreButton.setOnClickListener { showOptions(layout, it) }
		}
	}
}
