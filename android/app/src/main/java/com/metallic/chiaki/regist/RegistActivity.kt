// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

package com.metallic.chiaki.regist

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Base64
import android.view.View
import android.view.Window
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import androidx.core.view.isVisible
import com.metallic.chiaki.R
import com.metallic.chiaki.common.RegisteredHost
import com.metallic.chiaki.common.ext.RevealActivity
import com.metallic.chiaki.databinding.ActivityRegistBinding
import com.metallic.chiaki.lib.RegistInfo
import com.metallic.chiaki.lib.Target
import com.metallic.chiaki.common.ext.fitSystemBars
import java.lang.IllegalArgumentException

class RegistActivity: AppCompatActivity(), RevealActivity
{
	companion object
	{
		const val EXTRA_HOST = "regist_host"
		const val EXTRA_BROADCAST = "regist_broadcast"
		const val EXTRA_ASSIGN_MANUAL_HOST_ID = "assign_manual_host_id"
		const val EXTRA_PSN_ACCOUNT_ID = "psn_account_id"
		/** Int: [Target] value of the console, to preselect its version */
		const val EXTRA_TARGET = "regist_target"
		/** String: name of an already registered console that is registered again, replacing its registration */
		const val EXTRA_REGISTER_AGAIN_NAME = "regist_again_name"

		private const val PIN_LENGTH = 8

		private const val REQUEST_REGIST = 1
		private const val REQUEST_PSN_SIGN_IN = 2

		/**
		 * Registration of an already registered console again, to play on it with another PSN account.
		 * @param host the console's address, or null to find it by broadcast
		 * @param manualHostId the console added by IP address that this is for, if it is one
		 */
		fun registerAgainIntent(context: Context, registeredHost: RegisteredHost, name: String?, host: String?, manualHostId: Long?) =
			Intent(context, RegistActivity::class.java).also {
				if(!host.isNullOrEmpty())
				{
					it.putExtra(EXTRA_HOST, host)
					it.putExtra(EXTRA_BROADCAST, false)
				}
				it.putExtra(EXTRA_TARGET, registeredHost.target.value)
				it.putExtra(EXTRA_REGISTER_AGAIN_NAME, name ?: registeredHost.serverNickname ?: registeredHost.serverMac.toString())
				if(manualHostId != null)
					it.putExtra(EXTRA_ASSIGN_MANUAL_HOST_ID, manualHostId)
			}
	}

	private lateinit var viewModel: RegistViewModel
	private lateinit var binding: ActivityRegistBinding

	override val revealWindow: Window get() = window
	override val revealIntent: Intent get() = intent
	override val revealRootLayout: View get() = binding.rootLayout

	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		binding = ActivityRegistBinding.inflate(layoutInflater)
		setContentView(binding.root)
		binding.root.fitSystemBars(keyboard = true)
		handleReveal()

		viewModel = ViewModelProvider(this).get(RegistViewModel::class.java)
		if(savedInstanceState == null && intent.hasExtra(EXTRA_TARGET))
			viewModel.ps4Version.value = RegistViewModel.ConsoleVersion.forTarget(Target.fromValue(intent.getIntExtra(EXTRA_TARGET, 0)))

		intent.getStringExtra(EXTRA_REGISTER_AGAIN_NAME)?.let {
			binding.titleTextView.setText(R.string.title_regist_again)
			binding.subtitleTextView.text = getString(R.string.regist_again_subtitle, it)
		}

		binding.hostEditText.setText(intent.getStringExtra(EXTRA_HOST) ?: "255.255.255.255")
		binding.broadcastCheckBox.isChecked = intent.getBooleanExtra(EXTRA_BROADCAST, true)

		binding.registButton.setOnClickListener { doRegist() }
		binding.psnSignInButton.setOnClickListener { signInForAccountId() }
		binding.psnSignInGuideLayout.isVisible = PsnSignIn.browserAvailable(this)
		binding.psnSignInInAppButton.isVisible = PsnSignIn.browserAvailable(this)
		binding.psnSignInInAppButton.setOnClickListener { signInInApp() }

		binding.ps4VersionRadioGroup.check(when(viewModel.ps4Version.value ?: RegistViewModel.ConsoleVersion.PS5) {
			RegistViewModel.ConsoleVersion.PS5 -> R.id.ps5RadioButton
			RegistViewModel.ConsoleVersion.PS4_GE_8 -> R.id.ps4VersionGE8RadioButton
			RegistViewModel.ConsoleVersion.PS4_GE_7 -> R.id.ps4VersionGE7RadioButton
			RegistViewModel.ConsoleVersion.PS4_LT_7 -> R.id.ps4VersionLT7RadioButton
		})

		binding.ps4VersionRadioGroup.setOnCheckedChangeListener { _, checkedId ->
			viewModel.ps4Version.value = when(checkedId)
			{
				R.id.ps5RadioButton -> RegistViewModel.ConsoleVersion.PS5
				R.id.ps4VersionGE8RadioButton -> RegistViewModel.ConsoleVersion.PS4_GE_8
				R.id.ps4VersionGE7RadioButton -> RegistViewModel.ConsoleVersion.PS4_GE_7
				R.id.ps4VersionLT7RadioButton -> RegistViewModel.ConsoleVersion.PS4_LT_7
				else -> RegistViewModel.ConsoleVersion.PS5
			}
		}

		viewModel.ps4Version.observe(this, Observer {
			binding.psnAccountIdHelpGroup.visibility = if(it == RegistViewModel.ConsoleVersion.PS4_LT_7) View.GONE else View.VISIBLE
			binding.psnIdTextInputLayout.hint = getString(when(it!!)
			{
				RegistViewModel.ConsoleVersion.PS4_LT_7 -> R.string.hint_regist_psn_online_id
				else -> R.string.hint_regist_psn_account_id
			})
			binding.pinHelpBeforeTextView.setText(if(it.isPS5) R.string.regist_pin_instructions_ps5_before else R.string.regist_pin_instructions_ps4_before)
			binding.pinHelpNavigationTextView.setText(if(it.isPS5) R.string.regist_pin_instructions_ps5_navigation else R.string.regist_pin_instructions_ps4_navigation)
		})
	}

	private fun signInForAccountId()
	{
		if(!PsnSignIn.browserAvailable(this))
		{
			signInInApp()
			return
		}
		PsnSignIn.openInBrowser(this, PsnAuth.Purpose.REGISTRATION)
		Toast.makeText(this, R.string.psn_sign_in_reminder, Toast.LENGTH_LONG).show()
	}

	/** Sony's page in a WebView here, which reads the redirect by itself: no leaf button needed */
	private fun signInInApp() = startActivityForResult(Intent(this, PsnSignInActivity::class.java), REQUEST_PSN_SIGN_IN)

	override fun onNewIntent(intent: Intent)
	{
		super.onNewIntent(intent)
		intent.getStringExtra(EXTRA_PSN_ACCOUNT_ID)?.let { applyPsnAccountId(it) }
	}

	private fun applyPsnAccountId(accountId: String)
	{
		binding.psnIdEditText.setText(accountId)
		binding.psnIdEditText.error = null
		binding.psnIdTextInputLayout.helperText = getString(R.string.psn_sign_in_done)
		Toast.makeText(this, R.string.psn_sign_in_done, Toast.LENGTH_SHORT).show()
	}

	private fun doRegist()
	{
		val ps4Version = viewModel.ps4Version.value ?: RegistViewModel.ConsoleVersion.PS5

		val host = binding.hostEditText.text.toString().trim()
		val hostValid = host.isNotEmpty()
		val broadcast = binding.broadcastCheckBox.isChecked

		val psnId = binding.psnIdEditText.text.toString().trim()
		val psnOnlineId: String? = if(ps4Version == RegistViewModel.ConsoleVersion.PS4_LT_7) psnId else null
		val psnAccountId: ByteArray? =
			if(ps4Version != RegistViewModel.ConsoleVersion.PS4_LT_7)
				try { Base64.decode(psnId, Base64.DEFAULT) } catch(e: IllegalArgumentException) { null }
			else
				null
		val psnIdValid = when(ps4Version)
		{
			RegistViewModel.ConsoleVersion.PS4_LT_7 -> psnOnlineId?.isNotEmpty() ?: false
			else -> psnAccountId != null && psnAccountId.size == RegistInfo.ACCOUNT_ID_SIZE
		}


		val pin = binding.pinEditText.text.toString()
		val pinValid = pin.length == PIN_LENGTH

		binding.hostEditText.error = if(!hostValid) getString(R.string.entered_host_invalid) else null
		binding.psnIdEditText.error =
			if(!psnIdValid)
				getString(when(ps4Version)
				{
					RegistViewModel.ConsoleVersion.PS4_LT_7 -> R.string.regist_psn_online_id_invalid
					else -> R.string.regist_psn_account_id_invalid
				})
			else
				null
		binding.pinEditText.error = if(!pinValid) getString(R.string.regist_pin_invalid, PIN_LENGTH) else null

		if(!hostValid || !psnIdValid || !pinValid)
			return

		val target = when(ps4Version)
		{
			RegistViewModel.ConsoleVersion.PS5 -> Target.PS5_1
			RegistViewModel.ConsoleVersion.PS4_GE_8 -> Target.PS4_10
			RegistViewModel.ConsoleVersion.PS4_GE_7 -> Target.PS4_9
			RegistViewModel.ConsoleVersion.PS4_LT_7 -> Target.PS4_8
		}

		val registInfo = RegistInfo(target, host, broadcast, psnOnlineId, psnAccountId, pin.toInt())

		Intent(this, RegistExecuteActivity::class.java).also {
			it.putExtra(RegistExecuteActivity.EXTRA_REGIST_INFO, registInfo)
			if(intent.hasExtra(EXTRA_ASSIGN_MANUAL_HOST_ID))
				it.putExtra(RegistExecuteActivity.EXTRA_ASSIGN_MANUAL_HOST_ID, intent.getLongExtra(EXTRA_ASSIGN_MANUAL_HOST_ID, 0L))
			if(intent.hasExtra(EXTRA_REGISTER_AGAIN_NAME))
				it.putExtra(RegistExecuteActivity.EXTRA_REPLACE, true)
			startActivityForResult(it, REQUEST_REGIST)
		}
	}

	override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?)
	{
		super.onActivityResult(requestCode, resultCode, data)
		if(requestCode == REQUEST_REGIST && resultCode == RESULT_OK)
			finish()
		else if(requestCode == REQUEST_PSN_SIGN_IN && resultCode == RESULT_OK)
		{
			data?.getStringExtra(PsnSignInActivity.EXTRA_ACCOUNT_ID)?.let { applyPsnAccountId(it) }
		}
	}
}