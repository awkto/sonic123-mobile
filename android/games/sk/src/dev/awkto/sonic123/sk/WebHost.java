// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.sk;

import android.annotation.SuppressLint;
import android.content.Context;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Collections;

/**
 * The WebView the menu pages run in (the menu and the pause screen). One fake origin serves the app's own pages (assets/menu/sk) and, as
 * /menu/assets/, the pictures cut from the player's ROM (files/skart); nothing is fetched from the network.
 */
final class WebHost {
    static final String ORIGIN = "https://sonicknuckles.app";
    static final String START = ORIGIN + "/menu/index.html";

    private WebHost() {}

    @SuppressLint({ "SetJavaScriptEnabled", "AddJavascriptInterface" })
    static WebView create(Context c, Object bridge, Runnable onLoaded) {
        WebView w = new WebView(c);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        w.setBackgroundColor(0xFF140000);
        w.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        w.setLongClickable(false);
        w.setHapticFeedbackEnabled(false);
        w.addJavascriptInterface(bridge, "Android");
        final Context app = c.getApplicationContext();
        w.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(app, r.getUrl().getPath());
            }
            @Override public void onPageFinished(WebView v, String url) { if (onLoaded != null) onLoaded.run(); }
        });
        return w;
    }

    static WebResourceResponse serve(Context c, String path) {
        if (path == null || !path.startsWith("/menu/") || path.contains("..")) return notFound();
        try {
            String rel = path.substring(6);
            InputStream in;
            if (rel.startsWith("assets/")) {
                File f = new File(SkPaths.art(c), rel.substring(7));
                if (!f.isFile()) return notFound();
                in = new FileInputStream(f);
            } else {
                in = c.getAssets().open("menu/sk/" + rel); // assets/menu/<game>: the S3 menu will sit next to it in Sonic Classics
            }
            WebResourceResponse r = new WebResourceResponse(mime(rel), "utf-8", in);
            r.setResponseHeaders(Collections.singletonMap("Cache-Control", "no-store"));
            return r;
        } catch (Exception e) {
            return notFound();
        }
    }

    private static WebResourceResponse notFound() {
        WebResourceResponse r = new WebResourceResponse("text/plain", "utf-8", new java.io.ByteArrayInputStream(new byte[0]));
        r.setStatusCodeAndReasonPhrase(404, "Not found");
        return r;
    }

    private static String mime(String f) {
        if (f.endsWith(".png")) return "image/png";
        if (f.endsWith(".js")) return "text/javascript";
        if (f.endsWith(".css")) return "text/css";
        if (f.endsWith(".html")) return "text/html";
        return "application/octet-stream";
    }
}
