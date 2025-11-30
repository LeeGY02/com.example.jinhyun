package com.example.wearabledevice

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.le.ScanResult
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.Button
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

@SuppressLint("MissingPermission")
class MainActivity : ComponentActivity() {

    private val viewModel: DeviceScanViewModel by viewModels()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            // You can handle permission results here if needed
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestBlePermissions()

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val uiState by viewModel.uiState.collectAsState()

                    AppScreen(
                        uiState = uiState,
                        onScanClick = {
                            if (uiState.isScanning) viewModel.stopScan() else viewModel.startScan()
                        },
                        onDeviceClick = { result ->
                            viewModel.connectToDevice(result)
                        },
                        onDisconnectClick = {
                            viewModel.disconnect()
                        }
                    )
                }
            }
        }
    }

    private fun requestBlePermissions() {
        val permissionsToRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }

        if (permissionsToRequest.isNotEmpty()) {
            permissionLauncher.launch(permissionsToRequest.toTypedArray())
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun AppScreen(
    uiState: BleUiState,
    onScanClick: () -> Unit,
    onDeviceClick: (ScanResult) -> Unit,
    onDisconnectClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = uiState.status, modifier = Modifier.padding(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            Button(onClick = onScanClick) {
                Text(text = if (uiState.isScanning) "스캔 중지" else "다시 스캔")
            }
            Button(onClick = onDisconnectClick) {
                Text(text = "연결 끊기")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(uiState.scanResults) { result ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onDeviceClick(result) }
                        .padding(16.dp)
                ) {
                    Text(text = result.device.name ?: "이름 없는 기기")
                    Text(text = result.device.address)
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
