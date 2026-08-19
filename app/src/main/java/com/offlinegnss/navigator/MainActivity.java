package com.offlinegnss.navigator;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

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
import org.maplibre.android.geometry.LatLngBounds;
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
import org.maplibre.android.offline.OfflineManager;
import org.maplibre.android.offline.OfflineRegion;
import org.maplibre.android.offline.OfflineRegionDefinition;
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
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
    private Button goButton, routeTypeButton, layerButton, locateButton;
    private Marker selectedMarker;
    private final List<Marker> routeWaypoints = new ArrayList<>();
    private final List<LatLng> customRoutePoints = new ArrayList<>();
    private Polyline routeOutlineLine, routeLine;
    private LocationManager locationManager;
    private GnssPositionEngine gnssEngine;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    
    private Location lastLocation = null;
    // Start in satellite mode on every launch; the cached map remains available as the map layer.
    private int mapMode = 1;
    private boolean isNavMode = false, isStreetRouting = false, hopperLoaded = false;
    private boolean onlineRoutingConsentGiven = false;
    private boolean appStarted = false;
    private long lastRouteRequestId = 0;
    private String nextTurnInfo = "";
    private File cachedMbtilesFile;
    private GraphHopper hopper;
    private static final String STREET_TILES_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png";

    private long lastRouteUpdateTime = 0;
    private static final long ROUTE_UPDATE_THROTTLE_MS = 2000;
    private static final int ROUTE_OUTLINE_COLOR = Color.parseColor("#263238");
    private static final int ROUTE_COLOR = Color.parseColor("#1E88E5");
    private static final int ROUTE_OUTLINE_WIDTH = 6;
    private static final int ROUTE_WIDTH = 3;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MapLibre.getInstance(this);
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
        locateButton = findViewById(R.id.locateButton);
        Button aboutButton = findViewById(R.id.aboutButton);
        layerButton.setText("SAT (Online)");
        
        findViewById(R.id.copyButton).setOnClickListener(v -> copyCoordinates());
        layerButton.setOnClickListener(v -> toggleMapLayer());
        locateButton.setOnClickListener(v -> locateCurrentPosition());
        aboutButton.setOnClickListener(v -> showAboutDialog());
        routeTypeButton.setOnClickListener(v -> toggleRouteType());
        goButton.setOnClickListener(v -> startNavigation());
        applySystemBarInsets();
        
        mapView.onCreate(savedInstanceState);
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        initGnssEngine();
        checkPermissionsAndStart();
    }

    private void applySystemBarInsets() {
        View root = findViewById(R.id.rootView);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            
            // Adjust top buttons to stay below status bar/notches
            View aboutBtn = findViewById(R.id.aboutButton);
            View locateBtn = findViewById(R.id.locateButton);
            if (aboutBtn != null) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) aboutBtn.getLayoutParams();
                lp.topMargin = bars.top + (int) (12 * getResources().getDisplayMetrics().density);
                aboutBtn.setLayoutParams(lp);
            }
            if (locateBtn != null) {
                ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) locateBtn.getLayoutParams();
                lp.topMargin = bars.top + (int) (12 * getResources().getDisplayMetrics().density);
                locateBtn.setLayoutParams(lp);
            }

            // Android 15+ draws edge-to-edge by default.
            // Ensure the bottom controls sit above the navigation buttons.
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) bottomPanel.getLayoutParams();
            int baseMargin = (int) (12 * getResources().getDisplayMetrics().density + 0.5f);
            if (params.bottomMargin != baseMargin + bars.bottom) {
                params.bottomMargin = baseMargin + bars.bottom;
                bottomPanel.setLayoutParams(params);
            }
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    private void initGnssEngine() {
        gnssEngine = new GnssPositionEngine(this);
        gnssEngine.setListener(new GnssPositionEngine.Listener() {
            @Override
            public void onPositionEstimated(PositionEstimate estimate) {
                runOnUiThread(() -> {
                    lastLocation = estimate.toAndroidLocation();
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
        });
    }

    private void updateDashboardUI(PositionEstimate est) {
        coordinatesText.setText(String.format(Locale.US, 
            "%.6f, %.6f | σH %.1fm | SAT:%d/%d | %s", 
            est.lat, est.lon, est.hSigma, est.satsUsed, est.satsVisible, est.solutionType));
    }

    private void toggleRouteType() {
        isStreetRouting = !isStreetRouting;
        
        if (isStreetRouting && !hopperLoaded && !onlineRoutingConsentGiven) {
            new AlertDialog.Builder(this)
                .setTitle("Online Routing")
                .setMessage("No offline road data found. Use online OSRM? This sends your location to a third-party server.")
                .setPositiveButton("Use Online", (dialog, which) -> {
                    onlineRoutingConsentGiven = true;
                    refreshRoute();
                })
                .setNegativeButton("Cancel", (dialog, which) -> {
                    isStreetRouting = false;
                    routeTypeButton.setText("DIRECT");
                    refreshRoute();
                })
                .show();
        }
        
        routeTypeButton.setText(isStreetRouting ? "ROADS" : "DIRECT");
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
        goButton.setVisibility(View.GONE);
        routeTypeButton.setVisibility(View.VISIBLE);
        navHeader.setVisibility(View.VISIBLE);
        downloadCurrentView();
        if (map != null) {
            map.getLocationComponent().setCameraMode(CameraMode.TRACKING_COMPASS);
            map.easeCamera(CameraUpdateFactory.tiltTo(0), 1000);
        }
        updateRouteImmediately();
    }

    private void downloadCurrentView() {
        if (map == null || cachedMbtilesFile == null) return;
        String styleId = "mbtiles://" + cachedMbtilesFile.getAbsolutePath().replace("\\", "/");
        LatLngBounds bounds = map.getProjection().getVisibleRegion().latLngBounds;
        // EXPLORER OPTIMIZATION: Max zoom level 19 for extremely high-detail terrain features
        OfflineRegionDefinition definition = new OfflineTilePyramidRegionDefinition(styleId, bounds, map.getCameraPosition().zoom, 19, getResources().getDisplayMetrics().density);
        OfflineManager.getInstance(this).createOfflineRegion(definition, new byte[0], new OfflineManager.CreateOfflineRegionCallback() {
            @Override public void onCreate(OfflineRegion offlineRegion) { offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE); }
            @Override public void onError(String error) { Log.e("Offline", error); }
        });
    }

    private void toggleMapLayer() {
        if (map == null) return;
        if (cachedMbtilesFile == null) {
            layerButton.setText("STREETS");
            return;
        }
        mapMode = (mapMode + 1) % 2;
        layerButton.setText(mapMode == 1 ? "SAT (Online)" : "MAP");
        map.setStyle(new Style.Builder().fromJson(buildStyleJson(cachedMbtilesFile, mapMode)), style -> {
            activeMapStyle = style;
            enableLocationComponent(style);
        });
    }

    private void locateCurrentPosition() {
        Location location = lastLocation != null ? lastLocation : getBestLastLocation();
        if (map == null || location == null) {
            Toast.makeText(this, "Waiting for current location", Toast.LENGTH_SHORT).show();
            return;
        }

        map.easeCamera(CameraUpdateFactory.newLatLngZoom(
            new LatLng(location.getLatitude(), location.getLongitude()), 16), 500);
    }

    @Override public void onMapReady(@NonNull MapLibreMap mapLibreMap) { map = mapLibreMap; }

    private void prepareMapData() {
        executor.execute(() -> {
            try {
                cachedMbtilesFile = copyMapIfNeeded("philippines.mbtiles");
                String styleJson = buildStyleJson(cachedMbtilesFile, mapMode);
                runOnUiThread(() -> mapView.getMapAsync(m -> { map = m; initializeMap(styleJson); }));
            } catch (IOException e) { runOnUiThread(() -> { loadingBar.setVisibility(View.GONE); coordinatesText.setText("Error Loading Map"); }); }
        });
    }

    private void initializeMap(String styleJson) {
        Location last = getBestLastLocation();
        if (last != null) lastLocation = last;
        LatLng startPoint = (last != null) ? new LatLng(last.getLatitude(), last.getLongitude()) : new LatLng(12.4, 121.0);
        map.getUiSettings().setCompassEnabled(true);
        map.setCameraPosition(new CameraPosition.Builder().target(startPoint).zoom(last != null ? 15.0f : 5.3f).build());
        map.setStyle(new Style.Builder().fromJson(styleJson), style -> {
            activeMapStyle = style;
            map.addOnMapLongClickListener(p -> { placePin(p); return true; });
            map.addOnMapClickListener(p -> { removePin(); return true; });
            enableLocationComponent(style);
            loadingBar.setVisibility(View.GONE);
            mapView.setVisibility(View.VISIBLE);
        });
    }

    private Location getBestLastLocation() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null;
        Location last = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
        if (last == null) last = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
        return last;
    }

    private String buildStyleJson(File mbtiles, int mode) {
        String uri = "mbtiles://" + mbtiles.getAbsolutePath().replace("\\", "/");
        String satUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}";
        boolean isSat = (mode == 1);
        String satSrc = isSat ? "\"satellite\":{\"type\":\"raster\",\"tiles\":[\"" + satUrl + "\"],\"tileSize\":256}," : "";
        String satLyr = isSat ? "{\"id\":\"sat\",\"type\":\"raster\",\"source\":\"satellite\"}," : "";
        
        // OFF-ROAD OPTIMIZATION: Make terrain features primary, streets ghost-like
        String land = isSat ? "rgba(0,0,0,0)" : "#f8f9fa";
        String water = isSat ? "rgba(0,0,0,0)" : "#aadaff";
        String roadMain = isSat ? "rgba(255,255,255,0.15)" : "#fbd15b"; // 15% opacity on Sat
        String roadLocal = isSat ? "rgba(255,255,255,0.1)" : "#ffffff"; // 10% opacity on Sat
        
        String bgLayer = isSat ? satLyr : "{\"id\":\"bg\",\"type\":\"background\",\"paint\":{\"background-color\":\"" + water + "\"}},";
        return "{\"version\":8,\"sources\":{" + satSrc + "\"phils\":{\"type\":\"vector\",\"url\":\"" + uri + "\"}},"
            + "\"glyphs\":\"asset://fonts/{fontstack}/{range}.pbf\","
            + "\"layers\":[" + bgLayer
            + "{\"id\":\"l\",\"type\":\"fill\",\"source\":\"phils\",\"source-layer\":\"land\",\"paint\":{\"fill-color\":\"" + land + "\",\"fill-opacity\":" + (isSat ? 0 : 1) + "}},"
            + "{\"id\":\"r-case\",\"type\":\"line\",\"source\":\"phils\",\"source-layer\":\"transportation\",\"paint\":{\"line-color\":\"#ced4da\",\"line-width\":[\"interpolate\",[\"linear\"],[\"zoom\"],12,1,18,10],\"line-opacity\":" + (isSat ? 0.05 : 1) + "}},"
            + "{\"id\":\"r-local\",\"type\":\"line\",\"source\":\"phils\",\"source-layer\":\"transportation\",\"paint\":{\"line-color\":\"" + roadLocal + "\",\"line-width\":[\"interpolate\",[\"linear\"],[\"zoom\"],12,0.5,18,8]}},"
            + "{\"id\":\"r-main\",\"type\":\"line\",\"source\":\"phils\",\"source-layer\":\"transportation\",\"filter\":[\"in\",\"class\",\"primary\",\"secondary\",\"trunk\"],\"paint\":{\"line-color\":\"" + roadMain + "\",\"line-width\":[\"interpolate\",[\"linear\"],[\"zoom\"],5,1,18,12]}},"
            + "{\"id\":\"p\",\"type\":\"symbol\",\"source\":\"phils\",\"source-layer\":\"place\",\"layout\":{\"text-field\":\"{name:latin}\",\"text-font\":[\"OpenSans-Regular\"],\"text-size\":14},\"paint\":{\"text-color\":\"" + (isSat ? "rgba(255,255,255,0.6)" : "#000000") + "\",\"text-halo-color\":\"" + (isSat ? "rgba(0,0,0,0.4)" : "#ffffff") + "\",\"text-halo-width\":2}}]}";
    }

    private String buildStreetStyleJson() {
        return "{\"version\":8,\"sources\":{\"streets\":{\"type\":\"raster\",\"tiles\":[\""
            + STREET_TILES_URL + "\"],\"tileSize\":256,\"attribution\":\"© OpenStreetMap contributors\"}},"
            + "\"layers\":[{\"id\":\"streets\",\"type\":\"raster\",\"source\":\"streets\"}]}";
    }

    private void removePin() {
        if (map == null) return;
        isNavMode = false;
        for (Marker waypoint : routeWaypoints) map.removeMarker(waypoint);
        routeWaypoints.clear();
        customRoutePoints.clear();
        clearRouteLines();
        selectedMarker = null; nextTurnInfo = "";
        goButton.setVisibility(View.GONE); routeTypeButton.setVisibility(View.GONE); navHeader.setVisibility(View.GONE);
        map.getLocationComponent().setCameraMode(CameraMode.TRACKING); map.easeCamera(CameraUpdateFactory.tiltTo(0), 1000);
    }

    private void placePin(@NonNull LatLng point) {
        if (map == null) return;
        customRoutePoints.add(point);
        selectedMarker = map.addMarker(new MarkerOptions()
            .position(point)
            .title("Waypoint " + customRoutePoints.size()));
        routeWaypoints.add(selectedMarker);
        goButton.setVisibility(View.VISIBLE); routeTypeButton.setVisibility(View.VISIBLE);
        navHeader.setVisibility(View.VISIBLE); 
        lastRouteUpdateTime = 0;
        updateRouteImmediately();
    }

    private void updateRouteImmediately() {
        Location current = (lastLocation != null) ? lastLocation : getBestLastLocation();
        if (current != null) updateRoute(current);
    }

    @SuppressWarnings("MissingPermission")
    @Override public void onLocationChanged(@NonNull Location location) {
        lastLocation = location;
        if (gnssEngine != null) gnssEngine.onSystemLocationReceived(location);
        if (map != null && map.getLocationComponent().isLocationComponentActivated()) {
            map.getLocationComponent().forceLocationUpdate(location);
        }
        updateRoute(location);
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
                    nextTurnInfo = path.getInstructions().isEmpty() ? "Follow road" : path.getInstructions().get(0).getName();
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
        bearingText.setText(String.format(Locale.US, "MISSION: %s | %s | %s", mode, h, distStr));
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

    private void startLocationUpdates() {
        if (hasFineLocationPermission()) {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this);
            if (gnssEngine != null) gnssEngine.start();
        }
    }

    private void copyCoordinates() {
        if (lastLocation == null) return;
        String c = String.format(Locale.US, "%.6f, %.6f", lastLocation.getLatitude(), lastLocation.getLongitude());
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Pos", c));
        Toast.makeText(this, "Pos copied", Toast.LENGTH_SHORT).show();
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
            .setPositiveButton("Close", null)
            .show();
    }

    @Override public void onProviderEnabled(@NonNull String provider) {}
    @Override public void onProviderDisabled(@NonNull String provider) {}
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    @Override protected void onStart() { super.onStart(); mapView.onStart(); startLocationUpdates(); }
    @Override protected void onResume() { super.onResume(); mapView.onResume(); }
    @Override protected void onPause() { mapView.onPause(); super.onPause(); }
    @Override protected void onStop() { mapView.onStop(); locationManager.removeUpdates(this); if (gnssEngine != null) gnssEngine.stop(); super.onStop(); }
    @Override protected void onDestroy() { if (gnssEngine != null) gnssEngine.destroy(); executor.shutdown(); mapView.onDestroy(); super.onDestroy(); }
    @Override public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }

    private File copyMapIfNeeded(String filename) throws IOException {
        File dir = new File(getFilesDir(), "maps"); if (!dir.exists() && !dir.mkdirs()) throw new IOException();
        File dest = new File(dir, filename); if (dest.exists() && dest.length() > 1_000_000L) return dest;
        try (InputStream in = getAssets().open("maps/" + filename); FileOutputStream out = new FileOutputStream(dest)) {
            byte[] b = new byte[128 * 1024]; int c; while ((c = in.read(b)) != -1) out.write(b, 0, c);
        }
        return dest;
    }

    private void startApp() {
        if (appStarted) return;
        appStarted = true;
        executor.execute(() -> {
            try {
                cachedMbtilesFile = copyMapIfNeeded("philippines.mbtiles");
                initGraphHopper();
                String styleJson = buildStyleJson(cachedMbtilesFile, mapMode);
                runOnUiThread(() -> mapView.getMapAsync(m -> { map = m; initializeMap(styleJson); }));
            } catch (IOException e) {
                cachedMbtilesFile = null;
                String streetStyle = buildStreetStyleJson();
                runOnUiThread(() -> mapView.getMapAsync(m -> {
                    map = m;
                    layerButton.setText("STREETS");
                    initializeMap(streetStyle);
                }));
            }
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
            lc.setCameraMode(isNavMode ? CameraMode.TRACKING_COMPASS : CameraMode.TRACKING);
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
                Toast.makeText(this, "Location permission required", Toast.LENGTH_LONG).show();
            }
        }
    }
}
