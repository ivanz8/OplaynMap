package com.offlinegnss.navigator;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;

import com.graphhopper.GHRequest;
import com.graphhopper.GHResponse;
import com.graphhopper.GraphHopper;
import com.graphhopper.ResponsePath;
import com.graphhopper.config.CHProfile;
import com.graphhopper.config.Profile;
import com.graphhopper.util.PointList;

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
    private TextView coordinatesText, bearingText;
    private ProgressBar loadingBar;
    private View navHeader;
    private Button goButton, routeTypeButton, layerButton;
    private Marker selectedMarker;
    private Polyline routeLine;
    private LocationManager locationManager;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    
    private Location lastLocation = null;
    private int lockedSats = 0;
    private int mapMode = 0; // 0: Map, 1: Satellite
    private boolean isNavMode = false, isStreetRouting = false, hopperLoaded = false;
    private String nextTurnInfo = "";
    private File cachedMbtilesFile;
    private GraphHopper hopper;

    private final GnssStatus.Callback gnssCallback = new GnssStatus.Callback() {
        @Override
        public void onSatelliteStatusChanged(@NonNull GnssStatus status) {
            int fixed = 0;
            for (int i = 0; i < status.getSatelliteCount(); i++) if (status.usedInFix(i)) fixed++;
            lockedSats = fixed;
        }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        MapLibre.getInstance(this);
        setContentView(R.layout.activity_main);

        mapView = findViewById(R.id.mapView);
        coordinatesText = findViewById(R.id.coordinatesText);
        bearingText = findViewById(R.id.bearingText);
        loadingBar = findViewById(R.id.loadingBar);
        navHeader = findViewById(R.id.navHeader);
        goButton = findViewById(R.id.goButton);
        routeTypeButton = findViewById(R.id.routeTypeButton);
        layerButton = findViewById(R.id.layerButton);
        
        findViewById(R.id.copyButton).setOnClickListener(v -> copyCoordinates());
        layerButton.setOnClickListener(v -> toggleMapLayer());
        routeTypeButton.setOnClickListener(v -> toggleRouteType());
        goButton.setOnClickListener(v -> startNavigation());
        
        mapView.onCreate(savedInstanceState);
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        checkPermissionsAndStart();
    }

    private void toggleRouteType() {
        isStreetRouting = !isStreetRouting;
        routeTypeButton.setText(isStreetRouting ? "ROADS" : "DIRECT");
        nextTurnInfo = ""; 
        if (routeLine != null && map != null) { map.removePolyline(routeLine); routeLine = null; }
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
        OfflineRegionDefinition definition = new OfflineTilePyramidRegionDefinition(styleId, bounds, map.getCameraPosition().zoom, 18, getResources().getDisplayMetrics().density);
        OfflineManager.getInstance(this).createOfflineRegion(definition, new byte[0], new OfflineManager.CreateOfflineRegionCallback() {
            @Override public void onCreate(OfflineRegion offlineRegion) { offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE); }
            @Override public void onError(String error) { Log.e("Offline", error); }
        });
    }

    private void toggleMapLayer() {
        if (map == null || cachedMbtilesFile == null) return;
        mapMode = (mapMode + 1) % 2;
        layerButton.setText(mapMode == 1 ? "SAT" : "MAP");
        map.setStyle(new Style.Builder().fromJson(buildStyleJson(cachedMbtilesFile, mapMode)), this::enableLocationComponent);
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
        map.setCameraPosition(new CameraPosition.Builder()
                .target(startPoint)
                .zoom(last != null ? 15.0f : 5.3f)
                .build());
        map.setStyle(new Style.Builder().fromJson(styleJson), style -> {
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
        String land = isSat ? "rgba(0,0,0,0)" : "#f8f9fa";
        String water = isSat ? "rgba(0,0,0,0)" : "#aadaff";
        String roadMain = isSat ? "rgba(255,255,255,0.4)" : "#fbd15b";
        String bgLayer = isSat ? satLyr : "{\"id\":\"bg\",\"type\":\"background\",\"paint\":{\"background-color\":\"" + water + "\"}},";
        return "{\"version\":8,\"sources\":{" + satSrc + "\"phils\":{\"type\":\"vector\",\"url\":\"" + uri + "\"}},"
            + "\"glyphs\":\"asset://fonts/{fontstack}/{range}.pbf\","
            + "\"layers\":[" + bgLayer
            + "{\"id\":\"l\",\"type\":\"fill\",\"source\":\"phils\",\"source-layer\":\"land\",\"paint\":{\"fill-color\":\"" + land + "\",\"fill-opacity\":" + (isSat ? 0 : 1) + "}},"
            + "{\"id\":\"r-case\",\"type\":\"line\",\"source\":\"phils\",\"source-layer\":\"transportation\",\"paint\":{\"line-color\":\"#ced4da\",\"line-width\":[\"interpolate\",[\"linear\"],[\"zoom\"],12,1,18,10],\"line-opacity\":" + (isSat ? 0.3 : 1) + "}},"
            + "{\"id\":\"r-main\",\"type\":\"line\",\"source\":\"phils\",\"source-layer\":\"transportation\",\"filter\":[\"in\",\"class\",\"primary\",\"secondary\",\"trunk\"],\"paint\":{\"line-color\":\"" + roadMain + "\",\"line-width\":[\"interpolate\",[\"linear\"],[\"zoom\"],5,1,18,12]}},"
            + "{\"id\":\"p\",\"type\":\"symbol\",\"source\":\"phils\",\"source-layer\":\"place\",\"layout\":{\"text-field\":\"{name:latin}\",\"text-font\":[\"OpenSans-Regular\"],\"text-size\":14},\"paint\":{\"text-color\":\"" + (isSat ? "#ffffff" : "#000000") + "\",\"text-halo-color\":\"" + (isSat ? "#000000" : "#ffffff") + "\",\"text-halo-width\":2}}]}";
    }

    private void removePin() {
        if (map == null) return;
        isNavMode = false; if (selectedMarker != null) map.removeMarker(selectedMarker);
        if (routeLine != null) map.removePolyline(routeLine);
        selectedMarker = null; routeLine = null; nextTurnInfo = "";
        goButton.setVisibility(View.GONE); routeTypeButton.setVisibility(View.GONE); navHeader.setVisibility(View.GONE);
        map.getLocationComponent().setCameraMode(CameraMode.TRACKING); map.easeCamera(CameraUpdateFactory.tiltTo(0), 1000);
    }

    private void placePin(@NonNull LatLng point) {
        removePin();
        selectedMarker = map.addMarker(new MarkerOptions().position(point).title("Target"));
        goButton.setVisibility(View.VISIBLE); routeTypeButton.setVisibility(View.VISIBLE);
        navHeader.setVisibility(View.VISIBLE); 
        updateRouteImmediately();
    }

    private void updateRouteImmediately() {
        Location current = (lastLocation != null) ? lastLocation : getBestLastLocation();
        if (current != null) updateRoute(current);
    }

    @SuppressWarnings("MissingPermission")
    @Override public void onLocationChanged(@NonNull Location location) {
        lastLocation = location;
        if (map == null) return;
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            LocationComponent lc = map.getLocationComponent();
            if (lc.isLocationComponentActivated()) {
                if (!lc.isLocationComponentEnabled()) lc.setLocationComponentEnabled(true);
                lc.forceLocationUpdate(location);
            }
        }
        updateRoute(location);
    }

    private void updateRoute(Location current) {
        if (selectedMarker == null) {
            coordinatesText.setText(String.format(Locale.US, "%.6f, %.6f | σ %.1fm | SATS: %d", 
                current.getLatitude(), current.getLongitude(), current.getAccuracy(), lockedSats));
            return;
        }
        LatLng start = new LatLng(current.getLatitude(), current.getLongitude());
        LatLng end = selectedMarker.getPosition();
        if (isStreetRouting) {
            if (hopperLoaded) calculateOfflineStreet(start, end, current);
            else calculateOnlineStreet(start, end, current);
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
                    double dist = path.getDistance();
                    runOnUiThread(() -> { drawRoute(pts, Color.parseColor("#00FFFF"), 10); updateHeader(current, end, dist, "ROADS"); });
                } else calculateOnlineStreet(start, end, current);
            } catch (Exception e) { calculateOnlineStreet(start, end, current); }
        });
    }

    private void calculateOnlineStreet(LatLng start, LatLng end, Location current) {
        executor.execute(() -> {
            try {
                String url = String.format(Locale.US, "https://router.project-osrm.org/route/v1/driving/%f,%f;%f,%f?overview=full&geometries=geojson", start.getLongitude(), start.getLatitude(), end.getLongitude(), end.getLatitude());
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setRequestProperty("User-Agent", "TacticalNav/1.0");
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
                    runOnUiThread(() -> { drawRoute(pts, Color.parseColor("#00FFFF"), 10); updateHeader(current, end, d, "ROADS"); });
                } else runOnUiThread(() -> showTacticalLine(start, end, current));
            } catch (IOException | JSONException e) { runOnUiThread(() -> showTacticalLine(start, end, current)); }
        });
    }

    private void showTacticalLine(LatLng start, LatLng end, Location current) {
        nextTurnInfo = "";
        List<LatLng> pts = new ArrayList<>(); pts.add(start); pts.add(end);
        float[] res = new float[1]; Location.distanceBetween(start.getLatitude(), start.getLongitude(), end.getLatitude(), end.getLongitude(), res);
        final float dist = res[0];
        runOnUiThread(() -> { drawRoute(pts, Color.parseColor("#00FFFF"), 10); updateHeader(current, end, dist, "DIRECT"); });
    }

    private void updateHeader(Location current, LatLng end, double dist, String mode) {
        double lat1 = Math.toRadians(current.getLatitude()); double lon1 = Math.toRadians(current.getLongitude());
        double lat2 = Math.toRadians(end.getLatitude()); double lon2 = Math.toRadians(end.getLongitude());
        double brng = (Math.toDegrees(Math.atan2(Math.sin(lon2-lon1)*Math.cos(lat2), Math.cos(lat1)*Math.sin(lat2)-Math.sin(lat1)*Math.cos(lat2)*Math.cos(lon2-lon1))) + 360) % 360;
        String[] dirs = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        String h = !nextTurnInfo.isEmpty() ? nextTurnInfo : String.format(Locale.US, "%.0f° %s", brng, dirs[(int)Math.round(brng/45)%8]);
        
        String distStr = (dist > 1000 ? String.format(Locale.US, "%.2fkm", dist/1000) : (int)dist+"m");
        bearingText.setText(String.format(Locale.US, "MISSION: %s | %s | %s", mode, h, distStr));
        
        coordinatesText.setText(String.format(Locale.US, "%.6f, %.6f | σ %.1fm | SATS: %d", 
            current.getLatitude(), current.getLongitude(), current.getAccuracy(), lockedSats));
    }

    private void drawRoute(List<LatLng> points, int color, int width) {
        if (map == null) return;
        if (routeLine != null) map.removePolyline(routeLine);
        routeLine = map.addPolyline(new PolylineOptions().addAll(points).color(color).width(width));
    }

    private void checkPermissionsAndStart() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.READ_EXTERNAL_STORAGE}, LOCATION_PERMISSION_REQUEST);
        } else { startApp(); }
    }

    private void startApp() { startLocationUpdates(); prepareMapData(); initGraphHopper(); }

    private void initGraphHopper() {
        executor.execute(() -> {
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
        });
    }

    @SuppressWarnings("MissingPermission")
    private void enableLocationComponent(@NonNull Style style) {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            LocationComponent lc = map.getLocationComponent();
            LocationComponentOptions opt = LocationComponentOptions.builder(this)
                .elevation(8)
                .accuracyAlpha(0.2f)
                .accuracyColor(Color.parseColor("#00FFFF"))
                .build();
            lc.activateLocationComponent(LocationComponentActivationOptions.builder(this, style)
                .useDefaultLocationEngine(false)
                .locationComponentOptions(opt)
                .build());
            lc.setLocationComponentEnabled(true);
            lc.setCameraMode(isNavMode ? CameraMode.TRACKING_COMPASS : CameraMode.TRACKING);
            lc.setRenderMode(RenderMode.COMPASS); 
            if (lastLocation != null) lc.forceLocationUpdate(lastLocation);
            startLocationUpdates();
        }
    }

    private void startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this);
            locationManager.registerGnssStatusCallback(getMainExecutor(), gnssCallback);
        }
    }

    private void copyCoordinates() {
        if (lastLocation == null) return;
        String c = String.format(Locale.US, "%.6f, %.6f", lastLocation.getLatitude(), lastLocation.getLongitude());
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Pos", c));
        Toast.makeText(this, "Pos copied", Toast.LENGTH_SHORT).show();
    }

    @Override public void onProviderEnabled(@NonNull String provider) {}
    @Override public void onProviderDisabled(@NonNull String provider) {}
    @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
    @Override protected void onStart() { super.onStart(); mapView.onStart(); startLocationUpdates(); }
    @Override protected void onResume() { super.onResume(); mapView.onResume(); }
    @Override protected void onPause() { mapView.onPause(); super.onPause(); }
    @Override protected void onStop() { mapView.onStop(); locationManager.removeUpdates(this); super.onStop(); }
    @Override protected void onDestroy() { executor.shutdown(); mapView.onDestroy(); super.onDestroy(); }
    @Override public void onLowMemory() { super.onLowMemory(); mapView.onLowMemory(); }

    private File copyMapIfNeeded(String filename) throws IOException {
        File dir = new File(getFilesDir(), "maps"); if (!dir.exists() && !dir.mkdirs()) throw new IOException();
        File dest = new File(dir, filename); if (dest.exists() && dest.length() > 1_000_000L) return dest;
        try (InputStream in = getAssets().open("maps/" + filename); FileOutputStream out = new FileOutputStream(dest)) {
            byte[] b = new byte[128 * 1024]; int c; while ((c = in.read(b)) != -1) out.write(b, 0, c);
        }
        return dest;
    }

    @Override public void onRequestPermissionsResult(int rc, @NonNull String[] p, @NonNull int[] g) { 
        super.onRequestPermissionsResult(rc, p, g);
        if (rc == LOCATION_PERMISSION_REQUEST && g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) startApp(); 
    }
}
