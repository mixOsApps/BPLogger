package com.bplogger.app.ui.import

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bplogger.app.R
import com.bplogger.app.data.repository.BpRepository
import kotlinx.coroutines.launch

data class BloodPressureRecord(
    var dateTime: String,
    var systolic: String,
    var diastolic: String,
    var pulse: String
)

data class CameraImportRow(
    val date: String,       // "MMdd" e.g. "0130" (Jan 30)
    val time: String,       // "HHmm" e.g. "0700"
    val systolic: String,
    val diastolic: String,
    val pulse: String,
    val year: String        // "2025"
)

class ImportViewModel(
    /** Application context — held only to resolve user-facing strings. */
    private val appContext: Context,
    private val repository: BpRepository
) : ViewModel() {

    fun saveRecords(records: List<BloodPressureRecord>) {
        viewModelScope.launch {
            repository.insertAll(ImportConverter.manualRowsToRecords(records))
        }
    }

    fun saveCameraRecords(rows: List<CameraImportRow>, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            try {
                val bpRecords = ImportConverter.cameraRowsToRecords(rows)

                if (bpRecords.isEmpty()) {
                    onResult(false, appContext.getString(R.string.import_no_valid_to_save))
                    return@launch
                }

                repository.insertAll(bpRecords)
                onResult(
                    true,
                    appContext.resources.getQuantityString(
                        R.plurals.import_records_saved_count, bpRecords.size, bpRecords.size
                    )
                )
            } catch (e: Exception) {
                onResult(
                    false,
                    appContext.getString(R.string.import_save_failed, e.message.orEmpty())
                )
            }
        }
    }
}
