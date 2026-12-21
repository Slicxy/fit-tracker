package com.slicxy.fittracker;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Hosts the Fit Tracker web app in a full-screen WebView.
 *
 * The page is served from the APK's bundled assets, or from a newer copy downloaded
 * from the project's GitHub Pages site (checked in the background, applied on the next
 * resume). If the download fails or looks wrong, the bundled copy keeps working.
 */
public class MainActivity extends Activity {
    private static final String TAG = "FitTracker";
    private static final String HOST = "appassets.androidplatform.net";
    private static final String UPDATE_URL = "https://slicxy.github.io/fit-tracker/index.html";
    private static final long CHECK_EVERY_MS = 30L * 60 * 1000;
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    private WebView web;
    private SharedPreferences prefs;
    private volatile boolean updatedFile = false;
    private long lastCheck = 0;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int bg = Color.parseColor("#09090B");
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);

        prefs = getSharedPreferences("web-update", MODE_PRIVATE);
        dropCacheIfAppWasUpdated();

        web = new WebView(this);
        web.setBackgroundColor(bg);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String path = u.getPath();
                if (path == null || path.equals("/")) path = "/index.html";
                String name = path.substring(1);
                if (name.contains("..") || name.contains("/")) return notFound();
                try {
                    return new WebResourceResponse(mime(name), "utf-8", open(name));
                } catch (IOException e) {
                    return notFound();
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                if (HOST.equals(req.getUrl().getHost())) return false;
                startActivity(new Intent(Intent.ACTION_VIEW, req.getUrl()));
                return true;
            }
        });

        if (state != null) web.restoreState(state);
        else web.loadUrl("https://" + HOST + "/index.html");
    }

    private static WebResourceResponse notFound() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                null, new ByteArrayInputStream(new byte[0]));
    }

    /** Downloaded copy of index.html if there is one, otherwise the bundled asset. */
    private InputStream open(String name) throws IOException {
        if (name.equals("index.html")) {
            File f = new File(webDir(), "index.html");
            if (f.isFile()) return new FileInputStream(f);
        }
        return getAssets().open(name);
    }

    private File webDir() {
        return new File(getFilesDir(), "web");
    }

    /** A freshly installed APK may carry a newer bundled page than the old download. */
    private void dropCacheIfAppWasUpdated() {
        try {
            long installed = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
            if (prefs.getLong("installed", 0) != installed) {
                File[] old = webDir().listFiles();
                if (old != null) for (File f : old) f.delete();
                prefs.edit().remove("etag").putLong("installed", installed).apply();
                Log.i(TAG, "app (re)installed: cleared downloaded page");
            }
        } catch (Exception e) {
            Log.w(TAG, "install check failed", e);
        }
    }

    private void checkForUpdate() {
        long now = System.currentTimeMillis();
        if (now - lastCheck < CHECK_EVERY_MS) return;
        lastCheck = now;
        new Thread(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection c = null;
                try {
                    c = (HttpURLConnection) new URL(UPDATE_URL).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(15000);
                    c.setUseCaches(false);
                    String etag = prefs.getString("etag", null);
                    if (etag != null && new File(webDir(), "index.html").isFile())
                        c.setRequestProperty("If-None-Match", etag);
                    int code = c.getResponseCode();
                    if (code == 304) { Log.i(TAG, "update check: up to date"); return; }
                    if (code != 200) { Log.i(TAG, "update check: HTTP " + code); return; }

                    ByteArrayOutputStream buf = new ByteArrayOutputStream();
                    InputStream in = c.getInputStream();
                    byte[] chunk = new byte[16384];
                    int n;
                    while ((n = in.read(chunk)) > 0) {
                        buf.write(chunk, 0, n);
                        if (buf.size() > MAX_BYTES) { Log.w(TAG, "update too large"); return; }
                    }
                    byte[] bytes = buf.toByteArray();
                    String text = new String(bytes, "UTF-8");
                    if (bytes.length < 20000 || !text.contains("<title>Fit Tracker</title>")
                            || !text.trim().endsWith("</html>")) {
                        Log.w(TAG, "update rejected: does not look like the app page");
                        return;
                    }
                    File dir = webDir();
                    dir.mkdirs();
                    File tmp = new File(dir, "index.html.tmp");
                    FileOutputStream out = new FileOutputStream(tmp);
                    out.write(bytes);
                    out.close();
                    if (!tmp.renameTo(new File(dir, "index.html"))) { tmp.delete(); return; }
                    String newTag = c.getHeaderField("ETag");
                    if (newTag != null) prefs.edit().putString("etag", newTag).apply();
                    updatedFile = true;
                    Log.i(TAG, "update downloaded: " + bytes.length + " bytes, applies on next resume");
                } catch (Exception e) {
                    Log.i(TAG, "update check failed: " + e);
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        }).start();
    }

    private static String mime(String p) {
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".webmanifest")) return "application/manifest+json";
        return "application/octet-stream";
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    protected void onPause() {
        super.onPause();
        web.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        if (updatedFile) {
            updatedFile = false;
            Log.i(TAG, "applying downloaded update");
            web.reload();
        }
        checkForUpdate();
    }
}
