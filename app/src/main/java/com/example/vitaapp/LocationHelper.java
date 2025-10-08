package com.example.vitaapp;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.util.Log;

import androidx.core.app.ActivityCompat;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class LocationHelper {
    private static final String TAG = "LocationHelper";
    private static final int LOCATION_TIMEOUT_SECONDS = 10;
    
    private Context context;
    private LocationManager locationManager;
    
    public LocationHelper(Context context) {
        this.context = context;
        this.locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
    }
    
    public interface LocationCallback {
        void onLocationReceived(Location location, String address);
        void onLocationError(String error);
    }
    
    public void getCurrentLocation(LocationCallback callback) {
        Log.d(TAG, "Starting location request...");
        
        // Check location permissions
        if (!hasLocationPermissions()) {
            Log.e(TAG, "Location permissions not granted");
            callback.onLocationError("Izin lokasi tidak diberikan");
            return;
        }
        Log.d(TAG, "Location permissions OK");
        
        // Check if location services are enabled
        if (!isLocationEnabled()) {
            Log.e(TAG, "Location services not enabled");
            callback.onLocationError("Layanan lokasi tidak aktif");
            return;
        }
        Log.d(TAG, "Location services enabled");
        
        // Try to get last known location first (fastest)
        Location lastKnownLocation = getLastKnownLocation();
        Log.d(TAG, "Last known location: " + (lastKnownLocation != null ? "Found" : "Not found"));
        
        if (lastKnownLocation != null) {
            Log.d(TAG, "Last known location: " + lastKnownLocation.getLatitude() + ", " + lastKnownLocation.getLongitude());
            Log.d(TAG, "Location age: " + (System.currentTimeMillis() - lastKnownLocation.getTime()) / 1000 + " seconds");
            
            if (isLocationRecent(lastKnownLocation)) {
                Log.d(TAG, "Using recent last known location");
                callback.onLocationReceived(lastKnownLocation, "Lokasi terakhir diketahui");
                return;
            } else {
                Log.d(TAG, "Last known location too old, trying current location");
            }
        }
        
        // If no recent location, try to get current location
        requestCurrentLocation(callback);
    }
    
    private boolean hasLocationPermissions() {
        boolean fineLocation = ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean coarseLocation = ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        return fineLocation || coarseLocation;
    }
    
    private boolean isLocationEnabled() {
        if (locationManager == null) return false;
        
        boolean gpsEnabled = false;
        boolean networkEnabled = false;
        
        try {
            gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            networkEnabled = locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (Exception e) {
            Log.e(TAG, "Error checking location providers", e);
        }
        
        return gpsEnabled || networkEnabled;
    }
    
    private Location getLastKnownLocation() {
        if (locationManager == null) return null;
        
        Location bestLocation = null;
        
        try {
            // Try GPS first
            if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                Location gpsLocation = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                if (gpsLocation != null) {
                    bestLocation = gpsLocation;
                }
            }
            
            // Try network if GPS is not available or older
            if (ActivityCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                Location networkLocation = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                if (networkLocation != null) {
                    if (bestLocation == null || networkLocation.getTime() > bestLocation.getTime()) {
                        bestLocation = networkLocation;
                    }
                }
            }
        } catch (SecurityException e) {
            Log.e(TAG, "Security exception getting last known location", e);
        }
        
        return bestLocation;
    }
    
    private boolean isLocationRecent(Location location) {
        if (location == null) return false;
        
        long timeDiff = System.currentTimeMillis() - location.getTime();
        long maxAge = 30 * 60 * 1000; // 30 minutes (more permissive)
        
        Log.d(TAG, "Location age: " + (timeDiff / 1000) + " seconds, max age: " + (maxAge / 1000) + " seconds");
        return timeDiff < maxAge;
    }
    
    private void requestCurrentLocation(LocationCallback callback) {
        Log.d(TAG, "Requesting current location...");
        
        new Thread(() -> {
            try {
                // Try multiple times to get location with longer wait times
                for (int i = 0; i < 5; i++) {
                    Log.d(TAG, "Location attempt " + (i + 1) + "/5");
                    
                    // Wait longer for GPS to get a fix
                    Thread.sleep(2000);
                    
                    Location currentLocation = getLastKnownLocation();
                    if (currentLocation != null) {
                        Log.d(TAG, "Got location on attempt " + (i + 1));
                        callback.onLocationReceived(currentLocation, "Lokasi saat ini");
                        return;
                    }
                    
                    Log.d(TAG, "No location on attempt " + (i + 1));
                }
                
                // If still no location, try with any location (even old ones)
                Location anyLocation = getLastKnownLocation();
                if (anyLocation != null) {
                    Log.d(TAG, "Using any available location (even if old)");
                    callback.onLocationReceived(anyLocation, "Lokasi tersedia");
                } else {
                    Log.e(TAG, "No location available after 5 attempts");
                    callback.onLocationError("Tidak dapat mendapatkan lokasi");
                }
            } catch (InterruptedException e) {
                Log.e(TAG, "Location request interrupted", e);
                callback.onLocationError("Timeout mendapatkan lokasi");
            }
        }).start();
    }
    
    public String formatLocationForSMS(Location location) {
        if (location == null) {
            return "Lokasi tidak tersedia";
        }
        
        return String.format("Lokasi: %.6f, %.6f", 
            location.getLatitude(), 
            location.getLongitude());
    }
    
    public String getLocationAddress(Location location) {
        if (location == null) {
            return "Lokasi tidak tersedia";
        }
        
        // Try to get full address using Geocoder
        String fullAddress = getFullAddressFromCoordinates(location.getLatitude(), location.getLongitude());
        if (fullAddress != null && !fullAddress.isEmpty()) {
            return fullAddress;
        }
        
        // Fallback to coordinates if geocoding fails
        return String.format("Koordinat: %.6f, %.6f", 
            location.getLatitude(), 
            location.getLongitude());
    }
    
    private String getFullAddressFromCoordinates(double latitude, double longitude) {
        try {
            Geocoder geocoder = new Geocoder(context, Locale.getDefault());
            
            if (!Geocoder.isPresent()) {
                Log.w(TAG, "Geocoder not present");
                return null;
            }
            
            List<Address> addresses = geocoder.getFromLocation(latitude, longitude, 1);
            
            if (addresses != null && !addresses.isEmpty()) {
                Address address = addresses.get(0);
                
                StringBuilder fullAddress = new StringBuilder();
                
                // Build address from most specific to general
                if (address.getThoroughfare() != null) {
                    fullAddress.append(address.getThoroughfare());
                }
                
                if (address.getSubThoroughfare() != null) {
                    if (fullAddress.length() > 0) fullAddress.append(" ");
                    fullAddress.append(address.getSubThoroughfare());
                }
                
                if (address.getSubLocality() != null) {
                    if (fullAddress.length() > 0) fullAddress.append(", ");
                    fullAddress.append(address.getSubLocality());
                }
                
                if (address.getLocality() != null) {
                    if (fullAddress.length() > 0) fullAddress.append(", ");
                    fullAddress.append(address.getLocality());
                }
                
                if (address.getAdminArea() != null) {
                    if (fullAddress.length() > 0) fullAddress.append(", ");
                    fullAddress.append(address.getAdminArea());
                }
                
                if (address.getCountryName() != null) {
                    if (fullAddress.length() > 0) fullAddress.append(", ");
                    fullAddress.append(address.getCountryName());
                }
                
                String result = fullAddress.toString();
                Log.d(TAG, "Full address: " + result);
                return result;
            }
        } catch (IOException e) {
            Log.e(TAG, "Geocoding failed", e);
        } catch (Exception e) {
            Log.e(TAG, "Unexpected error in geocoding", e);
        }
        
        return null;
    }
    
    public String getGoogleMapsLink(Location location) {
        if (location == null) {
            return "Lokasi tidak tersedia";
        }
        
        return String.format("https://maps.google.com/?q=%.6f,%.6f", 
            location.getLatitude(), 
            location.getLongitude());
    }
    
    public String getGoogleMapsShortLink(Location location) {
        if (location == null) {
            return "Lokasi tidak tersedia";
        }
        
        return String.format("https://goo.gl/maps/%.6f,%.6f", 
            location.getLatitude(), 
            location.getLongitude());
    }
}
