package com.example.wearabledevice

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// --- Constants ---
private const val SERVICE_UUID_STR = "0000abcd-0000-1000-8000-00805f9b34fb"
private const val CHAR_UUID_STR    = "0000dcba-0000-1000-8000-00805f9b34fb"
private val SERVICE_UUID = java.util.UUID.fromString(SERVICE_UUID_STR)
private val CHAR_UUID = java.util.UUID.fromString(CHAR_UUID_STR)
private val SERVICE_UUID_PARCEL = ParcelUuid.fromString(SERVICE_UUID_STR)


// --- UI State Data Class ---
data class BleUiState(
    val status: String = "대기 중",
    val isScanning: Boolean = false,
    val scanResults: List<ScanResult> = emptyList(),
)

@SuppressLint("MissingPermission")
class DeviceScanViewModel(application: Application) : AndroidViewModel(application) {

    private val applicationContext = application.applicationContext

    // --- Bluetooth & System Services ---
    private val bluetoothManager: BluetoothManager? = application.getSystemService(BluetoothManager::class.java)
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter
    private val scanner: BluetoothLeScanner? = bluetoothAdapter?.bluetoothLeScanner
    private var bluetoothGatt: BluetoothGatt? = null

    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val vibratorManager = application.getSystemService(VibratorManager::class.java)
        vibratorManager.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        application.getSystemService(Application.VIBRATOR_SERVICE) as Vibrator
    }

    // --- State Management ---
    private val _uiState = MutableStateFlow(BleUiState())
    val uiState: StateFlow<BleUiState> = _uiState.asStateFlow()

    private val scanResultsMap = mutableMapOf<String, ScanResult>()

    // --- Permission Check ---
    private fun hasPermission(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(applicationContext, permission) == PackageManager.PERMISSION_GRANTED
    }

    private val hasRequiredPermissions: Boolean
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(Manifest.permission.BLUETOOTH_SCAN) && hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    // --- Callbacks ---
    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            if (result.scanRecord?.serviceUuids?.contains(SERVICE_UUID_PARCEL) != true) return
            scanResultsMap[result.device.address] = result
            _uiState.update { it.copy(scanResults = scanResultsMap.values.toList()) }
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            val deviceName = gatt.device.name ?: gatt.device.address
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                _uiState.update { it.copy(status = "$deviceName : 연결됨") }
                viewModelScope.launch { gatt.discoverServices() }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                _uiState.update { it.copy(status = "$deviceName : 연결 끊김") }
                closeGatt()
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            val service = gatt.getService(SERVICE_UUID)
            val characteristic = service?.getCharacteristic(CHAR_UUID)
            if (characteristic != null) {
                gatt.setCharacteristicNotification(characteristic, true)
                val descriptor = characteristic.getDescriptor(java.util.UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"))
                descriptor?.let {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeDescriptor(it, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    } else {
                        @Suppress("DEPRECATION")
                        it.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        @Suppress("DEPRECATION")
                        gatt.writeDescriptor(it)
                    }
                }
            } else {
                _uiState.update { it.copy(status = "필요한 서비스를 찾지 못했습니다.") }
            }
        }

        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            if (characteristic.uuid == CHAR_UUID && value.firstOrNull()?.toInt() == 1) {
                _uiState.update { it.copy(status = "소리 감지됨!") }
                vibrateOnce()
            }
        }
    }

    // --- Public Functions ---
    fun startScan() {
        if (!hasRequiredPermissions) {
            _uiState.update { it.copy(status = "블루투스 권한이 필요합니다.") }
            return
        }
        if (bluetoothAdapter?.isEnabled == false) {
            _uiState.update { it.copy(status = "블루투스를 켜주세요.") }
            return
        }

        scanResultsMap.clear()
        _uiState.update { it.copy(scanResults = emptyList(), status = "스캔 중...", isScanning = true) }

        val filters = listOf(ScanFilter.Builder().setServiceUuid(SERVICE_UUID_PARCEL).build())
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()

        try {
            scanner?.startScan(filters, settings, scanCallback)
        } catch (_: SecurityException) {
            _uiState.update { it.copy(status = "스캔 실패: 권한 문제.", isScanning = false) }
        }
    }

    fun stopScan() {
        if (!hasRequiredPermissions || !_uiState.value.isScanning) return

        try {
            scanner?.stopScan(scanCallback)
        } catch (_: SecurityException) {
            _uiState.update { it.copy(status = "스캔 중지 실패: 권한 문제.") }
        }
        _uiState.update { it.copy(isScanning = false, status = "스캔 중지됨") }
    }

    fun connectToDevice(result: ScanResult) {
        if (!hasRequiredPermissions) return
        if (_uiState.value.isScanning) stopScan()

        _uiState.update { it.copy(status = "연결 중: ${result.device.name ?: result.device.address}") }
        bluetoothGatt = result.device.connectGatt(applicationContext, false, gattCallback)
    }

    fun disconnect() {
        closeGatt()
    }

    private fun vibrateOnce() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(300)
        }
    }

    private fun closeGatt() {
        bluetoothGatt?.close()
        bluetoothGatt = null
    }

    override fun onCleared() {
        super.onCleared()
        closeGatt()
    }
}
