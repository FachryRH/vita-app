// src/main.cpp - ESP32 (Arduino framework) MPU6050 + BLE notify + SMS-triggered acceleration data
#include <Arduino.h>
#include <Wire.h>
#include <MPU6050_light.h>
#include <NimBLEDevice.h>
#include <esp_sleep.h>
#include <driver/gpio.h>
#include <esp32c3/rom/gpio.h>
#include <esp32c3/rom/ets_sys.h>
#include <hal/gpio_ll.h>
#include <ArduinoJson.h>

#define SDA_PIN 4
#define SCL_PIN 5
// LED builtin ESP32-C3 disabled - not used
// #define LED_BUILTIN 8  // LED onboard ESP32-C3 di GPIO 8
#define RGB_R_PIN 6
#define RGB_G_PIN 7
#define RGB_B_PIN 20
#define PANIC_BUTTON_PIN 9
#define POWER_BUTTON_PIN 10
// NOTE: For wake up to work, timer wake-up is used (5 seconds automatic wake-up)
// since GPIO wake-up is not available in ESP32-C3 Arduino framework. GPIO10 is used for power button logic.
// - Power button (GPIO10): 5-second hold to enter sleep
// - Timer: Automatic wake-up after 5 seconds
// See enterDeepSleep() function for more details.

// BLE UUIDs (kamu boleh ganti)
#define SERVICE_UUID        "12345678-1234-5678-1234-56789abcdef0"
#define CHAR_UUID_NOTIFY    "12345678-1234-5678-1234-56789abcdef1"
#define CHAR_UUID_COMMAND   "12345678-1234-5678-1234-56789abcdef2"  // New command characteristic

const char* DEVICE_NAME = "VitaBracelet-01";

// Thresholds & timing (tweak saat pengujian)
const float THRESHOLD_G = 3.0f;    // ambang dalam satuan g (1g ~= 9.8 m/s^2) - diturunkan untuk testing
const int SAMPLE_MS = 25;          // sampling tiap 25 ms - lebih cepat untuk testing
const int DEBOUNCE_MS = 500;      // setelah trigger, tunggu 0.5 detik sebelum trigger lagi - dikurangi untuk testing
const int ACCEL_REPORT_MS = 1000;  // kirim data akselerasi setiap 1 detik (opsional)

// Function declarations
void setupBLE();
void sendNotify(const String &payload);
void sendPanicMessage();
void sendAccelData(float ax, float ay, float az, float mag);
void enterDeepSleep();
void checkPowerButton();
void setRGBLed(bool red, bool green, bool blue);
void blinkRedLed(int times, int onMs, int offMs);
void blinkGreenLed(int times, int onMs, int offMs);
void turnOffRGBLed();
void handleCommand(const String &command);
void sendAccelerationDataResponse();

// Globals
MPU6050 mpu(Wire);
unsigned long lastTrigger = 0;
unsigned long lastPanicTrigger = 0;
unsigned long lastAccelReport = 0;
bool panicButtonPressed = false;
unsigned long powerButtonPressTime = 0;
bool powerButtonPressed = false;
const unsigned long POWER_BUTTON_HOLD_TIME = 5000; // Hold for 5 seconds to power off (longer to avoid accidental trigger)
unsigned long ledOffTime = 0;
bool ledShouldTurnOff = false;

// BLE objects
NimBLEServer* pServer = nullptr;
NimBLEService* pService = nullptr;
NimBLECharacteristic* pNotifyChar = nullptr;
NimBLECharacteristic* pCommandChar = nullptr;  // New command characteristic
bool deviceConnected = false;

class ServerCallbacks: public NimBLEServerCallbacks {
  void onConnect(NimBLEServer* pServer, ble_gap_conn_desc* desc) {
    deviceConnected = true;
    Serial.println("BLE: Client connected");
  }
  void onDisconnect(NimBLEServer* pServer) {
    deviceConnected = false;
    Serial.println("BLE: Client disconnected");
    // start advertising again
    NimBLEDevice::startAdvertising();
  }
};

// New callback class for command characteristic
class CommandCallbacks: public NimBLECharacteristicCallbacks {
  void onWrite(NimBLECharacteristic *pCharacteristic) {
    std::string value = pCharacteristic->getValue();
    if (value.length() > 0) {
      String command = String(value.c_str());
      Serial.println("Command received: " + command);
      handleCommand(command);
    }
  }
};

void setupBLE() {
  NimBLEDevice::init(DEVICE_NAME);
  pServer = NimBLEDevice::createServer();
  pServer->setCallbacks(new ServerCallbacks());

  pService = pServer->createService(SERVICE_UUID);
  
  // Notification characteristic (existing)
  pNotifyChar = pService->createCharacteristic(
      CHAR_UUID_NOTIFY,
      NIMBLE_PROPERTY::NOTIFY
  );

  // Command characteristic (new)
  pCommandChar = pService->createCharacteristic(
      CHAR_UUID_COMMAND,
      NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_NR
  );
  pCommandChar->setCallbacks(new CommandCallbacks());

  pService->start();
  NimBLEAdvertising* pAdv = NimBLEDevice::getAdvertising();
  pAdv->addServiceUUID(SERVICE_UUID);
  pAdv->setScanResponse(true);
  pAdv->start();
  Serial.println("BLE advertising started with command characteristic");
}

void setup() {
  Serial.begin(115200);
  delay(100);

  // I2C init with custom pins
  Wire.begin(SDA_PIN, SCL_PIN);

  // LED builtin ESP32 disabled - not used
  Serial.println("LED builtin ESP32 disabled, RGB LED enabled");
  
  // RGB LED init
  pinMode(RGB_R_PIN, OUTPUT);
  pinMode(RGB_G_PIN, OUTPUT);
  pinMode(RGB_B_PIN, OUTPUT);
  turnOffRGBLed();  // Turn all LEDs OFF initially
  
  // Simple LED RGB test - just one red flash to confirm it works
  Serial.println("LED: Testing RED flash");
  setRGBLed(true, false, false);  // Red ON
  delay(200);
  turnOffRGBLed();
  delay(200);
  Serial.println("LED: RGB test completed - LED should be OFF now");
  
  // Panic button init
  pinMode(PANIC_BUTTON_PIN, INPUT_PULLUP);
  Serial.printf("Panic button initialized on GPIO%d\n", PANIC_BUTTON_PIN);
  
  // Power button init
  pinMode(POWER_BUTTON_PIN, INPUT_PULLUP);
  Serial.printf("Power button initialized on GPIO%d\n", POWER_BUTTON_PIN);

  // MPU init
  Serial.println("Init MPU6050...");
  byte status = mpu.begin();
  if (status != 0) {
    Serial.print("MPU init error, status = ");
    Serial.println(status);
    Serial.println("Periksa koneksi I2C (SDA,SCL,VCC,GND)");
    Serial.println("Periksa koneksi I2C (SDA,SCL,VCC,GND)");
    Serial.println("LED: MPU error - blinking red LED continuously");
    while (1) { 
      setRGBLed(true, false, false); delay(200);  // Red ON
      turnOffRGBLed(); delay(200);  // All OFF
    }
  }
  // quick gyro calibration (library version may vary — no arg)
  mpu.calcGyroOffsets();
  Serial.println("MPU ready.");

  // BLE setup
  setupBLE();
}

void sendNotify(const String &payload) {
  Serial.printf("Attempting to send BLE notify - Connected: %s, Char: %s\n", 
                deviceConnected ? "YES" : "NO", 
                pNotifyChar ? "YES" : "NO");
  
  if (deviceConnected && pNotifyChar) {
    pNotifyChar->setValue((uint8_t*)payload.c_str(), payload.length());
    pNotifyChar->notify(true);
    Serial.print("BLE notify sent: ");
    Serial.println(payload);
  } else {
    Serial.println("BLE notify: no client connected or characteristic not available");
  }
}

void handleCommand(const String &command) {
  Serial.println("Processing command: " + command);
  
  // Parse JSON command
  DynamicJsonDocument doc(1024);
  DeserializationError error = deserializeJson(doc, command);
  
  if (error) {
    Serial.println("Failed to parse command JSON: " + String(error.c_str()));
    return;
  }
  
  if (doc.containsKey("cmd")) {
    String cmd = doc["cmd"].as<String>();
    Serial.println("Command type: " + cmd);
    
    if (cmd == "get_accel") {
      Serial.println("SMS-triggered acceleration data request received");
      // Blink green LED to indicate command received
      blinkGreenLed(3, 200, 100);
      // Send current acceleration data
      sendAccelerationDataResponse();
    } else {
      Serial.println("Unknown command: " + cmd);
    }
  } else {
    Serial.println("Command missing 'cmd' field");
  }
}

void sendAccelerationDataResponse() {
  // Get current acceleration data
  mpu.update();
  float ax = mpu.getAccX();
  float ay = mpu.getAccY();
  float az = mpu.getAccZ();
  float mag = sqrt(ax*ax + ay*ay + az*az);
  
  // Prepare acceleration data JSON payload
  String payload = "{";
  payload += "\"t\":\"accel\",";
  payload += "\"ts\":" + String(millis()) + ",";
  payload += "\"id\":\"VITA-001\",";
  payload += "\"a\":" + String(mag, 3) + ",";  // Total magnitude
  payload += "\"ax\":" + String(ax, 3) + ",";  // X-axis acceleration
  payload += "\"ay\":" + String(ay, 3) + ",";  // Y-axis acceleration
  payload += "\"az\":" + String(az, 3);        // Z-axis acceleration
  payload += "}";
  
  Serial.println("Sending acceleration data response: " + payload);
  
  // Send BLE notify
  sendNotify(payload);
}

void sendPanicMessage() {
  unsigned long now = millis();
  
  // Debounce panic button (1 second)
  if (now - lastPanicTrigger > 1000) {
    lastPanicTrigger = now;
    Serial.println("*** PANIC BUTTON PRESSED ***");
    
    // Blink red LED rapidly for panic indication
    Serial.println("LED: Panic button pressed - blinking red LED rapidly");
    // Test LED langsung untuk memastikan terlihat
    for (int i = 0; i < 10; i++) {
      setRGBLed(true, false, false);  // Red ON
      delay(100);
      turnOffRGBLed();
      delay(100);
    }
    Serial.println("LED: Panic button LED test completed");
    
    // Prepare panic JSON payload
    String payload = "{";
    payload += "\"t\":\"panic\",";
    payload += "\"ts\":" + String(now) + ",";
    payload += "\"id\":\"VITA-001\",";
    payload += "\"msg\":\"Emergency panic button activated\"";
    payload += "}";
    
    // Send BLE notify
    sendNotify(payload);
  }
}

void sendAccelData(float ax, float ay, float az, float mag) {
  unsigned long now = millis();
  
  // Prepare acceleration data JSON payload
  String payload = "{";
  payload += "\"t\":\"accel\",";
  payload += "\"ts\":" + String(now) + ",";
  payload += "\"id\":\"VITA-001\",";
  payload += "\"ax\":" + String(ax, 3) + ",";  // X-axis acceleration
  payload += "\"ay\":" + String(ay, 3) + ",";  // Y-axis acceleration
  payload += "\"az\":" + String(az, 3) + ",";  // Z-axis acceleration
  payload += "\"mag\":" + String(mag, 3);      // Total magnitude
  payload += "}";
  
  // Send BLE notify
  sendNotify(payload);
}

void blinkLedOnce(int ms) {
  // Legacy function - now uses RGB LED
  setRGBLed(true, false, false);  // Red
  delay(ms);
  turnOffRGBLed();
}

void setRGBLed(bool red, bool green, bool blue) {
  // Menggunakan LED RGB yang sebenarnya
  Serial.printf("LED: Setting RGB - R:%s G:%s B:%s\n", 
                red ? "ON" : "OFF", 
                green ? "ON" : "OFF", 
                blue ? "ON" : "OFF");
  
  // LED RGB (active-high, jadi HIGH = ON, LOW = OFF)
  digitalWrite(RGB_R_PIN, red ? HIGH : LOW);    // Red
  digitalWrite(RGB_G_PIN, green ? HIGH : LOW);  // Green
  digitalWrite(RGB_B_PIN, blue ? HIGH : LOW);   // Blue
  
  // LED builtin ESP32 disabled - not used
  // if (red || green || blue) {
  //   digitalWrite(LED_BUILTIN, HIGH);  // LED onboard ON jika ada warna
  // } else {
  //   digitalWrite(LED_BUILTIN, LOW);   // LED onboard OFF jika semua mati
  // }
}

void blinkRedLed(int times, int onMs, int offMs) {
  Serial.printf("LED: Blinking red %d times (on:%dms, off:%dms)\n", times, onMs, offMs);
  for (int i = 0; i < times; i++) {
    setRGBLed(true, false, false);  // Red ON
    delay(onMs);
    turnOffRGBLed();
    if (i < times - 1) delay(offMs);  // Don't delay after last blink
  }
  Serial.println("LED: Red blinking completed");
}

void blinkGreenLed(int times, int onMs, int offMs) {
  Serial.printf("LED: Blinking green %d times (on:%dms, off:%dms)\n", times, onMs, offMs);
  for (int i = 0; i < times; i++) {
    setRGBLed(false, true, false);  // Green ON
    delay(onMs);
    turnOffRGBLed();
    if (i < times - 1) delay(offMs);  // Don't delay after last blink
  }
  Serial.println("LED: Green blinking completed");
}

void turnOffRGBLed() {
  Serial.println("LED: Turning off all LEDs");
  setRGBLed(false, false, false);
}

// Charging detection functions removed - not reliable without proper hardware detection
// These functions were causing LED to always blink green because isCharging() always returned true
// 
// To implement proper charging detection, you would need:
// 1. Hardware voltage divider to read battery voltage
// 2. Charging status pin from battery management IC
// 3. USB power detection circuit
//
// For now, LED will only be used for:
// - Shock detection (red blink)
// - Panic button (red blink) 
// - Power button feedback (red blink)
// - MPU error (red blink)
// - SMS command received (green blink)

void enterDeepSleep() {
  Serial.println("Entering deep sleep mode...");

  // Send shutdown notification before sleep
  String payload = "{";
  payload += "\"t\":\"shutdown\",";
  payload += "\"ts\":" + String(millis()) + ",";
  payload += "\"id\":\"VITA-001\",";
  payload += "\"msg\":\"Device entering deep sleep mode\"";
  payload += "}";
  sendNotify(payload);

  // Blink red LED to indicate shutdown
  Serial.println("LED: Shutdown sequence - blinking red LED");
  for (int i = 0; i < 3; i++) {
    setRGBLed(true, false, false);  // Red ON
    delay(200);
    turnOffRGBLed();
    delay(100);
  }

  // Turn off LED
  Serial.println("LED: Shutdown - turning off LED");
  turnOffRGBLed();

  // Reset power button state
  powerButtonPressed = false;
  powerButtonPressTime = 0;
  ledShouldTurnOff = false;
  ledOffTime = 0;

  // Configure power button as wake up source
  Serial.printf("Configuring GPIO%d as wake up source...\n", POWER_BUTTON_PIN);

// ESP32-C3: Use timer wake up for light sleep
// GPIO wake-up not available in ESP32-C3 Arduino framework
// Using timer wake-up (5 seconds) instead

// NOTE: GPIO10 (POWER_BUTTON_PIN) is used for detecting button presses during normal operation
//       Timer wake-up is used for waking up from light sleep (after 5 seconds)
Serial.println("ESP32-C3: Using timer wake-up (5 seconds) - GPIO wake-up not available");

  // Configure timer wake-up for ESP32-C3 (GPIO wake-up not available)
  Serial.println("ESP32-C3 GPIO wake-up not available in Arduino framework");
  Serial.println("Using timer wake-up instead (5 seconds)...");

  // Enable timer wake-up for 5 seconds as fallback
  esp_sleep_enable_timer_wakeup(5 * 1000000); // 5 seconds in microseconds

  Serial.println("Timer wake-up configured (will wake up after 5 seconds)");

  // Disable BLE before sleep to save power
  if (pServer) {
    pServer->disconnect(0); // Disconnect all clients
    NimBLEDevice::deinit(true); // Deinitialize BLE stack
    Serial.println("BLE disabled for deep sleep");
  }

  Serial.println("Entering light sleep now...");
  Serial.println("Device will automatically wake up after 5 seconds");
  Serial.printf("Note: Power button (GPIO%d) puts device to sleep, timer wakes it up\n", POWER_BUTTON_PIN);
  Serial.flush(); // Ensure all serial output is sent

  // Use light sleep instead of deep sleep for better compatibility
  // Light sleep keeps RAM content but stops CPU and most peripherals
  esp_light_sleep_start();

  // Code after this point won't execute unless there's an error
  Serial.println("ERROR: Light sleep failed!");
  Serial.flush();
}

void checkPowerButton() {
  static unsigned long lastButtonCheck = 0;
  static bool lastButtonState = HIGH;

  // Debounce power button reads
  if (millis() - lastButtonCheck >= 50) {
    lastButtonCheck = millis();
    bool currentButtonState = digitalRead(POWER_BUTTON_PIN);

    if (currentButtonState != lastButtonState) {
      lastButtonState = currentButtonState;

      if (currentButtonState == LOW) { // Button pressed
        if (!powerButtonPressed) {
          powerButtonPressed = true;
          powerButtonPressTime = millis();
          Serial.println("Power button pressed - hold for 5 seconds to power off");
          // Single red LED blink to indicate power button press
          Serial.println("LED: Power button pressed - red LED ON");
          setRGBLed(true, false, false);  // Red ON
          ledOffTime = millis() + 1000;  // Turn off after 1 second
          ledShouldTurnOff = true;
        }
      } else { // Button released
        if (powerButtonPressed) {
          unsigned long holdTime = millis() - powerButtonPressTime;

          if (holdTime < 1000) { // Short press - just turn off LED
            powerButtonPressed = false;
            Serial.println("Power button released (short press)");
            Serial.println("LED: Power button released - turning off LED");
            turnOffRGBLed();
          } else { // Long press - keep state for hold time checking
            Serial.println("Power button released after long press");
            // Keep powerButtonPressed = true to continue hold time checking
          }
        }
      }
    }
  }

  // Check if button is still pressed and held for required time
  if (powerButtonPressed && digitalRead(POWER_BUTTON_PIN) == LOW) {
    unsigned long holdTime = millis() - powerButtonPressTime;

    if (holdTime >= POWER_BUTTON_HOLD_TIME) {
      Serial.println("Power button held long enough - entering sleep mode");
      enterDeepSleep();
    } else if (holdTime >= 1000) {
      // Show progress with red LED after 1 second (blink every 500ms)
      if (holdTime % 500 < 250) { // Blink every 500ms for 250ms
        setRGBLed(true, false, false);   // Red ON
      } else {
        turnOffRGBLed();  // Turn OFF
      }
    }
  }
}

void loop() {
  static unsigned long lastSample = 0;
  static unsigned long lastDebug = 0;
  static bool wasCharging = false;
  unsigned long now = millis();

  // Charging LED functionality removed - not reliable without proper hardware detection
  // LED will only be used for:
  // - Shock detection (red blink)
  // - Panic button (red blink)
  // - Power button feedback (red blink)
  // - MPU error (red blink)
  // - SMS command received (green blink)

  // Handle LED turn-off timing (non-blocking)
  if (ledShouldTurnOff && now >= ledOffTime) {
    Serial.println("LED: Auto turn-off triggered");
    turnOffRGBLed();  // Turn OFF
    ledShouldTurnOff = false;
  }

  // Don't auto-turn-off LED if power button is still pressed (for hold feedback)
  if (powerButtonPressed && digitalRead(POWER_BUTTON_PIN) == LOW) {
    unsigned long holdTime = now - powerButtonPressTime;
    if (holdTime >= 1000 && holdTime < POWER_BUTTON_HOLD_TIME) {
      // Keep LED feedback active during hold period
      ledShouldTurnOff = false;
    }
  }

  // Debug button states every 2 seconds
  if (now - lastDebug >= 2000) {
    lastDebug = now;
    Serial.printf("DEBUG - Panic Button: %s, Power Button: %s\n", 
                  digitalRead(PANIC_BUTTON_PIN) == LOW ? "PRESSED" : "RELEASED",
                  digitalRead(POWER_BUTTON_PIN) == LOW ? "PRESSED" : "RELEASED");
    
    // Simple LED test every 30 seconds - just one red flash
    static int ledTestCounter = 0;
    ledTestCounter++;
    if (ledTestCounter >= 15) {  // Setiap 30 detik (15 x 2 detik)
      ledTestCounter = 0;
      Serial.println("LED: Auto test - single red flash");
      setRGBLed(true, false, false);  // Red ON
      delay(100);
      turnOffRGBLed();
      delay(100);
    }
  }

  // Check power button (highest priority)
  checkPowerButton();

  // Check panic button (higher priority)
  if (digitalRead(PANIC_BUTTON_PIN) == LOW) {
    if (!panicButtonPressed) {
      panicButtonPressed = true;
      Serial.println("*** PANIC BUTTON DETECTED ***");
      Serial.println("LED: Panic button detected - immediate LED test");
      // Test LED langsung untuk memastikan terlihat
      for (int i = 0; i < 3; i++) {
        setRGBLed(true, false, false);  // Red ON
        delay(100);
        turnOffRGBLed();
        delay(100);
      }
      sendPanicMessage();
    }
  } else {
    panicButtonPressed = false;
  }

  // sampling interval
  if (now - lastSample >= SAMPLE_MS) {
    lastSample = now;
    mpu.update();

    // get accelerations in g (MPU6050_light returns g)
    float ax = mpu.getAccX();
    float ay = mpu.getAccY();
    float az = mpu.getAccZ();
    
    // Calculate magnitude of acceleration vector (in g units)
    // This represents the total acceleration magnitude
    float mag = sqrt(ax*ax + ay*ay + az*az);

    // Debug output setiap 0.5 detik untuk mengurangi spam
    static unsigned long lastAccelDebug = 0;
    if (now - lastAccelDebug >= 500) {
      lastAccelDebug = now;
      Serial.printf("ax: %.3fg ay: %.3fg az: %.3fg |a|: %.3fg\n", ax, ay, az, mag);
    }

    // Kirim data akselerasi berkala (opsional - uncomment jika diperlukan)
    // if (now - lastAccelReport >= ACCEL_REPORT_MS) {
    //   lastAccelReport = now;
    //   sendAccelData(ax, ay, az, mag);
    //   Serial.println("Sent periodic acceleration data");
    // }

    // detect threshold crossing and debounce
    if (mag > THRESHOLD_G) {
      Serial.printf("*** SHOCK THRESHOLD EXCEEDED: |a|=%.3fg (threshold=%.1fg) ***\n", mag, THRESHOLD_G);
      Serial.println("LED: Shock threshold exceeded - LED should blink soon");
      // Test LED langsung untuk threshold exceeded
      setRGBLed(true, false, false);  // Red ON
      delay(50);
      turnOffRGBLed();
      if (now - lastTrigger > DEBOUNCE_MS) {
        lastTrigger = now;
        Serial.printf("*** SHOCK DETECTED: |a|=%.3fg ***\n", mag);
        Serial.printf("Acceleration components: ax=%.3fg, ay=%.3fg, az=%.3fg\n", ax, ay, az);

        // blink red LED as immediate feedback for shock detection
        Serial.println("LED: Shock detected - blinking red LED");
        // Test LED langsung untuk memastikan terlihat
        for (int i = 0; i < 5; i++) {
          setRGBLed(true, false, false);  // Red ON
          delay(200);
          turnOffRGBLed();
          delay(200);
        }
        Serial.println("LED: Shock detection LED test completed");

        // prepare JSON payload with all required fields including individual acceleration components
        String payload = "{";
        payload += "\"t\":\"shock\",";
        payload += "\"ts\":" + String(now) + ",";
        payload += "\"id\":\"VITA-001\",";
        payload += "\"a\":" + String(mag, 3) + ",";  // Total magnitude
        payload += "\"ax\":" + String(ax, 3) + ",";  // X-axis acceleration
        payload += "\"ay\":" + String(ay, 3) + ",";  // Y-axis acceleration
        payload += "\"az\":" + String(az, 3);        // Z-axis acceleration
        payload += "}";
        
        // Debug: Print the complete JSON payload
        Serial.print("JSON Payload: ");
        Serial.println(payload);

        // send BLE notify (if connected)
        sendNotify(payload);
      } else {
        Serial.printf("Trigger suppressed (debounce) - last trigger: %lu ms ago\n", now - lastTrigger);
        Serial.println("LED: Shock detected but suppressed by debounce");
      }
    }
  }

  // small delay to yield
  delay(1);
}
