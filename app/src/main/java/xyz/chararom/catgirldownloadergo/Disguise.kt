// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.chararom.catgirldownloadergo

import android.app.ActivityManager
import android.content.ComponentName
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter

class DisguiseStore(private val activity: MainActivity) {
    private val prefs = activity.getSharedPreferences("disguise", 0)
    fun kind() = runCatching { Disguise.valueOf(prefs.getString("kind", "NONE")!!) }.getOrDefault(Disguise.NONE)
    fun secret() = prefs.getString("secret", "")!!
    fun save(kind: Disguise, secret: String) {
        require(DisguisePolicy.validSecret(kind, secret))
        val oldKind = kind()
        val oldSecret = secret()
        check(prefs.edit().putString("kind", kind.name).putString("secret", secret).commit())
        try {
            // Enable the replacement first so there is never a zero-launcher interval.
            setAlias(kind, true)
            Disguise.entries.filter { it != kind }.forEach { setAlias(it, false) }
        } catch (e: Exception) {
            prefs.edit().putString("kind", oldKind.name).putString("secret", oldSecret).commit()
            runCatching { setAlias(oldKind, true); Disguise.entries.filter { it != oldKind }.forEach { setAlias(it, false) } }
            throw e
        }
        activity.updateDisguiseTask()
    }
    private fun setAlias(kind: Disguise, enabled: Boolean) {
        activity.packageManager.setComponentEnabledSetting(
            ComponentName(activity, activity.packageName + "." + kind.alias),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
    }
}

@Suppress("DEPRECATION")
fun MainActivity.updateDisguiseTask() {
    val kind = DisguiseStore(this).kind()
    val id = if (kind == Disguise.NONE) resources.getIdentifier(kind.icon, "mipmap", packageName)
             else resources.getIdentifier(kind.icon, "drawable", packageName)
    val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    getDrawable(id)?.apply { setBounds(0, 0, 96, 96); draw(Canvas(bitmap)) }
    setTaskDescription(ActivityManager.TaskDescription(if (kind == Disguise.NONE) "Catgirl Downloader Go" else kind.label, bitmap))
}

@Composable
fun DisguiseSettings(activity: MainActivity) {
    val store = remember { DisguiseStore(activity) }
    var current by remember { mutableStateOf(store.kind()) }
    var editing by remember { mutableStateOf(false) }
    var choice by remember { mutableStateOf(current) }
    var secret by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    Text("App disguise", style = MaterialTheme.typography.titleMedium)
    Text("Launcher appearance: " + if (current == Disguise.NONE) "Normal" else current.label)
    TextButton(onClick = { choice = current; secret = store.secret(); confirmation = ""; error = ""; editing = true }) { Text("Configure disguise") }
    if (editing) AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text("Choose a disguise") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Disguise.entries.forEach { kind ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = choice == kind, onClick = { choice = kind; secret = ""; confirmation = ""; error = "" })
                        Text(kind.label)
                    }
                }
                if (choice != Disguise.NONE) {
                    val instruction = when (choice) {
                        Disguise.CALCULATOR -> "Enter a 4 to 12 digit code. Type this code in the calculator and press = to open the app."
                        Disguise.CALENDAR -> "Enter a full date as YYYY-MM-DD. Navigate to that month and long-press that date to open the app."
                        else -> "Choose 2 to 10 seconds. Hold the clock time for that many seconds to open the app."
                    }
                    Text(instruction)
                    OutlinedTextField(value = secret, onValueChange = { secret = it.take(32) }, label = { Text("Your secret (visible)") },
                        keyboardOptions = KeyboardOptions(keyboardType = if (choice == Disguise.CALENDAR) KeyboardType.Text else KeyboardType.Number))
                    Text("Secret to remember: $secret")
                    OutlinedTextField(value = confirmation, onValueChange = { confirmation = it.take(32) }, label = { Text("Type it again to confirm") })
                }
                Text("Some launchers take a moment to update and may remove existing shortcuts. This hides the launcher entry only, not the app in Android Settings. App lock still applies after the secret gesture.")
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (!DisguisePolicy.validSecret(choice, secret) || (choice != Disguise.NONE && confirmation != secret)) {
                    error = "Enter a valid secret and repeat it exactly."
                } else runCatching { store.save(choice, secret) }.onSuccess { current = choice; editing = false }
                    .onFailure { error = "Could not change disguise. Your previous launcher was restored." }
            }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } }
    )
}

@Composable
fun DecoyScreen(kind: Disguise, secret: String, unlock: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(kind.label, style = MaterialTheme.typography.headlineLarge)
            when (kind) {
                Disguise.CALCULATOR -> CalculatorDecoy(secret, unlock)
                Disguise.CALENDAR -> CalendarDecoy(secret, unlock)
                Disguise.CLOCK -> ClockDecoy(secret, unlock)
                else -> Unit
            }
        }
    }
}

@Composable
private fun CalculatorDecoy(secret: String, unlock: () -> Unit) {
    var input by remember { mutableStateOf("") }
    Text(input.ifEmpty { "0" }, style = MaterialTheme.typography.displaySmall, maxLines = 3, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp))
    listOf(listOf("C", "⌫", "/", "*"), listOf("7", "8", "9", "-"), listOf("4", "5", "6", "+"), listOf("1", "2", "3", "="), listOf("0", ".", "00")).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { key ->
                FilledTonalButton(modifier = Modifier.weight(1f).height(64.dp), onClick = {
                    when (key) {
                        "C" -> input = ""
                        "⌫" -> input = input.dropLast(1)
                        "=" -> if (DisguisePolicy.unlock(Disguise.CALCULATOR, secret, input)) { input = ""; unlock() }
                               else input = DisguisePolicy.calculate(input)
                        else -> input = (if (input == "Error") "" else input).plus(key).take(64)
                    }
                }) { Text(key) }
            }
        }
    }
}

@Composable
private fun CalendarDecoy(secret: String, unlock: () -> Unit) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { if (month.year > 1) month = month.minusMonths(1) }) { Text("‹") }
        Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), modifier = Modifier.weight(1f))
        TextButton(onClick = { if (month.year < 9999) month = month.plusMonths(1) }) { Text("›") }
    }
    // Month/year entry makes even a distant secret date reachable without endless swiping.
    var jump by remember { mutableStateOf("") }
    OutlinedTextField(jump, { jump = it.take(7) }, label = { Text("Go to month (YYYY-MM)") }, singleLine = true)
    TextButton(onClick = { runCatching { YearMonth.parse(jump) }.getOrNull()?.takeIf { it.year in 1..9999 }?.let { month = it } }) { Text("Go") }
    Row { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Text(it, Modifier.weight(1f)) } }
    val offset = month.atDay(1).dayOfWeek.value - 1
    for (week in 0..5) Row {
        for (day in 0..6) {
            val number = week * 7 + day - offset + 1
            val date = if (number in 1..month.lengthOfMonth()) month.atDay(number) else null
            Text(date?.dayOfMonth?.toString() ?: "", modifier = Modifier.weight(1f).height(44.dp).pointerInput(date, secret) {
                detectTapGestures(onLongPress = {
                    if (DisguisePolicy.unlock(Disguise.CALENDAR, secret, date?.toString() ?: "")) unlock()
                })
            }, color = if (date == LocalDate.now()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun ClockDecoy(secret: String, unlock: () -> Unit) {
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalTime.now(); delay(250) } }
    Spacer(Modifier.height(80.dp))
    Text(now.format(DateTimeFormatter.ofPattern("HH:mm:ss")), style = MaterialTheme.typography.displayLarge,
        modifier = Modifier.pointerInput(secret) {
            // Release, cancellation or movement out of bounds cancels the hold.
            awaitEachGesture {
                awaitFirstDown()
                val released = withTimeoutOrNull(secret.toLongOrNull()?.coerceIn(2, 10)?.times(1000) ?: 3000) {
                    waitForUpOrCancellation()
                    true
                }
                if (released == null && DisguisePolicy.validSecret(Disguise.CLOCK, secret)) unlock()
            }
        })
    Text(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy")))
}
