package com.ermcomm.fleettrack;

import android.Manifest;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.TextView;

import org.osmdroid.config.Configuration;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;

import java.io.File;
import java.text.DateFormat;
import java.util.Date;

public class MainActivity extends android.app.Activity {
    private static final int LOCATION_PERMISSION_REQUEST = 1;
    private static final long LOCATION_TIMEOUT_MS = 30000;

    private MapView map;
    private TextView status;
    private TextView details;
    private LocationManager locationManager;
    private Location lastLocation;
    private boolean locating;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> {
        stopLocationUpdates();
        status.setText(R.string.location_unavailable);
    };
    private final LocationListener listener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            long ageNanos = SystemClock.elapsedRealtimeNanos() - location.getElapsedRealtimeNanos();
            if (!locating || ageNanos < 0 || ageNanos > LOCATION_TIMEOUT_MS * 1000000L) {
                return;
            }
            stopLocationUpdates();
            showLocation(location);
            status.setText(R.string.location_found);
        }

        @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        @Override public void onProviderEnabled(String provider) { }
        @Override public void onProviderDisabled(String provider) { }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Configuration.getInstance().setUserAgentValue(getPackageName());
        Configuration.getInstance().setOsmdroidTileCache(new File(getCacheDir(), "map-tiles"));
        setContentView(R.layout.activity_main);
        status = findViewById(R.id.status);
        details = findViewById(R.id.location_details);
        map = findViewById(R.id.map);
        map.setMultiTouchControls(true);
        map.getController().setZoom(2.0);
        map.getController().setCenter(new GeoPoint(0.0, 0.0));
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        findViewById(R.id.get_location).setOnClickListener(v -> requestLocation());

        if (savedInstanceState != null) {
            Location location = savedInstanceState.getParcelable("location");
            if (location != null) {
                showLocation(location);
                status.setText(R.string.location_found);
            }
        }
    }

    private void requestLocation() {
        stopLocationUpdates();
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION_PERMISSION_REQUEST);
            return;
        }
        startLocationUpdates();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                           int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                startLocationUpdates();
            } else {
                status.setText(R.string.permission_denied);
            }
        }
    }

    private void startLocationUpdates() {
        boolean fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean requested = false;
        try {
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0, 0, listener, Looper.getMainLooper());
                requested = true;
            }
            if (fine && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0, 0, listener, Looper.getMainLooper());
                requested = true;
            }
        } catch (SecurityException | IllegalArgumentException e) {
            stopLocationUpdates();
            status.setText(R.string.location_unavailable);
            return;
        }
        if (requested) {
            locating = true;
            status.setText(R.string.locating);
            handler.postDelayed(timeout, LOCATION_TIMEOUT_MS);
        } else {
            status.setText(R.string.location_disabled);
        }
    }

    private void stopLocationUpdates() {
        handler.removeCallbacks(timeout);
        if (locationManager != null) {
            locationManager.removeUpdates(listener);
        }
        locating = false;
    }

    private void showLocation(Location location) {
        lastLocation = location;
        details.setText(getString(R.string.location_details, location.getLatitude(),
                location.getLongitude(), DateFormat.getDateTimeInstance().format(new Date(location.getTime()))));
        GeoPoint point = new GeoPoint(location.getLatitude(), location.getLongitude());
        map.getOverlays().clear();
        Marker marker = new Marker(map);
        marker.setPosition(point);
        marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
        map.getOverlays().add(marker);
        map.getController().setZoom(16.0);
        map.getController().setCenter(point);
        map.invalidate();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (lastLocation != null) {
            outState.putParcelable("location", lastLocation);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        map.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (locating) {
            stopLocationUpdates();
            status.setText(R.string.location_cancelled);
        }
        map.onPause();
    }
}
