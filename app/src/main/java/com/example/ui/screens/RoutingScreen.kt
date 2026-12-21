package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.audio.OutputAudioDevice
import com.example.data.SavedOutputRoute
import com.example.shizuku.ShizukuStatus
import com.example.ui.AppMixerItemUi
import com.example.ui.SoundCraftUiState
import com.example.ui.components.AppIconBadge
import com.example.ui.components.AppPickerSheet
import com.example.ui.components.DeviceRoutingSheet
import com.example.ui.components.outputDeviceIconForType

@Composable
fun RoutingScreen(
    state: SoundCraftUiState,
    onAddApp: (String) -> Unit,
    onSetAppOutputDevice: (String, OutputAudioDevice?) -> Unit,
    onSetDefaultCallBluetoothDevice: (OutputAudioDevice?) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAppPicker by remember { mutableStateOf(false) }
    var targetRoutingItem by remember { mutableStateOf<AppMixerItemUi?>(null) }

    val routedApps = remember(state.mixerItems) {
        state.mixerItems.filter { it.routedDeviceName.isNotBlank() }
    }
    val unroutedApps = remember(state.mixerItems) {
        state.mixerItems.filter { it.routedDeviceName.isBlank() }
    }
    val bluetoothDevices = remember(state.outputDevices) {
        state.outputDevices.filter { it.category == OutputAudioDevice.CATEGORY_BLUETOOTH }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "routing_header") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.SpeakerGroup,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Per-App Output Routing",
                            style = MaterialTheme.typography.headlineSmall
                        )
                    }
                    Text(
                        text = if (state.shizukuStatus == ShizukuStatus.CONNECTED) {
                            "Force specific apps like Spotify or YouTube to play through a dedicated audio output via Shizuku AudioManager & MediaRouter2."
                        } else {
                            "Connect Shizuku on the Mixer tab to enforce live per-app hardware output routing."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item(key = "default_call_bluetooth_card") {
            DefaultCallBluetoothCard(
                bluetoothDevices = bluetoothDevices,
                selectedRoute = state.settings.defaultCallBluetoothDevice,
                shizukuConnected = state.shizukuStatus == ShizukuStatus.CONNECTED,
                onSelectDevice = onSetDefaultCallBluetoothDevice
            )
        }

        item(key = "connected_devices_strip") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Available Audio Outputs (${state.outputDevices.size})",
                    style = MaterialTheme.typography.titleMedium
                )
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(state.outputDevices, key = { "${it.id}_${it.type}_${it.productName}" }) { dev ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Icon(
                                    imageVector = outputDeviceIconForType(dev.type),
                                    contentDescription = dev.productName,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = dev.productName,
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = when (dev.category) {
                                            OutputAudioDevice.CATEGORY_BLUETOOTH -> "Bluetooth"
                                            OutputAudioDevice.CATEGORY_WIRED_USB -> "Wired / USB"
                                            else -> "Built-in Speaker"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "routed_section_header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Pinned Output Routes (${routedApps.size})",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = { showAppPicker = true },
                    modifier = Modifier.testTag("route_add_app_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Route App")
                }
            }
        }

        if (routedApps.isEmpty()) {
            item(key = "no_routed_apps") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No apps pinned to a specific device yet",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Select an app below or tap Route App to pin Spotify to Phone Speaker while keeping YouTube on Headphones.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(routedApps, key = { "routed_${it.packageName}" }) { item ->
                RoutedAppCard(
                    item = item,
                    onChangeRoute = { targetRoutingItem = item },
                    onClearRoute = { onSetAppOutputDevice(item.packageName, null) }
                )
            }
        }

        if (unroutedApps.isNotEmpty()) {
            item(key = "unrouted_header") {
                Text(
                    text = "Quick Route Active & Saved Apps",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(unroutedApps, key = { "unrouted_${it.packageName}" }) { item ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        AppIconBadge(
                            packageName = item.packageName,
                            contentDescription = item.appName,
                            size = 40.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.appName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Following system output",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = { targetRoutingItem = item },
                            modifier = Modifier.testTag("choose_route_${item.packageName}")
                        ) {
                            Text("Choose Device")
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(24.dp)) }
    }

    if (showAppPicker) {
        AppPickerSheet(
            title = "Select App to Route",
            installedApps = state.installedApps,
            onSelectApp = { meta ->
                onAddApp(meta.packageName)
                showAppPicker = false
                targetRoutingItem = AppMixerItemUi(
                    packageName = meta.packageName,
                    appName = meta.label,
                    isPlaying = false,
                    isActiveSession = false,
                    currentVolume = 1f,
                    supportsVolumeControl = true,
                    multiSoundEnabled = false,
                    routedDeviceId = -1,
                    routedDeviceName = "",
                    savedConfig = null
                )
            },
            onDismiss = { showAppPicker = false }
        )
    }

    targetRoutingItem?.let { item ->
        DeviceRoutingSheet(
            appName = item.appName,
            currentDeviceId = item.routedDeviceId,
            devices = state.outputDevices,
            onSelectDevice = { dev ->
                onSetAppOutputDevice(item.packageName, dev)
                targetRoutingItem = null
            },
            onDismiss = { targetRoutingItem = null }
        )
    }
}

@Composable
private fun RoutedAppCard(
    item: AppMixerItemUi,
    onChangeRoute: () -> Unit,
    onClearRoute: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(14.dp)
        ) {
            AppIconBadge(
                packageName = item.packageName,
                contentDescription = item.appName,
                size = 44.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.appName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Pinned to ${item.routedDeviceName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
            FilledTonalButton(
                onClick = onChangeRoute,
                modifier = Modifier.testTag("change_route_${item.packageName}")
            ) {
                Text("Change")
            }
            IconButton(
                onClick = onClearRoute,
                modifier = Modifier.testTag("clear_route_${item.packageName}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Clear,
                    contentDescription = "Clear route for ${item.appName}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DefaultCallBluetoothCard(
    bluetoothDevices: List<OutputAudioDevice>,
    selectedRoute: SavedOutputRoute?,
    shizukuConnected: Boolean,
    onSelectDevice: (OutputAudioDevice?) -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("default_call_bt_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Call,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Default Call Bluetooth Device",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (selectedRoute != null) {
                            "Prefer ${selectedRoute.deviceName} for phone & voice calls"
                        } else {
                            "Following Pixel system call routing"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "call_route_system_default") {
                    val isDefaultSelected = selectedRoute == null
                    FilterChip(
                        selected = isDefaultSelected,
                        onClick = { onSelectDevice(null) },
                        label = { Text("System Default") },
                        leadingIcon = if (isDefaultSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.testTag("call_bt_system_default")
                    )
                }

                items(bluetoothDevices, key = { "call_bt_${it.id}_${it.address}_${it.productName}" }) { dev ->
                    val matchesSelected = selectedRoute != null && (
                        (selectedRoute.deviceAddress.isNotBlank() && selectedRoute.deviceAddress.equals(dev.address, ignoreCase = true)) ||
                            (selectedRoute.deviceName.isNotBlank() && selectedRoute.deviceName.equals(dev.productName, ignoreCase = true)) ||
                            selectedRoute.deviceId == dev.id
                        )
                    FilterChip(
                        selected = matchesSelected,
                        onClick = { onSelectDevice(dev) },
                        label = {
                            Text(
                                text = dev.productName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (matchesSelected) Icons.Rounded.CheckCircle else Icons.Rounded.BluetoothAudio,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.testTag("call_bt_${dev.id}")
                    )
                }
            }

            if (bluetoothDevices.isEmpty()) {
                Text(
                    text = if (selectedRoute != null) {
                        "Saved target: ${selectedRoute.deviceName} (will apply when reconnected)."
                    } else {
                        "Connect a Bluetooth headset or earbuds to set a default call device."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = if (shizukuConnected) {
                    "Applied via setCommunicationDevice when calls begin. Android Telecom or Pixel Bluetooth Phone Calls settings may still take priority on some calls."
                } else {
                    "Connect Shizuku on the Mixer tab to apply automatic call routing when calls start."
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

