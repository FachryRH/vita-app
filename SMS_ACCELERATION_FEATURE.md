# SMS-Triggered Acceleration Data Feature

## Overview
This feature allows the VITA bracelet to send acceleration data via SMS when an SMS containing specific keywords is received by the Android app.

## How It Works

### 1. SMS Detection
- The Android app listens for incoming SMS messages
- When an SMS contains trigger keywords (`accel`, `acceleration`, `data`, `sensor`, `vita`, `status`), it triggers the acceleration data request

### 2. BLE Command
- The Android app sends a BLE command `{"cmd":"get_accel"}` to the ESP32 device
- The ESP32 receives this command through a new BLE characteristic

### 3. Data Response
- The ESP32 reads current acceleration data from the MPU6050 sensor
- It sends back the data in JSON format via BLE notification
- The Android app receives the data and formats it for SMS

### 4. SMS Transmission
- The formatted acceleration data is sent via SMS to the emergency contact number

## Implementation Details

### Android App Changes

#### 1. AndroidManifest.xml
- Added `RECEIVE_SMS` permission
- Added `SmsReceiver` broadcast receiver with high priority

#### 2. SmsReceiver.java (New File)
- Broadcast receiver that listens for incoming SMS
- Filters SMS based on trigger keywords
- Sends broadcast intent to MainActivity when trigger detected

#### 3. MainActivity.java
- Added `smsRequestReceiver` to handle SMS-triggered requests
- Added `requestAccelerationDataFromDevice()` method to send BLE commands
- Added `handleAccelerationData()` method to process acceleration responses
- Added `sendAccelerationDataSms()` method to send formatted data via SMS
- Modified BLE characteristic handling to support "accel" message type

### ESP32 Changes

#### 1. New BLE Characteristic
- Added `CHAR_UUID_COMMAND` for receiving commands from Android app
- Added `CommandCallbacks` class to handle incoming commands

#### 2. Command Processing
- Added `handleCommand()` method to parse JSON commands
- Added `sendAccelerationDataResponse()` method to send current sensor data
- Added green LED blink to indicate command received

#### 3. Dependencies
- Added `ArduinoJson` library for JSON parsing
- Added `#include <ArduinoJson.h>`

## Usage Instructions

### 1. Setup
1. Flash the updated ESP32 code to your device
2. Install the updated Android app
3. Grant SMS permissions when prompted

### 2. Testing
1. Connect the Android app to the ESP32 device via BLE
2. Send an SMS to the phone with the Android app containing keywords like:
   - "accel"
   - "acceleration" 
   - "data"
   - "sensor"
   - "vita"
   - "status"

### 3. Expected Behavior
1. Android app detects SMS with trigger keyword
2. Shows toast notification "SMS detected - requesting acceleration data"
3. Sends BLE command to ESP32
4. ESP32 blinks green LED 3 times
5. ESP32 sends current acceleration data via BLE
6. Android app receives data and sends formatted SMS to emergency contact

## SMS Format
The SMS will contain:
```
Data Akselerasi VITA:
Device: VITA-001
Waktu: 25/12/2024 14:30:15
Akselerasi: 1.234g
X: 0.123g, Y: 0.456g, Z: 1.100g
```

## Troubleshooting

### Common Issues
1. **SMS not detected**: Check if SMS permissions are granted
2. **BLE command not sent**: Ensure device is connected via BLE
3. **No response from ESP32**: Check if ESP32 code is updated with command handling
4. **SMS not sent**: Check if emergency contact number is configured

### Debug Information
- Check Android app logs for SMS detection and BLE communication
- Check ESP32 serial output for command reception and data transmission
- Green LED blink on ESP32 indicates command was received

## Security Considerations
- SMS trigger keywords are simple text matching
- No authentication required for SMS commands
- Consider adding authentication if security is a concern
- Emergency contact number should be configured securely

## Future Enhancements
1. Add authentication to SMS commands
2. Support multiple trigger keywords
3. Add timestamp validation
4. Support different data types (gyroscope, temperature, etc.)
5. Add rate limiting for SMS commands
