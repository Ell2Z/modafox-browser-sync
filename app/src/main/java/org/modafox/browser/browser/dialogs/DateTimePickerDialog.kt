package org.modafox.browser.browser.dialogs

import org.modafox.browser.browser.webview.ModaFoxWebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import org.modafox.browser.R
import org.modafox.browser.ui.ModaFoxDatePickerDialog
import org.modafox.browser.ui.ModaFoxDateTimeLocalPickerDialog
import org.modafox.browser.ui.ModaFoxMonthPickerDialog
import org.modafox.browser.ui.ModaFoxTimePickerDialog
import org.modafox.browser.ui.ModaFoxWeekPickerDialog
import java.lang.ref.WeakReference
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoField
import java.time.temporal.IsoFields
import java.util.Locale

enum class DateTimePickerType(val inputType: String) {
    Date("date"),
    Time("time"),
    DateTimeLocal("datetime-local"),
    Month("month"),
    Week("week");

    companion object {
        fun fromInputType(inputType: String): DateTimePickerType? = values().firstOrNull { it.inputType == inputType }
    }
}

class DateTimePickerRequest(
    val id: String,
    val type: DateTimePickerType,
    val value: String,
    val webView: WeakReference<ModaFoxWebView> = WeakReference(null),
    val onApply: ((String) -> Unit)? = null,
    val onCancel: (() -> Unit)? = null
)

private fun parseIsoWeek(value: String): LocalDate {
    val match = Regex("""^(\d{4,})-W(\d{2})$""").matchEntire(value) ?: throw IllegalArgumentException()
    val year = match.groupValues[1].toInt()
    val week = match.groupValues[2].toLong()
    return LocalDate.of(year, 1, 4)
        .with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, week)
        .with(ChronoField.DAY_OF_WEEK, 1)
}

private fun parseInitial(type: DateTimePickerType, value: String): LocalDateTime {
    val now = LocalDateTime.now()
    return runCatching {
        when (type) {
            DateTimePickerType.Date -> LocalDate.parse(value).atStartOfDay()
            DateTimePickerType.Time -> LocalTime.parse(value).atDate(now.toLocalDate())
            DateTimePickerType.DateTimeLocal -> LocalDateTime.parse(value)
            DateTimePickerType.Month -> YearMonth.parse(value).atDay(1).atStartOfDay()
            DateTimePickerType.Week -> parseIsoWeek(value).atStartOfDay()
        }
    }.getOrDefault(now)
}

private fun formatMonth(month: YearMonth): String =
    String.format(Locale.ROOT, "%04d-%02d", month.year, month.monthValue)

private fun formatWeek(date: LocalDate): String =
    String.format(
        Locale.ROOT, "%04d-W%02d",
        date.get(IsoFields.WEEK_BASED_YEAR), date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
    )

private fun formatTime(hour: Int, minute: Int): String =
    String.format(Locale.ROOT, "%02d:%02d", hour, minute)

@Composable
internal fun DateTimePickerDialog(request: DateTimePickerRequest, hideStatusBar: Boolean, hideSystemNavigation: Boolean, onDismiss: () -> Unit) {
    val initial = remember(request) { parseInitial(request.type, request.value) }
    val cancelDismiss = {
        request.onCancel?.invoke()
        onDismiss()
    }

    fun applyValue(value: String) {
        request.onApply?.let {
            it(value)
            return
        }
        val webView = request.webView.get() ?: return
        val quotedId = org.json.JSONObject.quote(request.id)
        val quoted = org.json.JSONObject.quote(value)
        webView.evaluateJavascript("window.__modafoxApplyDateTime && window.__modafoxApplyDateTime($quotedId, $quoted)", null)
    }

    when (request.type) {
        DateTimePickerType.Date -> {
            val currentMillis = remember(request) {
                initial.toLocalDate().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }
            ModaFoxDatePickerDialog(
                currentMillis = currentMillis,
                hideStatusBar = hideStatusBar,
                hideSystemNavigation = hideSystemNavigation,
                title = stringResource(R.string.date_time_picker_select_date),
                onDismiss = cancelDismiss
            ) { year, month, day ->
                applyValue(LocalDate.of(year, month + 1, day).toString())
            }
        }
        DateTimePickerType.Time -> {
            ModaFoxTimePickerDialog(
                title = stringResource(R.string.date_time_picker_select_time),
                initialHour = initial.hour,
                initialMinute = initial.minute,
                hideStatusBar = hideStatusBar,
                hideSystemNavigation = hideSystemNavigation,
                onDismiss = cancelDismiss
            ) { hour, minute ->
                applyValue(formatTime(hour, minute))
            }
        }
        DateTimePickerType.DateTimeLocal -> {
            ModaFoxDateTimeLocalPickerDialog(
                initial = initial,
                hideStatusBar = hideStatusBar,
                hideSystemNavigation = hideSystemNavigation,
                onDismiss = cancelDismiss
            ) { picked ->
                applyValue("${picked.toLocalDate()}T${formatTime(picked.hour, picked.minute)}")
            }
        }
        DateTimePickerType.Month -> {
            ModaFoxMonthPickerDialog(
                initial = YearMonth.from(initial),
                hideStatusBar = hideStatusBar,
                hideSystemNavigation = hideSystemNavigation,
                onDismiss = cancelDismiss
            ) { picked ->
                applyValue(formatMonth(picked))
            }
        }
        DateTimePickerType.Week -> {
            ModaFoxWeekPickerDialog(
                initial = initial.toLocalDate(),
                hideStatusBar = hideStatusBar,
                hideSystemNavigation = hideSystemNavigation,
                onDismiss = cancelDismiss
            ) { monday ->
                applyValue(formatWeek(monday))
            }
        }
    }
}
