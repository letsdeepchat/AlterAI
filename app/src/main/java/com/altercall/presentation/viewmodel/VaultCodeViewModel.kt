package com.altercall.presentation.viewmodel

import android.content.Context
import android.text.format.DateUtils
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.R
import com.altercall.data.repository.VaultRepository
import com.altercall.presentation.ui.model.SecretVaultSetupUi
import com.altercall.presentation.ui.model.VaultSetupStep
import com.altercall.security.vault.SecretDialCode
import com.altercall.security.vault.VaultSecretStore
import com.altercall.security.vault.VaultSession
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Vault tab › Secret vault (1.4.0): set up, change, recover or turn off the dialer code. The code is checked with
 * [SecretDialCode.validate] and stored only as a keyed hash ([VaultSecretStore]). Changing it or turning the vault off
 * needs the owner first: biometrics / screen lock, or the current code on a phone without a screen lock. A forgotten
 * code is reset only after biometrics / screen lock.
 */
@HiltViewModel
class VaultCodeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val code: VaultSecretStore,
    private val vault: VaultRepository,
    private val session: VaultSession,
) : ViewModel() {

    private data class Local(val tick: Int = 0, val step: VaultSetupStep = VaultSetupStep.NONE, val wrongCurrent: Boolean = false, val canVerify: Boolean = true)
    private val local = MutableStateFlow(Local())
    private val _events = Channel<String>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    val state: StateFlow<SecretVaultSetupUi> = combine(local, vault.observeNumbers(), vault.observeNotes(), vault.observeApps()) { l, n, notes, apps ->
        SecretVaultSetupUi(
            codeSet = code.isSet,
            itemCount = n.size + notes.size + apps.size,
            setLabel = code.setAt.takeIf { it > 0 }?.let { context.getString(R.string.vault_setup_set_at, date(it)) }.orEmpty(),
            verifiedLabel = code.verifiedAt.takeIf { it > 0 }?.let { context.getString(R.string.vault_verified_at, date(it, time = true)) }.orEmpty(),
            canVerifyOwner = l.canVerify,
            step = l.step,
            wrongCurrent = l.wrongCurrent,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SecretVaultSetupUi(codeSet = code.isSet))

    fun setCanVerify(v: Boolean) = local.update { it.copy(canVerify = v) }
    fun refresh() = local.update { it.copy(tick = it.tick + 1) }
    fun dismiss() = local.update { it.copy(step = VaultSetupStep.NONE, wrongCurrent = false) }

    /** First setup: no code yet, so nothing to verify. */
    fun startSetup() { if (!code.isSet) local.update { it.copy(step = VaultSetupStep.NEW_CODE) } }

    /** Biometrics / screen lock passed: go on to [next] (a new code, or the turn-off confirmation). */
    fun ownerVerified(next: VaultSetupStep) {
        code.markVerified()
        local.update { it.copy(step = next, wrongCurrent = false, tick = it.tick + 1) }
    }

    /** No screen lock on this phone: ask for the current code instead (Change code / Turn off only, never Forgot code). */
    fun askCurrentCode(forOff: Boolean) =
        local.update { it.copy(step = if (forOff) VaultSetupStep.CURRENT_FOR_OFF else VaultSetupStep.CURRENT_FOR_CHANGE, wrongCurrent = false) }

    fun checkCurrent(typed: String) = viewModelScope.launch {
        val ok = withContext(Dispatchers.Default) { code.matches(asCode(typed)) }
        local.update {
            if (!ok) it.copy(wrongCurrent = true)
            else it.copy(step = if (it.step == VaultSetupStep.CURRENT_FOR_OFF) VaultSetupStep.CONFIRM_OFF else VaultSetupStep.NEW_CODE, wrongCurrent = false, tick = it.tick + 1)
        }
    }

    /** Saves [digits] (with its confirmation) as `#digits#`; the dialog already showed any [SecretDialCode.Problem]. */
    fun save(digits: String, confirm: String) = viewModelScope.launch {
        val c = asCode(digits)
        if (SecretDialCode.validate(c, asCode(confirm)) != null) return@launch
        val ok = withContext(Dispatchers.IO) { code.set(c) }
        session.lock()
        dismiss()
        refresh()
        _events.send(context.getString(if (ok) R.string.vault_code_saved else R.string.vault_code_save_failed))
    }

    fun turnOff() = viewModelScope.launch {
        session.lock()
        withContext(Dispatchers.IO) { code.clear() }
        vault.clearAll()
        dismiss()
        refresh()
        _events.send(context.getString(R.string.vault_off_done))
    }

    private fun date(at: Long, time: Boolean = false) = DateUtils.formatDateTime(
        context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or (if (time) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_YEAR),
    )

    companion object {
        /** What the user types is the digits; the code they dial is `#digits#`. */
        fun asCode(digits: String) = SecretDialCode.fromDigits(digits)
    }
}
