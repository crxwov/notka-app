package space.notka.app;

import android.content.Context;
import android.util.Log;
import android.util.LruCache;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;

public class CoverCache {
    private static final String TAG = "NotkaCoverCache";
    private static final String CACHE_DIR_NAME = "notka_covers";
    private static final int MAX_MEMORY_CACHE_BYTES = 32 * 1024 * 1024; // 32 MB high-speed memory cache
    private static final int MAX_COVER_BYTES = 3_000_000;

    private static CoverCache sInstance;

    private final File cacheDir;
    private final LruCache<String, byte[]> memoryCache;
    private final ExecutorService prefetchPool;
    private final ConcurrentHashMap<String, FutureTask<byte[]>> inFlightDownloads = new ConcurrentHashMap<>();

    public static synchronized void init(Context context) {
        if (sInstance == null) {
            sInstance = new CoverCache(context.getApplicationContext());
        }
    }

    public static CoverCache getInstance() {
        return sInstance;
    }

    private CoverCache(Context context) {
        this.cacheDir = new File(context.getCacheDir(), CACHE_DIR_NAME);
        if (!cacheDir.exists()) {
            cacheDir.mkdirs();
        }

        this.memoryCache = new LruCache<String, byte[]>(MAX_MEMORY_CACHE_BYTES) {
            @Override
            protected int sizeOf(String key, byte[] value) {
                return value != null ? value.length : 0;
            }
        };

        this.prefetchPool = Executors.newFixedThreadPool(8);
    }

    public static String extractTargetUrl(String urlStr) {
        if (urlStr == null) return null;
        try {
            if (!isNotkaImageProxy(urlStr)) return urlStr;
            if (urlStr.contains("/img?u=") || urlStr.contains("/img.jpg?u=")) {
                String param = urlStr.substring(urlStr.indexOf("?u=") + 3);
                int amp = param.indexOf('&');
                if (amp != -1) param = param.substring(0, amp);
                return URLDecoder.decode(param, "UTF-8");
            }
            if (urlStr.contains("/artwork?url=")) {
                int idx = urlStr.indexOf("/artwork?url=");
                String param = urlStr.substring(idx + 13);
                int amp = param.indexOf('&');
                if (amp != -1) param = param.substring(0, amp);
                return URLDecoder.decode(param, "UTF-8");
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to decode target url from: " + urlStr, e);
        }
        return urlStr;
    }

    private static boolean isNotkaImageProxy(String urlStr) {
        try {
            URI uri = URI.create(urlStr);
            String host = uri.getHost();
            if (!"notka.site".equalsIgnoreCase(host) && !"notka.duckdns.org".equalsIgnoreCase(host)) {
                return false;
            }
            String path = uri.getPath();
            return "/art.jpg".equals(path) || "/img.jpg".equals(path) || "/img".equals(path) || "/artwork".equals(path);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean isAllowedCoverUrl(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null
                    || uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)) {
                return false;
            }
            return isNotkaImageProxy(url) || host.toLowerCase(java.util.Locale.ROOT).matches(
                    "(?:[a-z0-9-]+\\.)*(?:mzstatic\\.com|googleusercontent\\.com|ggpht\\.com|ytimg\\.com|sndcdn\\.com|dzcdn\\.net|twimg\\.com)");
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    public static String toFetchableUrl(String urlStr) {
        if (urlStr == null || !isAllowedCoverUrl(urlStr)) return null;
        String lower = urlStr.toLowerCase();

        // Keep first-party image proxy URLs direct so the proxy is not nested inside another request.
        if (isNotkaImageProxy(urlStr) && !"/artwork".equals(URI.create(urlStr).getPath())) {
            return urlStr.replaceFirst("(?i)^https?://notka\\.duckdns\\.org(?=/)", WebAppInterface.DEFAULT_API_URL);
        }

        // If it's an /artwork?url= proxy URL, convert to working /img?u= proxy
        if (urlStr.contains("/artwork?url=")) {
            int idx = urlStr.indexOf("/artwork?url=");
            String param = urlStr.substring(idx + 13);
            int amp = param.indexOf('&');
            if (amp != -1) param = param.substring(0, amp);
            try {
                String decoded = URLDecoder.decode(param, "UTF-8");
                return "https://notka.site/img?u=" + URLEncoder.encode(decoded, "UTF-8");
            } catch (Exception e) {
                return urlStr;
            }
        }

        // In Russia, YouTube/Googleusercontent CDN IPs are blocked by DPI; route through server proxy
        if (lower.contains("googleusercontent.com") || lower.contains("ytimg.com") || lower.contains("ggpht.com")) {
            try {
                return "https://notka.site/img?u=" + URLEncoder.encode(urlStr, "UTF-8");
            } catch (Exception e) {
                return urlStr;
            }
        }

        // Direct CDN URLs (Apple mzstatic.com, etc.)
        return urlStr;
    }

    public boolean isCoverUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase();

        // Image proxy endpoints from web app
        if (isNotkaImageProxy(url) || lower.contains("/artwork?url=") || lower.contains("/artwork")) {
            return true;
        }

        // Must not intercept web app scripts, styles, or core API endpoints
        if (lower.contains("/app/") || lower.contains("/api/") || lower.contains("/auth/") ||
            lower.contains("/stream") || lower.contains(".js") || lower.contains(".css") || lower.contains(".html")) {
            return false;
        }

        // Common music artwork hosts and image extensions
        return lower.contains("mzstatic.com") ||
               lower.contains("googleusercontent.com") ||
               lower.contains("ytimg.com") ||
               lower.contains("ggpht.com") ||
               lower.contains("sndcdn.com") ||
               lower.contains("twimg.com") ||
               lower.contains("/artwork") ||
               lower.contains("/cover") ||
               lower.contains("/thumb") ||
               lower.endsWith(".jpg") ||
               lower.endsWith(".jpeg") ||
               lower.endsWith(".png") ||
               lower.endsWith(".webp");
    }

    private String getMimeType(String url) {
        if (url == null) return "image/jpeg";
        String target = extractTargetUrl(url);
        String lower = (target != null ? target : url).toLowerCase();
        if (lower.contains(".png")) return "image/png";
        if (lower.contains(".webp")) return "image/webp";
        if (lower.contains(".gif")) return "image/gif";
        return "image/jpeg";
    }

    private Map<String, String> getResponseHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("Access-Control-Allow-Origin", "*");
        headers.put("Access-Control-Allow-Methods", "GET, HEAD, OPTIONS");
        headers.put("Access-Control-Allow-Headers", "*");
        headers.put("Cache-Control", "public, max-age=31536000, immutable");
        return headers;
    }

    public WebResourceResponse getInterceptedResponse(String url) {
        try {
            byte[] cached = getCoverBytes(url, true);
            if (cached != null && cached.length > 0) {
                return new WebResourceResponse(
                        getMimeType(url),
                        null,
                        200,
                        "OK",
                        getResponseHeaders(),
                        new ByteArrayInputStream(cached)
                );
            }
        } catch (Exception e) {
            Log.w(TAG, "Cache read failed: " + url, e);
        }

        return null;
    }

    public byte[] getCoverBytes(String rawUrl, boolean allowDownload) {
        if (rawUrl == null || !isAllowedCoverUrl(rawUrl)) return null;
        String canonicalTarget = extractTargetUrl(rawUrl);
        if (canonicalTarget == null || canonicalTarget.trim().isEmpty()) return null;
        String key = hashKey(canonicalTarget);

        // 1. Check in-memory RAM cache (0.01 ms)
        byte[] mem = memoryCache.get(key);
        if (mem != null && mem.length > 0) {
            return mem;
        }

        // 2. Check on-disk cache file (0.5 ms)
        File file = new File(cacheDir, key);
        if (file.exists() && file.length() > 0) {
            try (FileInputStream fis = new FileInputStream(file);
                 ByteArrayOutputStream bos = new ByteArrayOutputStream((int) file.length())) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = fis.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                byte[] diskBytes = bos.toByteArray();
                if (diskBytes.length > 0) {
                    memoryCache.put(key, diskBytes);
                    return diskBytes;
                }
            } catch (Exception e) {
                Log.w(TAG, "Error reading cover file: " + file.getName(), e);
            }
        }

        if (!allowDownload) {
            return null;
        }

        // WebView, prefetch and media controls share one transfer per image.
        FutureTask<byte[]> task = inFlightDownloads.computeIfAbsent(key, k -> new FutureTask<>(() -> {
            byte[] hit = memoryCache.get(k);
            return hit != null ? hit : downloadAndCache(toFetchableUrl(rawUrl), k);
        }));
        task.run();
        try {
            return task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            Log.w(TAG, "Cover download failed", e);
        } finally {
            if (task.isDone()) inFlightDownloads.remove(key, task);
        }
        return null;
    }

    private byte[] downloadAndCache(String fetchUrl, String key) {
        HttpURLConnection conn = null;
        try {
            if (fetchUrl == null || !isAllowedCoverUrl(fetchUrl)) return null;
            System.setProperty("java.net.preferIPv4Stack", "true");
            System.setProperty("java.net.preferIPv6Addresses", "false");

            URL url = new URL(fetchUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36 NotkaApp/2.5");
            conn.setRequestProperty("Accept", "image/webp,image/png,image/jpeg,image/*;q=0.9");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.connect();

            int status = conn.getResponseCode();
            String contentType = conn.getContentType();
            if (status >= 200 && status < 300 && contentType != null && contentType.startsWith("image/")
                    && conn.getContentLength() <= MAX_COVER_BYTES) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                try (InputStream raw = conn.getInputStream();
                     InputStream image = "gzip".equalsIgnoreCase(conn.getHeaderField("Content-Encoding"))
                             ? new java.util.zip.GZIPInputStream(raw) : raw) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = image.read(buffer)) != -1) {
                        if (bos.size() + read > MAX_COVER_BYTES) return null;
                        bos.write(buffer, 0, read);
                    }
                }

                byte[] data = bos.toByteArray();
                if (data.length > 0) {
                    // Cache in memory
                    memoryCache.put(key, data);

                    // Cache to disk
                    File tempFile = new File(cacheDir, key + ".tmp");
                    File finalFile = new File(cacheDir, key);
                    try (FileOutputStream fos = new FileOutputStream(tempFile)) {
                        fos.write(data);
                    }
                    if (tempFile.exists()) {
                        tempFile.renameTo(finalFile);
                    }
                    return data;
                }
            } else {
                Log.w(TAG, "Cover fetch returned status: " + status + " for " + fetchUrl);
            }
        } catch (Exception e) {
            Log.w(TAG, "Cover download failed: " + e.getMessage() + " (" + fetchUrl + ")");
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
        return null;
    }

    public void prefetchAsync(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return;
        prefetchPool.execute(() -> getCoverBytes(rawUrl, true));
    }

    private static String hashKey(String url) {
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            byte[] hash = digest.digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(url.hashCode());
        }
    }
}
