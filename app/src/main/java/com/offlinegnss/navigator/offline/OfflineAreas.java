package com.offlinegnss.navigator.offline;

import android.content.Context;
import android.util.Log;

import com.offlinegnss.navigator.BuildConfig;

import org.json.JSONException;
import org.json.JSONObject;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.geometry.LatLngBounds;
import org.maplibre.android.module.http.HttpRequestUtil;
import org.maplibre.android.offline.OfflineManager;
import org.maplibre.android.offline.OfflineRegion;
import org.maplibre.android.offline.OfflineRegionError;
import org.maplibre.android.offline.OfflineRegionStatus;
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import okhttp3.Dispatcher;
import okhttp3.OkHttpClient;

/**
 * User-initiated offline map areas (radius around a point) using OpenFreeMap tiles.
 * Limits follow the OpenFreeMap terms for offline downloads: at most 3,000 tiles and 50 MB per
 * download, at most 4 parallel requests, and a User-Agent that identifies this app.
 */
public final class OfflineAreas {
    public static final String STYLE_URL = "https://tiles.openfreemap.org/styles/liberty";
    public static final String USER_AGENT =
        "OplaynMap/1.0.0 (Android; com.offlinegnss.navigator; user-initiated offline areas)";
    public static final int MAX_TILES = 3000;
    public static final long MAX_BYTES = 50L * 1024L * 1024L;
    public static final int MIN_ZOOM = 3;
    /** OpenFreeMap vector tiles stop at zoom 14; the map overzooms beyond that. */
    public static final int MAX_ZOOM = 14;
    /**
     * MapTiler satellite areas. Limits follow MapTiler's written approval for this app:
     * radius 1-100 km (second approval, email 2026-12-17; the first one said 1-10 km), zoom up to 16,
     * tiles stay on the user's own device only (no sharing). Anything beyond needs new written approval.
     */
    public static final int SAT_MAX_ZOOM = 16;
    public static final double SAT_MAX_RADIUS_KM = 100.0;
    public static final int SAT_MAX_TILES = 2500;
    public static final long SAT_MAX_BYTES = 400L * 1024L * 1024L;

    public static boolean satelliteAvailable() {
        return !BuildConfig.MAPTILER_KEY.isEmpty();
    }

    public static String satelliteStyleUrl() {
        return "https://api.maptiler.com/maps/satellite-v4/style.json?key=" + BuildConfig.MAPTILER_KEY;
    }
    private static final long STOP_MARGIN_BYTES = 2L * 1024L * 1024L;
    private static final String TAG = "OfflineAreas";

    private OfflineAreas() {}

    public interface DownloadListener {
        void onStarted(OfflineRegion region);
        void onProgress(int percent, long bytes);
        void onComplete();
        /** Download ended early (size or tile limit); the saved part is kept as a partial area. */
        void onStopped(String message);
        void onFailed(String message);
    }

    public interface ListListener {
        void onList(List<Area> areas);
        void onError(String message);
    }

    public interface ResultListener {
        /** errorOrNull is null on success. */
        void onResult(String errorOrNull);
    }

    public static final class Area {
        public final OfflineRegion region;
        public final String name;
        public final double radiusKm;
        public final boolean complete;
        public final long bytes;
        public final boolean satellite;

        Area(OfflineRegion region, String name, double radiusKm, boolean complete, long bytes,
             boolean satellite) {
            this.region = region;
            this.name = name;
            this.radiusKm = radiusKm;
            this.complete = complete;
            this.bytes = bytes;
            this.satellite = satellite;
        }

        public String label() {
            String size = String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
            return name + " | " + (satellite ? "satellite | " : "") + (int) radiusKm + " km | "
                + (complete ? size : "partial, " + size);
        }
    }

    /** Call once at startup: unique User-Agent and at most 4 parallel requests. */
    public static void installHttpClient() {
        Dispatcher dispatcher = new Dispatcher();
        dispatcher.setMaxRequests(4);
        dispatcher.setMaxRequestsPerHost(4);
        OkHttpClient client = new OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .addInterceptor(chain -> chain.proceed(
                chain.request().newBuilder().header("User-Agent", USER_AGENT).build()))
            .build();
        HttpRequestUtil.setOkHttpClient(client);
    }

    public static LatLngBounds boundsFor(LatLng center, double radiusKm) {
        double lat = Math.max(-80.0, Math.min(80.0, center.getLatitude()));
        double dLat = radiusKm / 111.32;
        double dLon = radiusKm / (111.32 * Math.cos(Math.toRadians(lat)));
        double north = Math.min(85.0, center.getLatitude() + dLat);
        double south = Math.max(-85.0, center.getLatitude() - dLat);
        double east = Math.min(180.0, center.getLongitude() + dLon);
        double west = Math.max(-180.0, center.getLongitude() - dLon);
        return LatLngBounds.from(north, east, south, west);
    }

    public static long countTiles(LatLngBounds b, int minZoom, int maxZoom) {
        long total = 0;
        for (int z = minZoom; z <= maxZoom; z++) {
            int x0 = tileX(b.getLonWest(), z);
            int x1 = tileX(b.getLonEast(), z);
            int y0 = tileY(b.getLatNorth(), z);
            int y1 = tileY(b.getLatSouth(), z);
            total += (long) (x1 - x0 + 1) * (long) (y1 - y0 + 1);
        }
        return total;
    }

    /** Highest zoom (up to 14) whose total tile count stays within the 3,000 tile limit. */
    public static int bestMaxZoom(LatLngBounds b) {
        return bestMaxZoom(b, MAX_ZOOM, MAX_TILES);
    }

    /** Highest zoom (up to topZoom) whose total tile count stays within tileLimit. */
    public static int bestMaxZoom(LatLngBounds b, int topZoom, int tileLimit) {
        for (int z = topZoom; z > MIN_ZOOM; z--) {
            if (countTiles(b, MIN_ZOOM, z) <= tileLimit) return z;
        }
        return MIN_ZOOM;
    }

    private static int tileX(double lon, int z) {
        int n = 1 << z;
        int x = (int) Math.floor((lon + 180.0) / 360.0 * n);
        return Math.max(0, Math.min(n - 1, x));
    }

    private static int tileY(double lat, int z) {
        int n = 1 << z;
        double r = Math.toRadians(lat);
        int y = (int) Math.floor((1.0 - Math.log(Math.tan(r) + 1.0 / Math.cos(r)) / Math.PI) / 2.0 * n);
        return Math.max(0, Math.min(n - 1, y));
    }

    public static void download(Context ctx, LatLng center, double radiusKm, String name,
                                final DownloadListener listener) {
        download(ctx, center, radiusKm, name, false, listener);
    }

    public static void download(Context ctx, LatLng center, double radiusKm, String name,
                                boolean satellite, final DownloadListener listener) {
        if (satellite) {
            if (!satelliteAvailable()) {
                listener.onFailed("No MapTiler key set (maptiler.key in local.properties)");
                return;
            }
            if (radiusKm < 1.0 || radiusKm > SAT_MAX_RADIUS_KM) {
                listener.onFailed("Satellite areas must be 1 to 100 km");
                return;
            }
        }
        LatLngBounds bounds = boundsFor(center, radiusKm);
        int maxZoom = satellite ? bestMaxZoom(bounds, SAT_MAX_ZOOM, SAT_MAX_TILES) : bestMaxZoom(bounds);
        String styleUrl = satellite ? satelliteStyleUrl() : STYLE_URL;
        float density = ctx.getResources().getDisplayMetrics().density;
        OfflineTilePyramidRegionDefinition def =
            new OfflineTilePyramidRegionDefinition(styleUrl, bounds, MIN_ZOOM, maxZoom, density);
        byte[] meta = metadata(name, center, radiusKm, maxZoom, satellite);
        OfflineManager.getInstance(ctx.getApplicationContext()).createOfflineRegion(def, meta,
            new OfflineManager.CreateOfflineRegionCallback() {
                @Override public void onCreate(OfflineRegion region) {
                    listener.onStarted(region);
                    observe(region, listener);
                    region.setDownloadState(OfflineRegion.STATE_ACTIVE);
                }

                @Override public void onError(String error) {
                    listener.onFailed(error);
                }
            });
    }

    public static void resume(OfflineRegion region, DownloadListener listener) {
        listener.onStarted(region);
        observe(region, listener);
        region.setDownloadState(OfflineRegion.STATE_ACTIVE);
    }

    private static void observe(final OfflineRegion region, final DownloadListener listener) {
        final boolean[] finished = {false};
        final boolean satellite = isSatellite(region);
        final long maxBytes = satellite ? SAT_MAX_BYTES : MAX_BYTES;
        region.setObserver(new OfflineRegion.OfflineRegionObserver() {
            @Override public void onStatusChanged(OfflineRegionStatus status) {
                if (finished[0]) return;
                long bytes = status.getCompletedResourceSize();
                if (status.isComplete()) {
                    finished[0] = true;
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE);
                    listener.onComplete();
                    return;
                }
                if (bytes >= maxBytes - STOP_MARGIN_BYTES) {
                    finished[0] = true;
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE);
                    listener.onStopped("Stopped at the " + (maxBytes / (1024L * 1024L)) + " MB limit. "
                        + "This area is only partly saved; use a smaller radius for full detail.");
                    return;
                }
                long required = status.getRequiredResourceCount();
                int pct = required > 0
                    ? (int) Math.min(100L, status.getCompletedResourceCount() * 100L / required) : 0;
                listener.onProgress(pct, bytes);
            }

            @Override public void onError(OfflineRegionError error) {
                // Individual resources can fail and be retried; keep the download going.
                Log.w(TAG, error.getReason() + ": " + error.getMessage());
            }

            @Override public void mapboxTileCountLimitExceeded(long limit) {
                if (finished[0]) return;
                finished[0] = true;
                region.setDownloadState(OfflineRegion.STATE_INACTIVE);
                listener.onStopped("Tile limit reached (" + limit + "). The area is only partly saved.");
            }
        });
    }

    public static void list(Context ctx, final ListListener listener) {
        OfflineManager.getInstance(ctx.getApplicationContext()).listOfflineRegions(
            new OfflineManager.ListOfflineRegionsCallback() {
                @Override public void onList(OfflineRegion[] regions) {
                    final List<Area> out = new ArrayList<>();
                    if (regions == null || regions.length == 0) {
                        listener.onList(out);
                        return;
                    }
                    final int[] pending = {regions.length};
                    for (final OfflineRegion r : regions) {
                        r.getStatus(new OfflineRegion.OfflineRegionStatusCallback() {
                            @Override public void onStatus(OfflineRegionStatus s) {
                                out.add(toArea(r, s.isComplete(), s.getCompletedResourceSize()));
                                if (--pending[0] == 0) listener.onList(out);
                            }

                            @Override public void onError(String error) {
                                out.add(toArea(r, false, 0L));
                                if (--pending[0] == 0) listener.onList(out);
                            }
                        });
                    }
                }

                @Override public void onError(String error) {
                    listener.onError(error);
                }
            });
    }

    public static void delete(OfflineRegion region, final ResultListener listener) {
        region.delete(new OfflineRegion.OfflineRegionDeleteCallback() {
            @Override public void onDelete() { listener.onResult(null); }

            @Override public void onError(String error) { listener.onResult(error); }
        });
    }

    private static byte[] metadata(String name, LatLng center, double radiusKm, int maxZoom,
                                   boolean satellite) {
        try {
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("lat", center.getLatitude());
            o.put("lon", center.getLongitude());
            o.put("radiusKm", radiusKm);
            o.put("maxZoom", maxZoom);
            o.put("type", satellite ? "satellite" : "map");
            return o.toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            return new byte[0];
        }
    }

    /** True for areas saved from the MapTiler satellite style (metadata written by this class). */
    private static boolean isSatellite(OfflineRegion r) {
        try {
            JSONObject o = new JSONObject(new String(r.getMetadata(), StandardCharsets.UTF_8));
            return "satellite".equals(o.optString("type", "map"));
        } catch (JSONException | RuntimeException e) {
            return false;
        }
    }

    private static Area toArea(OfflineRegion r, boolean complete, long bytes) {
        String name = "Area " + r.getId();
        double radius = 0;
        try {
            JSONObject o = new JSONObject(new String(r.getMetadata(), StandardCharsets.UTF_8));
            name = o.optString("name", name);
            radius = o.optDouble("radiusKm", 0);
        } catch (JSONException | RuntimeException ignored) {
            // Region without our metadata (for example created by older code): keep the default name.
        }
        return new Area(r, name, radius, complete, bytes, isSatellite(r));
    }
}