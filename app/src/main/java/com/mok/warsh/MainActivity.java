package com.mok.warsh;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.ServiceWorkerClientCompat;
import androidx.webkit.ServiceWorkerControllerCompat;
import androidx.webkit.WebViewFeature;
import androidx.webkit.WebViewAssetLoader;

/** The same app as the web version, shown full screen, with the speech models running natively (NativeAsr). */
public class MainActivity extends Activity {
    private WebView web;
    private PermissionRequest pendingMic;
    private static final String HOME = "https://appassets.androidplatform.net/assets/www/index.html";

    @SuppressLint("SetJavaScriptEnabled")
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(0xFFF3EEE3);
        getWindow().getDecorView().setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        web = new WebView(this);
        setContentView(web);
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this)).build();
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setTextZoom(100);
        web.addJavascriptInterface(new NativeAsr(this, web), "WarshNative");
        // TASK 27 addendum 4B (option a): run the service worker in the APK too, so the
        // updater's staged copy in Cache Storage (APP_CACHE) is what's served after an
        // update. A service worker's own fetches do not pass through the WebViewClient
        // below, so route its appassets requests through the same asset loader; anything
        // else (other hosts, non-GET) is left untouched and returns null (normal handling).
        // The signed-manifest update check is unchanged: one fixed HTTPS host, notification
        // only at the native level, never installs by itself.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE)
                && WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)) {
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(new ServiceWorkerClientCompat() {
                @Override public WebResourceResponse shouldInterceptRequest(WebResourceRequest request) {
                    Uri u = request.getUrl();
                    if (u == null || !"GET".equalsIgnoreCase(request.getMethod())
                            || !"appassets.androidplatform.net".equals(u.getHost())) return null;
                    return loader.shouldInterceptRequest(u);
                }
            });
        }
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return loader.shouldInterceptRequest(r.getUrl());
            }
            @Override public void onPageStarted(WebView v, String url, android.graphics.Bitmap f) { NativeAsr.pageUrl = url == null ? "" : url; }
            @Override public void doUpdateVisitedHistory(WebView v, String url, boolean r) { NativeAsr.pageUrl = url == null ? "" : url; }
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) return false;
                // outside links open in the browser; other link types (intent:, file:, javascript:) are dropped
                String sc = u.getScheme();
                if ("https".equals(sc) || "http".equals(sc) || "mailto".equals(sc)) {
                    try { Intent i = new Intent(Intent.ACTION_VIEW, u); i.addCategory(Intent.CATEGORY_BROWSABLE); i.setComponent(null); i.setSelector(null); startActivity(i); } catch (Exception e) { }
                }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(final PermissionRequest req) {
                runOnUiThread(() -> {
                    // the microphone only for the app's own pages, and nothing but the microphone
                    Uri o = req.getOrigin();
                    boolean own = o != null && "https".equals(o.getScheme()) && "appassets.androidplatform.net".equals(o.getHost());
                    boolean onlyMic = req.getResources().length == 1 && PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(req.getResources()[0]);
                    if (!own || !onlyMic) { req.deny(); return; }
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                    } else {
                        pendingMic = req;
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7);
                    }
                });
            }
        });
        if (b != null) web.restoreState(b); else web.loadUrl(getIntent().getBooleanExtra("bench", false) ? HOME + "#bench" : HOME);
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] res) {
        if (code == 7 && pendingMic != null) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) pendingMic.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
            else pendingMic.deny();
            pendingMic = null;
        }
    }

    /** Keep the screen on while reciting; the page asks through the bridge. */
    void keepScreenOn(boolean on) {
        runOnUiThread(() -> { if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); });
    }

    @Override protected void onSaveInstanceState(Bundle o) { super.onSaveInstanceState(o); web.saveState(o); }

    @Override public void onBackPressed() {
        // the page handles its own back (screens); leave the app only from home
        web.evaluateJavascript("(function(){var h=document.body.dataset.screen;if(h&&h!=='screen-home'){history.back();return 1}return 0})()", v -> {
            if ("0".equals(v)) MainActivity.super.onBackPressed();
        });
    }

    @Override protected void onPause() { super.onPause(); /* keep audio playing with the screen off: do not pause the WebView */ }
}
