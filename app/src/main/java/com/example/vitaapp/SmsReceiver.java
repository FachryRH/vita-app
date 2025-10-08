package com.example.vitaapp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.telephony.SmsMessage;
import android.util.Log;
import android.widget.Toast;

public class SmsReceiver extends BroadcastReceiver {
    private static final String TAG = "SmsReceiver";
    
    // Keywords to trigger acceleration data request
    private static final String[] TRIGGER_KEYWORDS = {
        "accel", "acceleration", "data", "sensor", "vita", "status"
    };
    
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent.getAction().equals("android.provider.Telephony.SMS_RECEIVED")) {
            Bundle bundle = intent.getExtras();
            if (bundle != null) {
                Object[] pdus = (Object[]) bundle.get("pdus");
                if (pdus != null) {
                    for (Object pdu : pdus) {
                        SmsMessage smsMessage = SmsMessage.createFromPdu((byte[]) pdu);
                        String messageBody = smsMessage.getMessageBody();
                        String senderNumber = smsMessage.getOriginatingAddress();
                        
                        Log.d(TAG, "SMS received from: " + senderNumber);
                        Log.d(TAG, "SMS message: " + messageBody);
                        
                        // Check if message contains trigger keywords
                        if (containsTriggerKeyword(messageBody)) {
                            Log.d(TAG, "SMS contains trigger keyword - requesting acceleration data");
                            
                            // Show toast notification
                            Toast.makeText(context, "SMS detected - requesting acceleration data", Toast.LENGTH_SHORT).show();
                            
                            // Send intent to MainActivity to request acceleration data
                            Intent requestIntent = new Intent("com.example.vitaapp.REQUEST_ACCEL_DATA");
                            requestIntent.putExtra("sender", senderNumber);
                            requestIntent.putExtra("message", messageBody);
                            context.sendBroadcast(requestIntent);
                        }
                    }
                }
            }
        }
    }
    
    private boolean containsTriggerKeyword(String message) {
        if (message == null) return false;
        
        String lowerMessage = message.toLowerCase();
        for (String keyword : TRIGGER_KEYWORDS) {
            if (lowerMessage.contains(keyword.toLowerCase())) {
                return true;
            }
        }
        return false;
    }
}
