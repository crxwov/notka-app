package space.notka.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Rect;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.File;

public class MainActivity extends Activity {
    private static final String TAG = "NotkaMainActivity";
    private static final String CHROME_USER_AGENT = 
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36 NotkaApp/2.6";

    private static MainActivity sInstance;

    private WebView webView;
    private WebAppInterface webAppInterface;
    private boolean isBackButtonVisible = false;

    public static MainActivity getInstance() {
        return sInstance;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sInstance = this;

        // Initialize high-performance native cover image cache
        CoverCache.init(this);

        // Configure edge-to-edge full bleed window
        setupEdgeToEdge();

        // Unlock maximum display refresh rate (120Hz/144Hz/165Hz)
        configureHighRefreshRate();

        FrameLayout rootLayout = new FrameLayout(this);
        rootLayout.setLayoutParams(new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        webView = new WebView(this);
        rootLayout.addView(webView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        ));
        setContentView(rootLayout);

        configureWebView();
        loadAppUrl();

        // Ensure soft keyboard never covers input fields
        setupKeyboardListener();

        // Check for app updates in the background
        AppUpdater.checkForUpdatesAsync(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        configureHighRefreshRate();
        injectInsets();
    }

    private void configureHighRefreshRate() {
        try {
            Window window = getWindow();
            WindowManager.LayoutParams params = window.getAttributes();
            float maxRefreshRate = 60.0f;
            int bestModeId = -1;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                android.view.Display display = null;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        display = getDisplay();
                    } catch (Throwable ignored) {}
                }
                if (display == null) {
                    display = getWindowManager().getDefaultDisplay();
                }

                if (display != null) {
                    android.view.Display.Mode[] modes = display.getSupportedModes();
                    if (modes != null) {
                        for (android.view.Display.Mode mode : modes) {
                            if (mode.getRefreshRate() > maxRefreshRate) {
                                maxRefreshRate = mode.getRefreshRate();
                                bestModeId = mode.getModeId();
                            }
                        }
                    }
                }

                if (bestModeId != -1) {
                    params.preferredDisplayModeId = bestModeId;
                    params.preferredRefreshRate = maxRefreshRate;
                    Log.i(TAG, "Selected preferred display mode id: " + bestModeId + " (" + maxRefreshRate + " Hz)");
                }

                window.setAttributes(params);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to configure high refresh rate", e);
        }
    }

    public void loadAppUrl() {
        if (webView == null || webAppInterface == null) return;
        String appUrl = webAppInterface.getAppUrl();
        Log.i(TAG, "Loading Notka Web App from: " + appUrl);
        webView.loadUrl(appUrl);
    }

    private void setupEdgeToEdge() {
        Window window = getWindow();
        try {
            window.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
            window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false);
            } else {
                View decor = window.getDecorView();
                int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
                decor.setSystemUiVisibility(flags);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error applying edge-to-edge window", e);
        }
    }

    private boolean isKeyboardOpen = false;

    private void setupKeyboardListener() {
        final View decorView = getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            decorView.setOnApplyWindowInsetsListener((v, insets) -> {
                boolean imeVisible = insets.isVisible(WindowInsets.Type.ime());
                if (imeVisible != isKeyboardOpen) {
                    isKeyboardOpen = imeVisible;
                    if (webView != null) {
                        webView.evaluateJavascript(
                            imeVisible ? "document.body.classList.add('keyboard-open');" : "document.body.classList.remove('keyboard-open');",
                            null
                        );
                    }
                }
                injectInsets();
                return insets;
            });
        } else {
            decorView.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                private boolean wasOpen = false;
                private long lastCheckTime = 0;

                @Override
                public void onGlobalLayout() {
                    long now = System.currentTimeMillis();
                    if (now - lastCheckTime < 100) return; // Debounce IPC to eliminate layout frame drops
                    lastCheckTime = now;

                    Rect r = new Rect();
                    decorView.getWindowVisibleDisplayFrame(r);
                    int screenHeight = decorView.getRootView().getHeight();
                    int keypadHeight = screenHeight - r.bottom;

                    // Detect if keyboard is open (> 15% of screen height)
                    boolean isOpen = keypadHeight > screenHeight * 0.15;
                    if (isOpen != wasOpen) {
                        wasOpen = isOpen;
                        if (webView != null) {
                            if (isOpen) {
                                webView.evaluateJavascript("document.body.classList.add('keyboard-open');", null);
                            } else {
                                webView.evaluateJavascript("document.body.classList.remove('keyboard-open');", null);
                            }
                        }
                    }
                }
            });
        }
    }

    public void setHeaderColor(String hexColor) {
        // Transparent edge-to-edge keeps living-light flow intact
    }

    public void setBackgroundColor(String hexColor) {
        // Transparent edge-to-edge keeps living-light flow intact
    }

    public void setBackButtonState(boolean visible) {
        this.isBackButtonVisible = visible;
    }

    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);

        // Security: restrict local file access to bundled assets only
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);

        // Smooth media playback
        settings.setMediaPlaybackRequiresUserGesture(false);

        // High performance image loading & caching
        settings.setLoadsImagesAutomatically(true);
        settings.setBlockNetworkImage(false);
        settings.setBlockNetworkLoads(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setUserAgentString(CHROME_USER_AGENT);

        // Cookie management for cross-origin assets
        CookieManager cookieManager = CookieManager.getInstance();
        cookieManager.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cookieManager.setAcceptThirdPartyCookies(webView, true);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }

        // Migrate existing session cookies from duckdns domain to notka.site
        try {
            String oldCookies = cookieManager.getCookie("https://notka.duckdns.org");
            if (oldCookies != null && !oldCookies.isEmpty()) {
                String newCookies = cookieManager.getCookie("https://notka.site");
                if (newCookies == null || !newCookies.contains("session")) {
                    for (String cookie : oldCookies.split(";")) {
                        String trimmed = cookie.trim();
                        if (!trimmed.isEmpty()) {
                            cookieManager.setCookie("https://notka.site", trimmed);
                        }
                    }
                    cookieManager.flush();
                    Log.i(TAG, "Migrated session cookies to notka.site");
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Cookie migration notice: " + e.getMessage());
        }

        // Hardware acceleration and styling (matches Living Light dark ground)
        webView.setBackgroundColor(Color.parseColor("#13080F"));
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // Direct GPU rendering without offscreen texture churn
        webView.setLayerType(View.LAYER_TYPE_NONE, null);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            // Pre-rasterize offscreen web content for silky 120/165 FPS scrolling
            settings.setOffscreenPreRaster(true);
        }

        webAppInterface = new WebAppInterface(this, webView);
        webView.addJavascriptInterface(webAppInterface, "NotkaAndroid");

        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
            handleDownload(url, contentDisposition, mimetype, null);
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (request != null && request.getUrl() != null) {
                    String url = request.getUrl().toString();
                    CoverCache cache = CoverCache.getInstance();
                    if (cache != null && cache.isCoverUrl(url)) {
                        WebResourceResponse resp = cache.getInterceptedResponse(url);
                        if (resp != null) {
                            return resp;
                        }
                    }
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return false;
                return handleUrlNavigation(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String urlStr) {
                if (urlStr == null) return false;
                return handleUrlNavigation(Uri.parse(urlStr));
            }

            private boolean handleUrlNavigation(Uri uri) {
                String scheme = uri.getScheme();
                if (scheme == null) return false;

                // Handle intent:, tg:, mailto:, tel: safely
                if ("tg".equalsIgnoreCase(scheme) || "mailto".equalsIgnoreCase(scheme) ||
                    "tel".equalsIgnoreCase(scheme)) {
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                        intent.addCategory(Intent.CATEGORY_BROWSABLE);
                        startActivity(intent);
                        return true;
                    } catch (Exception e) {
                        Log.w(TAG, "Cannot launch app for scheme: " + scheme, e);
                        return true;
                    }
                }

                if ("intent".equalsIgnoreCase(scheme)) {
                    try {
                        Intent intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                        intent.addCategory(Intent.CATEGORY_BROWSABLE);
                        intent.setComponent(null);
                        intent.setSelector(null);
                        startActivity(intent);
                        return true;
                    } catch (Exception e) {
                        Log.w(TAG, "Cannot launch intent URI", e);
                        return true;
                    }
                }

                // Direct track download routes
                if (uri.getPath() != null && uri.getPath().contains("/download")) {
                    handleDownload(uri.toString(), null, null, null);
                    return true;
                }

                // External domains (t.me, telegram, github, google auth, etc.) open in external apps/browser
                String host = uri.getHost();
                if (host != null && (host.contains("t.me") || host.contains("telegram.me") ||
                    host.contains("github.com") || host.contains("google.com") || host.contains("accounts.google"))) {
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                        intent.addCategory(Intent.CATEGORY_BROWSABLE);
                        startActivity(intent);
                        return true;
                    } catch (Exception e) {
                        Log.w(TAG, "Cannot open external browser for: " + uri, e);
                    }
                }

                return false;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                injectInsets(true);
                injectKeyboardStyles();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                injectMediaBridge();
                injectInsets(true);
                injectKeyboardStyles();
                if (url != null && !url.startsWith("file:///android_asset/")) {
                    AppUpdater.onPageReady(MainActivity.this, view);
                }
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && request.isForMainFrame()) {
                    Log.w(TAG, "Main frame failed to load, switching to offline fallback: " + error);
                    view.loadUrl("file:///android_asset/offline.html");
                }
            }

            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                super.onReceivedError(view, errorCode, description, failingUrl);
                if (failingUrl != null && !failingUrl.startsWith("file:///android_asset/")) {
                    Log.w(TAG, "Page error (" + errorCode + "): " + description);
                    view.loadUrl("file:///android_asset/offline.html");
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage cm) {
                Log.d("NotkaWeb", "[" + cm.messageLevel() + "] " + cm.message() + " (" + cm.sourceId() + ":" + cm.lineNumber() + ")");
                return true;
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                // Security check: only allow media permissions from the verified Notka origin
                Uri origin = request.getOrigin();
                if (origin != null && ("notka.site".equalsIgnoreCase(origin.getHost()) ||
                                       "notka.duckdns.org".equalsIgnoreCase(origin.getHost()) ||
                                       "127.0.0.1".equals(origin.getHost()) ||
                                       "localhost".equals(origin.getHost()))) {
                    request.grant(request.getResources());
                } else {
                    Log.w(TAG, "Denied untrusted permission request from: " + origin);
                    request.deny();
                }
            }
        });

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
            webView.setOnApplyWindowInsetsListener((v, insets) -> {
                injectInsets();
                return insets;
            });
        }
    }

    private int getStatusBarHeightPx() {
        int statusBarHeight = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            View decor = getWindow().getDecorView();
            WindowInsets insets = decor.getRootWindowInsets();
            if (insets != null) {
                statusBarHeight = insets.getInsets(WindowInsets.Type.statusBars()).top;
                if (statusBarHeight <= 0) {
                    statusBarHeight = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
                }
            }
        }
        if (statusBarHeight <= 0) {
            int resourceId = getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (resourceId > 0) {
                statusBarHeight = getResources().getDimensionPixelSize(resourceId);
            }
        }
        if (statusBarHeight <= 0) {
            statusBarHeight = (int) (38 * getResources().getDisplayMetrics().density + 0.5f);
        }
        return statusBarHeight;
    }

    private int getNavigationBarHeightPx() {
        int navHeight = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            View decor = getWindow().getDecorView();
            WindowInsets insets = decor.getRootWindowInsets();
            if (insets != null) {
                navHeight = insets.getInsets(WindowInsets.Type.navigationBars()).bottom;
            }
        }
        if (navHeight <= 0) {
            int resourceId = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
            if (resourceId > 0) {
                navHeight = getResources().getDimensionPixelSize(resourceId);
            }
        }
        int minPill = (int) (24 * getResources().getDisplayMetrics().density + 0.5f);
        return Math.max(minPill, navHeight);
    }

    private int lastTopDp = -1;
    private int lastBottomDp = -1;

    private void injectInsets() {
        injectInsets(false);
    }

    private void injectInsets(boolean force) {
        try {
            float density = getResources().getDisplayMetrics().density;
            int topPx = getStatusBarHeightPx();
            int bottomPx = getNavigationBarHeightPx();

            int topDp = Math.round(topPx / density);
            int bottomDp = Math.round(bottomPx / density);

            if (topDp < 28) topDp = 38;
            if (bottomDp < 16) bottomDp = 24;

            if (!force && topDp == lastTopDp && bottomDp == lastBottomDp) {
                return; // Avoid costly JS evaluation on every insets tick
            }
            lastTopDp = topDp;
            lastBottomDp = bottomDp;

            Log.i(TAG, "Applying safe area insets: top=" + topDp + "dp (" + topPx + "px), bottom=" + bottomDp + "dp (" + bottomPx + "px)");

            String js = String.format(
                java.util.Locale.US,
                "(function() {" +
                "  var r = document.documentElement.style;" +
                "  r.setProperty('--sat', '%dpx');" +
                "  r.setProperty('--sab', '%dpx');" +
                "  r.setProperty('--tg-safe-area-inset-top', '%dpx');" +
                "  r.setProperty('--tg-safe-area-inset-bottom', '%dpx');" +
                "  if (window.Telegram && window.Telegram.WebApp) {" +
                "    window.Telegram.WebApp.safeAreaInset = { top: %d, bottom: %d, left: 0, right: 0 };" +
                "    window.Telegram.WebApp.contentSafeAreaInset = { top: 0, bottom: 0, left: 0, right: 0 };" +
                "  }" +
                "})();",
                topDp, bottomDp, topDp, bottomDp, topDp, bottomDp
            );
            if (webView != null) {
                webView.evaluateJavascript(js, null);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error injecting insets", e);
        }
    }

    private void injectKeyboardStyles() {
        if (webView == null) return;
        int topDp = lastTopDp > 0 ? lastTopDp : Math.round(getStatusBarHeightPx() / getResources().getDisplayMetrics().density);
        int bottomDp = lastBottomDp > 0 ? lastBottomDp : 24;
        String script = 
            "(function() {" +
            "  try {" +
            "    document.documentElement.classList.add('perf-lite', 'motion-lite');" +
            "    document.body.classList.add('android-app');" +
            "    var r = document.documentElement.style;" +
            "    if (!r.getPropertyValue('--sat') || r.getPropertyValue('--sat') === '0px') {" +
            "      r.setProperty('--sat', '" + topDp + "px');" +
            "    }" +
            "    if (!r.getPropertyValue('--sab') || r.getPropertyValue('--sab') === '0px') {" +
            "      r.setProperty('--sab', '" + bottomDp + "px');" +
            "    }" +
            "    var anims = document.getAnimations();" +
            "    for (var i = 0; i < anims.length; i++) {" +
            "      var t = anims[i].effect && anims[i].effect.target;" +
            "      if (t && (t.classList.contains('orb') || t.id === 'light-art')) {" +
            "        anims[i].cancel();" +
            "      }" +
            "    }" +
            "    if (!window.__notka_orb_tamed) {" +
            "      window.__notka_orb_tamed = true;" +
            "      var origAnimate = Element.prototype.animate;" +
            "      Element.prototype.animate = function(kf, opts) {" +
            "        if (this.classList && (this.classList.contains('orb') || this.id === 'light-art')) {" +
            "          return { play: function(){}, pause: function(){}, cancel: function(){}, finish: function(){}, updatePlaybackRate: function(){}, playState: 'paused' };" +
            "        }" +
            "        return origAnimate.apply(this, arguments);" +
            "      };" +
            "    }" +
            "    if (!window.__notka_touch_tuned) {" +
            "      window.__notka_touch_tuned = true;" +
            "      var origAdd = EventTarget.prototype.addEventListener;" +
            "      EventTarget.prototype.addEventListener = function(t, fn, opts) {" +
            "        if (t === 'touchstart' || t === 'touchmove') {" +
            "          if (typeof opts === 'boolean') opts = { capture: opts, passive: true };" +
            "          else if (typeof opts === 'object' && opts !== null && opts.passive === undefined) opts.passive = true;" +
            "          else if (opts === undefined) opts = { passive: true };" +
            "        }" +
            "        return origAdd.call(this, t, fn, opts);" +
            "      };" +
            "    }" +
            "  } catch (e) {}" +
            "  var style = document.getElementById('notka-keyboard-style');" +
            "  if (!style) {" +
            "    style = document.createElement('style');" +
            "    style.id = 'notka-keyboard-style';" +
            "    style.textContent = '" +
            "      html, body { overscroll-behavior-y: none !important; -webkit-overflow-scrolling: touch !important; touch-action: pan-y pinch-zoom !important; }" +
            "      * { -webkit-tap-highlight-color: transparent !important; }" +
            "      body { -webkit-user-select: none !important; user-select: none !important; }" +
            "      .screen, .track-row, .modal, .sheet, .mini-player, .tabbar, #bottom-nav { transform: translateZ(0); backface-visibility: hidden; }" +
            "      input, textarea, .modal-input { -webkit-user-select: text !important; user-select: text !important; touch-action: manipulation !important; cursor: text !important; }" +
            "      img, svg { -webkit-touch-callout: none !important; }" +
            "      .cover img { transition: opacity 0.28s ease !important; will-change: opacity; }" +
            "      #login-modal.gate .modal-actions { display: grid !important; grid-template-columns: 1fr 1.35fr !important; gap: 10px !important; margin-top: 10px !important; }" +
            "      #login-modal.gate #login-cancel, #login-modal #login-cancel { display: flex !important; align-items: center !important; justify-content: center !important; min-height: 52px !important; font-size: 16px !important; touch-action: manipulation !important; }" +
            "      #login-modal.gate #login-cancel[hidden], #login-modal #login-cancel[hidden] { display: flex !important; }" +
            "      #login-modal.gate #login-next { display: flex !important; align-items: center !important; justify-content: center !important; min-height: 52px !important; font-size: 16px !important; width: 100% !important; touch-action: manipulation !important; }" +
            "      #login-modal.gate .modal { overflow-y: auto !important; -webkit-overflow-scrolling: touch !important; }" +
            "      body.keyboard-open .login-hero { display: none !important; }" +
            "      body.keyboard-open #login-modal .modal { justify-content: center !important; }" +
            "      body.keyboard-open .tabbar, body.keyboard-open #bottom-nav, body.keyboard-open .mini-player { opacity: 0 !important; pointer-events: none !important; transform: translateY(120px) !important; transition: opacity 0.2s ease, transform 0.2s ease !important; }" +
            "      .tabbar, #bottom-nav, .mini-player { transition: opacity 0.25s ease, transform 0.25s cubic-bezier(0.16, 1, 0.3, 1) !important; }" +
            "    ';" +
            "    (document.head || document.documentElement).appendChild(style);" +
            "  }" +
            "  function ensureCancelBtn() {" +
            "    var lc = document.getElementById('login-cancel');" +
            "    if (lc) {" +
            "      if (lc.hasAttribute('hidden')) lc.removeAttribute('hidden');" +
            "      if (lc.style.display === 'none') lc.style.removeProperty('display');" +
            "      if (!lc.__notka_cancel_bound) {" +
            "        lc.__notka_cancel_bound = true;" +
            "        var dismiss = function(e) {" +
            "          if (e) { e.preventDefault(); e.stopPropagation(); }" +
            "          var m = document.getElementById('login-modal');" +
            "          if (m) {" +
            "            m.classList.remove('open', 'gate');" +
            "            m.style.setProperty('display', 'none', 'important');" +
            "          }" +
            "          document.body.classList.remove('overlay-open');" +
            "        };" +
            "        lc.onclick = dismiss;" +
            "        lc.addEventListener('pointerdown', dismiss, true);" +
            "        lc.addEventListener('touchstart', dismiss, true);" +
            "      }" +
            "    }" +
            "  }" +
            "  ensureCancelBtn();" +
            "  var lm = document.getElementById('login-modal');" +
            "  if (lm && !window.__notka_modal_mo) {" +
            "    window.__notka_modal_mo = true;" +
            "    var mo = new MutationObserver(ensureCancelBtn);" +
            "    mo.observe(lm, { childList: true, subtree: true });" +
            "  }" +
            "  document.addEventListener('click', function(e) {" +
            "    var btn = e.target ? (e.target.id === 'login-cancel' ? e.target : (e.target.closest ? e.target.closest('#login-cancel') : null)) : null;" +
            "    if (btn) {" +
            "      var m = document.getElementById('login-modal');" +
            "      if (m) {" +
            "        m.classList.remove('open', 'gate');" +
            "        m.style.setProperty('display', 'none', 'important');" +
            "      }" +
            "    }" +
            "  }, true);" +
            "  function bindFastInputs() {" +
            "    var inputs = document.querySelectorAll('input, textarea');" +
            "    for (var i = 0; i < inputs.length; i++) {" +
            "      var inp = inputs[i];" +
            "      if (!inp.__fast_touch) {" +
            "        inp.__fast_touch = true;" +
            "        inp.style.touchAction = 'manipulation';" +
            "        inp.addEventListener('pointerdown', function() { this.focus(); }, { passive: true });" +
            "        inp.addEventListener('touchstart', function() { this.focus(); }, { passive: true });" +
            "      }" +
            "    }" +
            "  }" +
            "  bindFastInputs();" +
            "  document.addEventListener('DOMContentLoaded', bindFastInputs);" +
            "  setTimeout(bindFastInputs, 600);" +
            "  setTimeout(bindFastInputs, 1800);" +
            "})();";
        webView.evaluateJavascript(script, null);
    }

    private void injectMediaBridge() {
        String script =
            "(function() {" +
            "  if (window.__notka_bridge_injected) return;" +
            "  window.__notka_bridge_injected = true;" +
            "  window.NotkaAndroidBridge = {" +
            "    play: function() {" +
            "      if (window.notkaMedia && typeof window.notkaMedia.play === 'function') {" +
            "        window.notkaMedia.play();" +
            "      } else if (navigator.mediaSession && navigator.mediaSession._actions && navigator.mediaSession._actions.play) {" +
            "        navigator.mediaSession._actions.play();" +
            "      } else {" +
            "        var a = document.querySelector('audio');" +
            "        if (a && a.paused) a.play().catch(function(e){});" +
            "      }" +
            "    }," +
            "    pause: function() {" +
            "      if (window.notkaMedia && typeof window.notkaMedia.pause === 'function') {" +
            "        window.notkaMedia.pause();" +
            "      } else if (navigator.mediaSession && navigator.mediaSession._actions && navigator.mediaSession._actions.pause) {" +
            "        navigator.mediaSession._actions.pause();" +
            "      } else {" +
            "        var a = document.querySelector('audio');" +
            "        if (a && !a.paused) a.pause();" +
            "      }" +
            "    }," +
            "    next: function() {" +
            "      if (window.notkaMedia && typeof window.notkaMedia.next === 'function') {" +
            "        window.notkaMedia.next();" +
            "      } else if (navigator.mediaSession && navigator.mediaSession._actions && navigator.mediaSession._actions.nexttrack) {" +
            "        navigator.mediaSession._actions.nexttrack();" +
            "      } else {" +
            "        var btn = document.getElementById('player-next-btn') || document.getElementById('mp-next-btn');" +
            "        if (btn) btn.click();" +
            "      }" +
            "    }," +
            "    prev: function() {" +
            "      if (window.notkaMedia && typeof window.notkaMedia.prev === 'function') {" +
            "        window.notkaMedia.prev();" +
            "      } else if (navigator.mediaSession && navigator.mediaSession._actions && navigator.mediaSession._actions.previoustrack) {" +
            "        navigator.mediaSession._actions.previoustrack();" +
            "      } else {" +
            "        var btn = document.getElementById('player-prev-btn') || document.getElementById('mp-prev-btn');" +
            "        if (btn) btn.click();" +
            "      }" +
            "    }" +
            "  };" +
            "  function syncAudioEvents() {" +
            "    var a = document.querySelector('audio');" +
            "    if (a && !a.__notka_synced) {" +
            "      a.__notka_synced = true;" +
            "      ['play', 'playing'].forEach(function(ev) {" +
            "        a.addEventListener(ev, function() {" +
            "          if (window.NotkaAndroid) window.NotkaAndroid.updatePlaybackState(true);" +
            "        });" +
            "      });" +
            "      ['pause', 'ended'].forEach(function(ev) {" +
            "        a.addEventListener(ev, function() {" +
            "          if (window.NotkaAndroid) window.NotkaAndroid.updatePlaybackState(false);" +
            "        });" +
            "      });" +
            "    }" +
            "  }" +
            "  syncAudioEvents();" +
            "  if ('mediaSession' in navigator) {" +
            "    var origSet = Object.getOwnPropertyDescriptor(Navigator.prototype, 'mediaSession') ||" +
            "                 Object.getOwnPropertyDescriptor(navigator, 'mediaSession');" +
            "    var ms = navigator.mediaSession;" +
            "    ms._actions = ms._actions || {};" +
            "    var origSetAction = ms.setActionHandler.bind(ms);" +
            "    ms.setActionHandler = function(action, fn) {" +
            "      ms._actions[action] = fn;" +
            "      return origSetAction(action, fn);" +
            "    };" +
            "    var origMetaDesc = Object.getOwnPropertyDescriptor(MediaSession.prototype, 'metadata');" +
            "    if (origMetaDesc && origMetaDesc.set) {" +
            "      var origMetaSet = origMetaDesc.set;" +
            "      Object.defineProperty(ms, 'metadata', {" +
            "        set: function(meta) {" +
            "          origMetaSet.call(this, meta);" +
            "          syncAudioEvents();" +
            "          if (meta && window.NotkaAndroid) {" +
            "            var art = (meta.artwork && meta.artwork.length) ? meta.artwork[0].src : '';" +
            "            var isPlaying = (ms.playbackState === 'playing');" +
            "            window.NotkaAndroid.updateTrack(meta.title || '\\u041d\\u043e\\u0442\\u043a\\u0430', meta.artist || '', meta.album || '', art, isPlaying);" +
            "          }" +
            "        }" +
            "      });" +
            "    }" +
            "    var origStateDesc = Object.getOwnPropertyDescriptor(MediaSession.prototype, 'playbackState');" +
            "    if (origStateDesc && origStateDesc.set) {" +
            "      var origStateSet = origStateDesc.set;" +
            "      Object.defineProperty(ms, 'playbackState', {" +
            "        set: function(st) {" +
            "          origStateSet.call(this, st);" +
            "          if (window.NotkaAndroid) window.NotkaAndroid.updatePlaybackState(st === 'playing');" +
            "        }" +
            "      });" +
            "    }" +
            "  }" +
            "})();";
        webView.evaluateJavascript(script, null);
    }

    public void dispatchMediaCommand(String action) {
        runOnUiThread(() -> {
            if (webView == null) return;
            switch (action) {
                case MediaPlaybackService.ACTION_PLAY:
                    webView.evaluateJavascript("window.NotkaAndroidBridge && window.NotkaAndroidBridge.play()", null);
                    break;
                case MediaPlaybackService.ACTION_PAUSE:
                    webView.evaluateJavascript("window.NotkaAndroidBridge && window.NotkaAndroidBridge.pause()", null);
                    break;
                case MediaPlaybackService.ACTION_NEXT:
                    webView.evaluateJavascript("window.NotkaAndroidBridge && window.NotkaAndroidBridge.next()", null);
                    break;
                case MediaPlaybackService.ACTION_PREV:
                    webView.evaluateJavascript("window.NotkaAndroidBridge && window.NotkaAndroidBridge.prev()", null);
                    break;
            }
        });
    }

    public void dispatchSeek(double seconds) {
        if (Double.isNaN(seconds) || Double.isInfinite(seconds) || seconds < 0) return;
        runOnUiThread(() -> {
            if (webView == null) return;
            String js = String.format(java.util.Locale.US,
                "if (window.notkaMedia && typeof window.notkaMedia.seek === 'function') { window.notkaMedia.seek(%.3f); } else { var a = document.querySelector('audio'); if (a) a.currentTime = %.3f; }",
                seconds, seconds);
            webView.evaluateJavascript(js, null);
        });
    }

    public void handleDownload(String url, String contentDisposition, String mimeType, String customFileName) {
        runOnUiThread(() -> {
            try {
                if (url == null || url.trim().isEmpty()) return;
                Uri uri = Uri.parse(url);
                android.app.DownloadManager.Request request = new android.app.DownloadManager.Request(uri);

                String resolvedMime = mimeType;
                if (resolvedMime == null || resolvedMime.isEmpty() || "*/*".equals(resolvedMime)) {
                    resolvedMime = url.contains(".mp3") ? "audio/mpeg" : "audio/mp4";
                }
                request.setMimeType(resolvedMime);

                String fileName = customFileName;
                if (fileName == null || fileName.trim().isEmpty()) {
                    fileName = android.webkit.URLUtil.guessFileName(url, contentDisposition, resolvedMime);
                }
                if (fileName == null || fileName.isEmpty() || fileName.endsWith(".bin")) {
                    fileName = "notka_track.m4a";
                }

                request.setTitle(fileName);
                request.setDescription("\u0421\u043a\u0430\u0447\u0438\u0432\u0430\u043d\u0438\u0435 \u0442\u0440\u0435\u043a\u0430 \u0438\u0437 \u041d\u043e\u0442\u043a\u0438"); // Скачивание трека из Нотки
                request.setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                request.setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, fileName);

                android.app.DownloadManager dm = (android.app.DownloadManager) getSystemService(android.content.Context.DOWNLOAD_SERVICE);
                if (dm != null) {
                    dm.enqueue(request);
                    android.widget.Toast.makeText(this, "\u0421\u043a\u0430\u0447\u0438\u0432\u0430\u043d\u0438\u0435: " + fileName, android.widget.Toast.LENGTH_SHORT).show(); // Скачивание:
                }
            } catch (Exception e) {
                Log.e(TAG, "Download error", e);
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    intent.addCategory(Intent.CATEGORY_BROWSABLE);
                    startActivity(intent);
                } catch (Exception ex) {
                    android.widget.Toast.makeText(this, "\u041d\u0435 \u0443\u0434\u0430\u043b\u043e\u0441\u044c \u043d\u0430\u0447\u0430\u0442\u044c \u0441\u043a\u0430\u0447\u0438\u0432\u0430\u043d\u0438\u0435", android.widget.Toast.LENGTH_SHORT).show(); // Не удалось начать скачивание
                }
            }
        });
    }

    @Override
    public void onBackPressed() {
        if (webView != null) {
            webView.evaluateJavascript(
                "(function(){ " +
                "  try { " +
                "    var lm = document.getElementById('login-modal'); " +
                "    if (lm && (lm.classList.contains('open') || (lm.style.display !== 'none' && lm.offsetWidth > 0))) { " +
                "      lm.classList.remove('open', 'gate'); " +
                "      lm.style.display = 'none'; " +
                "      return 'handled'; " +
                "    } " +
                "    var openModal = document.querySelector('.sheet-anim.open, .modal-anim.open, .sheet.open, .modal-wrap.open'); " +
                "    if (openModal) { " +
                "      var closeBtn = openModal.querySelector('#login-cancel, .sheet-close, .modal-close, .btn-close, [data-close]'); " +
                "      if (closeBtn) { closeBtn.click(); return 'handled'; } " +
                "      openModal.click(); " +
                "      return 'handled'; " +
                "    } " +
                "    var screen = (document.body && document.body.dataset) ? document.body.dataset.screen : ''; " +
                "    var p = document.getElementById('screen-player'); " +
                "    if (screen === 'player' || (p && !p.hidden)) { " +
                "      var b = document.getElementById('player-back-btn'); " +
                "      if (b) { b.click(); return 'handled'; } " +
                "    } " +
                "    var tabs = ['home', 'search', 'library']; " +
                "    if (screen && tabs.indexOf(screen) === -1 && screen !== 'splash' && screen !== 'onboarding') { " +
                "      var activeScreen = document.getElementById('screen-' + screen) || document.querySelector('.screen:not([hidden])'); " +
                "      if (activeScreen) { " +
                "        var backBtn = activeScreen.querySelector('.back-btn, #player-back-btn, [data-back]'); " +
                "        if (backBtn) { backBtn.click(); return 'handled'; } " +
                "      } " +
                "      var anyBack = document.querySelector('.back-btn:not([hidden])'); " +
                "      if (anyBack) { anyBack.click(); return 'handled'; } " +
                "    } " +
                "    if (typeof window.notkaBack === 'function') { " +
                "      var res = window.notkaBack(); " +
                "      if (res === 'handled' || res === true) return 'handled'; " +
                "    } " +
                "    if (window.Telegram && window.Telegram.WebApp && window.Telegram.WebApp.BackButton && window.Telegram.WebApp.BackButton._trigger) { " +
                "      var res = window.Telegram.WebApp.BackButton._trigger(); " +
                "      if (res === 'handled' || res === true) return 'handled'; " +
                "    } " +
                "  } catch (e) { console.error('onBackPressed error', e); } " +
                "  return 'unhandled'; " +
                "})();",
                val -> {
                    if ("\"handled\"".equals(val)) {
                        return;
                    }
                    if (webView.canGoBack()) {
                        webView.goBack();
                    } else {
                        // Minimize to home instead of destroying audio playback
                        moveTaskToBack(true);
                    }
                }
            );
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (sInstance == this) {
            sInstance = null;
        }
        super.onDestroy();
    }
}
