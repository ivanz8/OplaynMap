package com.offlinegnss.navigator;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import com.offlinegnss.navigator.offline.OfflineAreas;
import org.maplibre.android.geometry.LatLngBounds;
import org.maplibre.android.offline.OfflineRegion;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import com.google.android.gms.common.ConnectionResult;
import com.google.android.gms.common.GoogleApiAvailability;
import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.content.SharedPreferences;
import com.offlinegnss.navigator.ui.GpsWaitState;
import org.maplibre.android.annotations.IconFactory;
import android.util.Log;
import android.view.GestureDetector;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import androidx.core.view.WindowCompat;
import com.google.android.material.snackbar.Snackbar;
import android.view.ViewGroup;
import android.widget.Button;
import android.graphics.PointF;
import androidx.activity.OnBackPressedCallback;
import com.google.android.material.slider.Slider;
import com.offlinegnss.navigator.ui.AreaCircleView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.graphhopper.GHRequest;
import com.graphhopper.GHResponse;
import com.graphhopper.GraphHopper;
import com.graphhopper.ResponsePath;
import com.graphhopper.config.CHProfile;
import com.graphhopper.config.Profile;
import com.graphhopper.util.PointList;

import com.offlinegnss.navigator.gnss.GnssPositionEngine;
import com.offlinegnss.navigator.gnss.PositionEstimate;
import com.offlinegnss.navigator.gnss.SatelliteObservation;
import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.location.LocationComponent;
import org.maplibre.android.location.LocationComponentActivationOptions;
import org.maplibre.android.location.LocationComponentOptions;
import org.maplibre.android.location.modes.CameraMode;
import org.maplibre.android.location.modes.RenderMode;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.OnMapReadyCallback;
import org.maplibre.android.maps.Style;
import org.maplibre.android.annotations.Marker;
import org.maplibre.android.annotations.MarkerOptions;
import org.maplibre.android.annotations.Polyline;
import org.maplibre.android.annotations.PolylineOptions;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity implements OnMapReadyCallback, LocationListener {
    private static final int LOCATION_PERMISSION_REQUEST = 4;
    
    private MapView mapView;
    private MapLibreMap map;
    private Style activeMapStyle;
    private TextView coordinatesText, bearingText;
    private ProgressBar loadingBar;
    private View navHeader, bottomPanel;
    private Button goButton, routeTypeButton, layerButton;
    private View locateButton;
    private TextView pinText, areaInfoText;
    private AreaCircleView areaCircle;
    private View areaPanel;
    private Slider areaSlider;
    private boolean areaSelectMode = false;
    private double areaRadiusKm = 5;
    private int topInsetPx = 0;
    private Marker selectedMarker;
    private final List<Marker> routeWaypoints = new ArrayList<>();
    private final List<LatLng> customRoutePoints = new ArrayList<>();
    private Polyline routeOutlineLine, routeLine;
    private LocationManager locationManager;
    private GnssPositionEngine gnssEngine;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    
    // Live fixes only. A stale "last known" position is kept apart in lastKnownLatLng and never drawn as the live arrow.
    private Location lastLocation = null;

    // GPS start-up feedback: chip text by waiting stage, satellite count, grey last-known pin.
    private static final String PREFS_GPS = "gps_state";
    private static final String KEY_LK_LAT = "lk_lat", KEY_LK_LON = "lk_lon", KEY_LK_TIME = "lk_time";
    private static final String KEY_FIRST_HINT = "first_hint_shown";
    private static final long FIX_TIMEOUT_MS = 10_000L;  // no estimate for this long = waiting again
    private static final long LOCKED_SHOW_MS = 3_000L;
    private static final long SAVE_EVERY_MS = 15_000L;
    private TextView gpsChip;
    private final android.os.Handler chipHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable chipTicker = new Runnable() {
        @Override public void run() { updateGpsChip(); chipHandler.postDelayed(this, 1000); }
    };
    private long waitingSince = 0, lastFixElapsed = 0, lockedUntil = 0, lastSavedElapsed = 0;
    private boolean everHadFix = false, forceChip = false, satStatusKnown = false;
    private int satsTracked = 0;
    private LatLng lastKnownLatLng = null;
    private Marker lastKnownMarker = null;
    // Start in satellite on every launch (user's choice). Satellite is online-only; viewed tiles stay in MapLibre's cache.
    private boolean trackingListenerAdded = false; // Locate button follow-state listener is added once
    private int mapMode = 1; // 0 = street map, 1 = satellite (default; tiles you view stay cached for offline)
    private boolean isNavMode = false, isStreetRouting = false, hopperLoaded = false;
    private boolean onlineRoutingConsentGiven = false;
    private boolean appStarted = false;
    private boolean initialCenterDone = false;
    private View clearButton;
    private long lastRouteRequestId = 0;
    private String nextTurnInfo = "";
    private OfflineRegion downloadingRegion;
    private Button offlineButton;
    private GraphHopper hopper;
    private static final String SATELLITE_STYLE_JSON = "{\"version\":8,\"sources\":{\"satellite\":{\"type\":\"raster\",\"tiles\":[\"https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}\"],\"tileSize\":256,\"attribution\":\"Esri, Maxar, Earthstar Geographics\"}},\"layers\":[{\"id\":\"sat\",\"type\":\"raster\",\"source\":\"satellite\"}]}";

    private long lastRouteUpdateTime = 0;
    private static final long ROUTE_UPDATE_THROTTLE_MS = 2000;
    private static final int ROUTE_OUTLINE_COLOR = Color.parseColor("#263238");
    private static final int ROUTE_COLOR = Color.parseColor("#1E88E5");
    private static final int ROUTE_OUTLINE_WIDTH = 6;
    private static final int ROUTE_WIDTH = 3;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MapLibre.getInstance(this);
        OfflineAreas.installHttpClient();
        setContentView(R.layout.activity_main);

        mapView = findViewById(R.id.mapView);
        coordinatesText = findViewById(R.id.coordinatesText);
        bearingText = findViewById(R.id.bearingText);
        loadingBar = findViewById(R.id.loadingBar);
        navHeader = findViewById(R.id.navHeader);
        bottomPanel = findViewById(R.id.bottomPanel);
        goButton = findViewById(R.id.goButton);
        routeTypeButton = findViewById(R.id.routeTypeButton);
        layerButton = findViewById(R.id.layerButton);
        offlineButton = findViewById(R.id.offlineButton);
        locateButton = findViewById(R.id.locateButton);
        clearButton = findViewById(R.id.clearButton);
        View aboutButton = findViewById(R.id.aboutButton);
        pinText = findViewById(R.id.pinText);
        areaCircle = findViewById(R.id.areaCircle);
        areaPanel = findViewById(R.id.areaPanel);
        areaInfoText = findViewById(R.id.areaInfoText);
        areaSlider = findViewById(R.id.areaSlider);
        gpsChip = findViewById(R.id.gpsChip);
        updateLayerButton();
        
        findViewById(R.id.copyButton).setOnClickListener(v -> copyCoordinates());
        layerButton.setOnClickListener(v -> toggleMapLayer());
        offlineButton.setOnClickListener(v -> showOfflineMenu());
        locateButton.setOnClickListener(v -> locateCurrentPosition());
        aboutButton.setOnClickListener(v -> showAboutDialog());
        routeTypeButton.setOnClickListener(v -> toggleRouteType());
        goButton.setOnClickListener(v -> startNavigation());
        clearButton.setOnClickListener(v -> confirmClear());
        setupPanelHandle();
        navHeader.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, orr, ob) -> applyCompassMargins());
        areaSlider.setLabelFormatter(value -> ((int) value) + " km");
        areaSlider.addOnChangeListener((slider, value, fromUser) -> {
            areaRadiusKm = value;
            if (areaSelectMode && fromUser) fitCameraToArea();
            updateAreaPreview();
            updateAreaCircle();
        });
        findViewById(R.id.areaCancelButton).setOnClickListener(v -> exitAreaSelect());
        findViewById(R.id.areaDownloadButton).setOnClickListener(v -> {
            if (map != null) confirmDownload(map.getCameraPosition().target, areaRadiusKm);
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (areaSelectMode) {
                    exitAreaSelect();
                } else if (isNavMode) {
                    // Do not drop a running route by accident.
                    new AlertDialog.Builder(MainActivity.this)
                        .setTitle(R.string.stop_navigation_title)
                        .setMessage(R.string.stop_navigation_message)
                        .setPositiveButton(R.string.stop, (dialog, which) -> removePin())
                        .setNegativeButton(R.string.keep_going, null)
                        .show();
                } else if (selectedMarker != null) {
                    removePin();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
        applySystemBarInsets();
        
        mapView.onCreate(savedInstanceState);
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        initGnssEngine();
        checkPermissionsAndStart();
    }

    private void applySystemBarInsets() {
        View root = findViewById(R.id.rootView);
        final View top = findViewById(R.id.topOverlay);
        final View bottom = findViewById(R.id.bottomOverlay);
        final int base = (int) (12 * getResources().getDisplayMetrics().density + 0.5f);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            // The map stays edge-to-edge; only the floating controls move clear of the system bars.
            top.setPadding(base + bars.left, base + bars.top, base + bars.right, top.getPaddingBottom());
            bottom.setPadding(base + bars.left, bottom.getPaddingTop(), base + bars.right, base + bars.bottom);
            topInsetPx = bars.top;
            applyCompassMargins();
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    private void applyCompassMargins() {
        if (map == null) return;
        float d = getResources().getDisplayMetrics().density;
        // Keep the map compass below the locate button instead of underneath it.
        float compassTop = (navHeader != null && navHeader.getVisibility() == View.VISIBLE)
            ? (72 * d) + navHeader.getHeight() + (8 * d) // below the navigation header while it shows
            : 68 * d;
        map.getUiSettings().setCompassMargins((int) (12 * d), topInsetPx + (int) compassTop, (int) (12 * d), 0);
    }

    private void initGnssEngine() {
        gnssEngine = new GnssPositionEngine(this);
        gnssEngine.setListener(new GnssPositionEngine.Listener() {
            @Override
            public void onPositionEstimated(PositionEstimate estimate) {
                runOnUiThread(() -> {
                    lastLocation = estimate.toAndroidLocation();
                    onLiveFix(estimate);
                    if (!initialCenterDone && map != null) {
                        initialCenterDone = true;
                        map.easeCamera(CameraUpdateFactory.newLatLngZoom(
                            new LatLng(lastLocation.getLatitude(), lastLocation.getLongitude()), 16), 500);
                    }
                    if (map != null) {
                        LocationComponent lc = map.getLocationComponent();
                        if (lc.isLocationComponentActivated()) {
                            lc.forceLocationUpdate(lastLocation);
                        }
                    }
                    updateRoute(lastLocation);
                    updateDashboardUI(estimate);
                });
            }

            @Override public void onDiagnosticsUpdated(List<SatelliteObservation> obs) {}

            @Override public void onSatelliteStatus(int tracked, int usedInFix) {
                runOnUiThread(() -> { satsTracked = tracked; satStatusKnown = true; });
            }
        });
    }

    // ---- GPS start-up feedback: status chip, last-known pin, first-run hint ----

    /** Every live position estimate (UI thread): ends the waiting state and remembers the position. */
    private void onLiveFix(PositionEstimate est) {
        long now = SystemClock.elapsedRealtime();
        boolean wasWaiting = waitingSince != 0;
        lastFixElapsed = now;
        everHadFix = true;
        forceChip = false;
        lastKnownLatLng = new LatLng(est.lat, est.lon);
        hideLastKnownMarker();
        if (wasWaiting) {
            waitingSince = 0;
            // Confirm only if the person saw a waiting message; a quick warm start stays silent.
            if (gpsChip != null && gpsChip.getVisibility() == View.VISIBLE) {
                lockedUntil = now + LOCKED_SHOW_MS;
                setGpsChip(getString(R.string.gps_chip_locked, Math.round(est.hSigma)), true);
            }
        }
        if (now - lastSavedElapsed >= SAVE_EVERY_MS) saveLastKnown(est.lat, est.lon);
    }

    /** Once a second: picks the chip text from how long GPS has been silent and how many satellites are heard. */
    private void updateGpsChip() {
        if (gpsChip == null) return;
        long now = SystemClock.elapsedRealtime();
        if (!hasFineLocationPermission()) { setGpsChip(null, false); return; }
        if (lockedUntil > now) return; // "GPS locked" is still showing
        if (lockedUntil != 0) { lockedUntil = 0; setGpsChip(null, false); }
        if (waitingSince == 0) {
            if (lastFixElapsed == 0) waitingSince = now;
            else if (now - lastFixElapsed > FIX_TIMEOUT_MS) waitingSince = lastFixElapsed + FIX_TIMEOUT_MS;
        }
        if (waitingSince == 0) { setGpsChip(null, false); return; }
        GpsWaitState.Stage stage = GpsWaitState.stageFor(
            now - waitingSince, satsTracked, satStatusKnown, everHadFix, forceChip);
        setGpsChip(chipTextFor(stage), false);
    }

    private String chipTextFor(GpsWaitState.Stage stage) {
        switch (stage) {
            case STARTING: return getString(R.string.gps_chip_starting);
            case SEARCHING: return getString(R.string.gps_chip_searching, satsTracked);
            case STILL_SEARCHING: return getString(R.string.gps_chip_still_searching, satsTracked);
            case ALMOST: return getString(R.string.gps_chip_almost, satsTracked);
            case STILL_NO_COUNT: return getString(R.string.gps_chip_still_no_count);
            case NO_SATELLITES: return getString(R.string.gps_chip_no_satellites);
            case SLOW: return getString(R.string.gps_chip_slow);
            case LOST: return getString(R.string.gps_chip_lost);
            default: return null; // HIDDEN
        }
    }

    private void setGpsChip(String text, boolean locked) {
        if (text == null) {
            if (gpsChip.getVisibility() != View.GONE) gpsChip.setVisibility(View.GONE);
            return;
        }
        gpsChip.getBackground().mutate().setTint(getColor(locked ? R.color.brand : R.color.nav_card));
        if (!text.contentEquals(gpsChip.getText())) gpsChip.setText(text);
        if (gpsChip.getVisibility() != View.VISIBLE) gpsChip.setVisibility(View.VISIBLE);
    }

    private void saveLastKnown(double lat, double lon) {
        lastSavedElapsed = SystemClock.elapsedRealtime();
        getSharedPreferences(PREFS_GPS, MODE_PRIVATE).edit()
            .putLong(KEY_LK_LAT, Double.doubleToLongBits(lat))
            .putLong(KEY_LK_LON, Double.doubleToLongBits(lon))
            .putLong(KEY_LK_TIME, System.currentTimeMillis())
            .apply();
    }

    /** Newest of: this app's own last fix, and the system's last known location. Never used as the live arrow. */
    private LatLng loadLastKnown() {
        SharedPreferences p = getSharedPreferences(PREFS_GPS, MODE_PRIVATE);
        LatLng saved = null;
        long savedTime = 0;
        if (p.contains(KEY_LK_LAT) && p.contains(KEY_LK_LON)) {
            double lat = Double.longBitsToDouble(p.getLong(KEY_LK_LAT, 0));
            double lon = Double.longBitsToDouble(p.getLong(KEY_LK_LON, 0));
            if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180) {
                saved = new LatLng(lat, lon);
                savedTime = p.getLong(KEY_LK_TIME, 0);
            }
        }
        Location sys = getBestLastLocation();
        if (sys != null && (saved == null || sys.getTime() > savedTime)) {
            return new LatLng(sys.getLatitude(), sys.getLongitude());
        }
        return saved;
    }

    /** Grey pin at the last known position until the first live fix; its bubble says what it is (no map fonts needed). */
    private void showLastKnownMarker() {
        if (map == null || lastKnownLatLng == null || lastLocation != null || lastKnownMarker != null) return;
        float d = getResources().getDisplayMetrics().density;
        int w = (int) (26 * d), h = (int) (36 * d);
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
        android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        float r = w / 2f;
        paint.setColor(Color.parseColor("#8A949A"));
        canvas.drawCircle(r, r, r, paint);
        android.graphics.Path tip = new android.graphics.Path();
        tip.moveTo(r * 0.25f, r * 1.5f);
        tip.lineTo(r, h);
        tip.lineTo(r * 1.75f, r * 1.5f);
        tip.close();
        canvas.drawPath(tip, paint);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(r, r, r * 0.4f, paint);
        lastKnownMarker = map.addMarker(new MarkerOptions()
            .position(lastKnownLatLng)
            .icon(IconFactory.getInstance(this).fromBitmap(bmp))
            .title(getString(R.string.gps_last_known_title))
            .snippet(getString(R.string.gps_last_known_snippet)));
    }

    private void hideLastKnownMarker() {
        if (lastKnownMarker != null && map != null) map.removeMarker(lastKnownMarker);
        lastKnownMarker = null;
    }

    /** First install with no last position: open the map on a downloaded area instead of the world overview. */
    private void centerOnSavedArea() {
        OfflineAreas.list(this, new OfflineAreas.ListListener() {
            @Override public void onList(List<OfflineAreas.Area> areas) {
                runOnUiThread(() -> {
                    if (map == null || areas.isEmpty() || lastLocation != null || initialCenterDone) return;
                    org.maplibre.android.offline.OfflineRegionDefinition def = areas.get(0).region.getDefinition();
                    if (def instanceof org.maplibre.android.offline.OfflineTilePyramidRegionDefinition) {
                        LatLngBounds b = ((org.maplibre.android.offline.OfflineTilePyramidRegionDefinition) def).getBounds();
                        map.easeCamera(CameraUpdateFactory.newLatLngBounds(b, 48), 600);
                    }
                });
            }
            @Override public void onError(String message) {}
        });
    }

    /** Shown once, the first time GPS is allowed and on: sets the "up to a minute" expectation before any waiting. */
    private void maybeShowFirstRunHint() {
        if (!hasFineLocationPermission() || !locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return;
        SharedPreferences p = getSharedPreferences(PREFS_GPS, MODE_PRIVATE);
        if (p.getBoolean(KEY_FIRST_HINT, false)) return;
        p.edit().putBoolean(KEY_FIRST_HINT, true).apply();
        Snackbar bar = Snackbar.make(findViewById(R.id.rootView), getString(R.string.gps_first_run_hint), 8000);
        bar.setTextMaxLines(3);
        bar.setAction(android.R.string.ok, v -> { });
        if (bottomPanel != null && bottomPanel.getVisibility() == View.VISIBLE) bar.setAnchorView(bottomPanel);
        bar.show();
    }

    private void updateDashboardUI(PositionEstimate est) {
        coordinatesText.setText(String.format(Locale.US, 
            getString(R.string.dashboard_stats), 
            est.lat, est.lon, est.hSigma, est.satsUsed, est.satsVisible, est.solutionType));
    }

    private void toggleRouteType() {
        isStreetRouting = !isStreetRouting;
        
        if (isStreetRouting && !hopperLoaded && !onlineRoutingConsentGiven) {
            new AlertDialog.Builder(this)
                .setTitle(R.string.routing_online_title)
                .setCancelable(false) // only the two buttons decide; tapping outside must not leave "Roads" on
                .setMessage(R.string.routing_online_message)
                .setPositiveButton(R.string.routing_use_online, (dialog, which) -> {
                    onlineRoutingConsentGiven = true;
                    refreshRoute();
                })
                .setNegativeButton(R.string.cancel, (dialog, which) -> {
                    isStreetRouting = false;
                    routeTypeButton.setText(R.string.route_direct);
                    refreshRoute();
                })
                .show();
        }
        
        routeTypeButton.setText(isStreetRouting ? R.string.route_roads : R.string.route_direct);
        refreshRoute();
    }

    private void refreshRoute() {
        nextTurnInfo = ""; 
        clearRouteLines();
        lastRouteUpdateTime = 0;
        updateRouteImmediately();
    }

    private void startNavigation() {
        if (selectedMarker == null) return;
        isNavMode = true;
        mapView.setKeepScreenOn(true); // the screen must not time out while navigating
        goButton.setVisibility(View.GONE);
        routeTypeButton.setVisibility(View.VISIBLE);
        navHeader.setVisibility(View.VISIBLE);
        if (map != null) {
            map.getLocationComponent().setCameraMode(CameraMode.TRACKING_COMPASS);
            map.easeCamera(CameraUpdateFactory.tiltTo(0), 1000);
        }
        updateRouteImmediately();
    }

    private void toggleMapLayer() {
        if (map == null) return;
        int nextMode = (mapMode + 1) % 2;
        // Satellite shows offline only for downloaded areas and tiles already viewed (MapLibre cache).
        if (nextMode == 1 && !isNetworkAvailable()) {
            showMessage(getString(R.string.msg_satellite_offline), true);
        }
        mapMode = nextMode;
        LocationComponent curLc = map.getLocationComponent();
        int keepMode = curLc.isLocationComponentActivated() ? curLc.getCameraMode() : CameraMode.NONE;
        updateLayerButton();
        map.setStyle(styleFor(mapMode), style -> {
            activeMapStyle = style;
            enableLocationComponent(style);
            if (keepMode != CameraMode.NONE) map.getLocationComponent().setCameraMode(keepMode);
        });
    }

    private void showOfflineMenu() {
        if (downloadingRegion != null) {
            new AlertDialog.Builder(this)
                .setTitle(R.string.download_in_progress_title)
                .setMessage(R.string.download_in_progress_message)
                .setPositiveButton(R.string.stop, (dialog, which) -> {
                    OfflineRegion r = downloadingRegion;
                    finishDownloadUi(getString(R.string.msg_download_stopped));
                    if (r != null) r.setDownloadState(OfflineRegion.STATE_INACTIVE);
                })
                .setNegativeButton(R.string.keep_going, null)
                .show();
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle(R.string.offline_maps_title)
            .setItems(new String[]{getString(R.string.offline_menu_download_area), getString(R.string.offline_menu_saved_areas)}, (dialog, which) -> {
                if (which == 0) enterAreaSelect(); else showSavedAreas();
            })
            .show();
    }

    /** True when the active layer is MapTiler satellite, so an area download saves satellite tiles. */
    private boolean satelliteDownload() {
        return mapMode == 1 && OfflineAreas.satelliteAvailable();
    }

    private void enterAreaSelect() {
        if (map == null) return;
        if (!isNetworkAvailable()) {
            showMessage(getString(R.string.msg_need_internet_download), false);
            return;
        }
        // Stop following the GPS arrow so the camera stays where the user puts it.
        LocationComponent lc = map.getLocationComponent();
        if (lc.isLocationComponentActivated()) lc.setCameraMode(CameraMode.NONE);
        // Satellite downloads need the MapTiler key; without it only the Map view can be saved.
        if (mapMode == 1 && !OfflineAreas.satelliteAvailable()) {
            toggleMapLayer();
            showMessage(getString(R.string.msg_no_maptiler_key), true);
        }
        // MapTiler's written approval for satellite areas: radius 1 to 100 km.
        if (satelliteDownload()) {
            if (areaSlider.getValue() > OfflineAreas.SAT_MAX_RADIUS_KM) areaSlider.setValue((float) OfflineAreas.SAT_MAX_RADIUS_KM);
            areaSlider.setValueTo((float) OfflineAreas.SAT_MAX_RADIUS_KM);
        } else {
            areaSlider.setValueTo(100f);
        }
        areaSelectMode = true;
        areaRadiusKm = areaSlider.getValue();
        bottomPanel.setVisibility(View.GONE);
        areaPanel.setVisibility(View.VISIBLE);
        areaCircle.setVisibility(View.VISIBLE);
        fitCameraToArea();
        updateAreaPreview();
        updateAreaCircle();
    }

    private void exitAreaSelect() {
        areaSelectMode = false;
        areaCircle.clear();
        areaCircle.setVisibility(View.GONE);
        areaPanel.setVisibility(View.GONE);
        bottomPanel.setVisibility(View.VISIBLE);
    }

    /** Zooms the map so the chosen radius fills the screen, like a marketplace "distance" picker. */
    private void fitCameraToArea() {
        if (map == null || mapView.getWidth() == 0) return;
        LatLng c = map.getCameraPosition().target;
        LatLngBounds b = OfflineAreas.boundsFor(c, areaRadiusKm);
        int pad = (int) (Math.min(mapView.getWidth(), mapView.getHeight()) * 0.12f);
        map.moveCamera(CameraUpdateFactory.newLatLngBounds(b, pad));
    }

    private void updateAreaPreview() {
        if (map == null) return;
        LatLng c = map.getCameraPosition().target;
        LatLngBounds b = OfflineAreas.boundsFor(c, areaRadiusKm);
        if (satelliteDownload()) {
            int sz = OfflineAreas.bestMaxZoom(b, OfflineAreas.SAT_MAX_ZOOM, OfflineAreas.SAT_MAX_TILES);
            long satTiles = OfflineAreas.countTiles(b, OfflineAreas.MIN_ZOOM, sz);
            areaInfoText.setText(String.format(Locale.US, getString(R.string.area_preview_satellite),
                (int) areaRadiusKm, sz, satTiles));
            return;
        }
        int z = OfflineAreas.bestMaxZoom(b);
        long tiles = OfflineAreas.countTiles(b, OfflineAreas.MIN_ZOOM, z);
        String detail = getString(z >= 14 ? R.string.detail_street : (z >= 12 ? R.string.detail_road : R.string.detail_overview));
        areaInfoText.setText(String.format(Locale.US, getString(R.string.area_preview_street),
            (int) areaRadiusKm, detail, z, tiles));
    }

    /** Draws the circle at the camera center, sized from the real map projection. */
    private void updateAreaCircle() {
        if (!areaSelectMode || map == null) return;
        LatLng c = map.getCameraPosition().target;
        double dLon = areaRadiusKm / (111.32 * Math.max(0.01, Math.cos(Math.toRadians(c.getLatitude()))));
        PointF p0 = map.getProjection().toScreenLocation(c);
        PointF p1 = map.getProjection().toScreenLocation(new LatLng(c.getLatitude(), c.getLongitude() + dLon));
        areaCircle.setCircle(p0.x, p0.y, Math.abs(p1.x - p0.x));
    }

    private void onAreaCameraIdle() {
        if (!areaSelectMode) return;
        updateAreaPreview();
        updateAreaCircle();
    }
    private void confirmDownload(final LatLng center, final double radiusKm) {
        new AlertDialog.Builder(this)
            .setTitle(R.string.download_confirm_title)
            .setMessage(String.format(Locale.US,
                getString(R.string.download_confirm_intro) + " "
                + (satelliteDownload()
                    ? getString(R.string.download_confirm_satellite)
                    : getString(R.string.download_confirm_street)),
                (int) radiusKm, center.getLatitude(), center.getLongitude()))
            .setPositiveButton(R.string.download, (dialog, which) -> startAreaDownload(center, radiusKm))
            .setNegativeButton(R.string.cancel, null)
            .show();
    }

    private void startAreaDownload(LatLng center, double radiusKm) {
        exitAreaSelect();
        String name = String.format(Locale.US, "%.3f, %.3f", center.getLatitude(), center.getLongitude());
        offlineButton.setText(getString(R.string.saving_percent, 0));
        OfflineAreas.download(this, center, radiusKm, name, satelliteDownload(), newDownloadListener());
    }

    private OfflineAreas.DownloadListener newDownloadListener() {
        return new OfflineAreas.DownloadListener() {
            @Override public void onStarted(OfflineRegion region) { downloadingRegion = region; }

            @Override public void onProgress(int percent, long bytes) {
                if (downloadingRegion != null) offlineButton.setText(getString(R.string.saving_percent, percent));
            }

            @Override public void onComplete() { finishDownloadUi(getString(R.string.msg_area_saved)); }

            @Override public void onStopped(String message) { finishDownloadUi(message); }

            @Override public void onFailed(String message) { finishDownloadUi(getString(R.string.msg_download_failed, message)); }
        };
    }

    private void finishDownloadUi(String message) {
        downloadingRegion = null;
        offlineButton.setText(R.string.offline);
        showMessage(message, true);
    }

    private void showSavedAreas() {
        OfflineAreas.list(this, new OfflineAreas.ListListener() {
            @Override public void onList(List<OfflineAreas.Area> areas) {
                if (areas.isEmpty()) {
                    showMessage(getString(R.string.msg_no_areas), false);
                    return;
                }
                String[] labels = new String[areas.size()];
                for (int i = 0; i < labels.length; i++) labels[i] = areas.get(i).label();
                new AlertDialog.Builder(MainActivity.this)
                    .setTitle(R.string.saved_areas)
                    .setItems(labels, (dialog, which) -> showAreaActions(areas.get(which)))
                    .setNegativeButton(R.string.close, null)
                    .show();
            }

            @Override public void onError(String message) {
                showMessage(getString(R.string.msg_read_areas_failed, message), true);
            }
        });
    }

    private void showAreaActions(final OfflineAreas.Area area) {
        final List<String> options = new ArrayList<>();
        options.add(getString(R.string.delete));
        if (!area.complete) options.add(getString(R.string.resume_download));
        new AlertDialog.Builder(this)
            .setTitle(area.name)
            .setItems(options.toArray(new String[0]), (dialog, which) -> {
                if (which == 0) {
                    OfflineAreas.delete(area.region, error -> runOnUiThread(() -> showMessage(error == null ? getString(R.string.msg_area_deleted) : getString(R.string.msg_delete_failed, error), false)));
                } else if (!isNetworkAvailable()) {
                    showMessage(getString(R.string.msg_need_internet_resume), false);
                } else {
                    offlineButton.setText(getString(R.string.saving_percent, 0));
                    OfflineAreas.resume(area.region, newDownloadListener());
                }
            })
            .setNegativeButton(R.string.close, null)
            .show();
    }

    private boolean isNetworkAvailable() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network n = cm.getActiveNetwork();
        if (n == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(n);
        return caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private void locateCurrentPosition() {
        Location location = lastLocation; // live fix only; a stale last-known position is never treated as "you are here"
        if (map == null) return;
        if (location == null) {
            promptIfGpsOff();
            // No toast: show the status chip right away and move the camera to the last known spot, if any.
            forceChip = true;
            updateGpsChip();
            if (lastKnownLatLng != null) {
                map.easeCamera(CameraUpdateFactory.newLatLngZoom(lastKnownLatLng, 15), 500);
            }
            return;
        }

        LocationComponent lc = map.getLocationComponent();
        if (lc.isLocationComponentActivated()) {
            // Locate is the only way to (re)start following; a manual pan stops it.
            lc.setCameraMode(CameraMode.TRACKING);
            lc.zoomWhileTracking(16, 500);
        } else {
            map.easeCamera(CameraUpdateFactory.newLatLngZoom(
                new LatLng(location.getLatitude(), location.getLongitude()), 16), 500);
        }
    }

    @Override public void onMapReady(@NonNull MapLibreMap mapLibreMap) { map = mapLibreMap; }

    private void initializeMap(Style.Builder styleBuilder) {
        // The system's last-known position can be hours old: it only sets the start camera and a grey pin,
        // it is never stored in lastLocation (which means "live fix").
        if (lastKnownLatLng == null) lastKnownLatLng = loadLastKnown();
        LatLng startPoint = (lastKnownLatLng != null) ? lastKnownLatLng : new LatLng(12.4, 121.0);
        // Keep more of what the user has viewed (the default cache is small).
        org.maplibre.android.offline.OfflineManager.getInstance(this).setMaximumAmbientCacheSize(1024L * 1024 * 1024, null);
        map.getUiSettings().setCompassEnabled(true); map.getUiSettings().setTiltGesturesEnabled(false); map.setOnInfoWindowClickListener(marker -> { removeWaypoint(marker); return true; });
        applyCompassMargins();
        map.addOnCameraMoveListener(this::updateAreaCircle);
        map.addOnCameraIdleListener(this::onAreaCameraIdle);
        map.setCameraPosition(new CameraPosition.Builder().target(startPoint).zoom(lastKnownLatLng != null ? 15.0f : 5.3f).build());
        map.setStyle(styleBuilder, style -> {
            activeMapStyle = style;
            map.addOnMapLongClickListener(p -> {
                // While choosing a download area the map is only being positioned; do not drop pins.
                if (areaSelectMode) return true; mapView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                placePin(p);
                return true;
            });
            enableLocationComponent(style);
            showLastKnownMarker();
            if (lastKnownLatLng == null) centerOnSavedArea();
            loadingBar.setVisibility(View.GONE);
            mapView.setVisibility(View.VISIBLE);
        });
        // If the style cannot load (offline and no saved area yet), do not leave the user on a spinner.
        mapView.postDelayed(() -> {
            loadingBar.setVisibility(View.GONE);
            mapView.setVisibility(View.VISIBLE);
            if (activeMapStyle == null) {
                showMessage(getString(R.string.msg_map_unavailable), true);
            }
        }, 6000);
    }

    private Location getBestLastLocation() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null;
        Location last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        if (last == null) last = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
        return last;
    }

    private Style.Builder styleFor(int mode) {
        if (mode == 1) {
            if (!OfflineAreas.satelliteAvailable()) return new Style.Builder().fromJson(SATELLITE_STYLE_JSON);
            return new Style.Builder().fromUri(OfflineAreas.satelliteStyleUrl());
        }
        return new Style.Builder().fromUri(OfflineAreas.STYLE_URL);
    }

    private void removePin() {
        if (map == null) return;
        boolean wasNav = isNavMode;
        isNavMode = false;
        mapView.setKeepScreenOn(false);
        for (Marker waypoint : routeWaypoints) map.removeMarker(waypoint);
        routeWaypoints.clear();
        customRoutePoints.clear();
        clearRouteLines();
        selectedMarker = null; nextTurnInfo = ""; pinText.setVisibility(View.GONE);
        goButton.setVisibility(View.GONE); routeTypeButton.setVisibility(View.GONE); navHeader.setVisibility(View.GONE); clearButton.setVisibility(View.GONE); applyCompassMargins(); // a GONE header gets no layout pass, so move the compass back up here
        if (wasNav) map.getLocationComponent().setCameraMode(CameraMode.NONE);
        map.easeCamera(CameraUpdateFactory.tiltTo(0), 1000);
    }

    // The layer button names what a tap will switch TO (satellite is the default, so it offers "Show map").
    private void updateLayerButton() {
        layerButton.setText(mapMode == 1 ? R.string.layer_show_map : R.string.layer_show_satellite);
        // Satellite is dark, street map is light: keep the status bar icons readable on either.
        WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView()).setAppearanceLightStatusBars(mapMode == 0);
    }

    // Tap or swipe the handle to hide/show the layer, offline and route buttons and free up map space.
    private void setupPanelHandle() {
        final View handle = findViewById(R.id.panelHandle);
        final View actions = findViewById(R.id.panelActions);
        final GestureDetector detector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                setPanelExpanded(actions.getVisibility() != View.VISIBLE);
                return true;
            }
            @Override public boolean onFling(MotionEvent e1, MotionEvent e2, float vx, float vy) {
                if (Math.abs(vy) < Math.abs(vx)) return false;
                setPanelExpanded(vy < 0);
                return true;
            }
        });
        handle.setOnTouchListener((v, event) -> detector.onTouchEvent(event));
        // Accessibility services activate the handle through a click, not a touch.
        handle.setOnClickListener(v -> setPanelExpanded(actions.getVisibility() != View.VISIBLE));
    }

    private void setPanelExpanded(boolean expanded) {
        View actions = findViewById(R.id.panelActions);
        if ((actions.getVisibility() == View.VISIBLE) == expanded) return;
        actions.setVisibility(expanded ? View.VISIBLE : View.GONE);
        findViewById(R.id.panelHandle).performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    private void setFollowingIndicator(boolean following) {
        if (!(locateButton instanceof com.google.android.material.floatingactionbutton.FloatingActionButton)) return;
        com.google.android.material.floatingactionbutton.FloatingActionButton fab =
            (com.google.android.material.floatingactionbutton.FloatingActionButton) locateButton;
        int brand = getColor(R.color.brand);
        fab.setBackgroundTintList(android.content.res.ColorStateList.valueOf(following ? brand : Color.WHITE));
        fab.setImageTintList(android.content.res.ColorStateList.valueOf(following ? Color.WHITE : brand));
    }

    private void showMessage(String message, boolean longDuration) {
        Snackbar bar = Snackbar.make(findViewById(R.id.rootView), message,
            longDuration ? Snackbar.LENGTH_LONG : Snackbar.LENGTH_SHORT);
        View anchor = areaSelectMode ? areaPanel : bottomPanel;
        if (anchor != null && anchor.getVisibility() == View.VISIBLE) bar.setAnchorView(anchor);
        bar.show();
    }

    private void confirmClear() {
        int count = routeWaypoints.size();
        if (count > 1) {
            new AlertDialog.Builder(this)
                .setTitle(R.string.clear_all_title)
                .setMessage(getString(R.string.clear_all_message, count))
                .setPositiveButton(R.string.clear, (dialog, which) -> removePin())
                .setNegativeButton(R.string.cancel, null)
                .show();
        } else {
            removePin();
        }
    }

    // Removes one waypoint (tap its bubble); the last one removed clears the whole route state.
    private void removeWaypoint(Marker marker) {
        if (map == null) return;
        int index = routeWaypoints.indexOf(marker);
        if (index < 0) return;
        map.removeMarker(marker);
        routeWaypoints.remove(index);
        if (index < customRoutePoints.size()) customRoutePoints.remove(index);
        if (routeWaypoints.isEmpty()) {
            removePin();
            return;
        }
        selectedMarker = routeWaypoints.get(routeWaypoints.size() - 1);
        LatLng p = selectedMarker.getPosition();
        pinText.setText(String.format(Locale.US, getString(R.string.pin_format), p.getLatitude(), p.getLongitude()));
        lastRouteUpdateTime = 0;
        updateRouteImmediately();
    }

    private void placePin(@NonNull LatLng point) {
        if (map == null) return;
        customRoutePoints.add(point);
        selectedMarker = map.addMarker(new MarkerOptions()
            .position(point)
            .title("Waypoint " + customRoutePoints.size()).snippet("Tap here to remove"));
        routeWaypoints.add(selectedMarker);
        pinText.setText(String.format(Locale.US, getString(R.string.pin_format), point.getLatitude(), point.getLongitude()));
        pinText.setVisibility(View.VISIBLE);
        goButton.setVisibility(View.VISIBLE); routeTypeButton.setVisibility(View.VISIBLE);
        clearButton.setVisibility(View.VISIBLE);
        navHeader.setVisibility(View.VISIBLE); 
        lastRouteUpdateTime = 0;
        updateRouteImmediately();
    }

    private void updateRouteImmediately() {
        // The route starts at a live fix. Pins, panning and the rest of the app work while waiting for GPS.
        if (lastLocation == null) {
            if (bearingText != null) bearingText.setText(R.string.nav_waiting_gps);
            return;
        }
        updateRoute(lastLocation);
    }

    @SuppressWarnings("MissingPermission")
    @Override public void onLocationChanged(@NonNull Location location) {
        // The engine's filtered estimate is the only thing that moves the arrow, route and readout.
        if (gnssEngine != null) gnssEngine.onSystemLocationReceived(location);
    }

    private void updateRoute(Location current) {
        if (selectedMarker == null) return;
        long now = System.currentTimeMillis();
        if (now - lastRouteUpdateTime < ROUTE_UPDATE_THROTTLE_MS) return;
        lastRouteUpdateTime = now;

        LatLng start = new LatLng(current.getLatitude(), current.getLongitude());
        LatLng end = selectedMarker.getPosition();

        if (customRoutePoints.size() > 1) {
            showCustomRoute(start, current);
            return;
        }
        
        if (isStreetRouting) {
            if (hopperLoaded) calculateOfflineStreet(start, end, current);
            else if (onlineRoutingConsentGiven) calculateOnlineStreet(start, end, current);
            else showTacticalLine(start, end, current);
        } else showTacticalLine(start, end, current);
    }

    private void calculateOfflineStreet(LatLng start, LatLng end, Location current) {
        executor.execute(() -> {
            GHRequest req = new GHRequest(start.getLatitude(), start.getLongitude(), end.getLatitude(), end.getLongitude()).setProfile("car");
            try {
                GHResponse rsp = hopper.route(req);
                if (!rsp.hasErrors() && isStreetRouting) {
                    ResponsePath path = rsp.getBest();
                    List<LatLng> pts = new ArrayList<>();
                    pts.add(start); 
                    for (int i = 0; i < path.getPoints().size(); i++) pts.add(new LatLng(path.getPoints().getLat(i), path.getPoints().getLon(i)));
                    nextTurnInfo = path.getInstructions().isEmpty() ? getString(R.string.nav_follow_road) : path.getInstructions().get(0).getName();
                    runOnUiThread(() -> { drawRoute(pts, ROUTE_COLOR, ROUTE_WIDTH); updateHeader(current, end, path.getDistance(), "ROADS-OFFLINE"); });
                } else calculateOnlineStreet(start, end, current);
            } catch (Exception e) { calculateOnlineStreet(start, end, current); }
        });
    }

    private void calculateOnlineStreet(LatLng start, LatLng end, Location current) {
        final long requestId = ++lastRouteRequestId;
        executor.execute(() -> {
            try {
                String url = String.format(Locale.US, "https://router.project-osrm.org/route/v1/driving/%f,%f;%f,%f?overview=full&geometries=geojson", start.getLongitude(), start.getLatitude(), end.getLongitude(), end.getLatitude());
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setRequestProperty("User-Agent", "TacticalNav/1.0");
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);

                if (conn.getResponseCode() != 200) throw new IOException("HTTP " + conn.getResponseCode());

                BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder(); String ln; while ((ln = r.readLine()) != null) sb.append(ln);
                JSONObject json = new JSONObject(sb.toString());
                if (json.getString("code").equals("Ok") && isStreetRouting) {
                    JSONObject route = json.getJSONArray("routes").getJSONObject(0);
                    final double d = route.getDouble("distance");
                    JSONArray coords = route.getJSONObject("geometry").getJSONArray("coordinates");
                    final List<LatLng> pts = new ArrayList<>();
                    pts.add(start);
                    for (int i = 0; i < coords.length(); i++) { JSONArray p = coords.getJSONArray(i); pts.add(new LatLng(p.getDouble(1), p.getDouble(0))); }
                    runOnUiThread(() -> { 
                        if (requestId == lastRouteRequestId) {
                            drawRoute(pts, ROUTE_COLOR, ROUTE_WIDTH);
                            updateHeader(current, end, d, "ROADS-ONLINE"); 
                        }
                    });
                } else runOnUiThread(() -> { if (requestId == lastRouteRequestId) showTacticalLine(start, end, current); });
            } catch (IOException | JSONException e) { runOnUiThread(() -> { if (requestId == lastRouteRequestId) showTacticalLine(start, end, current); }); }
        });
    }

    private void showTacticalLine(LatLng start, LatLng end, Location current) {
        nextTurnInfo = "";
        List<LatLng> pts = new ArrayList<>(); pts.add(start); pts.add(end);
        float[] res = new float[1]; Location.distanceBetween(start.getLatitude(), start.getLongitude(), end.getLatitude(), end.getLongitude(), res);
        final float dist = res[0];
        // Use the standard map blue for direct directions as well.
        runOnUiThread(() -> { drawRoute(pts, ROUTE_COLOR, ROUTE_WIDTH); updateHeader(current, end, dist, "DIRECT"); });
    }

    private void showCustomRoute(LatLng start, Location current) {
        List<LatLng> points = new ArrayList<>();
        points.add(start);
        points.addAll(customRoutePoints);

        double distance = 0;
        for (int i = 1; i < points.size(); i++) {
            LatLng previous = points.get(i - 1);
            LatLng next = points.get(i);
            float[] segment = new float[1];
            Location.distanceBetween(previous.getLatitude(), previous.getLongitude(),
                next.getLatitude(), next.getLongitude(), segment);
            distance += segment[0];
        }

        LatLng destination = customRoutePoints.get(customRoutePoints.size() - 1);
        final double totalDistance = distance;
        runOnUiThread(() -> {
            drawRoute(points, ROUTE_COLOR, ROUTE_WIDTH);
            updateHeader(current, destination, totalDistance, "CUSTOM ROUTE");
        });
    }

    private void updateHeader(Location current, LatLng end, double dist, String mode) {
        double lat1 = Math.toRadians(current.getLatitude()); double lon1 = Math.toRadians(current.getLongitude());
        double lat2 = Math.toRadians(end.getLatitude()); double lon2 = Math.toRadians(end.getLongitude());
        double brng = (Math.toDegrees(Math.atan2(Math.sin(lon2-lon1)*Math.cos(lat2), Math.cos(lat1)*Math.sin(lat2)-Math.sin(lat1)*Math.cos(lat2)*Math.cos(lon2-lon1))) + 360) % 360;
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        String h = !nextTurnInfo.isEmpty() ? nextTurnInfo : String.format(Locale.US, "%.0f° %s", brng, dirs[(int)Math.round(brng/45)%8]);
        String distStr = (dist > 1000 ? String.format(Locale.US, "%.2fkm", dist/1000) : (int)dist+"m");
        bearingText.setText(String.format(Locale.US, getString(R.string.nav_header_format), mode, h, distStr));
    }

    private void drawRoute(List<LatLng> points, int color, int width) {
        if (map == null) return;
        if (routeOutlineLine == null) {
            // The dark casing keeps an off-road route readable over both terrain and satellite imagery.
            routeOutlineLine = map.addPolyline(new PolylineOptions()
                .addAll(points)
                .color(ROUTE_OUTLINE_COLOR)
                .width(ROUTE_OUTLINE_WIDTH));
        } else {
            routeOutlineLine.setPoints(points);
        }

        if (routeLine == null) {
            routeLine = map.addPolyline(new PolylineOptions().addAll(points).color(color).width(width));
        } else {
            routeLine.setPoints(points);
        }
    }

    private void clearRouteLines() {
        if (map == null) return;
        if (routeOutlineLine != null) map.removePolyline(routeOutlineLine);
        if (routeLine != null) map.removePolyline(routeLine);
        routeOutlineLine = null;
        routeLine = null;
    }

    private void checkPermissionsAndStart() {
        // The map must be available even when location permission has not been granted yet.
        startApp();
        if (hasFineLocationPermission()) {
            startLocationUpdates();
        } else {
            // The map is copied from assets into app-private storage. Do not ask for
            // legacy storage permission: newer Samsung/Android releases can deny it.
            ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                LOCATION_PERMISSION_REQUEST);
        }
    }

    private boolean hasFineLocationPermission() {
        return ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED;
    }

    // The permission is checked by hasFineLocationPermission() right inside; lint cannot see through that helper.
    @SuppressWarnings("MissingPermission")
    private void startLocationUpdates() {
        if (!hasFineLocationPermission()) return;
        if (gnssEngine != null) gnssEngine.start();
        // Google's fused location (GPS, Wi-Fi, cell and sensors) where Google Play services exists.
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(this) != ConnectionResult.SUCCESS) {
            startPlatformLocationUpdates();
            return;
        }
        if (fusedClient == null) fusedClient = LocationServices.getFusedLocationProviderClient(this);
        LocationRequest request = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000)
            .setMinUpdateIntervalMillis(1000)
            .build();
        fusedClient.requestLocationUpdates(request, fusedCallback, android.os.Looper.getMainLooper())
            .addOnFailureListener(this, e -> {
                Log.w("MainActivity", "Fused location failed, using GPS and network", e);
                if (getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                    startPlatformLocationUpdates();
                }
            });
    }

    private FusedLocationProviderClient fusedClient;

    private final LocationCallback fusedCallback = new LocationCallback() {
        @Override public void onLocationResult(@NonNull LocationResult result) {
            Location location = result.getLastLocation();
            if (location != null) onLocationChanged(location);
        }
    };

    @SuppressWarnings("MissingPermission")
    private void startPlatformLocationUpdates() {
        if (hasFineLocationPermission()) {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this);
            // Backup for indoors, where GPS is weak: position from Wi-Fi and cell towers.
            if (locationManager.getAllProviders().contains(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000, 0, this);
            }
        }
    }

    private AlertDialog locationDialog;

    /** Android does not let an app switch GPS on, so block with a prompt until the user does. */
    private void promptIfGpsOff() {
        if (!hasFineLocationPermission()) return;
        if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            dismissLocationDialog();
            return;
        }
        showLocationDialog(getString(R.string.location_off_title),
            getString(R.string.location_off_message),
            new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS));
    }

    private void showLocationDialog(String title, String message, Intent settings) {
        if (isFinishing() || (locationDialog != null && locationDialog.isShowing())) return;
        locationDialog = new AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton(R.string.open_settings, (dialog, which) -> startActivity(settings))
            .show();
    }

    private void dismissLocationDialog() {
        if (locationDialog != null) locationDialog.dismiss();
        locationDialog = null;
    }

    private void copyCoordinates() {
        String c;
        if (selectedMarker != null) {
            LatLng p = selectedMarker.getPosition();
            c = String.format(Locale.US, "%.6f, %.6f", p.getLatitude(), p.getLongitude());
        } else if (lastLocation != null) {
            c = String.format(Locale.US, "%.6f, %.6f", lastLocation.getLatitude(), lastLocation.getLongitude());
        } else {
            showMessage(getString(R.string.msg_no_position), false);
            return;
        }
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Pos", c));
        showMessage(getString(R.string.msg_copied, c), false);
    }

    private void showAboutDialog() {
        View view = getLayoutInflater().inflate(R.layout.dialog_about, null);
        TextView fbLink = view.findViewById(R.id.facebookLink);
        fbLink.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.facebook.com/dako.oten.1234"));
            startActivity(intent);
        });

        new AlertDialog.Builder(this)
            .setView(view)
            .setPositiveButton(R.string.close, null)
            .show();
    }

    @Override public void onProviderEnabled(@NonNull String provider) { promptIfGpsOff(); }
    @Override public void onProviderDisabled(@NonNull String provider) { promptIfGpsOff(); }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    @Override protected void onStart() {
        super.onStart();
        mapView.onStart();
        startLocationUpdates();
        satsTracked = 0;
        satStatusKnown = false;
        chipHandler.removeCallbacks(chipTicker);
        chipHandler.post(chipTicker);
        maybeShowFirstRunHint();
    }
    @Override protected void onResume() {
        super.onResume();
        mapView.onResume();
        if (hasFineLocationPermission()) {
            // The permission may have just been granted from the system settings screen.
            dismissLocationDialog();
            if (map != null && activeMapStyle != null && !map.getLocationComponent().isLocationComponentActivated()) {
                enableLocationComponent(activeMapStyle);
            }
            promptIfGpsOff();
        }
    }
    @Override protected void onPause() { mapView.onPause(); super.onPause(); }
    @Override protected void onStop() { mapView.onStop(); chipHandler.removeCallbacks(chipTicker); locationManager.removeUpdates(this); if (fusedClient != null) fusedClient.removeLocationUpdates(fusedCallback); if (gnssEngine != null) gnssEngine.stop(); super.onStop(); }
    @Override protected void onDestroy() { if (gnssEngine != null) gnssEngine.destroy(); executor.shutdown(); mapView.onDestroy(); super.onDestroy(); }
    @Override public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }

    private void startApp() {
        if (appStarted) return;
        appStarted = true;
        executor.execute(() -> {
            initGraphHopper();
            runOnUiThread(() -> mapView.getMapAsync(m -> { map = m; initializeMap(styleFor(mapMode)); }));
        });
    }

    private void initGraphHopper() {
        File folder = new File(getExternalFilesDir(null), "routing");
        if (!folder.exists()) folder.mkdirs();
        try {
            hopper = new GraphHopper();
            hopper.setGraphHopperLocation(folder.getAbsolutePath());
            Profile p = new Profile("car").setVehicle("car").setWeighting("fastest");
            hopper.setProfiles(p);
            hopper.getCHPreparationHandler().setCHProfiles(new CHProfile("car"));
            if (new File(folder, "nodes").exists()) { hopper.importOrLoad(); hopperLoaded = true; }
        } catch (Exception e) { Log.e("Nav", "GH Error", e); }
    }

    @SuppressWarnings("MissingPermission")
    private void enableLocationComponent(@NonNull Style style) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            LocationComponent lc = map.getLocationComponent();
            // TACTICAL OPTIMIZATION: Large, high-visibility user location for off-road use
            LocationComponentOptions opt = LocationComponentOptions.builder(this)
                .elevation(12) // Slightly higher for shadow visibility
                .accuracyAlpha(0.2f)
                .accuracyColor(Color.parseColor("#00FFFF"))
                .foregroundTintColor(Color.parseColor("#00FFFF"))
                .bearingTintColor(Color.parseColor("#00FFFF"))
                .build();
                
            lc.activateLocationComponent(LocationComponentActivationOptions.builder(this, style)
                .useDefaultLocationEngine(false)
                .locationComponentOptions(opt)
                .build());
            lc.setLocationComponentEnabled(true);
            lc.setCameraMode(isNavMode ? CameraMode.TRACKING_COMPASS : CameraMode.NONE);
            setFollowingIndicator(isNavMode);
            if (!trackingListenerAdded) {
                trackingListenerAdded = true;
                // The Locate button shows whether the camera is following the user (also covers navigation).
                lc.addOnCameraTrackingChangedListener(new org.maplibre.android.location.OnCameraTrackingChangedListener() {
                    @Override public void onCameraTrackingDismissed() { setFollowingIndicator(false); }
                    @Override public void onCameraTrackingChanged(int currentMode) { setFollowingIndicator(currentMode != CameraMode.NONE); }
                });
            }
            lc.setRenderMode(RenderMode.COMPASS); 
            if (lastLocation != null) lc.forceLocationUpdate(lastLocation);

            // Samsung Fix: Occasionally the arrow doesn't show up on first frame
            mapView.postDelayed(() -> {
                try {
                    if (lc.isLocationComponentActivated()) {
                        lc.setLocationComponentEnabled(true);
                        if (lastLocation != null) lc.forceLocationUpdate(lastLocation);
                    }
                } catch (Exception ignored) {}
            }, 1000);
        }
    }

    @Override public void onRequestPermissionsResult(int rc, @NonNull String[] p, @NonNull int[] g) { 
        super.onRequestPermissionsResult(rc, p, g);
        if (rc == LOCATION_PERMISSION_REQUEST) {
            if (hasFineLocationPermission()) {
                startLocationUpdates();
                if (activeMapStyle != null) enableLocationComponent(activeMapStyle);
            } else {
                loadingBar.setVisibility(View.GONE);
                showLocationDialog(getString(R.string.location_permission_title),
                    getString(R.string.location_permission_message),
                    new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            }
        }
    }
}
