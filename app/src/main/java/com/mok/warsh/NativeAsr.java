package com.mok.warsh;

import android.content.res.AssetManager;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * Runs the two speech models (live and judge) with ONNX Runtime for Android, off the UI thread.
 * The page sends fbank features (base64 float32) and gets the log-probabilities back the same way,
 * so all the checking logic stays in the page and matches the web version exactly.
 */
public class NativeAsr {
    private final MainActivity act;
    private final WebView web;
    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final Map<String, OrtSession> sessions = new HashMap<>();
    private final Map<String, ExecutorService> pools = new HashMap<>();

    NativeAsr(MainActivity a, WebView w) { act = a; web = w; }
    /** The page now shown, kept by MainActivity. The bridge answers only the app's own bundled pages. */
    static volatile String pageUrl = "";
    private static boolean trusted() { return pageUrl.startsWith("https://appassets.androidplatform.net/assets/www/"); }
    private static String safe(String s) { return String.valueOf(s).replaceAll("[^A-Za-z0-9 ._:/-]", " "); }
    /** SHA-256 of the models as published with v1.14; a changed or damaged download is refused. */
    private static final Map<String, String> SHA = new HashMap<>();
    static { SHA.put("model.opt.onnx", "37012e6ee580d55d02c4ec8552dfde4d9ad117ac19f533b450ca3ad24d99fddf"); SHA.put("small.opt.onnx", "d0359cbba72b9645be99a67a945ffbed0487261895c2ccd909e31e7037e94548"); }
    private static String sha256(java.io.File f) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) { byte[] b = new byte[1 << 16]; int r; while ((r = in.read(b)) > 0) md.update(b, 0, r); }
        StringBuilder sb = new StringBuilder(); for (byte x : md.digest()) sb.append(String.format("%02x", x)); return sb.toString();
    }

    /** only the two known model names are accepted */
    private static String kind_(String k) { return "judge".equals(k) ? "live" : k; }
    private ExecutorService pool(String kind) {
        synchronized (pools) {
            ExecutorService p = pools.get(kind);
            if (p == null) { p = Executors.newSingleThreadExecutor(); pools.put(kind, p); }
            return p;
        }
    }

    private void done(int id, boolean ok, String b64, int T, int V) {
        final String js = "window.__wnDone(" + id + "," + ok + "," + (b64 == null ? "null" : "'" + (ok ? b64.replaceAll("[^A-Za-z0-9+/=]", "") : safe(b64)) + "'") + "," + T + "," + V + ")";
        act.runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    private static byte[] readAll(AssetManager am, String... names) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(40 << 20);
        byte[] buf = new byte[1 << 16];
        for (String n : names) try (InputStream in = am.open(n)) { int r; while ((r = in.read(buf)) > 0) out.write(buf, 0, r); }
        return out.toByteArray();
    }

    /** Models are downloaded once from the web copy (the app stays small) and kept in the app's own storage. */
    static final String WEB = "https://warsh-recite-v1-15.pages.dev/";
    /** Exact byte size of each published part; anything else is refused. */
    static final Map<String, Long> SIZE = new HashMap<>();
    static { SIZE.put("model/model.opt.onnx", 18748091L); SIZE.put("model/small.opt.onnx.part0", 18000000L); SIZE.put("model/small.opt.onnx.part1", 17932193L); }
    /** read a file and check its SHA-256 in one pass; a changed or damaged file is deleted and refused */
    private static byte[] readChecked(java.io.File f, String want) throws Exception {
        if (f.length() <= 0 || f.length() > 200L << 20) { f.delete(); throw new java.io.IOException("model size"); }
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        byte[] b = new byte[(int) f.length()];
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) { int o = 0, r; while (o < b.length && (r = in.read(b, o, Math.min(1 << 16, b.length - o))) > 0) { md.update(b, o, r); o += r; } if (o != b.length) throw new java.io.IOException("short read"); }
        StringBuilder sb = new StringBuilder(); for (byte x : md.digest()) sb.append(String.format("%02x", x));
        if (!sb.toString().equals(want)) { f.delete(); throw new java.io.IOException("model check failed"); }
        return b;
    }
    private byte[] fetchModel(String kind, String name, String... parts) throws Exception {
        java.io.File f = new java.io.File(act.getFilesDir(), name);
        java.io.File tmp = new java.io.File(act.getFilesDir(), name + ".tmp");
        if (tmp.exists()) tmp.delete(); // left over from an interrupted download
        if (f.exists()) {
            try { return readChecked(f, SHA.get(name)); } catch (java.io.IOException e) { /* damaged or changed: download again */ }
        }
        long total = 0, got = 0; int last = -1;
        for (String p : parts) total += SIZE.get(p);
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            for (String p : parts) {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(WEB + p).openConnection();
                c.setInstanceFollowRedirects(false); c.setConnectTimeout(20000); c.setReadTimeout(60000);
                c.setRequestProperty("Accept-Encoding", "identity");
                try {
                    if (c.getResponseCode() != 200) throw new java.io.IOException(p + " HTTP " + c.getResponseCode());
                    long want = SIZE.get(p), len = c.getContentLengthLong();
                    if (len >= 0 && len != want) throw new java.io.IOException(p + " size");
                    long part = 0;
                    try (InputStream in = c.getInputStream()) { int r; while ((r = in.read(buf)) > 0) {
                        part += r; if (part > want) throw new java.io.IOException(p + " too big");
                        out.write(buf, 0, r); got += r;
                        int pct = (int) (got * 100 / total); if (pct != last) { last = pct; final String js = "window.__wnProg&&window.__wnProg('" + kind + "'," + pct + ")"; act.runOnUiThread(() -> web.evaluateJavascript(js, null)); } } }
                    if (part != want) throw new java.io.IOException(p + " short");
                } finally { c.disconnect(); }
            }
        } catch (Exception e) { tmp.delete(); throw e; }
        byte[] b = readChecked(tmp, SHA.get(name));
        if (!tmp.renameTo(f)) { tmp.delete(); throw new java.io.IOException("save"); }
        return b;
    }

    @JavascriptInterface public boolean has(String kind) { if (!trusted()) return false; return new java.io.File(act.getFilesDir(), "judge".equals(kind) ? "small.opt.onnx" : "model.opt.onnx").exists(); }

    @JavascriptInterface public void init(final int id, final String kind) { if (!trusted() || !("live".equals(kind_(kind)))) return;
        pool(kind).execute(() -> {
            try {
                if (!sessions.containsKey(kind)) {
                    byte[] model = "judge".equals(kind)
                            ? fetchModel(kind, "small.opt.onnx", "model/small.opt.onnx.part0", "model/small.opt.onnx.part1")
                            : fetchModel(kind, "model.opt.onnx", "model/model.opt.onnx");
                    OrtSession.SessionOptions so = new OrtSession.SessionOptions();
                    int cores = Runtime.getRuntime().availableProcessors();
                    // the live model gets most cores; the judge runs at pauses and shares the rest
                    so.setIntraOpNumThreads(Math.max(1, "judge".equals(kind) ? Math.min(2, cores / 2) : Math.min(4, cores - 1)));
                    so.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT); // models are optimized ahead of time
                    so.setMemoryPatternOptimization(false);
                    sessions.put(kind, env.createSession(model, so));
                }
                done(id, true, null, 0, 0);
            } catch (Throwable e) { done(id, false, safe(e.getMessage()), 0, 0); }
        });
    }

    @JavascriptInterface public void run(final int id, final String kind, final String featsB64, final int frames) { if (!trusted() || !("live".equals(kind_(kind))) || frames <= 0 || frames > 4000 || featsB64 == null || featsB64.length() > 4000 * 80 * 6) return;
        pool(kind).execute(() -> {
            try {
                OrtSession s = sessions.get(kind);
                if (s == null) throw new IllegalStateException("model not loaded");
                byte[] fb = Base64.decode(featsB64, Base64.DEFAULT);
                if (fb.length != frames * 80 * 4) throw new IllegalArgumentException("bad input");
                FloatBuffer f = ByteBuffer.wrap(fb).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
                Map<String, OnnxTensor> in = new HashMap<>();
                try (OnnxTensor x = OnnxTensor.createTensor(env, f, new long[]{1, frames, 80});
                     OnnxTensor xl = OnnxTensor.createTensor(env, LongBuffer.wrap(new long[]{frames}), new long[]{1})) {
                    in.put("x", x); in.put("x_lens", xl);
                    try (OrtSession.Result r = s.run(in)) {
                        OnnxTensor lp = (OnnxTensor) r.get("log_probs").get();
                        long[] dims = lp.getInfo().getShape();
                        int T = (int) ((long[]) r.get("log_probs_len").get().getValue())[0];
                        int V = (int) dims[2];
                        FloatBuffer d = lp.getFloatBuffer();
                        int n = (int) (dims[1] * V);
                        ByteBuffer bb = ByteBuffer.allocate(n * 4).order(ByteOrder.LITTLE_ENDIAN);
                        for (int i = 0; i < n; i++) bb.putFloat(d.get(i));
                        done(id, true, Base64.encodeToString(bb.array(), Base64.NO_WRAP), T, V);
                    }
                }
            } catch (Throwable e) { done(id, false, safe(e.getMessage()), 0, 0); }
        });
    }

    @JavascriptInterface public void release(final String kind) { if (!trusted() || !("live".equals(kind_(kind)))) return;
        pool(kind).execute(() -> { OrtSession s = sessions.remove(kind); if (s != null) try { s.close(); } catch (Exception e) { } });
    }

    @JavascriptInterface public void keepScreenOn(boolean on) { if (!trusted() || !("live".equals(kind_("live")))) return; act.keepScreenOn(on); }

    @JavascriptInterface public String info() { if (!trusted()) return ""; return "native-ort-1.23.2 cores=" + Runtime.getRuntime().availableProcessors(); }
}
