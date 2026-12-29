package com.prem.callarchive.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.prem.callarchive.data.db.CallLogDao
import com.prem.callarchive.data.db.CallLogEntity
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class CallDetailViewModel @Inject constructor(
    private val dao: CallLogDao
) : ViewModel() {

    private val _call = MutableStateFlow<CallLogEntity?>(null)
    val call: StateFlow<CallLogEntity?> = _call.asStateFlow()

    fun load(id: Long) {
        viewModelScope.launch {
            _call.value = dao.getById(id)
        }
    }

    fun save(note: String?, tags: List<String>, onSaved: () -> Unit = {}) {
        val current = _call.value ?: return
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        val cleanTags = tags.map { it.trim() }.filter { it.isNotEmpty() }
            .joinToString(",").takeIf { it.isNotEmpty() }
        viewModelScope.launch {
            dao.updateNoteTags(current.id, cleanNote, cleanTags, System.currentTimeMillis())
            _call.value = dao.getById(current.id)
            onSaved()
        }
    }
}
