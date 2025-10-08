package com.example.vitaapp;

import android.Manifest;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import java.util.Timer;
import java.util.TimerTask;
import java.util.HashSet;
import java.util.Set;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.location.Location;
import android.telephony.SmsManager;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;
import android.widget.ImageView;
import android.content.SharedPreferences;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "VITAAPP";
    private static final int REQ_PERMS = 123;
    private static final int COUNTDOWN_DURATION = 8000; // 8 seconds
    // Cooldown to avoid provider/OS spam filtering
    private static final long EMERGENCY_SMS_COOLDOWN_MS = 15000L;
    private long lastEmergencySmsAtMs = 0L;
    
    // UI Components
    private TextView tvLog;
    private Button btnConnect;
    private TextView tvConnectionStatus;
    private TextView tvDeviceInfo;
    private ImageView ivConnectionStatus;
    private TextView tvLogout;
    private SharedPreferences sharedPreferences;
    
    // BLE Components
    private BluetoothAdapter bluetoothAdapter;
    private BluetoothLeScanner bleScanner;
    private boolean scanning = false;
    private boolean manualScanMode = false;
    private BluetoothGatt bluetoothGatt;
    
    // Emergency Dialog
    private AlertDialog emergencyDialog;
    private CountDownTimer countDownTimer;
    private boolean isEmergencyActive = false;
    private String currentEmergencyType = "unknown";
    private String currentAcceleration = "Unknown";
    private String currentTimestamp = "Unknown";
    private String currentDeviceId = "VITA-001"; // Default device ID
    
    // Connection Dialog
    private AlertDialog connectionDialog;
    private AlertDialog deviceListDialog;
    private TextView tvDialogConnectionStatus;
    private ProgressBar progressConnection;
    private Timer scanTimeoutTimer;
    private static final int SCAN_TIMEOUT_MS = 10000; // 10 seconds
    private Set<BluetoothDevice> discoveredDevices = new HashSet<>();
    private java.util.Map<String, Integer> deviceRssiMap = new java.util.HashMap<>();
    private LocationHelper locationHelper;
    private static final boolean ENABLE_LOCATION_IN_SMS = true; // Set to true to enable location in SMS
    
    // SMS Broadcast Receiver
    private BroadcastReceiver smsReceiver;
    
    // SMS Request Broadcast Receiver for acceleration data requests
    private BroadcastReceiver smsRequestReceiver;

    // UUIDs - Support both devices
    private static final UUID SERVICE_UUID_DEVICE1 = UUID.fromString("12345678-1234-5678-1234-56789abcdef0");
    private static final UUID SERVICE_UUID_DEVICE2 = UUID.fromString("12345678-1234-5678-1234-56789abcdef2");
    private static final UUID CHAR_UUID_DEVICE1    = UUID.fromString("12345678-1234-5678-1234-56789abcdef1");
    private static final UUID CHAR_UUID_DEVICE2    = UUID.fromString("12345678-1234-5678-1234-56789abcdef3");
    private static final UUID DESCRIPTOR_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    
    // Current device UUIDs (will be set based on connected device)
    private UUID currentServiceUuid;
    private UUID currentCharUuid;
    
    // Method to set UUIDs based on device name
    private void setDeviceUuids(String deviceName) {
        if (deviceName != null && deviceName.contains("VitaBracelet-01")) {
            currentServiceUuid = SERVICE_UUID_DEVICE1;
            currentCharUuid = CHAR_UUID_DEVICE1;
            currentDeviceId = "VITA-001";
            Log.d(TAG, "Set UUIDs for Device 1: " + currentServiceUuid);
        } else if (deviceName != null && deviceName.contains("VitaBracelet-02")) {
            currentServiceUuid = SERVICE_UUID_DEVICE2;
            currentCharUuid = CHAR_UUID_DEVICE2;
            currentDeviceId = "VITA-002";
            Log.d(TAG, "Set UUIDs for Device 2: " + currentServiceUuid);
        } else {
            // Default to device 1
            currentServiceUuid = SERVICE_UUID_DEVICE1;
            currentCharUuid = CHAR_UUID_DEVICE1;
            currentDeviceId = "VITA-001";
            Log.d(TAG, "Set default UUIDs (Device 1): " + currentServiceUuid);
        }
    }



    // Emergency phone number - CHANGE THIS TO YOUR TEST NUMBER
    private static final String EMERGENCY_NUMBER = "085777168753";
    

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
    
        sharedPreferences = getSharedPreferences("VITA_APP", MODE_PRIVATE);
        if (!sharedPreferences.getBoolean("isLoggedIn", false)) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        tvLog = findViewById(R.id.tvLog);
        btnConnect = findViewById(R.id.btnConnect);
        tvConnectionStatus = findViewById(R.id.tvConnectionStatus);
        tvDeviceInfo = findViewById(R.id.tvDeviceInfo);
        ivConnectionStatus = findViewById(R.id.ivConnectionStatus);
        tvLogout = findViewById(R.id.tvLogout);

        // Initialize Bluetooth components
        BluetoothManager bluetoothManager = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        if (bluetoothManager != null) {
            bluetoothAdapter = bluetoothManager.getAdapter();
            bleScanner = (bluetoothAdapter != null) ? bluetoothAdapter.getBluetoothLeScanner() : null;
        }

        // Check if Bluetooth is available
        if (bluetoothAdapter == null) {
            updateLog(getString(R.string.error_bluetooth_not_supported));
            btnConnect.setEnabled(false);
            updateConnectionStatus(getString(R.string.status_error), getString(R.string.error_bluetooth_not_supported), R.drawable.ic_bluetooth_disabled);
            return;
        }

        // Initialize location helper
        locationHelper = new LocationHelper(this);
        
        // Start background location tracking to keep location fresh
        startBackgroundLocationTracking();

        // Request permissions and setup UI
        requestNeededPermissions();
        setupUI();
        setupLogout();
        
        // SMS receiver setup - commented out for stability
        // try {
        //     setupSmsReceiver();
        // } catch (Exception e) {
        //     Log.e(TAG, "Failed to setup SMS receiver in onCreate", e);
        //     updateLog("Warning: SMS receiver setup failed - SMS may not work properly");
        // }
        
        // Setup SMS request receiver for acceleration data requests
        try {
            setupSmsRequestReceiver();
        } catch (Exception e) {
            Log.e(TAG, "Failed to setup SMS request receiver in onCreate", e);
            updateLog("Warning: SMS request receiver setup failed - SMS-triggered acceleration requests may not work");
        }
        
        // Test acceleration extraction on startup
        testAccelerationExtraction();
    }

    private void setupUI() {
        btnConnect.setOnClickListener(v -> {
            String buttonText = btnConnect.getText().toString();
            Log.d(TAG, "Button clicked with text: " + buttonText);
            
            if (scanning) {
                stopScan();
                if (!isConnected()) {
                    updateButtonText();
                    updateConnectionStatus(getString(R.string.status_ready), "Belum terhubung ke perangkat VITA", R.drawable.ic_bluetooth_disabled);
                }
                hideConnectionDialog();
            } else if (buttonText.equals("Putuskan Koneksi")) {
                // Disconnect if button shows "Putuskan Koneksi"
                Log.d(TAG, "Disconnecting device...");
                disconnectDevice();
            } else {
                // Connect if button shows "Hubungkan ke VITA Device"
                Log.d(TAG, "Starting connection...");
                // Check Bluetooth status before showing dialog
                if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
                    showErrorDialog("Bluetooth Tidak Aktif", 
                        "Bluetooth tidak aktif.\\n\\n" +
                        "Silakan:\\n" +
                        "1. Buka Pengaturan\\n" +
                        "2. Aktifkan Bluetooth\\n" +
                        "3. Coba koneksi lagi");
                    return;
                }
                showConnectionDialog();
                startScan();
            }
        });
        
    }
    
    private boolean isConnected() {
        try {
            if (bluetoothGatt == null) {
                return false;
            }
            BluetoothDevice device = bluetoothGatt.getDevice();
            if (device == null) {
                return false;
            }
            return bluetoothGatt.getConnectionState(device) == android.bluetooth.BluetoothProfile.STATE_CONNECTED;
        } catch (Exception e) {
            Log.e(TAG, "Error checking connection state", e);
            return false;
        }
    }
    
    private void disconnectDevice() {
        try {
            if (bluetoothGatt != null) {
                updateLog("Memutuskan koneksi ke perangkat VITA...");
                bluetoothGatt.disconnect();
                bluetoothGatt.close();
                bluetoothGatt = null;
                
                // Force update button text immediately
                forceUpdateButtonText("Hubungkan ke VITA Device");
                updateConnectionStatus(getString(R.string.status_ready), "Belum terhubung ke perangkat VITA", R.drawable.ic_bluetooth_disabled);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error disconnecting device", e);
            updateLog("Error memutuskan koneksi: " + e.getMessage());
        }
    }
    
    private void setupLogout() {
        tvLogout.setOnClickListener(v -> {
            try {
                // Clean up BLE connections and resources
                cleanupResources();
                
                // Clear login status
                sharedPreferences.edit().putBoolean("isLoggedIn", false).apply();
                
                // Start login activity
                startActivity(new Intent(this, LoginActivity.class));
                finish(); // Properly finish this activity
            } catch (Exception e) {
                Log.e(TAG, "Error during logout", e);
                // Fallback: just clear login and start login activity
                sharedPreferences.edit().putBoolean("isLoggedIn", false).apply();
                startActivity(new Intent(this, LoginActivity.class));
                finish();
            }
        });
    }
    
    private void cleanupResources() {
        try {
            // Stop scanning if active
            if (scanning && bleScanner != null) {
                bleScanner.stopScan(scanCallback);
                scanning = false;
            }
            
            // Disconnect and close BLE connection
            if (bluetoothGatt != null) {
                bluetoothGatt.disconnect();
                bluetoothGatt.close();
                bluetoothGatt = null;
            }
            
            // Cancel timers
            if (countDownTimer != null) {
                countDownTimer.cancel();
                countDownTimer = null;
            }
            
            if (scanTimeoutTimer != null) {
                scanTimeoutTimer.cancel();
                scanTimeoutTimer = null;
            }
            
            // Dismiss dialogs
            if (emergencyDialog != null && emergencyDialog.isShowing()) {
                emergencyDialog.dismiss();
                emergencyDialog = null;
            }
            
            if (connectionDialog != null && connectionDialog.isShowing()) {
                connectionDialog.dismiss();
                connectionDialog = null;
            }
            
            if (deviceListDialog != null && deviceListDialog.isShowing()) {
                deviceListDialog.dismiss();
                deviceListDialog = null;
            }
            
            // Clear device lists
            discoveredDevices.clear();
            deviceRssiMap.clear();
            
            // Clear acceleration history
            accelerationHistory.clear();
            
            // Reset flags
            manualScanMode = false;
            isEmergencyActive = false;
            
            Log.d(TAG, "Resources cleaned up successfully");
        } catch (Exception e) {
            Log.e(TAG, "Error cleaning up resources", e);
        }
    }
    
    private void updateConnectionStatus(String status, String info, int iconRes) {
        runOnUiThread(() -> {
            try {
                if (tvConnectionStatus != null) {
                    tvConnectionStatus.setText(status);
                    Log.d(TAG, "UI Updated - Status: " + status);
                }
                if (tvDeviceInfo != null) {
                    String deviceInfo = info;
                    if (isConnected() && bluetoothGatt != null) {
                        BluetoothDevice device = bluetoothGatt.getDevice();
                        if (device != null) {
                            String deviceName = device.getName();
                            String deviceAddress = device.getAddress();

                            // Update currentDeviceId based on connected device - set this immediately when connected
                            if (deviceName != null && !deviceName.isEmpty()) {
                                if (deviceName.contains("VitaBracelet-01")) {
                                    currentDeviceId = "VITA-001";
                                    deviceInfo = deviceName + " (Device 1)";
                                } else if (deviceName.contains("VitaBracelet-02")) {
                                    currentDeviceId = "VITA-002";
                                    deviceInfo = deviceName + " (Device 2)";
                                } else if (deviceName.contains("VitaBracelet")) {
                                    currentDeviceId = "VITA-001"; // Default to VITA-001 for generic name
                                    deviceInfo = deviceName + " (VITA Device)";
                                } else {
                                    currentDeviceId = "VITA-001"; // Default fallback
                                    deviceInfo = deviceName;
                                }
                            } else {
                                // Fallback to address if name is null/empty
                                currentDeviceId = "VITA-001"; // Default fallback
                                deviceInfo = "VITA Device (" + deviceAddress + ")";
                            }

                            Log.d(TAG, "Connected to device: " + deviceName + ", setting device ID: " + currentDeviceId);
                        }
                    }
                    tvDeviceInfo.setText(deviceInfo);
                    Log.d(TAG, "UI Updated - Info: " + deviceInfo + ", Device ID: " + currentDeviceId);
                }
                if (ivConnectionStatus != null) {
                    ivConnectionStatus.setImageResource(iconRes);
                    Log.d(TAG, "UI Updated - Icon: " + iconRes);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error updating connection status", e);
            }
        });
    }
    
    private void updateButtonText() {
        runOnUiThread(() -> {
            try {
                if (btnConnect != null) {
                    if (isConnected()) {
                        btnConnect.setText("Putuskan Koneksi");
                        Log.d(TAG, "Button text set to: Putuskan Koneksi");
                    } else {
                        btnConnect.setText("Hubungkan ke VITA Device");
                        Log.d(TAG, "Button text set to: Hubungkan ke VITA Device");
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error updating button text", e);
            }
        });
    }
    
    private void forceUpdateButtonText(String text) {
        runOnUiThread(() -> {
            try {
                if (btnConnect != null) {
                    btnConnect.setText(text);
                    Log.d(TAG, "Button text forced to: " + text);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error force updating button text", e);
            }
        });
    }
    
    private void showConnectionDialog() {
        runOnUiThread(() -> {
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_connection_popup, null);
            
            tvDialogConnectionStatus = dialogView.findViewById(R.id.tvConnectionStatus);
            progressConnection = dialogView.findViewById(R.id.progressConnection);
            
            dialogView.findViewById(R.id.btnCancelConnection).setOnClickListener(v -> {
                stopScan();
                hideConnectionDialog();
                updateLog("Koneksi dibatalkan oleh pengguna");
            });
            
            dialogView.findViewById(R.id.btnManualConnect).setOnClickListener(v -> {
                startManualScan();
            });
            
            builder.setView(dialogView);
            builder.setCancelable(true); // Allow cancel by back button
            connectionDialog = builder.create();
            
            // Handle dialog cancel (back button or outside tap)
            connectionDialog.setOnCancelListener(dialog -> {
                stopScan();
                updateLog("Koneksi dibatalkan oleh pengguna");
            });
            
            connectionDialog.show();
            
            // Show manual connect button immediately
            View manualBtn = dialogView.findViewById(R.id.btnManualConnect);
            if (manualBtn != null) {
                manualBtn.setVisibility(View.VISIBLE);
                manualBtn.setEnabled(true);
                Log.d(TAG, "Scan Manual button shown and enabled");
            } else {
                Log.e(TAG, "Scan Manual button not found in dialog");
            }

            // Clear previous discovered devices
            discoveredDevices.clear();
            
            updateLog("Memulai pencarian perangkat VITA...");
            btnConnect.setText("Berhenti Mencari");
            updateConnectionStatus(getString(R.string.status_scanning), "Mencari perangkat VITA...", R.drawable.ic_bluetooth_disabled);
        });
    }
    
    private void hideConnectionDialog() {
        runOnUiThread(() -> {
            if (connectionDialog != null && connectionDialog.isShowing()) {
                connectionDialog.dismiss();
                connectionDialog = null;
            }
            // Only reset button text if not connected
            if (!isConnected()) {
                updateButtonText();
                updateConnectionStatus(getString(R.string.status_ready), "Belum terhubung ke perangkat VITA", R.drawable.ic_bluetooth_disabled);
            }
        });
    }
    
    private void showErrorDialog(String title, String message) {
        runOnUiThread(() -> {
            // Hide connection dialog first
            hideConnectionDialog();
            
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_error_popup, null);
            
            TextView tvErrorTitle = dialogView.findViewById(R.id.tvErrorTitle);
            TextView tvErrorMessage = dialogView.findViewById(R.id.tvErrorMessage);
            
            tvErrorTitle.setText(title);
            tvErrorMessage.setText(message);
            
            dialogView.findViewById(R.id.btnRetryConnection).setOnClickListener(v -> {
                if (connectionDialog != null && connectionDialog.isShowing()) {
                    connectionDialog.dismiss();
                }
                // Check Bluetooth status before retry
                if (bluetoothAdapter != null && bluetoothAdapter.isEnabled()) {
                    showConnectionDialog();
                } else {
                    updateLog("Bluetooth masih tidak aktif, tidak dapat retry");
                }
            });
            
            dialogView.findViewById(R.id.btnCloseError).setOnClickListener(v -> {
                if (connectionDialog != null && connectionDialog.isShowing()) {
                    connectionDialog.dismiss();
                }
            });
            
            builder.setView(dialogView);
            builder.setCancelable(true);
            
            // Create new dialog for error (don't reuse connectionDialog)
            AlertDialog errorDialog = builder.create();
            errorDialog.show();
        });
    }
    
    private void setupSmsReceiver() {
        try {
            smsReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    try {
                        String action = intent.getAction();
                        if ("SMS_SENT".equals(action)) {
                            int resultCode = getResultCode();
                            if (resultCode == RESULT_OK) {
                                updateLog("SMS sent successfully!");
                            } else {
                                updateLog("SMS send failed with code: " + resultCode);
                            }
                        } else if ("SMS_DELIVERED".equals(action)) {
                            int resultCode = getResultCode();
                            if (resultCode == RESULT_OK) {
                                updateLog("SMS delivered successfully!");
                            } else {
                                updateLog("SMS delivery failed with code: " + resultCode);
                            }
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error in SMS receiver", e);
                    }
                }
            };
            
            IntentFilter filter = new IntentFilter();
            filter.addAction("SMS_SENT");
            filter.addAction("SMS_DELIVERED");
            registerReceiver(smsReceiver, filter);
        } catch (Exception e) {
            Log.e(TAG, "Failed to setup SMS receiver", e);
            updateLog("SMS receiver setup failed: " + e.getMessage());
        }
    }
    
    private void setupSmsRequestReceiver() {
        try {
            smsRequestReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    try {
                        String action = intent.getAction();
                        if ("com.example.vitaapp.REQUEST_ACCEL_DATA".equals(action)) {
                            String sender = intent.getStringExtra("sender");
                            String message = intent.getStringExtra("message");
                            
                            Log.d(TAG, "SMS request received from: " + sender);
                            Log.d(TAG, "SMS message: " + message);
                            
                            updateLog("📱 SMS acceleration request from: " + sender);
                            updateLog("📱 Message: " + message);
                            
                            // Request acceleration data from connected device
                            requestAccelerationDataFromDevice();
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error in SMS request receiver", e);
                    }
                }
            };
            
            IntentFilter filter = new IntentFilter();
            filter.addAction("com.example.vitaapp.REQUEST_ACCEL_DATA");
            registerReceiver(smsRequestReceiver, filter);
            
            Log.d(TAG, "SMS request receiver setup completed");
        } catch (Exception e) {
            Log.e(TAG, "Failed to setup SMS request receiver", e);
            updateLog("SMS request receiver setup failed: " + e.getMessage());
        }
    }

    private void requestNeededPermissions() {
        List<String> perms = new ArrayList<>();
        
        // Android 12+ BLE permissions
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.BLUETOOTH_SCAN);
            }
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
        }
        
        // Location permission required for BLE scanning
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        
        // SMS permission for emergency notifications
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.SEND_SMS);
        }

        if (!perms.isEmpty()) {
            updateLog("Meminta izin: " + perms.size() + " izin diperlukan");
            ActivityCompat.requestPermissions(this, perms.toArray(new String[0]), REQ_PERMS);
        } else {
            updateLog("Semua izin telah diberikan. Siap untuk menghubungkan.");
        }
    }

    private void startScan() {
        if (scanning) return;
        
        // Check if Bluetooth is enabled first
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            updateLog("Bluetooth tidak aktif");
            showErrorDialog("Bluetooth Tidak Aktif", 
                "Bluetooth tidak aktif.\n\n" +
                "Silakan:\n" +
                "1. Buka Pengaturan\n" +
                "2. Aktifkan Bluetooth\n" +
                "3. Coba koneksi lagi");
            return;
        }
        
        if (bleScanner == null) {
            updateLog("Scanner Bluetooth tidak tersedia");
            showErrorDialog("Scanner Tidak Tersedia", "Scanner Bluetooth tidak tersedia di perangkat ini.");
            return;
        }

        // Check permissions before scanning
        if (!hasBluetoothPermissions()) {
            updateLog("Izin Bluetooth diperlukan. Silakan berikan izin terlebih dahulu.");
            showErrorDialog("Izin Diperlukan", "Aplikasi memerlukan izin Bluetooth untuk menghubungkan ke perangkat VITA. Silakan berikan izin di pengaturan.");
            requestNeededPermissions();
            return;
        }

        // Clear previous discovered devices
        discoveredDevices.clear();
        deviceRssiMap.clear();
        
        // Set automatic scan mode
        manualScanMode = false;
        
        // Start scanning without filter first to find any devices
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(0)
                .build();
        
        // Scan for all devices (no filter) to be more permissive
        bleScanner.startScan(null, settings, scanCallback);
        scanning = true;
        updateLog("Pencarian dimulai - mencari perangkat VITA...");
        if (tvDialogConnectionStatus != null) {
            tvDialogConnectionStatus.setText("Mencari perangkat VITA dalam jangkauan...");
        }
        
        // Start timeout timer
        startScanTimeout();
        
        Log.d(TAG, "BLE scan started - looking for all devices");
    }

    private void stopScan() {
        if (!scanning) return;
        if (bleScanner != null) {
            bleScanner.stopScan(scanCallback);
        }
        scanning = false;
        manualScanMode = false; // Reset manual scan mode
        cancelScanTimeout();
        updateLog("Pencarian dihentikan - ditemukan " + discoveredDevices.size() + " perangkat");
        
        // Show device list if devices were found
        if (!discoveredDevices.isEmpty()) {
            // Don't hide dialog immediately, let user choose
            return;
        }
        hideConnectionDialog();
    }
    
    private void startScanTimeout() {
        cancelScanTimeout();
        scanTimeoutTimer = new Timer();
        scanTimeoutTimer.schedule(new TimerTask() {
            @Override
            public void run() {
                runOnUiThread(() -> {
                    if (scanning) {
                        stopScan();
                        if (discoveredDevices.isEmpty()) {
                            showErrorDialog("Perangkat Tidak Ditemukan", 
                                "Tidak dapat menemukan perangkat VITA dalam 10 detik.\n\n" +
                                "Pastikan:\n" +
                                "• Perangkat VITA sudah aktif\n" +
                                "• Perangkat dalam jangkauan (< 10m)\n" +
                                "• Bluetooth di ponsel sudah aktif");
                        } else {
                            showDeviceListDialog();
                        }
                    }
                });
            }
        }, SCAN_TIMEOUT_MS);
    }
    
    private void startManualScan() {
        try {
            Log.d(TAG, "Starting manual scan...");

            // Stop current scan if running
            if (scanning) {
                stopScan();
            }

            // Clear previous discovered devices
            discoveredDevices.clear();
            deviceRssiMap.clear();

            // Hide connection dialog
            hideConnectionDialog();

            // Set manual scan mode
            manualScanMode = true;

            // Start manual scan
            updateLog("Memulai scan manual selama 10 detik...");
            updateConnectionStatus(getString(R.string.status_scanning), "Scan manual - mencari semua perangkat... (10 detik)", R.drawable.ic_bluetooth_disabled);
            btnConnect.setText("Berhenti Scan");

            // Start countdown timer for manual scan
            startManualScanCountdown();

            // Start scan
            if (bleScanner != null) {
                try {
                    ScanSettings settings = new ScanSettings.Builder()
                        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                        .setReportDelay(0)
                        .build();

                    bleScanner.startScan(null, settings, scanCallback);
                    scanning = true;
                    Log.d(TAG, "Manual scan started successfully");

                    // Start manual scan timeout (10 seconds)
                    startManualScanTimeout();
                } catch (Exception e) {
                    Log.e(TAG, "Error starting manual scan", e);
                    updateLog("Error memulai scan manual: " + e.getMessage());
                    showErrorDialog("Error", "Gagal memulai scan manual. Silakan coba lagi.");
                    resetScanState();
                }
            } else {
                Log.e(TAG, "BLE Scanner is null");
                updateLog("BLE Scanner tidak tersedia");
                showErrorDialog("Error", "BLE Scanner tidak tersedia. Pastikan Bluetooth aktif.");
                resetScanState();
            }
        } catch (Exception e) {
            Log.e(TAG, "Error in startManualScan", e);
            updateLog("Error saat memulai scan manual: " + e.getMessage());
            resetScanState();
        }
    }
    
    private void startManualScanTimeout() {
        cancelScanTimeout();
        scanTimeoutTimer = new Timer();
        scanTimeoutTimer.schedule(new TimerTask() {
            @Override
            public void run() {
                runOnUiThread(() -> {
                    if (scanning) {
                        stopScan();
                        updateLog("Scan manual selesai - ditemukan " + discoveredDevices.size() + " perangkat");
                        if (discoveredDevices.isEmpty()) {
                            showErrorDialog("Tidak Ada Perangkat", 
                                "Tidak ada perangkat yang ditemukan dalam 10 detik.\n\n" +
                                "Pastikan:\n" +
                                "• Perangkat VITA sudah aktif\n" +
                                "• Perangkat dalam jangkauan (< 10m)\n" +
                                "• Bluetooth di ponsel sudah aktif");
                        } else {
                            showDeviceListDialog();
                        }
                    }
                });
            }
        }, SCAN_TIMEOUT_MS);
    }
    
    private void startManualScanCountdown() {
        new CountDownTimer(SCAN_TIMEOUT_MS, 1000) {
            public void onTick(long millisUntilFinished) {
                int secondsLeft = (int) (millisUntilFinished / 1000);
                updateConnectionStatus(getString(R.string.status_scanning), 
                    "Scan manual - mencari semua perangkat... (" + secondsLeft + " detik)", 
                    R.drawable.ic_bluetooth_disabled);
            }
            
            public void onFinish() {
                // Countdown finished, but scan will be stopped by timeout timer
            }
        }.start();
    }
    
    private void cancelScanTimeout() {
        if (scanTimeoutTimer != null) {
            scanTimeoutTimer.cancel();
            scanTimeoutTimer = null;
        }
    }

    private void resetScanState() {
        try {
            scanning = false;
            manualScanMode = false;
            cancelScanTimeout();
            updateButtonText();
            updateConnectionStatus(getString(R.string.status_ready), "Belum terhubung ke perangkat VITA", R.drawable.ic_bluetooth_disabled);
            Log.d(TAG, "Scan state reset");
        } catch (Exception e) {
            Log.e(TAG, "Error resetting scan state", e);
        }
    }

    private boolean hasBluetoothPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
                   ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return true; // For older Android versions
    }

    private void updateLog(String message) {
        runOnUiThread(() -> {
            String currentText = tvLog.getText().toString();
            String timestamp = java.text.DateFormat.getTimeInstance().format(new java.util.Date());
            tvLog.setText(timestamp + ": " + message + "\n" + currentText);
            Log.d(TAG, message);
        });
    }
    
    private String getCharacteristicProperties(int properties) {
        StringBuilder sb = new StringBuilder();
        if ((properties & BluetoothGattCharacteristic.PROPERTY_READ) != 0) sb.append("READ ");
        if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) sb.append("WRITE ");
        if ((properties & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) sb.append("NOTIFY ");
        if ((properties & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) sb.append("INDICATE ");
        if ((properties & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) sb.append("WRITE_NO_RESPONSE ");
        return sb.toString().trim();
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            try {
                if (result == null || result.getDevice() == null) {
                    Log.w(TAG, "Invalid scan result received");
                    return;
                }
                
                BluetoothDevice device = result.getDevice();
                String name = device.getName();
                String address = device.getAddress();
                
                Log.d(TAG, "Found device: " + name + " addr:" + address);
            
            // Add device to discovered list
            discoveredDevices.add(device);
            
            // Store RSSI value for signal strength display
            deviceRssiMap.put(address, result.getRssi());
            
            // Update dialog with found device info
            if (tvDialogConnectionStatus != null) {
                String deviceInfo = (name != null && !name.isEmpty()) ? name : address;
                tvDialogConnectionStatus.setText("Menemukan: " + deviceInfo + " (" + discoveredDevices.size() + " perangkat)");
                
                // Show manual connect button immediately when dialog is shown
                if (connectionDialog != null) {
                    View manualBtn = connectionDialog.findViewById(R.id.btnManualConnect);
                    if (manualBtn != null) {
                        manualBtn.setVisibility(View.VISIBLE);
                    }
                }
            }
            
            // Only auto-connect if not in manual scan mode and after a delay
            if (!manualScanMode) {
                // Add delay to allow user to see "Scan Manual" button
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (!manualScanMode && scanning) { // Check again after delay
                        // Check by device name first (most reliable)
                        if (name != null && (name.contains("VitaBracelet") || name.contains("VITA") || name.contains("ESP32"))) {
                            stopScan();
                            updateLog("Perangkat ditemukan berdasarkan nama: " + name);
                            updateConnectionStatus(getString(R.string.status_connecting), "Menghubungkan ke " + name, R.drawable.ic_bluetooth_connected);
                            connectDevice(device);
                            return;
                        }
                        
                        // Check by service UUID (primary method)
                        if (result.getScanRecord() != null && result.getScanRecord().getServiceUuids() != null) {
                            for (android.os.ParcelUuid pu : result.getScanRecord().getServiceUuids()) {
                                if (pu.getUuid().equals(SERVICE_UUID_DEVICE1) || pu.getUuid().equals(SERVICE_UUID_DEVICE2)) {
                                    stopScan();
                                    updateLog("Perangkat ditemukan berdasarkan UUID: " + (name != null ? name : address));
                                    updateConnectionStatus(getString(R.string.status_connecting), "Menghubungkan ke perangkat VITA", R.drawable.ic_bluetooth_connected);
                                    connectDevice(device);
                                    return;
                                }
                            }
                        }
                        
                        // Fallback: Check by MAC address pattern or any ESP32
                        if (name != null && name.toLowerCase().contains("esp")) {
                            stopScan();
                            updateLog("Perangkat ESP32 ditemukan: " + name);
                            updateConnectionStatus(getString(R.string.status_connecting), "Menghubungkan ke " + name, R.drawable.ic_bluetooth_connected);
                            connectDevice(device);
                            return;
                        }
                    }
                }, 3000); // 3 second delay to allow user to see "Scan Manual" button
            }
            } catch (Exception e) {
                Log.e(TAG, "Error in onScanResult", e);
                updateLog("Error saat scan: " + e.getMessage());
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            try {
                String errorMsg = "";
                switch(errorCode) {
                    case ScanCallback.SCAN_FAILED_ALREADY_STARTED:
                        errorMsg = "Scan sudah berjalan";
                        break;
                    case ScanCallback.SCAN_FAILED_APPLICATION_REGISTRATION_FAILED:
                        errorMsg = "Aplikasi tidak dapat mendaftar untuk scan";
                        break;
                    case ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED:
                        errorMsg = "Fitur scan tidak didukung";
                        break;
                    case ScanCallback.SCAN_FAILED_INTERNAL_ERROR:
                        errorMsg = "Error internal sistem";
                        break;
                    default:
                        errorMsg = "Error tidak dikenal (" + errorCode + ")";
                }
                
                updateLog("Pencarian gagal: " + errorMsg);
                updateConnectionStatus(getString(R.string.status_error), "Gagal mencari perangkat", R.drawable.ic_bluetooth_disabled);
                scanning = false;
                cancelScanTimeout();
                hideConnectionDialog();
                showErrorDialog("Pencarian Gagal", "Gagal mencari perangkat VITA.\n\nError: " + errorMsg + "\n\nPastikan Bluetooth aktif dan coba lagi.");
                Log.e(TAG, "BLE scan failed: " + errorCode + " - " + errorMsg);
            } catch (Exception e) {
                Log.e(TAG, "Error in onScanFailed", e);
                updateLog("Error saat scan failed: " + e.getMessage());
            }
        }
    };

    private void connectDevice(BluetoothDevice device) {
        try {
        // Check BLUETOOTH_CONNECT permission for Android 12+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                    updateLog("Izin BLUETOOTH_CONNECT diperlukan");
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_PERMS);
                return;
            }
        }
        
            updateLog("Menghubungkan ke perangkat: " + device.getAddress());
            
            // Set UUIDs based on device name
            setDeviceUuids(device.getName());
            
        bluetoothGatt = device.connectGatt(this, false, gattCallback);
        } catch (Exception e) {
            Log.e(TAG, "Error connecting to device", e);
            updateLog("Error menghubungkan ke perangkat: " + e.getMessage());
            showErrorDialog("Koneksi Gagal", "Gagal menghubungkan ke perangkat.\n\nError: " + e.getMessage());
        }
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            try {
                Log.d(TAG, "Connection state changed: status=" + status + ", newState=" + newState);
                
            if (newState == android.bluetooth.BluetoothProfile.STATE_CONNECTED) {
                    updateLog("✅ BERHASIL TERHUBUNG ke perangkat VITA!");

                    // Device ID already set in setDeviceUuids() during connectDevice()
                    BluetoothDevice device = gatt.getDevice();
                    if (device != null) {
                        String deviceName = device.getName();
                        Log.d(TAG, "Device connected: " + deviceName + ", Device ID: " + currentDeviceId);
                    }

                    // Force update button text immediately
                    forceUpdateButtonText("Putuskan Koneksi");

                    // Update UI immediately
                    runOnUiThread(() -> {
                        try {
                            updateConnectionStatus("✅ TERHUBUNG", "Berhasil terhubung ke perangkat VITA", R.drawable.ic_bluetooth_connected);
                            hideConnectionDialog();
                        } catch (Exception e) {
                            Log.e(TAG, "Error updating UI on connect", e);
                        }
                    });
                    
                gatt.discoverServices();
            } else if (newState == android.bluetooth.BluetoothProfile.STATE_DISCONNECTED) {
                    updateLog("❌ Perangkat terputus");
                    
                    // Force update button text immediately
                    forceUpdateButtonText("Hubungkan ke VITA Device");
                    
                    // Update UI immediately
                    runOnUiThread(() -> {
                        try {
                            updateConnectionStatus(getString(R.string.status_ready), "Belum terhubung ke perangkat VITA", R.drawable.ic_bluetooth_disabled);
                            hideConnectionDialog();
                        } catch (Exception e) {
                            Log.e(TAG, "Error updating UI on disconnect", e);
                        }
                    });
                }
            } catch (Exception e) {
                Log.e(TAG, "Error in onConnectionStateChange", e);
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                BluetoothGattService service = gatt.getService(currentServiceUuid);
                if (service != null) {
                    updateLog("Layanan ditemukan! Karakteristik yang tersedia:");
                    
                    // DEBUG: List all characteristics in the service
                    for (BluetoothGattCharacteristic characteristic : service.getCharacteristics()) {
                        String charInfo = "Characteristic: " + characteristic.getUuid().toString();
                        charInfo += " Properties: " + getCharacteristicProperties(characteristic.getProperties());
                        updateLog(charInfo);
                        Log.d(TAG, "Found characteristic: " + characteristic.getUuid().toString());
                    }
                    
                    // Try to find any characteristic that supports notifications
                    BluetoothGattCharacteristic notificationChar = null;
                    for (BluetoothGattCharacteristic characteristic : service.getCharacteristics()) {
                        if ((characteristic.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) {
                            notificationChar = characteristic;
                            updateLog("Karakteristik notifikasi ditemukan: " + characteristic.getUuid().toString());
                            break;
                        }
                    }
                    
                    if (notificationChar != null) {
                        // Enable notifications
                        gatt.setCharacteristicNotification(notificationChar, true);
                        
                        // Write to descriptor to enable notifications
                        BluetoothGattDescriptor descriptor = notificationChar.getDescriptor(DESCRIPTOR_UUID);
                        if (descriptor != null) {
                            descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                            gatt.writeDescriptor(descriptor);
                        }
                        
                        updateLog("🔔 BERLANGGANAN NOTIFIKASI - Siap mendeteksi guncangan!");
                        
                        // Force update button text to ensure it shows disconnect
                        forceUpdateButtonText("Putuskan Koneksi");
                        
                        // Update UI to show fully connected status
                        runOnUiThread(() -> {
                            updateConnectionStatus("🔔 MONITORING AKTIF", "Siap mendeteksi guncangan dari perangkat VITA", R.drawable.ic_bluetooth_connected);
                        });
                        
                        Log.d(TAG, "Subscribed to notifications");
                    } else {
                        updateLog("Tidak ada karakteristik notifikasi ditemukan dalam layanan");
                    }
                } else {
                    updateLog("Layanan tidak ditemukan: " + currentServiceUuid);
                }
            } else {
                updateLog("Pencarian layanan gagal: " + status);
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            byte[] val = characteristic.getValue();
            final String data = new String(val, StandardCharsets.UTF_8);
            Log.d(TAG, "BLE notify sent: " + data);
            updateLog("📡 Data diterima: " + data);
            updateLog("🔍 Raw data length: " + data.length() + " bytes");
            updateLog("🔍 Raw data bytes: " + java.util.Arrays.toString(val));
            
            // Update UI to show active monitoring
            runOnUiThread(() -> {
                updateConnectionStatus("📡 MONITORING AKTIF", "Menerima data dari perangkat VITA", R.drawable.ic_bluetooth_connected);
            });
            
            // Handle incomplete JSON data
            String cleanData = data.trim();
            
            if (cleanData.startsWith("{") && !cleanData.endsWith("}")) {
                if (cleanData.contains("\"ts\"")) {
                    try {
                        String[] parts = cleanData.split("\"ts\":");
                        if (parts.length > 1) {
                            String tsValue = parts[1].trim();
                            if (tsValue.matches("\\d+.*")) {
                                String number = tsValue.replaceAll("[^0-9]", "");
                                
                                String emergencyType = "shock"; 
                                if (cleanData.contains("\"t\":\"panic\"")) {
                                    emergencyType = "panic";
                                } else if (cleanData.contains("\"t\":\"emergency\"")) {
                                    emergencyType = "emergency";
                                } else if (cleanData.contains("\"t\":\"shock\"")) {
                                    emergencyType = "shock";
                                }
                                
                                cleanData = "{\"t\":\"" + emergencyType + "\",\"ts\":" + number + "}";
                                updateLog("Fixed incomplete JSON with type " + emergencyType + ": " + cleanData);
                            }
                        }
                    } catch (Exception e) {
                        Log.e(TAG, "Error fixing JSON", e);
                    }
                }
            }
            
            try {
                updateLog("🔍 Raw JSON data received: " + cleanData);
                JsonObject json = JsonParser.parseString(cleanData).getAsJsonObject();
                
                // Log all fields for debugging
                updateLog("🔍 JSON contains fields: " + json.keySet().toString());
                
                if (json.has("t")) {
                    String emergencyType = json.get("t").getAsString();
                    updateLog("🔍 Parsed emergency type: " + emergencyType);
                    if ("shock".equals(emergencyType) || "panic".equals(emergencyType) || "emergency".equals(emergencyType)) {
                        updateLog("🔍 Valid emergency type detected, calling handleEmergencyDetection");
                        handleEmergencyDetection(json);
                    } else if ("accel".equals(emergencyType)) {
                        updateLog("🔍 Acceleration data received, calling handleAccelerationData");
                        handleAccelerationData(json);
                    } else {
                        updateLog("Menerima data non-emergency: " + cleanData);
                    }
                } else {
                    updateLog("Menerima data tanpa tipe: " + cleanData);
                    // Try to handle data without type field - might be acceleration data
                    if (json.size() > 0) {
                        updateLog("🔍 Attempting to process data without type field");
                        // Create a mock emergency type based on available data
                        String mockType = "shock"; // Default to shock if we have data but no type
                        if (json.has("panic") || json.has("button")) {
                            mockType = "panic";
                        }
                        updateLog("🔍 Using mock emergency type: " + mockType);
                        handleEmergencyDetection(json);
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "JSON parse error", e);
                updateLog("Gagal memparse JSON: " + e.getMessage() + " | Data: " + cleanData);
                
                // Try to extract basic information even if JSON parsing fails
                if (cleanData.contains("shock") || cleanData.contains("panic") || cleanData.contains("emergency")) {
                    updateLog("🔍 Detected emergency keywords in raw data, attempting fallback processing");
                    try {
                        // Create a minimal JSON object for fallback processing
                        JsonObject fallbackJson = new JsonObject();
                        if (cleanData.contains("panic")) {
                            fallbackJson.addProperty("t", "panic");
                        } else if (cleanData.contains("emergency")) {
                            fallbackJson.addProperty("t", "emergency");
                        } else {
                            fallbackJson.addProperty("t", "shock");
                        }
                        handleEmergencyDetection(fallbackJson);
                    } catch (Exception fallbackError) {
                        updateLog("Fallback processing also failed: " + fallbackError.getMessage());
                    }
                }
            }
        }
    };
    
    private void requestAccelerationDataFromDevice() {
        if (bluetoothGatt == null || !isConnected()) {
            updateLog("❌ Tidak ada perangkat yang terhubung - tidak dapat meminta data akselerasi");
            return;
        }
        
        updateLog("📡 Meminta data akselerasi dari perangkat...");
        
        // Find the notification characteristic to send command
        BluetoothGattService service = bluetoothGatt.getService(SERVICE_UUID_DEVICE1);
        if (service == null) {
            service = bluetoothGatt.getService(SERVICE_UUID_DEVICE2);
        }
        
        if (service != null) {
            // Find any characteristic that supports write operations
            for (BluetoothGattCharacteristic characteristic : service.getCharacteristics()) {
                if ((characteristic.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0 ||
                    (characteristic.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) {
                    
                    // Send command to request acceleration data
                    String command = "{\"cmd\":\"get_accel\"}";
                    characteristic.setValue(command.getBytes());
                    
                    boolean success = bluetoothGatt.writeCharacteristic(characteristic);
                    if (success) {
                        updateLog("✅ Perintah request akselerasi dikirim: " + command);
                        Log.d(TAG, "Acceleration data request sent: " + command);
                    } else {
                        updateLog("❌ Gagal mengirim perintah request akselerasi");
                        Log.e(TAG, "Failed to send acceleration data request");
                    }
                    return;
                }
            }
            updateLog("❌ Tidak ditemukan karakteristik yang mendukung write operation");
        } else {
            updateLog("❌ Service tidak ditemukan untuk mengirim perintah");
        }
    }
    
    private void handleAccelerationData(JsonObject json) {
        try {
            updateLog("📊 Memproses data akselerasi yang diterima...");
            
            // Extract acceleration data
            String accelerationInfo = extractAccelerationData(json, "accel");
            updateLog("📊 Data akselerasi: " + accelerationInfo);
            
            // Get device ID
            String deviceId = json.has("id") ? json.get("id").getAsString() : "VITA-001";
            
            // Get timestamp
            long timestamp = json.has("ts") ? json.get("ts").getAsLong() : System.currentTimeMillis();
            
            // Format the acceleration data for SMS
            String accelData = "Data Akselerasi VITA:\n";
            accelData += "Device: " + deviceId + "\n";
            accelData += "Waktu: " + new java.text.SimpleDateFormat("dd/MM/yyyy HH:mm:ss", java.util.Locale.getDefault()).format(new java.util.Date(timestamp)) + "\n";
            accelData += "Akselerasi: " + accelerationInfo + "\n";
            
            // Add individual axis data if available
            if (json.has("ax") && json.has("ay") && json.has("az")) {
                double ax = json.get("ax").getAsDouble();
                double ay = json.get("ay").getAsDouble();
                double az = json.get("az").getAsDouble();
                accelData += String.format("X: %.3fg, Y: %.3fg, Z: %.3fg", ax, ay, az);
            }
            
            updateLog("📱 Data akselerasi siap dikirim via SMS: " + accelData);
            
            // Send SMS with acceleration data
            sendAccelerationDataSms(accelData);
            
        } catch (Exception e) {
            Log.e(TAG, "Error handling acceleration data", e);
            updateLog("❌ Error memproses data akselerasi: " + e.getMessage());
        }
    }
    
    private void sendAccelerationDataSms(String accelerationData) {
        try {
            updateLog("📱 Mengirim SMS dengan data akselerasi...");
            
            // Check SMS permission
            if (ActivityCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                updateLog("❌ IZIN SMS DITOLAK - Tidak dapat mengirim data akselerasi");
                return;
            }
            
            // Send SMS with acceleration data
            SmsManager sms = SmsManager.getDefault();
            if (sms != null) {
                ArrayList<String> parts = sms.divideMessage(accelerationData);
                if (parts != null && parts.size() > 1) {
                    updateLog("Mengirim SMS multipart dengan data akselerasi: " + parts.size() + " bagian");
                    sms.sendMultipartTextMessage(EMERGENCY_NUMBER, null, parts, null, null);
                } else {
                    updateLog("Mengirim SMS single part dengan data akselerasi");
                    sms.sendTextMessage(EMERGENCY_NUMBER, null, accelerationData, null, null);
                }
                updateLog("✅ SMS data akselerasi dikirim ke " + EMERGENCY_NUMBER);
            } else {
                updateLog("❌ SmsManager tidak tersedia");
            }
        } catch (Exception e) {
            Log.e(TAG, "Error sending acceleration data SMS", e);
            updateLog("❌ Gagal kirim SMS data akselerasi: " + e.getMessage());
        }
    }

    private String getEmergencyTypeDisplayName(String type) {
        switch (type) {
            case "shock":
                return "GUNCANGAN";
            case "panic":
                return "TOMBOL PANIK";
            case "emergency":
                return "DARURAT (GUNCANGAN + PANIK)";
            default:
                return "EMERGENCY";
        }
    }
    
    private String extractAccelerationData(JsonObject json, String emergencyType) {
        // Try multiple possible field names for acceleration data
        String[] possibleFields = {"a", "accel", "acceleration", "g", "gforce", "magnitude", "value", "x", "y", "z", "total"};
        
        updateLog("🔍 Extracting acceleration data from JSON: " + json.toString());
        
        // PRIORITY 1: Check for field "a" first (this is what VITA devices actually send)
        if (json.has("a")) {
            try {
                double accelerationValue = json.get("a").getAsDouble();
                updateLog("🔍 Found VITA acceleration data in field 'a': " + accelerationValue + "g");
                
                // Add threshold information - ESP32 uses 3.0g threshold
                String thresholdInfo = " (Threshold: 3.0g)";
                
                return String.format("%.3f", accelerationValue) + "g" + thresholdInfo;
            } catch (Exception e) {
                updateLog("🔍 Error reading VITA acceleration field 'a': " + e.getMessage());
            }
        }
        
        // PRIORITY 2: Try to extract 3-axis acceleration data (x, y, z) for detailed analysis
        if (json.has("x") && json.has("y") && json.has("z")) {
            try {
                double x = json.get("x").getAsDouble();
                double y = json.get("y").getAsDouble();
                double z = json.get("z").getAsDouble();
                
                // Calculate magnitude from 3-axis data
                double magnitude = Math.sqrt(x*x + y*y + z*z);
                
                // Find the axis with highest absolute value
                String dominantAxis = "X";
                double maxAxis = Math.abs(x);
                if (Math.abs(y) > maxAxis) {
                    dominantAxis = "Y";
                    maxAxis = Math.abs(y);
                }
                if (Math.abs(z) > maxAxis) {
                    dominantAxis = "Z";
                    maxAxis = Math.abs(z);
                }
                
                String result = String.format("%.3fg (X:%.3f, Y:%.3f, Z:%.3f, Dominan:%s)", 
                    magnitude, x, y, z, dominantAxis);
                updateLog("🔍 Found 3-axis acceleration data: " + result);
                return result;
            } catch (Exception e) {
                updateLog("🔍 Error reading 3-axis acceleration: " + e.getMessage());
            }
        }
        
        // PRIORITY 3: Try to extract 2-axis acceleration data (x, y)
        if (json.has("x") && json.has("y")) {
            try {
                double x = json.get("x").getAsDouble();
                double y = json.get("y").getAsDouble();
                double magnitude = Math.sqrt(x*x + y*y);
                String result = String.format("%.3fg (X:%.3f, Y:%.3f)", magnitude, x, y);
                updateLog("🔍 Found 2-axis acceleration data: " + result);
                return result;
            } catch (Exception e) {
                updateLog("🔍 Error reading 2-axis acceleration: " + e.getMessage());
            }
        }
        
        // PRIORITY 4: Check other possible field names
        for (String field : possibleFields) {
            if (json.has(field)) {
                try {
                    updateLog("🔍 Found field '" + field + "' in JSON");
                    
                    // Try to get as number first (most common case)
                    if (json.get(field).isJsonPrimitive() && json.get(field).getAsJsonPrimitive().isNumber()) {
                        double numValue = json.get(field).getAsDouble();
                        updateLog("🔍 Found numeric acceleration in field '" + field + "': " + numValue);
                        return String.format("%.3f", numValue) + "g";
                    }
                    
                    // Try to get as string
                    String value = json.get(field).getAsString();
                    if (value != null && !value.trim().isEmpty() && !value.equals("null")) {
                        updateLog("🔍 Found string acceleration in field '" + field + "': " + value);
                        // Add 'g' unit if not already present
                        if (!value.toLowerCase().contains("g")) {
                            value = value + "g";
                        }
                        return value;
                    }
                } catch (Exception e) {
                    updateLog("🔍 Error reading field '" + field + "': " + e.getMessage());
                }
            }
        }
        
        // Try to extract threshold information
        String thresholdInfo = "";
        if (json.has("threshold")) {
            try {
                double threshold = json.get("threshold").getAsDouble();
                thresholdInfo = " (Threshold: " + String.format("%.2f", threshold) + "g)";
            } catch (Exception e) {
                updateLog("🔍 Error reading threshold: " + e.getMessage());
            }
        } else if (json.has("thresh")) {
            try {
                double threshold = json.get("thresh").getAsDouble();
                thresholdInfo = " (Threshold: " + String.format("%.2f", threshold) + "g)";
            } catch (Exception e) {
                updateLog("🔍 Error reading thresh: " + e.getMessage());
            }
        }
        
        // If no acceleration field found, try to extract from other numeric fields
        updateLog("🔍 No standard acceleration fields found, checking all numeric fields...");
        for (String key : json.keySet()) {
            try {
                if (json.get(key).isJsonPrimitive()) {
                    // Skip known non-acceleration fields
                    if (key.equals("t") || key.equals("ts") || key.equals("id") || key.equals("msg") || 
                        key.equals("threshold") || key.equals("thresh")) {
                        continue;
                    }
                    
                    // Try to get as number first
                    if (json.get(key).getAsJsonPrimitive().isNumber()) {
                        double numValue = json.get(key).getAsDouble();
                        // Reasonable acceleration range (0.1g to 50g)
                        if (numValue >= 0.1 && numValue <= 50.0) {
                            updateLog("🔍 Found potential numeric acceleration in field '" + key + "': " + numValue + "g");
                            return String.format("%.2f", numValue) + "g" + thresholdInfo;
                        }
                    }
                    
                    // Try to get as string
                    String value = json.get(key).getAsString();
                    // Check if it looks like a numeric acceleration value
                    if (value.matches("\\d+\\.?\\d*")) {
                        double numValue = Double.parseDouble(value);
                        // Reasonable acceleration range (0.1g to 50g)
                        if (numValue >= 0.1 && numValue <= 50.0) {
                            updateLog("🔍 Found potential string acceleration in field '" + key + "': " + value + "g");
                            return String.format("%.2f", numValue) + "g" + thresholdInfo;
                        }
                    }
                }
            } catch (Exception e) {
                updateLog("🔍 Error checking field '" + key + "': " + e.getMessage());
            }
        }
        
        updateLog("🔍 No acceleration data found in JSON, using fallback");
        return getFallbackAccelerationValue(emergencyType);
    }
    
    private String getFallbackAccelerationValue() {
        // Provide a more meaningful fallback based on emergency type
        if (currentEmergencyType != null) {
            switch (currentEmergencyType) {
                case "shock":
                    return ">2.0g (estimasi)";
                case "emergency":
                    return ">2.0g (estimasi)";
                case "panic":
                    return "N/A (tombol panik)";
                default:
                    return "Tidak tersedia";
            }
        }
        return "Tidak tersedia";
    }
    
    private String getFallbackAccelerationValue(String emergencyType) {
        // Provide a more meaningful fallback based on emergency type parameter
        if (emergencyType != null) {
            switch (emergencyType) {
                case "shock":
                    return ">3.0g (threshold terlampaui - data dari ESP32)";
                case "emergency":
                    return ">3.0g (threshold terlampaui - data dari ESP32)";
                case "panic":
                    return "N/A (tombol panik)";
                default:
                    return "Data tidak tersedia";
            }
        }
        return "Data tidak tersedia";
    }
    
    // Test method to verify acceleration extraction works
    private void testAccelerationExtraction() {
        updateLog("🧪 Testing acceleration extraction with VITA device data...");
        
        // Test with VITA-01 actual JSON format
        String testJsonVita01 = "{\"t\":\"shock\",\"ts\":1234567890,\"id\":\"VITA-001\",\"a\":3.25}";
        try {
            JsonObject json = JsonParser.parseString(testJsonVita01).getAsJsonObject();
            String result = extractAccelerationData(json, "shock");
            updateLog("🧪 VITA-01 Test result: " + result);
        } catch (Exception e) {
            updateLog("🧪 VITA-01 Test failed: " + e.getMessage());
        }
        
        // Test with VITA-02 actual JSON format
        String testJsonVita02 = "{\"t\":\"shock\",\"ts\":1234567890,\"id\":\"VITA-002\",\"a\":2.85}";
        try {
            JsonObject json = JsonParser.parseString(testJsonVita02).getAsJsonObject();
            String result = extractAccelerationData(json, "shock");
            updateLog("🧪 VITA-02 Test result: " + result);
        } catch (Exception e) {
            updateLog("🧪 VITA-02 Test failed: " + e.getMessage());
        }
        
        // Test with panic button data
        String testJsonPanic = "{\"t\":\"panic\",\"ts\":1234567890,\"id\":\"VITA-001\",\"msg\":\"Emergency panic button activated\"}";
        try {
            JsonObject json = JsonParser.parseString(testJsonPanic).getAsJsonObject();
            String result = extractAccelerationData(json, "panic");
            updateLog("🧪 Panic Test result: " + result);
        } catch (Exception e) {
            updateLog("🧪 Panic Test failed: " + e.getMessage());
        }
        
        // Test with 3-axis data (if device sends detailed data)
        String testJson3Axis = "{\"t\":\"shock\",\"ts\":1234567890,\"id\":\"VITA-001\",\"x\":2.1,\"y\":-1.8,\"z\":0.5,\"threshold\":3.0}";
        try {
            JsonObject json = JsonParser.parseString(testJson3Axis).getAsJsonObject();
            String result = extractAccelerationData(json, "shock");
            updateLog("🧪 3-axis Test result: " + result);
        } catch (Exception e) {
            updateLog("🧪 3-axis Test failed: " + e.getMessage());
        }
    }
    
    // Add acceleration history tracking
    private java.util.List<String> accelerationHistory = new java.util.ArrayList<>();
    private static final int MAX_ACCELERATION_HISTORY = 10;
    
    private void addToAccelerationHistory(String accelerationData, String emergencyType) {
        String timestamp = java.text.DateFormat.getTimeInstance().format(new java.util.Date());
        String historyEntry = timestamp + ": " + emergencyType + " - " + accelerationData;
        accelerationHistory.add(0, historyEntry); // Add to beginning
        
        // Keep only the last MAX_ACCELERATION_HISTORY entries
        if (accelerationHistory.size() > MAX_ACCELERATION_HISTORY) {
            accelerationHistory = accelerationHistory.subList(0, MAX_ACCELERATION_HISTORY);
        }
        
        updateLog("📊 Added to acceleration history: " + historyEntry);
    }
    
    private String getAccelerationHistorySummary() {
        if (accelerationHistory.isEmpty()) {
            return "Tidak ada riwayat akselerasi";
        }
        
        StringBuilder summary = new StringBuilder("Riwayat akselerasi terakhir:\n");
        for (int i = 0; i < Math.min(3, accelerationHistory.size()); i++) {
            summary.append("• ").append(accelerationHistory.get(i)).append("\n");
        }
        return summary.toString().trim();
    }

    private void handleEmergencyDetection(JsonObject json) {
        // Double check emergency state
        if (isEmergencyActive || (emergencyDialog != null && emergencyDialog.isShowing())) {
            updateLog("Darurat sudah aktif, mengabaikan emergency duplikat");
            return;
        }
        
        // Log all available fields in JSON for debugging
        updateLog("🔍 JSON fields available: " + json.keySet().toString());
        updateLog("🔍 Full JSON object: " + json.toString());
        updateLog("🔍 JSON size: " + json.size() + " fields");
        
        String emergencyType = json.has("t") ? json.get("t").getAsString() : "unknown";
        String deviceId = json.has("id") ? json.get("id").getAsString() : currentDeviceId; // Use current device ID as fallback
        String timestamp = json.has("ts") ? json.get("ts").getAsString() : "Unknown";
        
        // Try multiple possible field names for acceleration
        String acceleration = extractAccelerationData(json, emergencyType);
        
        // Add to acceleration history
        addToAccelerationHistory(acceleration, emergencyType);
        
        updateLog("🔍 JSON Emergency Type: " + emergencyType);
        updateLog("🔍 Raw Timestamp: " + timestamp);
        updateLog("🔍 Extracted Acceleration: " + acceleration);
        updateLog("🔍 Device ID from JSON: " + deviceId);
        updateLog("🔍 Current Device ID: " + currentDeviceId);
        updateLog(getEmergencyTypeDisplayName(emergencyType) + " TERDETEKSI! Memulai emergency sequence...");
        updateLog("Perangkat: " + deviceId + ", Akselerasi: " + acceleration);
        
        isEmergencyActive = true;
        updateLog("🔍 Before update - currentEmergencyType: " + currentEmergencyType);
        currentEmergencyType = emergencyType;
        currentAcceleration = acceleration;
        currentTimestamp = timestamp;
        currentDeviceId = deviceId; // Update current device ID from JSON
        updateLog("🔍 After update - currentEmergencyType: " + currentEmergencyType);
        updateLog("🔍 After update - emergencyType parameter: " + emergencyType);
        
        // Get location and show emergency dialog (or skip if disabled)
        if (ENABLE_LOCATION_IN_SMS) {
            getLocationAndShowEmergencyDialog(emergencyType, deviceId, timestamp, acceleration);
        } else {
            updateLog("Lokasi di-SMS disabled, langsung kirim SMS");
            showEmergencyDialog(emergencyType, deviceId, timestamp, acceleration, null, "Lokasi disabled");
        }
    }

    private void getLocationAndShowEmergencyDialog(String emergencyType, String deviceId, String timestamp, String acceleration) {
        updateLog("Mendapatkan lokasi GPS...");
        
        // Set timeout for location request
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (isEmergencyActive) {
                updateLog("Timeout mendapatkan lokasi, lanjut tanpa lokasi");
                showEmergencyDialog(emergencyType, deviceId, timestamp, acceleration, null, "Lokasi timeout");
            }
        }, 5000); // 5 second timeout
        
        locationHelper.getCurrentLocation(new LocationHelper.LocationCallback() {
            @Override
            public void onLocationReceived(Location location, String address) {
        runOnUiThread(() -> {
                    updateLog("Lokasi GPS berhasil: " + address);
                    showEmergencyDialog(emergencyType, deviceId, timestamp, acceleration, location, address);
                });
            }
            
            @Override
            public void onLocationError(String error) {
                runOnUiThread(() -> {
                    updateLog("Error mendapatkan lokasi: " + error);
                    updateLog("Mencoba fallback location...");
                    
                    // Try fallback location method
                    tryFallbackLocation(emergencyType, deviceId, timestamp, acceleration);
                });
            }
        });
    }
    
    private void startBackgroundLocationTracking() {
        try {
            updateLog("🛰️ Memulai background location tracking...");
            
            // Start a background thread to periodically update location
            new Thread(() -> {
                while (true) {
                    try {
                        // Update location every 30 seconds
                        Thread.sleep(30000);
                        
                        if (locationHelper != null) {
                            locationHelper.getCurrentLocation(new LocationHelper.LocationCallback() {
                                @Override
                                public void onLocationReceived(Location location, String address) {
                                    updateLog("🛰️ Background location updated: " + address);
                                }
                                
                                @Override
                                public void onLocationError(String error) {
                                    updateLog("🛰️ Background location error: " + error);
                                }
                            });
                        }
                    } catch (InterruptedException e) {
                        Log.d(TAG, "Background location tracking stopped");
                        break;
                    } catch (Exception e) {
                        Log.e(TAG, "Error in background location tracking", e);
                    }
                }
            }).start();
            
        } catch (Exception e) {
            Log.e(TAG, "Error starting background location tracking", e);
            updateLog("❌ Error starting background location tracking: " + e.getMessage());
        }
    }
    
    private void tryFallbackLocation(String emergencyType, String deviceId, String timestamp, String acceleration) {
        try {
            // Try to get location directly from LocationManager
            android.location.LocationManager systemLocationManager = (android.location.LocationManager) getSystemService(Context.LOCATION_SERVICE);
            
            if (systemLocationManager != null) {
                // Try GPS first
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    Location gpsLocation = systemLocationManager.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER);
                    if (gpsLocation != null) {
                        updateLog("Fallback GPS location found: " + gpsLocation.getLatitude() + ", " + gpsLocation.getLongitude());
                        showEmergencyDialog(emergencyType, deviceId, timestamp, acceleration, gpsLocation, "GPS Fallback");
                        return;
                    }
                }
                
                // Try network
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    Location networkLocation = systemLocationManager.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER);
                    if (networkLocation != null) {
                        updateLog("Fallback Network location found: " + networkLocation.getLatitude() + ", " + networkLocation.getLongitude());
                        showEmergencyDialog(emergencyType, deviceId, timestamp, acceleration, networkLocation, "Network Fallback");
                        return;
                    }
                }
            }
            
            updateLog("Fallback location juga gagal, lanjut tanpa lokasi");
            showEmergencyDialog(emergencyType, deviceId, timestamp, acceleration, null, "Lokasi tidak tersedia");
            
        } catch (Exception e) {
            updateLog("Error fallback location: " + e.getMessage());
            showEmergencyDialog(emergencyType, deviceId, timestamp, acceleration, null, "Lokasi tidak tersedia");
        }
    }

    private String getEmergencyDialogTitle(String emergencyType) {
        switch (emergencyType) {
            case "shock":
                return "Guncangan Terdeteksi";
            case "panic":
                return "Tombol Panik Ditekan";
            case "emergency":
                return "DARURAT - Guncangan + Panik";
            default:
                return "Emergency Terdeteksi";
        }
    }

    private String getEmergencyDialogMessage(String emergencyType, String deviceId, String acceleration, String address) {
        String baseMessage = "Perangkat: " + deviceId + "\n";
        
        // Add timestamp information
        String timestampText = getFormattedTimestamp();
        baseMessage += "Waktu: " + timestampText + "\n";
        
        switch (emergencyType) {
            case "shock":
                baseMessage += "Akselerasi: " + acceleration + "\n";
                break;
            case "panic":
                baseMessage += "Tombol panik ditekan\n";
                break;
            case "emergency":
                baseMessage += "Akselerasi: " + acceleration + "\n";
                baseMessage += "Tombol panik juga ditekan\n";
                break;
        }
        
        baseMessage += "Lokasi: " + address;
        return baseMessage;
    }
    
    private void showEmergencyDialog(String emergencyType, String deviceId, String timestamp, String acceleration, Location location, String address) {
        runOnUiThread(() -> {
            // Prevent multiple emergency dialogs
            if (emergencyDialog != null && emergencyDialog.isShowing()) {
                updateLog("Emergency dialog sudah aktif, mengabaikan dialog baru");
                return;
            }
            
            // Cancel any existing countdown
            if (countDownTimer != null) {
                countDownTimer.cancel();
                countDownTimer = null;
            }
            
            // Store current emergency data
            currentEmergencyType = emergencyType;
            currentAcceleration = acceleration;
            currentTimestamp = timestamp;
            currentDeviceId = deviceId; // Update current device ID
            
            String title = getEmergencyDialogTitle(emergencyType);
            String message = getEmergencyDialogMessage(emergencyType, deviceId, acceleration, address);
            
            if (location != null) {
                // Tampilkan alamat yang sudah diteruskan dari helper (non-blocking)
                if (address != null && !address.isEmpty()) {
                    message += "\nAlamat: " + address;
                }
                message += "\nKoordinat: " + String.format("%.6f, %.6f", location.getLatitude(), location.getLongitude());
                
                String googleMapsLink = locationHelper.getGoogleMapsLink(location);
                message += "\nGoogle Maps: " + googleMapsLink;

                // Opsional: perbarui alamat lengkap secara async tanpa memblok UI
                new Thread(() -> {
                    try {
                        String fullAddress = locationHelper.getLocationAddress(location);
                        if (fullAddress != null && !fullAddress.isEmpty() && !fullAddress.contains("Koordinat:")) {
                            runOnUiThread(() -> {
                                if (emergencyDialog != null && emergencyDialog.isShowing()) {
                                    TextView msgView = emergencyDialog.findViewById(android.R.id.message);
                                    if (msgView != null) {
                                        CharSequence currentMsg = msgView.getText();
                                        msgView.setText(currentMsg + "\nAlamat: " + fullAddress);
                                    }
                                }
                            });
                        }
                    } catch (Exception ignore) { }
                }).start();
            }
            
            message += "\n\nSMS darurat akan dikirim dalam 8 detik kecuali dibatalkan.";
            
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle(title)
                   .setMessage(message)
                   .setCancelable(false)
                   .setNegativeButton(getString(R.string.emergency_cancel), (dialog, which) -> {
                       cancelEmergency();
                   });
            
            emergencyDialog = builder.create();
            emergencyDialog.show();
            
            // Start 8-second countdown with location info
            startCountdown(location, address);
        });
    }

    private void startCountdown(Location location, String address) {
        countDownTimer = new CountDownTimer(COUNTDOWN_DURATION, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                int secondsLeft = (int) (millisUntilFinished / 1000);
                if (emergencyDialog != null && emergencyDialog.isShowing()) {
                    String message = getEmergencyDialogMessage(currentEmergencyType, currentDeviceId, currentAcceleration, address) + 
                                   "\n\nSMS darurat akan dikirim dalam " + secondsLeft + " detik kecuali dibatalkan.";
                    emergencyDialog.setMessage(message);
                }
            }

            @Override
            public void onFinish() {
                if (isEmergencyActive) {
                    sendEmergencySms(currentEmergencyType, location, address);
                }
            }
        };
        countDownTimer.start();
    }

    private void cancelEmergency() {
        updateLog("Membatalkan emergency...");
        isEmergencyActive = false;
        
        if (countDownTimer != null) {
            countDownTimer.cancel();
            countDownTimer = null;
        }
        
        if (emergencyDialog != null && emergencyDialog.isShowing()) {
            emergencyDialog.dismiss();
            emergencyDialog = null;
        }
        
        updateLog("Darurat dibatalkan oleh pengguna");
    }

    private String buildEmergencySmsMessage(String emergencyType, Location location, String address) {
        String message;
        String deviceId = currentDeviceId; // Use current connected device ID
        
        // Debug logging
        updateLog("🔍 Building SMS for emergency type: " + emergencyType);
        
        switch (emergencyType) {
            case "shock":
                message = "SOS! VITA guncangan terdeteksi!\n";
                message += "Device: " + deviceId + "\n";
                message += "Akselerasi: " + getAccelerationFromCurrentEmergency() + "\n";
                updateLog("📱 SMS Type: SHOCK DETECTION");
                break;
            case "panic":
                message = "SOS! Tombol panik VITA!\n";
                message += "Device: " + deviceId + "\n";
                updateLog("📱 SMS Type: PANIC BUTTON");
                break;
            case "emergency":
                message = "🚨 DARURAT! VITA guncangan+panik!\n";
                message += "Device: " + deviceId + "\n";
                message += "Akselerasi: " + getAccelerationFromCurrentEmergency() + "\n";
                updateLog("📱 SMS Type: COMBINED EMERGENCY");
                break;
            default:
                message = "SOS! VITA emergency!\n";
                message += "Device: " + deviceId + "\n";
                updateLog("📱 SMS Type: UNKNOWN EMERGENCY");
                break;
        }
        
        // Add location information with Google Maps link
        if (location != null) {
            message += "Lokasi: " + String.format("%.4f,%.4f", location.getLatitude(), location.getLongitude()) + "\n";
            message += "Maps: maps.google.com/?q=" + String.format("%.4f,%.4f", location.getLatitude(), location.getLongitude()) + "\n";
        } else if (address != null && !address.isEmpty()) {
            // Truncate address if too long
            String shortAddress = address.length() > 25 ? address.substring(0, 22) + "..." : address;
            message += "Lokasi: " + shortAddress + "\n";
        }
        
        // Add timestamp (simplified)
        String timestampText = getFormattedTimestamp();
        if (timestampText.length() > 20) {
            // Use shorter format
            timestampText = java.text.DateFormat.getTimeInstance().format(new java.util.Date());
        }
        message += "Waktu: " + timestampText;
        
        return message;
    }

    private String getAccelerationFromCurrentEmergency() {
        // If acceleration is "Unknown" or empty, try to provide a default value
        if (currentAcceleration == null || currentAcceleration.equals("Unknown") || currentAcceleration.isEmpty()) {
            return "Tidak tersedia";
        }
        return currentAcceleration;
    }
    
    private String getFormattedTimestamp() {
        // If we have a timestamp from the device, try to format it
        if (currentTimestamp != null && !currentTimestamp.equals("Unknown") && !currentTimestamp.isEmpty()) {
            try {
                long timestampValue = Long.parseLong(currentTimestamp);
                
                // Check if timestamp is in seconds (Unix epoch) or milliseconds
                // Unix epoch in seconds would be around 1600000000 (year 2020)
                // Unix epoch in milliseconds would be around 1600000000000
                if (timestampValue < 10000000000L) {
                    // Timestamp is in seconds, convert to milliseconds
                    timestampValue = timestampValue * 1000;
                    updateLog("Timestamp converted from seconds to milliseconds: " + timestampValue);
                }
                
                // Check if timestamp is valid (not epoch 0 or very old)
                if (timestampValue > 1000000000000L) { // Year 2001 in milliseconds
                    java.util.Date date = new java.util.Date(timestampValue);
                    return java.text.DateFormat.getDateTimeInstance().format(date);
                } else {
                    updateLog("Invalid timestamp detected: " + timestampValue + ", using current time");
                }
            } catch (NumberFormatException e) {
                updateLog("Failed to parse timestamp: " + currentTimestamp + ", using current time");
            }
        }
        // Fallback to current time if no timestamp available or invalid
        return java.text.DateFormat.getDateTimeInstance().format(new java.util.Date());
    }

    private void sendEmergencySms(String emergencyType, Location location, String address) {
        updateLog("🚨 MENGIRIM SMS EMERGENCY...");
        updateLog("🔍 Emergency Type: " + emergencyType);
        updateLog("🔍 Current Emergency Type: " + currentEmergencyType);

        // Check SMS permission first
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            updateLog("❌ IZIN SMS DITOLAK - Tidak dapat mengirim SMS emergency");
            updateLog("🔧 Solusi: Buka Settings → Apps → VITA App → Permissions → SMS → Allow");
            showSmsPermissionDialog();
            return;
        }

        // Rate-limit emergency SMS to reduce chance of carrier/OS blocking
        long now = System.currentTimeMillis();
        long sinceLast = now - lastEmergencySmsAtMs;
        if (sinceLast < EMERGENCY_SMS_COOLDOWN_MS) {
            long waitMs = EMERGENCY_SMS_COOLDOWN_MS - sinceLast;
            updateLog("Menunggu cooldown SMS " + (waitMs / 1000) + " dtk agar tidak diblokir provider...");
            try {
                Thread.sleep(Math.min(waitMs, 2000)); // brief wait on UI is acceptable here due to small duration
            } catch (InterruptedException ignored) {}
        }
        
        // Clean up dialog and timer first
        if (emergencyDialog != null && emergencyDialog.isShowing()) {
            emergencyDialog.dismiss();
            emergencyDialog = null;
        }
        
        if (countDownTimer != null) {
            countDownTimer.cancel();
            countDownTimer = null;
        }
        
        // Build emergency SMS message based on type
        String message = buildEmergencySmsMessage(emergencyType, location, address);
        
        // Keep message under 160 characters for better delivery
        if (message.length() > 160) {
            // Try to truncate more intelligently
            String[] lines = message.split("\n");
            StringBuilder shortMessage = new StringBuilder();
            int charCount = 0;
            
            for (String line : lines) {
                if (charCount + line.length() + 1 <= 157) { // +1 for newline
                    shortMessage.append(line).append("\n");
                    charCount += line.length() + 1;
                } else {
                    break;
                }
            }
            
            if (shortMessage.length() > 0) {
                message = shortMessage.toString().trim();
            } else {
                // Fallback: just truncate
                message = message.substring(0, 157) + "...";
            }
        }
        
        updateLog("Emergency SMS message (" + message.length() + " chars): " + message);
        
        // Send emergency SMS directly
        try {
            SmsManager sms = SmsManager.getDefault();
            if (sms != null) {
                ArrayList<String> parts = sms.divideMessage(message);
                if (parts != null && parts.size() > 1) {
                    updateLog("Mengirim SMS multipart bagian: " + parts.size());
                    sms.sendMultipartTextMessage(EMERGENCY_NUMBER, null, parts, null, null);
                } else {
                    updateLog("Mengirim SMS single part");
                    sms.sendTextMessage(EMERGENCY_NUMBER, null, message, null, null);
                }
                updateLog("✅ Emergency SMS sent to " + EMERGENCY_NUMBER);
            } else {
                updateLog("❌ SmsManager tidak tersedia");
            }
        } catch (Exception e) {
            updateLog("❌ Gagal kirim emergency SMS: " + e.getMessage());
            Log.e(TAG, "Emergency SMS failed", e);
        }

        // Mark last send time
        lastEmergencySmsAtMs = System.currentTimeMillis();
        
        // Reset emergency state
        isEmergencyActive = false;
    }
    
    private void showSmsPermissionDialog() {
        runOnUiThread(() -> {
            AlertDialog.Builder builder = new AlertDialog.Builder(this);
            builder.setTitle("Izin SMS Diperlukan")
                   .setMessage("Aplikasi VITA memerlukan izin SMS untuk mengirim notifikasi emergency.\n\n" +
                              "Silakan:\n" +
                              "1. Buka Settings\n" +
                              "2. Pilih Apps → VITA App\n" +
                              "3. Pilih Permissions\n" +
                              "4. Aktifkan SMS permission\n\n" +
                              "Atau klik 'Buka Settings' untuk langsung ke pengaturan.")
                   .setPositiveButton("Buka Settings", (dialog, which) -> {
                       try {
                           Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                           intent.setData(android.net.Uri.parse("package:" + getPackageName()));
                           startActivity(intent);
                       } catch (Exception e) {
                           updateLog("Error membuka settings: " + e.getMessage());
                       }
                   })
                   .setNegativeButton("Nanti", (dialog, which) -> {
                       updateLog("User memilih untuk mengatur izin SMS nanti");
                   })
                   .setCancelable(false)
                   .show();
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        if (requestCode == REQ_PERMS) {
            boolean allGranted = true;
            boolean smsDenied = false;
            
            for (int i = 0; i < permissions.length; i++) {
                if (grantResults[i] != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    updateLog("Ditolak: " + permissions[i]);
                    
                    // Check if SMS permission was denied
                    if (permissions[i].equals(Manifest.permission.SEND_SMS)) {
                        smsDenied = true;
                    }
                }
            }
            
            if (allGranted) {
                updateLog("Semua izin telah diberikan. Siap untuk menghubungkan!");
            } else {
                updateLog("Beberapa izin ditolak. Fungsi aplikasi mungkin terbatas.");
                
                // Show special dialog for SMS permission denial
                if (smsDenied) {
                    runOnUiThread(() -> {
                        AlertDialog.Builder builder = new AlertDialog.Builder(this);
                        builder.setTitle("⚠️ Izin SMS Ditolak")
                               .setMessage("Aplikasi VITA memerlukan izin SMS untuk mengirim notifikasi emergency.\n\n" +
                                          "Tanpa izin SMS, aplikasi tidak dapat mengirim SMS otomatis saat emergency terdeteksi.\n\n" +
                                          "Anda dapat mengaktifkan izin SMS nanti di Settings → Apps → VITA App → Permissions.")
                               .setPositiveButton("OK", null)
                               .setNegativeButton("Buka Settings", (dialog, which) -> {
                                   try {
                                       Intent intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                                       intent.setData(android.net.Uri.parse("package:" + getPackageName()));
                                       startActivity(intent);
                                   } catch (Exception e) {
                                       updateLog("Error membuka settings: " + e.getMessage());
                                   }
                               })
                               .show();
                    });
                }
            }
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    
    private void showDeviceListDialog() {
        Log.d(TAG, "Showing device list dialog with " + discoveredDevices.size() + " devices");

        hideConnectionDialog();

        if (discoveredDevices.isEmpty()) {
            showErrorDialog("Tidak Ada Perangkat", "Tidak ada perangkat yang ditemukan. Pastikan perangkat VITA aktif dan coba scan ulang.");
            return;
        }

        runOnUiThread(() -> {
            try {
                AlertDialog.Builder builder = new AlertDialog.Builder(this);
                builder.setTitle("Pilih Perangkat VITA (" + discoveredDevices.size() + " ditemukan)");
            
                // Create custom layout for device list
                View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_device_list, null);
                LinearLayout deviceListContainer = dialogView.findViewById(R.id.deviceListContainer);
                
                // Get sorted device array
                BluetoothDevice[] deviceArray = discoveredDevices.toArray(new BluetoothDevice[0]);
                
                // Sort devices by signal strength (RSSI) - strongest first
                java.util.Arrays.sort(deviceArray, (d1, d2) -> {
                    Integer rssi1 = deviceRssiMap.get(d1.getAddress());
                    Integer rssi2 = deviceRssiMap.get(d2.getAddress());
                    if (rssi1 == null) rssi1 = -100;
                    if (rssi2 == null) rssi2 = -100;
                    return rssi2.compareTo(rssi1); // Descending order (strongest first)
                });
                
                // Create clickable device items
                for (int i = 0; i < deviceArray.length; i++) {
                    BluetoothDevice device = deviceArray[i];
                    String name = device.getName();
                    String address = device.getAddress();
                    
                    // Create device item view
                    View deviceItemView = LayoutInflater.from(this).inflate(R.layout.device_item, null);
                    
                    // Set device icon based on type
                    ImageView deviceIcon = deviceItemView.findViewById(R.id.deviceIcon);
                    TextView deviceName = deviceItemView.findViewById(R.id.deviceName);
                    TextView deviceInfo = deviceItemView.findViewById(R.id.deviceInfo);
                    TextView deviceRssi = deviceItemView.findViewById(R.id.deviceRssi);
                    
                    // Get RSSI value for signal strength
                    Integer rssi = deviceRssiMap.get(address);
                    String rssiText = "";
                    int iconRes = R.drawable.ic_bluetooth_connected;
                    
                    if (rssi != null) {
                        rssiText = rssi + " dBm";
                    } else {
                        rssiText = "Unknown";
                    }
                    
                    // Format device name and set appropriate icon
                    if (name != null && !name.isEmpty()) {
                        if (name.contains("VitaBracelet-01")) {
                            deviceName.setText("🔴 " + name);
                            deviceInfo.setText("VITA Device 1 • " + address);
                            iconRes = R.drawable.ic_bluetooth_connected;
                        } else if (name.contains("VitaBracelet-02")) {
                            deviceName.setText("🔵 " + name);
                            deviceInfo.setText("VITA Device 2 • " + address);
                            iconRes = R.drawable.ic_bluetooth_connected;
                        } else if (name.contains("VitaBracelet") || name.contains("VITA")) {
                            deviceName.setText("🟣 " + name);
                            deviceInfo.setText("VITA Device • " + address);
                            iconRes = R.drawable.ic_bluetooth_connected;
                        } else if (name.contains("ESP32")) {
                            deviceName.setText("🟡 " + name);
                            deviceInfo.setText("ESP32 • " + address);
                            iconRes = R.drawable.ic_bluetooth_connected;
                        } else {
                            deviceName.setText("⚪ " + name);
                            deviceInfo.setText(address);
                            iconRes = R.drawable.ic_bluetooth_connected;
                        }
                    } else {
                        deviceName.setText("⚪ Unknown Device");
                        deviceInfo.setText(address);
                        iconRes = R.drawable.ic_bluetooth_connected;
                    }
                    
                    deviceIcon.setImageResource(iconRes);
                    deviceRssi.setText(rssiText);
                    
                    // Set click listener for device item
                    final int deviceIndex = i;
                    deviceItemView.setOnClickListener(v -> {
                        try {
                            Log.d(TAG, "Device selected: " + deviceIndex + " from " + deviceArray.length + " devices");

                            if (deviceIndex >= 0 && deviceIndex < deviceArray.length) {
                                BluetoothDevice selectedDevice = deviceArray[deviceIndex];
                                String selectedDeviceName = selectedDevice.getName();
                                String deviceAddress = selectedDevice.getAddress();
                                Integer selectedRssi = deviceRssiMap.get(deviceAddress);
                                String rssiInfo = (selectedRssi != null) ? " (Signal: " + selectedRssi + " dBm)" : "";

                                // Determine device type for logging
                                String deviceType = "Unknown";
                                if (selectedDeviceName != null) {
                                    if (selectedDeviceName.contains("VitaBracelet-01")) {
                                        deviceType = "VITA Device 1";
                                        currentDeviceId = "VITA-001";
                                    } else if (selectedDeviceName.contains("VitaBracelet-02")) {
                                        deviceType = "VITA Device 2";
                                        currentDeviceId = "VITA-002";
                                    } else if (selectedDeviceName.contains("VitaBracelet")) {
                                        deviceType = "VITA Device";
                                        currentDeviceId = "VITA-001";
                                    } else if (selectedDeviceName.contains("ESP32")) {
                                        deviceType = "ESP32";
                                        currentDeviceId = "VITA-001";
                                    }
                                }

                                updateLog("Perangkat dipilih manual: " + (selectedDeviceName != null ? selectedDeviceName : "Unknown") + " (" + deviceType + ") - " + deviceAddress + rssiInfo);
                                updateConnectionStatus(getString(R.string.status_connecting), "Menghubungkan ke " + (selectedDeviceName != null ? selectedDeviceName : deviceAddress), R.drawable.ic_bluetooth_connected);
                                
                                // Dismiss dialog and connect
                                if (deviceListDialog != null && deviceListDialog.isShowing()) {
                                    deviceListDialog.dismiss();
                                }
                                connectDevice(selectedDevice);
                            } else {
                                Log.e(TAG, "Invalid device selection index: " + deviceIndex);
                                updateLog("Error: Indeks device tidak valid");
                            }
                        } catch (Exception e) {
                            Log.e(TAG, "Error selecting device", e);
                            updateLog("Error memilih device: " + e.getMessage());
                        }
                    });
                    
                    // Add device item to container
                    deviceListContainer.addView(deviceItemView);
                }
                
                builder.setView(dialogView);
                
                builder.setNegativeButton("BATAL", (dialog, which) -> {
                    updateLog("Pemilihan perangkat dibatalkan");
                    dialog.dismiss();
                    updateButtonText();
                });
                
                builder.setNeutralButton("SCAN ULANG", (dialog, which) -> {
                    updateLog("Memulai scan ulang...");
                    dialog.dismiss();
                    showConnectionDialog();
                    startScan();
                });
                
                builder.setPositiveButton("SCAN MANUAL", (dialog, which) -> {
                    updateLog("Memulai scan manual...");
                    dialog.dismiss();
                    startManualScan();
                });
                
                deviceListDialog = builder.create();
                deviceListDialog.show();

                Log.d(TAG, "Device list dialog shown with " + discoveredDevices.size() + " devices");
            } catch (Exception e) {
                Log.e(TAG, "Error showing device list dialog", e);
                updateLog("Error menampilkan daftar device: " + e.getMessage());
                showErrorDialog("Error", "Gagal menampilkan daftar device. Silakan coba lagi.");
            }
        });
    }

    @Override
    protected void onDestroy() {
        Log.d(TAG, "Activity onDestroy called - cleaning up resources");
        try {
            // Stop scanning if active
            if (scanning && bleScanner != null) {
                bleScanner.stopScan(scanCallback);
                scanning = false;
            }

            // Disconnect and close BLE connection
            if (bluetoothGatt != null) {
                bluetoothGatt.disconnect();
                bluetoothGatt.close();
                bluetoothGatt = null;
            }

            // Cancel timers
            if (countDownTimer != null) {
                countDownTimer.cancel();
                countDownTimer = null;
            }

            if (scanTimeoutTimer != null) {
                scanTimeoutTimer.cancel();
                scanTimeoutTimer = null;
            }

            // Dismiss dialogs
            if (emergencyDialog != null && emergencyDialog.isShowing()) {
                emergencyDialog.dismiss();
                emergencyDialog = null;
            }

            if (connectionDialog != null && connectionDialog.isShowing()) {
                connectionDialog.dismiss();
                connectionDialog = null;
            }

            // Clear device lists
            discoveredDevices.clear();
            deviceRssiMap.clear();

            // Clear acceleration history
            accelerationHistory.clear();

            // Reset flags
            manualScanMode = false;
            isEmergencyActive = false;

            // Unregister SMS receiver
            if (smsReceiver != null) {
                try {
                    unregisterReceiver(smsReceiver);
                } catch (Exception e) {
                    Log.e(TAG, "Error unregistering SMS receiver", e);
                }
            }
            
            // Unregister SMS request receiver
            if (smsRequestReceiver != null) {
                try {
                    unregisterReceiver(smsRequestReceiver);
                } catch (Exception e) {
                    Log.e(TAG, "Error unregistering SMS request receiver", e);
                }
            }

            Log.d(TAG, "Resources cleaned up successfully");
        } catch (Exception e) {
            Log.e(TAG, "Error during cleanup", e);
        }
        super.onDestroy();
    }
}
