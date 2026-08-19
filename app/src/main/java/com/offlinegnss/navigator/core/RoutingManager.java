package com.offlinegnss.navigator.core;

import android.content.Context;
import android.graphics.Color;
import android.location.Location;
import android.util.Log;
import com.graphhopper.GHRequest;
import com.graphhopper.GHResponse;
import com.graphhopper.GraphHopper;
import com.graphhopper.ResponsePath;
import com.graphhopper.config.CHProfile;
import com.graphhopper.config.Profile;
import com.offlinegnss.navigator.gnss.PositionEstimate;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.maplibre.android.geometry.LatLng;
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

/**
 * Handles routing logic: Direct Tactical and Road routing (Online/Offline).
 */
public class RoutingManager {
    private static final String TAG = "RoutingManager";
    
    private final Context context;
    private final ExecutorService executor;
    private GraphHopper hopper;
    private boolean hopperLoaded = false;
    private long lastRequestId = 0;

    public interface RouteCallback {
        void onRouteCalculated(List<LatLng> points, double distance, String modeLabel);
        void onFallbackRequired(LatLng start, LatLng end, Location current);
    }

    public RoutingManager(Context context, ExecutorService executor) {
        this.context = context;
        this.executor = executor;
    }

    public void initOfflineRouter(File baseDir, Runnable onReady) {
        executor.execute(() -> {
            File folder = new File(baseDir, "routing");
            if (!folder.exists() && !folder.mkdirs()) return;
            try {
                hopper = new GraphHopper();
                hopper.setGraphHopperLocation(folder.getAbsolutePath());
                Profile p = new Profile("car").setVehicle("car").setWeighting("fastest");
                hopper.setProfiles(p);
                hopper.getCHPreparationHandler().setCHProfiles(new CHProfile("car"));
                if (new File(folder, "nodes").exists()) {
                    hopper.importOrLoad();
                    hopperLoaded = true;
                    if (onReady != null) onReady.run();
                }
            } catch (Exception e) {
                Log.e(TAG, "GraphHopper load failed", e);
            }
        });
    }

    public boolean isOfflineReady() { return hopperLoaded; }

    public void calculateTactical(LatLng start, LatLng end, Location current, RouteCallback callback) {
        float[] res = new float[1];
        Location.distanceBetween(start.getLatitude(), start.getLongitude(), end.getLatitude(), end.getLongitude(), res);
        List<LatLng> pts = new ArrayList<>();
        pts.add(start);
        pts.add(end);
        callback.onRouteCalculated(pts, res[0], "DIRECT");
    }

    public void calculateOnlineRoads(LatLng start, LatLng end, Location current, RouteCallback callback) {
        final long requestId = ++lastRequestId;
        executor.execute(() -> {
            try {
                String urlStr = String.format(Locale.US, "https://router.project-osrm.org/route/v1/driving/%f,%f;%f,%f?overview=full&geometries=geojson", 
                    start.getLongitude(), start.getLatitude(), end.getLongitude(), end.getLatitude());
                
                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setRequestProperty("User-Agent", "OplaynMap/1.0");
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);

                if (conn.getResponseCode() != 200) throw new IOException("HTTP " + conn.getResponseCode());

                BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                StringBuilder sb = new StringBuilder();
                String ln;
                while ((ln = r.readLine()) != null) sb.append(ln);
                
                JSONObject json = new JSONObject(sb.toString());
                if (json.getString("code").equals("Ok")) {
                    JSONObject route = json.getJSONArray("routes").getJSONObject(0);
                    double d = route.getDouble("distance");
                    JSONArray coords = route.getJSONObject("geometry").getJSONArray("coordinates");
                    List<LatLng> pts = new ArrayList<>();
                    pts.add(start);
                    for (int i = 0; i < coords.length(); i++) {
                        JSONArray p = coords.getJSONArray(i);
                        pts.add(new LatLng(p.getDouble(1), p.getDouble(0)));
                    }
                    if (requestId == lastRequestId) {
                        callback.onRouteCalculated(pts, d, "ROADS-ONLINE");
                    }
                }
            } catch (Exception e) {
                if (requestId == lastRequestId) callback.onFallbackRequired(start, end, current);
            }
        });
    }

    public void calculateOfflineRoads(LatLng start, LatLng end, Location current, RouteCallback callback) {
        executor.execute(() -> {
            GHRequest req = new GHRequest(start.getLatitude(), start.getLongitude(), end.getLatitude(), end.getLongitude()).setProfile("car");
            try {
                GHResponse rsp = hopper.route(req);
                if (!rsp.hasErrors()) {
                    ResponsePath path = rsp.getBest();
                    List<LatLng> pts = new ArrayList<>();
                    pts.add(start);
                    for (int i = 0; i < path.getPoints().size(); i++) {
                        pts.add(new LatLng(path.getPoints().getLat(i), path.getPoints().getLon(i)));
                    }
                    callback.onRouteCalculated(pts, path.getDistance(), "ROADS-OFFLINE");
                } else {
                    callback.onFallbackRequired(start, end, current);
                }
            } catch (Exception e) {
                callback.onFallbackRequired(start, end, current);
            }
        });
    }
}
