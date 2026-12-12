// SPDX-License-Identifier: MIT
package dev.awkto.sonic123.games.s1;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.util.Log;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * The menu page (assets/menu/s1: html, css, js: drawn by hand, no game art) in a WebView whose pictures come from the extracted ROM art
 * (the art folder, requested as assets/&lt;name&gt;.png). Used by the menu activity and by the pause screen over the game. Everything
 * is served from one fixed address through shouldInterceptRequest, so the page never touches the network.
 */
final class PageView {
    static final String BASE = "https://sonic1.app.invalid/";
    private static final String TAG = "sonic1";

    private PageView() {}

    @SuppressLint({ "SetJavaScriptEnabled", "JavascriptInterface" })
    static WebView create(Context c, Bridge bridge, Runnable onLoaded) {
        WebView w = new WebView(c);
        w.setBackgroundColor(0xFF2000A0);
        w.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        w.setVerticalScrollBarEnabled(false);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        w.addJavascriptInterface(bridge, "Android");
        w.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(c, r.getUrl());
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (onLoaded != null) onLoaded.run();
            }
        });
        return w;
    }

    private static final Map<String, String> MIME = new HashMap<>();

    static {
        MIME.put("html", "text/html");
        MIME.put("js", "text/javascript");
        MIME.put("css", "text/css");
        MIME.put("png", "image/png");
    }

    private static WebResourceResponse serve(Context c, Uri u) {
        String path = u.getPath() == null ? "/" : u.getPath();
        if (path.equals("/")) path = "/index.html";
        if (path.contains("..")) return notFound();
        String ext = path.substring(path.lastIndexOf('.') + 1);
        String mime = MIME.containsKey(ext) ? MIME.get(ext) : "application/octet-stream";
        try {
            InputStream in;
            if (path.startsWith("/assets/")) { // the ROM's pictures
                File f = new File(ArtStore.dir(c), path.substring(8));
                if (!f.isFile()) return notFound();
                in = new FileInputStream(f);
            } else {
                in = c.getAssets().open("menu/s1" + path);
            }
            WebResourceResponse r = new WebResourceResponse(mime, "utf-8", in);
            Map<String, String> h = new HashMap<>();
            h.put("Cache-Control", "no-store");
            r.setResponseHeaders(h);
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

    static void js(WebView w, String code) {
        w.post(() -> w.evaluateJavascript(code, null));
    }
}
