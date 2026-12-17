package com.offlinegnss.navigator.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the user's saved places and the stops of the last session (so a pin and route survive the app
 * being closed). Only names and coordinates are stored, as JSON in private SharedPreferences.
 */
public final class PlaceStore {

    public static final class Place {
        public final String name;
        public final double lat;
        public final double lon;

        public Place(String name, double lat, double lon) {
            this.name = name == null ? "" : name;
            this.lat = lat;
            this.lon = lon;
        }
    }

    private static final String PREFS = "places";
    private static final String KEY_SAVED = "saved";
    private static final String KEY_SESSION = "session";
    private static final int MAX_SAVED = 200;
    private static final int MAX_SESSION = 50;

    private final SharedPreferences prefs;

    public PlaceStore(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public List<Place> savedPlaces() { return read(KEY_SAVED); }

    public void addPlace(String name, double lat, double lon) {
        List<Place> list = read(KEY_SAVED);
        if (list.size() >= MAX_SAVED) list.remove(0);
        list.add(new Place(name, lat, lon));
        write(KEY_SAVED, list);
    }

    public void deletePlace(int index) {
        List<Place> list = read(KEY_SAVED);
        if (index < 0 || index >= list.size()) return;
        list.remove(index);
        write(KEY_SAVED, list);
    }

    /** An empty list clears the stored session. */
    public void saveSession(List<Place> stops) {
        List<Place> list = stops.size() > MAX_SESSION ? stops.subList(0, MAX_SESSION) : stops;
        write(KEY_SESSION, list);
    }

    public List<Place> loadSession() { return read(KEY_SESSION); }

    private List<Place> read(String key) {
        List<Place> out = new ArrayList<>();
        String json = prefs.getString(key, null);
        if (json == null) return out;
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.getJSONObject(i);
                out.add(new Place(o.optString("name", ""), o.getDouble("lat"), o.getDouble("lon")));
            }
        } catch (JSONException e) {
            out.clear(); // unreadable data: start empty rather than crash
        }
        return out;
    }

    private void write(String key, List<Place> places) {
        JSONArray array = new JSONArray();
        try {
            for (Place p : places) {
                array.put(new JSONObject().put("name", p.name).put("lat", p.lat).put("lon", p.lon));
            }
        } catch (JSONException e) {
            return;
        }
        prefs.edit().putString(key, array.toString()).apply();
    }
}
