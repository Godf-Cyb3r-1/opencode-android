package com.termux.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.HttpAuthHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.termux.R;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;

/** Native Android host for the OpenCode web application. */
public final class OpenCodeWebActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<String> assets = new HashSet<>();
    private WebView web;
    private LinearLayout loading;
    private TextView message;
    private TextView status;
    private ProgressBar progress;
    private Button retry;
    private String loadedOrigin;
    private ValueCallback<Uri[]> fileCallback;
    private long startedAt;
    private boolean rendererGone;
    private boolean bootstrapped;
    private String rendererError = "";
    private static final int PICK_FILE = 4120;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed()) return;
            String state = OpenCodeWebService.state;
            if ("ready".equals(state)) {
                status.setText("OpenCode ready");
                String origin = OpenCodeWebService.origin();
                if (!rendererGone && !origin.equals(loadedOrigin)) {
                    loadedOrigin = origin;
                    loadRoute(OpenCodeWebService.preferences(OpenCodeWebActivity.this)
                        .getString("last_route", "/"));
                }
            } else {
                loading.setVisibility(View.VISIBLE);
                status.setText("Starting OpenCode");
                boolean failed = "error".equals(state) || "stopped".equals(state);
                progress.setVisibility(failed ? View.GONE : View.VISIBLE);
                retry.setVisibility(failed ? View.VISIBLE : View.GONE);
                String detail = OpenCodeWebService.detail;
                message.setText(failed ? "OpenCode could not start.\n" + detail :
                    "Preparing your local OpenCode environment… (" +
                    ((System.currentTimeMillis() - startedAt) / 1000) + "s)");
                if ("slow".equals(state) || "upgrading".equals(state)) message.setText(detail);
            }
            handler.postDelayed(this, 500);
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.rgb(18, 18, 18));
        getWindow().setNavigationBarColor(Color.rgb(18, 18, 18));
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(18, 18, 18));

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(16), 0, dp(8), 0);
        TextView title = new TextView(this);
        title.setText("OpenCode");
        title.setTextColor(Color.WHITE);
        title.setTextSize(17);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, dp(48), 1));
        status = new TextView(this);
        status.setTextColor(Color.LTGRAY);
        status.setTextSize(11);
        toolbar.addView(status);
        Button menuButton = new Button(this);
        menuButton.setText("⋮");
        menuButton.setTextColor(Color.WHITE);
        menuButton.setBackgroundColor(Color.TRANSPARENT);
        menuButton.setOnClickListener(this::showControls);
        toolbar.addView(menuButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(toolbar);

        FrameLayout body = new FrameLayout(this);
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(18, 18, 18));
        if (Build.VERSION.SDK_INT >= 26)
            web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportMultipleWindows(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setTextZoom(100);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setWebViewClient(new LocalClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                    FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try {
                    startActivityForResult(params.createIntent(), PICK_FILE);
                    return true;
                } catch (Exception unavailable) {
                    fileCallback = null;
                    return false;
                }
            }
            @Override public boolean onCreateWindow(WebView view, boolean dialog, boolean userGesture,
                    android.os.Message result) {
                if (!userGesture) return false;
                WebView popup = new WebView(OpenCodeWebActivity.this);
                popup.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView child,
                            WebResourceRequest request) {
                        external(request.getUrl());
                        handler.post(child::destroy);
                        return true;
                    }
                });
                ((WebView.WebViewTransport) result.obj).setWebView(popup);
                result.sendToTarget();
                return true;
            }
            @Override public boolean onConsoleMessage(android.webkit.ConsoleMessage line) {
                if (line.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR)
                    rendererError = redact(line.message());
                return false;
            }
        });
        body.addView(web, new FrameLayout.LayoutParams(-1, -1));

        loading = new LinearLayout(this);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        loading.setPadding(dp(24), dp(24), dp(24), dp(24));
        loading.setBackgroundColor(Color.rgb(18, 18, 18));
        progress = new ProgressBar(this);
        loading.addView(progress);
        message = new TextView(this);
        message.setText("Preparing OpenCode…");
        message.setTextColor(Color.WHITE);
        message.setGravity(Gravity.CENTER);
        message.setPadding(0, dp(20), 0, dp(20));
        loading.addView(message);
        retry = new Button(this);
        retry.setText("Start / retry");
        retry.setVisibility(View.GONE);
        retry.setOnClickListener(v -> begin());
        loading.addView(retry);
        Button logs = new Button(this);
        logs.setText("View engine log");
        logs.setOnClickListener(v -> showLogs());
        loading.addView(logs);
        body.addView(loading, new FrameLayout.LayoutParams(-1, -1));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);

        try (InputStream input = getAssets().open("web-ui/manifest.json");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) > 0) out.write(buffer, 0, count);
            JSONObject manifest = new JSONObject(out.toString("UTF-8"));
            org.json.JSONArray files = manifest.getJSONArray("files");
            for (int i = 0; i < files.length(); i++) assets.add(files.getString(i));
        } catch (Exception missing) {
            progress.setVisibility(View.GONE);
            message.setText("OpenCode Web UI assets are missing. Rebuild the app.");
            return;
        }

        startedAt = System.currentTimeMillis();
        TermuxInstaller.setupBootstrapIfNeeded(this, () -> {
            bootstrapped = true;
            begin();
        });
    }

    private void begin() {
        if (rendererGone) { recreate(); return; }
        startedAt = System.currentTimeMillis();
        loadedOrigin = null;
        loading.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        retry.setVisibility(View.GONE);
        message.setText("Starting the local OpenCode engine…");
        Intent service = new Intent(this, OpenCodeWebService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service);
        else startService(service);
        handler.removeCallbacks(poll);
        handler.postDelayed(poll, 300);
    }

    private void showControls(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "Reload OpenCode");
        menu.getMenu().add(0, 2, 1, "New session");
        menu.getMenu().add(0, 3, 2, "Engine log");
        menu.getMenu().add(0, 4, 3, "Recovery terminal");
        menu.getMenu().add(0, 5, 4, "Background protection")
            .setCheckable(true).setChecked(OpenCodeWebService.preferences(this)
                .getBoolean("background_protection", true));
        menu.getMenu().add(0, 6, 5, "Stop engine");
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    if (rendererGone) recreate();
                    else if (loadedOrigin == null) begin();
                    else web.reload();
                    break;
                case 2:
                    if (loadedOrigin != null) loadRoute("/new-session");
                    break;
                case 3: showLogs(); break;
                case 4: startActivity(new Intent(this, TermuxActivity.class)); break;
                case 5:
                    startService(new Intent(this, OpenCodeWebService.class)
                        .setAction(OpenCodeWebService.PROTECTION));
                    break;
                case 6:
                    startService(new Intent(this, OpenCodeWebService.class)
                        .setAction(OpenCodeWebService.STOP));
                    loadedOrigin = null;
                    break;
            }
            return true;
        });
        menu.show();
    }

    private void loadRoute(String route) {
        if (loadedOrigin == null || rendererGone) return;
        if (!route.startsWith("/") || route.startsWith("//") || route.startsWith("/api/"))
            route = "/";
        Uri uri = Uri.parse(loadedOrigin + route).buildUpon()
            .appendQueryParameter("auth_token", OpenCodeWebService.token(this)).build();
        web.loadUrl(uri.toString());
    }

    private void rememberRoute() {
        if (rendererGone || web == null || web.getUrl() == null) return;
        Uri current = Uri.parse(web.getUrl());
        if (!local(current)) return;
        String path = current.getEncodedPath();
        if (path != null && path.startsWith("/"))
            OpenCodeWebService.preferences(this).edit().putString("last_route", path).apply();
    }

    private boolean local(Uri uri) {
        return "http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost())
            && uri.getPort() == OpenCodeWebService.port;
    }

    private void external(Uri uri) {
        if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())
                || "mailto".equals(uri.getScheme()))) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
        catch (Exception ignored) { }
    }

    private String redact(String text) {
        String password = OpenCodeWebService.preferences(this).getString("password", "");
        if (!password.isEmpty()) text = text.replace(password, "[redacted]");
        return text.replace(OpenCodeWebService.token(this), "[redacted]");
    }

    private void showLogs() {
        TextView text = new TextView(this);
        text.setText(redact(OpenCodeWebService.engineVersion + "\n\n"
            + OpenCodeWebService.logTail(this)
            + (rendererError.isEmpty() ? "" : "\n\nWebView: " + rendererError)));
        text.setTextIsSelectable(true);
        text.setPadding(dp(16), dp(16), dp(16), dp(16));
        text.setTextSize(12);
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.addView(text);
        new AlertDialog.Builder(this).setTitle("OpenCode engine log").setView(scroll)
            .setPositiveButton(android.R.string.ok, null).show();
    }

    private final class LocalClient extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (local(request.getUrl())) return false;
            if (request.isForMainFrame() && request.hasGesture()) external(request.getUrl());
            return true;
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view,
                WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (!local(uri) || !"GET".equals(request.getMethod())) return null;
            String path = uri.getPath();
            if (path == null) path = "/";
            String file = request.isForMainFrame() ? "index.html" : path.substring(1);
            if (!assets.contains(file)) {
                if (!path.startsWith("/assets/") && !path.startsWith("/_assets/")
                        && !path.startsWith("/icons/")) return null;
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                    new HashMap<>(), new ByteArrayInputStream(new byte[0]));
            }
            try {
                HashMap<String, String> headers = new HashMap<>();
                headers.put("Cache-Control", ("index.html".equals(file) || "sw.js".equals(file))
                    ? "no-store" : "public, max-age=31536000, immutable");
                headers.put("X-Content-Type-Options", "nosniff");
                headers.put("Referrer-Policy", "no-referrer");
                return new WebResourceResponse(mime(file), null, 200, "OK", headers,
                    getAssets().open("web-ui/" + file));
            } catch (Exception missing) {
                return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                    new HashMap<>(), new ByteArrayInputStream(new byte[0]));
            }
        }

        @Override public void onReceivedHttpAuthRequest(WebView view, HttpAuthHandler auth,
                String host, String realm) { auth.cancel(); }

        @Override public void doUpdateVisitedHistory(WebView view, String url, boolean reload) {
            rememberRoute();
        }

        @Override public void onPageFinished(WebView view, String url) {
            if (local(Uri.parse(url))) checkRender(0);
        }

        @Override public void onReceivedError(WebView view, WebResourceRequest request,
                WebResourceError error) {
            if (!request.isForMainFrame()) return;
            loading.setVisibility(View.VISIBLE);
            progress.setVisibility(View.GONE);
            retry.setVisibility(View.VISIBLE);
            message.setText("Web UI error: " + error.getDescription());
        }

        @Override public boolean onRenderProcessGone(WebView view,
                android.webkit.RenderProcessGoneDetail detail) {
            rendererGone = true;
            ((ViewGroup) web.getParent()).removeView(web);
            web.destroy();
            loading.setVisibility(View.VISIBLE);
            progress.setVisibility(View.GONE);
            retry.setVisibility(View.VISIBLE);
            message.setText("OpenCode's WebView process stopped. Tap retry.");
            return true;
        }
    }

    private void checkRender(int attempt) {
        if (isFinishing() || isDestroyed() || rendererGone) return;
        web.evaluateJavascript("document.querySelector('#root')?.children.length>0", value -> {
            if ("true".equals(value)) loading.setVisibility(View.GONE);
            else if (attempt < 60) handler.postDelayed(() -> checkRender(attempt + 1), 500);
            else {
                progress.setVisibility(View.GONE);
                retry.setVisibility(View.VISIBLE);
                message.setText("OpenCode Web UI did not finish loading. Tap retry.");
            }
        });
    }

    private static String mime(String file) {
        if (file.endsWith(".html")) return "text/html";
        if (file.endsWith(".js") || file.endsWith(".mjs")) return "text/javascript";
        if (file.endsWith(".css")) return "text/css";
        if (file.endsWith(".json") || file.endsWith(".webmanifest")) return "application/json";
        if (file.endsWith(".wasm")) return "application/wasm";
        if (file.endsWith(".svg")) return "image/svg+xml";
        if (file.endsWith(".png")) return "image/png";
        if (file.endsWith(".jpg") || file.endsWith(".jpeg")) return "image/jpeg";
        if (file.endsWith(".woff2")) return "font/woff2";
        if (file.endsWith(".woff")) return "font/woff";
        if (file.endsWith(".ttf")) return "font/ttf";
        if (file.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            fileCallback = null;
        }
    }

    @Override public void onBackPressed() {
        if (!rendererGone && web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override protected void onStart() {
        super.onStart();
        if (bootstrapped) { handler.removeCallbacks(poll); handler.post(poll); }
    }

    @Override protected void onResume() {
        super.onResume();
        if (web != null && !rendererGone) {
            web.onResume();
            if (loadedOrigin != null && "ready".equals(OpenCodeWebService.state))
                web.evaluateJavascript("window.dispatchEvent(new Event('online')); window.dispatchEvent(new Event('focus'));", null);
        }
    }

    @Override protected void onPause() {
        rememberRoute();
        if (web != null && !rendererGone) web.onPause();
        super.onPause();
    }

    @Override protected void onStop() {
        handler.removeCallbacks(poll);
        super.onStop();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (fileCallback != null) fileCallback.onReceiveValue(null);
        if (web != null && !rendererGone) web.destroy();
        super.onDestroy();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
