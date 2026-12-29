package com.situ.aichat.ui.liuli.character.edit

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.situ.aichat.R
import com.situ.aichat.ui.character.PastOrPresentDates
import com.situ.aichat.ui.designsystem.AppTheme
import java.util.Calendar

/**
 * 生日对话框：M3 标准 [DatePickerDialog] 壳（与暖陶同壳）。
 * v0.1.6 修：原玻璃小卡 LiuliDialog 包 DatePicker，年份选择网格与日期网格重叠（真机截图），
 * 换回标准壳给 DatePicker 正确尺寸约束；日期规则仍走共用件 [PastOrPresentDates]。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiuliBirthdayDialog(initialMillis: Long, onConfirm: (Long?) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        yearRange = 1900..Calendar.getInstance().get(Calendar.YEAR),
        selectableDates = PastOrPresentDates,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        colors = DatePickerDefaults.colors(containerColor = AppTheme.colors.surface.raised),
        confirmButton = {
            TextButton(onClick = { onConfirm(state.selectedDateMillis) }) {
                Text(stringResource(R.string.action_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    ) {
        DatePicker(state = state, showModeToggle = false)
    }
}
