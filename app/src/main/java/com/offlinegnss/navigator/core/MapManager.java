package com.offlinegnss.navigator.core;

import android.content.Context;
import android.graphics.Color;
import android.location.Location;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.geometry.LatLngBounds;
import org.maplibre.android.location.LocationComponent;
import org.maplibre.android.location.LocationComponentActivationOptions;
import org.maplibre.android.location.LocationComponentOptions;
import org.maplibre.android.location.modes.CameraMode;
import org.maplibre.android.location.modes.RenderMode;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.Style;
import org.maplibre.android.offline.OfflineManager;
import org.maplibre.android.offline.OfflineRegion;
import org.maplibre.android.offline.OfflineRegionDefinition;
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition;
import java.io.File;

/**
 * Manages MapLibre operations with enhanced arrow visibility and responsiveness.
 */
public class MapManager {
    private final Context context;
    private MapLibreMap map;

    public MapManager(Context context) {
        this.context = context;
    }

    public void attachMap(MapLibreMap map) {
        this.map = map;
    }

    @SuppressWarnings("MissingPermission")
    public void enableLocationComponent(@NonNull Style style, boolean isNavMode, Location lastLocation) {
        if (map == null) return;

        LocationComponentOptions opt = LocationComponentOptions.builder(context)
            .elevation(12) 
            .accuracyAlpha(0.25f)
            .accuracyColor(Color.parseColor("#00FFFF"))
            // Using a high-visibility tactical style for the arrow
            .bearingTintColor(Color.parseColor("#00FFFF"))
            .foregroundTintColor(Color.parseColor("#00FFFF"))
            .build();

        LocationComponentActivationOptions activationOptions = LocationComponentActivationOptions.builder(context, style)
            .useDefaultLocationEngine(false)
            .locationComponentOptions(opt)
            .build();
        
        LocationComponent lc = map.getLocationComponent();
        lc.activateLocationComponent(activationOptions);
        lc.setLocationComponentEnabled(true);
        
        // Force rendering on top
        lc.setCameraMode(isNavMode ? CameraMode.TRACKING_COMPASS : CameraMode.TRACKING);
        lc.setRenderMode(RenderMode.COMPASS); 

        if (lastLocation != null) {
            lc.forceLocationUpdate(lastLocation);
        }

        // Safety Refresh for Samsung: ensure arrow is visible after layer/view changes
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            try {
                if (lc.isLocationComponentActivated()) {
                    lc.setLocationComponentEnabled(true);
                    if (lastLocation != null) lc.forceLocationUpdate(lastLocation);
                }
            } catch (Exception ignored) {}
        }, 1000);
    }

    public String buildStyleJson(File mbtiles, int mode) {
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

    public void downloadCurrentView(File mbtiles) {
        if (map == null || mbtiles == null) return;
        String styleId = "mbtiles://" + mbtiles.getAbsolutePath().replace("\\", "/");
        LatLngBounds bounds = map.getProjection().getVisibleRegion().latLngBounds;
        OfflineRegionDefinition def = new OfflineTilePyramidRegionDefinition(styleId, bounds, map.getCameraPosition().zoom, 18, context.getResources().getDisplayMetrics().density);
        
        OfflineManager.getInstance(context).createOfflineRegion(def, new byte[0], new OfflineManager.CreateOfflineRegionCallback() {
            @Override public void onCreate(OfflineRegion region) { region.setDownloadState(OfflineRegion.STATE_ACTIVE); }
            @Override public void onError(String error) {}
        });
    }
}
