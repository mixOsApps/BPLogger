package com.bplogger.app.ui.medication

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.bplogger.app.R

/**
 * Display label for a medication frequency.
 *
 * The codes themselves stay in [com.bplogger.app.data.db.Medication] because they are stored in
 * the database; only their presentation is translated. An unrecognised code falls back to the
 * code itself, which is what the entity's own helper did.
 */
@Composable
internal fun frequencyLabel(code: String): String = when (code) {
    "daily" -> stringResource(R.string.medication_frequency_daily)
    "twice_daily" -> stringResource(R.string.medication_frequency_twice_daily)
    "weekly" -> stringResource(R.string.medication_frequency_weekly)
    "as_needed" -> stringResource(R.string.medication_frequency_as_needed)
    else -> code
}
