package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.RuleTriggerType
import com.example.data.VolumeAutomationRule
import com.example.ui.SoundCraftUiState
import com.example.ui.components.AppCatalogCache
import com.example.ui.components.AppPickerSheet
import com.example.ui.components.InstalledAppMeta
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

private val DAY_ENTRIES = listOf(
    Calendar.MONDAY to "M",
    Calendar.TUESDAY to "T",
    Calendar.WEDNESDAY to "W",
    Calendar.THURSDAY to "T",
    Calendar.FRIDAY to "F",
    Calendar.SATURDAY to "S",
    Calendar.SUNDAY to "S"
)

@Composable
fun SchedulesScreen(
    state: SoundCraftUiState,
    onSaveRule: (VolumeAutomationRule) -> Unit,
    onToggleRule: (VolumeAutomationRule, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit,
    onRunRuleNow: (VolumeAutomationRule) -> Unit,
    onCheckLocationRules: (Boolean) -> Unit,
    onRequestCurrentCoordinates: () -> Pair<Double, Double>?,
    onRefreshPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreateSheet by remember { mutableStateOf(false) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onRefreshPermissions()
        if (granted) {
            onCheckLocationRules(true)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "schedules_header") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Volume Automation Rules",
                                style = MaterialTheme.typography.headlineSmall
                            )
                            Text(
                                text = "Apply master and per-app volumes automatically by time of day or nearby location.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = { showCreateSheet = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("create_rule_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("New Rule")
                        }

                        FilledTonalButton(
                            onClick = {
                                if (state.locationGranted) {
                                    onCheckLocationRules(true)
                                } else {
                                    locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                                }
                            },
                            modifier = Modifier.testTag("check_location_rules_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MyLocation,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.locationGranted) "Check Area" else "Enable GPS")
                        }
                    }
                }
            }
        }

        if (state.rules.isEmpty()) {
            item(key = "empty_rules") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "No Automation Rules Yet",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Create a Night Quiet schedule at 22:30 or an Office rule that lowers games and sets Master Media to 35%.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(state.rules, key = { it.id }) { rule ->
                RuleCard(
                    rule = rule,
                    distanceMeters = state.locationMatch.distancesByRuleId[rule.id],
                    onToggle = { enabled -> onToggleRule(rule, enabled) },
                    onRunNow = { onRunRuleNow(rule) },
                    onDelete = { onDeleteRule(rule.id) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    if (showCreateSheet) {
        CreateRuleSheet(
            installedApps = state.installedApps,
            locationGranted = state.locationGranted,
            onRequestLocationPermission = {
                locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            },
            onRequestCurrentCoordinates = onRequestCurrentCoordinates,
            onSave = { rule ->
                onSaveRule(rule)
                showCreateSheet = false
            },
            onDismiss = { showCreateSheet = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleCard(
    rule: VolumeAutomationRule,
    distanceMeters: Float?,
    onToggle: (Boolean) -> Unit,
    onRunNow: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("rule_card_${rule.id}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (rule.triggerType == RuleTriggerType.TIME) {
                        Icons.Rounded.Schedule
                    } else {
                        Icons.Rounded.LocationOn
                    },
                    contentDescription = null,
                    tint = if (rule.triggerType == RuleTriggerType.TIME) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    }
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = rule.name,
                        style = MaterialTheme.typography.titleLarge
                    )
                    val subtitle = if (rule.triggerType == RuleTriggerType.TIME) {
                        val timeFormatted = String.format(Locale.US, "%02d:%02d", rule.hour, rule.minute)
                        val daysText = DAY_ENTRIES
                            .filter { rule.daysOfWeek.contains(it.first) }
                            .joinToString(" ") { it.second }
                            .ifBlank { "No days" }
                        "$timeFormatted • $daysText"
                    } else {
                        val distInfo = distanceMeters?.let { " • ${it.roundToInt()}m away" }.orEmpty()
                        "${rule.locationLabel} (${rule.radiusMeters}m radius)$distInfo"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("rule_switch_${rule.id}")
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                rule.masterVolumePercent?.let { pct ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "Master $pct%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
                rule.appVolumes.forEach { (pkg, vol) ->
                    val label = AppCatalogCache.getAppLabel(context, pkg)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest
                    ) {
                        Text(
                            text = "$label ${(vol * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth()
            ) {
                TextButton(
                    onClick = onRunNow,
                    modifier = Modifier.testTag("run_rule_button_${rule.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Apply Now")
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("delete_rule_button_${rule.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete ${rule.name}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CreateRuleSheet(
    installedApps: List<InstalledAppMeta>,
    locationGranted: Boolean,
    onRequestLocationPermission: () -> Unit,
    onRequestCurrentCoordinates: () -> Pair<Double, Double>?,
    onSave: (VolumeAutomationRule) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("Focus Mode") }
    var triggerType by remember { mutableStateOf(RuleTriggerType.TIME) }
    var hour by remember { mutableIntStateOf(22) }
    var minute by remember { mutableIntStateOf(0) }
    var selectedDays by remember {
        mutableStateOf(
            setOf(
                Calendar.MONDAY,
                Calendar.TUESDAY,
                Calendar.WEDNESDAY,
                Calendar.THURSDAY,
                Calendar.FRIDAY
            )
        )
    }

    var locationLabel by remember { mutableStateOf("Office") }
    var latText by remember { mutableStateOf("37.4220") }
    var lonText by remember { mutableStateOf("-122.0841") }
    var radiusMeters by remember { mutableFloatStateOf(200f) }

    var includeMaster by remember { mutableStateOf(true) }
    var masterPercent by remember { mutableFloatStateOf(50f) }

    val appVolumes = remember { mutableStateMapOf<String, Float>() }
    var showAppPicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "New Volume Rule",
                style = MaterialTheme.typography.headlineSmall
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Rule Name") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rule_name_input")
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = triggerType == RuleTriggerType.TIME,
                    onClick = { triggerType = RuleTriggerType.TIME },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = { Icon(Icons.Rounded.Schedule, contentDescription = null) },
                    modifier = Modifier.testTag("trigger_time_tab")
                ) {
                    Text("Time")
                }
                SegmentedButton(
                    selected = triggerType == RuleTriggerType.LOCATION,
                    onClick = { triggerType = RuleTriggerType.LOCATION },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = { Icon(Icons.Rounded.LocationOn, contentDescription = null) },
                    modifier = Modifier.testTag("trigger_location_tab")
                ) {
                    Text("Location")
                }
            }

            if (triggerType == RuleTriggerType.TIME) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = String.format(Locale.US, "Trigger Time: %02d:%02d", hour, minute),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { hour = (hour + 1) % 24 }) {
                                    Text("+1h")
                                }
                                OutlinedButton(onClick = { minute = (minute + 15) % 60 }) {
                                    Text("+15m")
                                }
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            DAY_ENTRIES.forEach { (dayConst, shortLabel) ->
                                val selected = selectedDays.contains(dayConst)
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        selectedDays = if (selected) {
                                            selectedDays - dayConst
                                        } else {
                                            selectedDays + dayConst
                                        }
                                    },
                                    label = { Text(shortLabel) }
                                )
                            }
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = locationLabel,
                            onValueChange = { locationLabel = it },
                            label = { Text("Place Label") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = latText,
                                onValueChange = { latText = it },
                                label = { Text("Latitude") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = lonText,
                                onValueChange = { lonText = it },
                                label = { Text("Longitude") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                if (!locationGranted) {
                                    onRequestLocationPermission()
                                } else {
                                    onRequestCurrentCoordinates()?.let { (lat, lon) ->
                                        latText = String.format(Locale.US, "%.5f", lat)
                                        lonText = String.format(Locale.US, "%.5f", lon)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (locationGranted) "Use Current Location" else "Grant Location Permission")
                        }
                        Text(
                            text = "Trigger Radius: ${radiusMeters.roundToInt()}m",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Slider(
                            value = radiusMeters,
                            onValueChange = { radiusMeters = it },
                            valueRange = 50f..1000f
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Set Master Media Volume",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(checked = includeMaster, onCheckedChange = { includeMaster = it })
                    }
                    if (includeMaster) {
                        Text(
                            text = "${masterPercent.roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Slider(
                            value = masterPercent,
                            onValueChange = { masterPercent = it },
                            valueRange = 0f..100f
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Per-App Volume Overrides (${appVolumes.size})",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { showAppPicker = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add App")
                }
            }

            appVolumes.forEach { (pkg, vol) ->
                val appMeta = installedApps.firstOrNull { it.packageName == pkg }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = appMeta?.label ?: pkg,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${(vol * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium
                            )
                            IconButton(onClick = { appVolumes.remove(pkg) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove app override")
                            }
                        }
                        Slider(
                            value = vol,
                            onValueChange = { appVolumes[pkg] = it },
                            valueRange = 0f..1f
                        )
                    }
                }
            }

            Button(
                onClick = {
                    val lat = latText.toDoubleOrNull() ?: 37.4220
                    val lon = lonText.toDoubleOrNull() ?: -122.0841
                    onSave(
                        VolumeAutomationRule(
                            id = "",
                            name = name.ifBlank { "Volume Rule" },
                            enabled = true,
                            triggerType = triggerType,
                            hour = hour,
                            minute = minute,
                            daysOfWeek = selectedDays,
                            latitude = lat,
                            longitude = lon,
                            radiusMeters = radiusMeters.roundToInt(),
                            locationLabel = locationLabel.ifBlank { "Place" },
                            masterVolumePercent = if (includeMaster) masterPercent.roundToInt() else null,
                            appVolumes = appVolumes.toMap()
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_rule_button")
            ) {
                Text("Save Automation Rule")
            }
        }
    }

    if (showAppPicker) {
        AppPickerSheet(
            title = "Add App Override",
            installedApps = installedApps,
            excludedPackages = appVolumes.keys,
            onSelectApp = { meta ->
                appVolumes[meta.packageName] = 0.5f
                showAppPicker = false
            },
            onDismiss = { showAppPicker = false }
        )
    }
}
