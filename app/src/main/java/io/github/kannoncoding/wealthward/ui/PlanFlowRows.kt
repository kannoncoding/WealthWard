package io.github.kannoncoding.wealthward.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.kannoncoding.wealthward.domain.*
import io.github.kannoncoding.wealthward.notifications.LocalReminders
import java.math.BigDecimal
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun plannedMoney(minor: Long, currency: Currency) =
 ledgerAmount(BigDecimal.valueOf(minor, 2), currency, accountBalance = true)

@Composable
internal fun PlanFlowRow(title: String, detail: String = "", value: String = "", minHeight: Dp = 60.dp, onClick: (() -> Unit)? = null) {
 val modifier = Modifier.fillMaxWidth().actionSurface(radius = 12)
 Row(
  (if (onClick != null) modifier.clickable(role = Role.Button, onClick = onClick) else modifier)
   .heightIn(min = minHeight).padding(horizontal = 13.dp, vertical = 9.dp),
  verticalAlignment = Alignment.CenterVertically,
 ) {
  Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
   Text(title, style = MaterialTheme.typography.titleSmall)
   if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = LocalPalette.current.ink.copy(alpha = 0.76f))
  }
  if (value.isNotEmpty()) Text(value, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleSmall)
  if (onClick != null) Text("›", Modifier.padding(start = 8.dp))
 }
}

@Composable
internal fun ReminderPreferencesEditor(
 f: Fields,
 snapshot: F06Snapshot,
 onSubmit: (F06Command) -> Unit,
 onError: (String) -> Unit,
) {
 val context = LocalContext.current
 val reminders = remember(context) { LocalReminders(context) }
 val preferences = remember(context) { context.getSharedPreferences("reminder-permission", 0) }
 var requested by remember { mutableStateOf(preferences.getBoolean("requested", false)) }
 var allowed by remember { mutableStateOf(reminders.allowed()) }
 var testStatus by rememberSaveable { mutableStateOf("") }
 var section by rememberSaveable(f.draft.scope) { mutableStateOf("") }
 val owner = LocalLifecycleOwner.current
 DisposableEffect(owner, reminders) {
  val observer = LifecycleEventObserver { _, event ->
   if (event == Lifecycle.Event.ON_RESUME) {
    allowed = reminders.allowed()
    reminders.reconcile()
   }
  }
  owner.lifecycle.addObserver(observer)
  onDispose { owner.lifecycle.removeObserver(observer) }
 }
 val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
  allowed = reminders.allowed()
  reminders.reconcile()
 }
 val enabled = f.value("enabled", if (snapshot.reminders.enabled) "YES" else "NO") in setOf("true", "YES")
 val defaults = snapshot.reminders.leads.joinToString(",")
 val days = f.value("days", defaults).split(",").mapNotNull { it.trim().toIntOrNull() }
  .filter { it in 0..31 }.toSortedSet(reverseOrder())
 val hour = f.value("hour", snapshot.reminders.hour.toString()).toIntOrNull()?.takeIf { it in 0..23 }
  ?: snapshot.reminders.hour
 val dayLabels = linkedMapOf(7 to localized("Una semana antes"), 1 to localized("Un día antes"), 0 to localized("El mismo día"))
 val customDays = days.filterNot { it in dayLabels }
 val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(AppLanguage.current.locale)
 fun time(value: Int) = LocalTime.of(value, 0).format(timeFormat)
 fun lead(value: Int) = dayLabels[value] ?: localized("{0} días antes", value)
 fun setDays(values: Collection<Int>) = f.draft.set("days", values.distinct().sortedDescending().joinToString(","))
 PlanFlowRow(localized("Activar recordatorios"), localized(if (enabled) "Activados" else "Desactivados")) {
  if (!f.busy) f.draft.set("enabled", if (enabled) "NO" else "YES")
 }
 if (enabled) {
  PlanFlowRow(localized("Anticipación"), days.filter { it in dayLabels }.joinToString(" · ") { lead(it) }) { section = "leads" }
  PlanFlowRow(localized("Hora del aviso"), time(hour)) { section = "hour" }
  PlanFlowRow(localized("Anticipación personalizada"), customDays.joinToString(" · ") { lead(it) }) { section = "custom" }
  if (!allowed) {
   val canRequest = Build.VERSION.SDK_INT >= 33 &&
    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
    (!requested || (context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true)
   PlanFlowRow(
    localized(if (canRequest) "Permitir notificaciones" else "Abrir ajustes de notificaciones del sistema"),
    localized("Permiso pendiente"),
   ) {
    if (canRequest) {
     requested = true
     preferences.edit().putBoolean("requested", true).apply()
     launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
     context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
   }
  } else PlanFlowRow(localized("Enviar notificación de prueba")) {
   testStatus = if (reminders.test()) localized("Notificación de prueba enviada al sistema.")
    else localized("No se envió: permiso denegado o notificaciones desactivadas.")
   allowed = reminders.allowed()
  }
  if (testStatus.isNotEmpty()) Text(testStatus)
 }
 if (enabled || snapshot.reminders.enabled) Action(localized("Guardar preferencias"), enabled = !f.busy, accent = true) {
  if (enabled && days.isEmpty()) {
   onError(localized("Elegí al menos un plazo de aviso."))
  } else onSubmit(F06Command.SetReminders(f.draft.request(), ReminderPreference(enabled, days.firstOrNull() ?: -1, hour, days.drop(1))))
 }
 if (section != "") {
  val title = when (section) {
   "leads" -> localized("Anticipación")
   "hour" -> localized("Hora del aviso")
   else -> localized("Anticipación personalizada")
  }
  AlertDialog(
   onDismissRequest = { section = "" },
   title = { Text(title) },
   text = {
    val options = when (section) {
     "leads" -> dayLabels.keys.toList()
     "hour" -> (hour..23).toList() + (0 until hour).toList()
     else -> (2..31).filterNot { it in dayLabels }
    }
    Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
     options.forEach { value ->
      val selected = if (section == "hour") hour == value else value in days
      PlanFlowRow((if (selected) "✓ " else "") + if (section == "hour") time(value) else lead(value)) {
       if (section == "hour") {
        f.draft.set("hour", value.toString())
        section = ""
       } else setDays(if (selected) days - value else days + value)
      }
     }
    }
   },
   confirmButton = { TextButton(onClick = { section = "" }) { Text(localized("Listo")) } },
  )
 }
}
