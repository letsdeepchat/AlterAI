package com.altercall.presentation.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.altercall.backup.BackupCrypto
import com.altercall.data.backup.BackupManager
import com.altercall.data.repository.SmsRepository
import com.altercall.presentation.ui.model.BackupUiState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import javax.inject.Inject

/** Messages › Backup & restore. The password is held in memory only while a backup or restore runs, then wiped. */
@HiltViewModel
class BackupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: SmsRepository,
    private val backups: BackupManager,
) : ViewModel() {

    private val work = MutableStateFlow(BackupUiState())
    private var pendingPassword: CharArray? = null
    /** The file picked for restore, waiting for its password. */
    private val _restoreUri = MutableStateFlow<Uri?>(null)
    val restoreUri: StateFlow<Uri?> = _restoreUri
    private val _restoreError = MutableStateFlow<String?>(null)
    val restoreError: StateFlow<String?> = _restoreError

    val state: StateFlow<BackupUiState> = combine(work, repo.observeBackupCounts()) { w, c ->
        val nf = NumberFormat.getIntegerInstance()
        w.copy(onPhone = "${nf.format(c.texts)} text${if (c.texts == 1) "" else "s"} in ${nf.format(c.conversations)} conversation${if (c.conversations == 1) "" else "s"}")
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupUiState())

    fun suggestedName(): String = BackupManager.fileName(LocalDate.now().toString())

    /** Step 1 of a backup: keep the password until the user picks where to save. */
    fun holdPassword(p: CharArray) { wipe(); pendingPassword = p }

    fun cancelCreate() = wipe()

    fun export(uri: Uri) = viewModelScope.launch {
        val p = pendingPassword ?: return@launch
        work.value = work.value.copy(busy = true, busyLabel = "Encrypting your backup…", result = null)
        val r = runCatching {
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error("Couldn't open the file")
            backups.export(out, p)
        }
        wipe()
        work.value = r.fold(
            { s -> BackupUiState(result = "Backup saved: ${count(s.messages, "text")}, ${count(s.guardians, "guardian")}, ${count(s.autoReplies, "auto-reply", "auto-replies")} and your settings. Keep the password safe.") },
            { BackupUiState(result = "Couldn't save the backup. Try another place, like Downloads or Drive.", resultOk = false) },
        )
    }

    fun pickedForRestore(uri: Uri) { _restoreError.value = null; _restoreUri.value = uri }

    fun cancelRestore() { _restoreUri.value = null; _restoreError.value = null }

    fun restore(p: CharArray) = viewModelScope.launch {
        val uri = _restoreUri.value ?: return@launch
        _restoreError.value = null
        work.value = work.value.copy(busy = true, busyLabel = "Checking the password and restoring…", result = null)
        val r = runCatching {
            val input = context.contentResolver.openInputStream(uri) ?: error("Couldn't open the file")
            backups.restore(input, p)
        }
        p.fill('\u0000')
        r.onSuccess { s ->
            _restoreUri.value = null
            work.value = BackupUiState(
                result = if (s.messages == 0) "Everything in the backup is already on this phone. Settings were restored."
                else "Restored ${count(s.messages, "text")} in ${count(s.conversations, "conversation")}, plus guardians, auto-replies and settings.",
            )
        }.onFailure { e ->
            work.value = work.value.copy(busy = false)
            when (e) {
                is BackupCrypto.WrongPassword -> _restoreError.value = "Wrong password, or the file was changed"
                is BackupCrypto.TooNew -> { _restoreUri.value = null; work.value = BackupUiState(result = "This backup is from a newer Callion. Update the app, then try again.", resultOk = false) }
                is BackupCrypto.NotABackup -> { _restoreUri.value = null; work.value = BackupUiState(result = "That file isn't a Callion backup.", resultOk = false) }
                else -> { _restoreUri.value = null; work.value = BackupUiState(result = "Couldn't read the backup file.", resultOk = false) }
            }
        }
    }

    private fun wipe() { pendingPassword?.fill('\u0000'); pendingPassword = null }

    override fun onCleared() = wipe()

    private fun count(n: Int, one: String, many: String = one + "s") = "${NumberFormat.getIntegerInstance().format(n)} ${if (n == 1) one else many}"
}
