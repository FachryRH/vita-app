package com.example.vitaapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.IBinder;
import android.telephony.SmsManager;
import android.util.Log;

import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;

/**
 * Foreground service for reliable SMS sending when app is backgrounded.
 * This service ensures SMS can be sent even if the main activity is not visible.
 */
public class EmergencySmsService extends Service {
    private static final String TAG = "EmergencySmsService";
    private static final String CHANNEL_ID = "VITA_EMERGENCY_CHANNEL";
    private static final int NOTIFICATION_ID = 1001;
    
    // Emergency phone number - CHANGE THIS TO YOUR TEST NUMBER
    private static final String EMERGENCY_NUMBER = "081234567890";

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if ("SEND_EMERGENCY_SMS".equals(action)) {
                String deviceId = intent.getStringExtra("device_id");
                String acceleration = intent.getStringExtra("acceleration");
                sendEmergencySms(deviceId, acceleration);
            }
        }
        
        // Start as foreground service
        startForeground(NOTIFICATION_ID, createNotification());
        
        // Stop service after SMS is sent
        stopSelf();
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "VITA Emergency Service",
                NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Emergency SMS service for VITA device");
            
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification createNotification() {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent, 
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("VITA Emergency Service")
            .setContentText("Monitoring for emergency situations...")
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build();
    }

    private void sendEmergencySms(String deviceId, String acceleration) {
        // Check SMS permission
        if (ActivityCompat.checkSelfPermission(this, android.Manifest.permission.SEND_SMS) 
            != PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "Missing SEND_SMS permission");
            return;
        }

        try {
            String message = "SOS! VITA device detected fall/shock. " +
                           "Device: " + (deviceId != null ? deviceId : "Unknown") + 
                           ", Acceleration: " + (acceleration != null ? acceleration : "Unknown") + 
                           "g. Please check on the user immediately.";
            
            SmsManager smsManager = SmsManager.getDefault();
            smsManager.sendTextMessage(EMERGENCY_NUMBER, null, message, null, null);
            
            Log.d(TAG, "Emergency SMS sent to " + EMERGENCY_NUMBER);
            
            // Update notification to show SMS was sent
            updateNotification("Emergency SMS sent to " + EMERGENCY_NUMBER);
            
        } catch (Exception e) {
            Log.e(TAG, "Failed to send emergency SMS", e);
            updateNotification("Failed to send emergency SMS: " + e.getMessage());
        }
    }

    private void updateNotification(String message) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (manager != null) {
            Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("VITA Emergency Service")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setOngoing(false)
                .setAutoCancel(true)
                .build();
            
            manager.notify(NOTIFICATION_ID, notification);
        }
    }
}
