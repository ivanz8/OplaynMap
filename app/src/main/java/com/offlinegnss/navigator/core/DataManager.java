package com.offlinegnss.navigator.core;

import android.content.Context;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Handles offline assets and app-private storage.
 */
public class DataManager {
    private static final String TAG = "DataManager";
    private final Context context;

    public DataManager(Context context) {
        this.context = context;
    }

    public interface Callback {
        void onDataReady(File mbtilesFile);
        void onError(String message);
    }

    /**
     * Ensures the large MBTiles file is available in internal storage.
     */
    public void prepareMapData(String filename, Callback callback) {
        new Thread(() -> {
            try {
                File dir = new File(context.getFilesDir(), "maps");
                if (!dir.exists() && !dir.mkdirs()) throw new IOException("Cannot create maps dir");
                
                File dest = new File(dir, filename);
                if (dest.exists() && dest.length() > 1_000_000L) {
                    callback.onDataReady(dest);
                    return;
                }

                Log.i(TAG, "Copying map asset to storage: " + filename);
                try (InputStream in = context.getAssets().open("maps/" + filename);
                     FileOutputStream out = new FileOutputStream(dest)) {
                    byte[] buffer = new byte[128 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                }
                callback.onDataReady(dest);
            } catch (IOException e) {
                Log.e(TAG, "Map data error", e);
                callback.onError("Storage error: " + e.getMessage());
            }
        }).start();
    }
}
