package io.github.xzhsxgit.markdownreader;

import android.content.ContentResolver;
import android.content.Intent;
import android.content.res.AssetManager;
import android.net.Uri;
import android.util.Base64;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ResourceWebViewClient extends WebViewClient {
    private static final String APP_HOST = "appassets.local";
    private static final String DOCUMENT_PREFIX = "/reader/";
    private static final String SOURCE_PREFIX = "/reader/__source__/";
    private static final Map<String, Map<String, Uri>> RESOURCE_CACHE = new ConcurrentHashMap<>();

    private final ContentResolver contentResolver;
    private final AssetManager assets;
    private final String documentDirectory;
    private final Map<String, Uri> filesByPath;
    private final Map<String, Uri> filesByLowerPath;
    private final Runnable pageFinished;
    private Uri treeUri;
    private boolean resourceMapLoaded;

    public ResourceWebViewClient(
            ContentResolver contentResolver,
            AssetManager assets,
            Runnable pageFinished) {
        this.contentResolver = contentResolver;
        this.assets = assets;
        this.documentDirectory = "";
        this.filesByPath = new HashMap<>();
        this.filesByLowerPath = new HashMap<>();
        this.pageFinished = pageFinished;
    }
    public ResourceWebViewClient(
            ContentResolver contentResolver,
            AssetManager assets,
            Uri treeUri,
            String documentPath,
            Runnable pageFinished) {
        this.contentResolver = contentResolver;
        this.assets = assets;
        this.documentDirectory = DocumentScanner.parentPath(documentPath);
        this.filesByPath = new HashMap<>();
        this.filesByLowerPath = new HashMap<>();
        this.treeUri = treeUri;
        this.pageFinished = pageFinished;
    }

    private synchronized void ensureResourceMap() {
        if (resourceMapLoaded || treeUri == null) {
            return;
        }
        resourceMapLoaded = true;
        String cacheKey = treeUri.toString();
        Map<String, Uri> scanned = RESOURCE_CACHE.get(cacheKey);
        if (scanned == null) {
            try {
                scanned = DocumentScanner.scanAllFiles(contentResolver, treeUri);
                RESOURCE_CACHE.put(cacheKey, scanned);
            } catch (Throwable ignored) {
                scanned = new HashMap<>();
            }
        }
        filesByPath.clear();
        filesByLowerPath.clear();
        filesByPath.putAll(scanned);
        for (Map.Entry<String, Uri> entry : filesByPath.entrySet()) {
            filesByLowerPath.put(entry.getKey().toLowerCase(Locale.ROOT), entry.getValue());
        }
    }
    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        Uri uri = request.getUrl();
        if (uri == null || !APP_HOST.equals(uri.getHost())) {
            return null;
        }

        String path = uri.getPath();
        if (path == null) {
            return null;
        }

        String assetName = assetNameForPath(path);
        if (assetName != null) {
            try {
                InputStream stream = assets.open(assetName);
                return new WebResourceResponse("application/javascript", "UTF-8", stream);
            } catch (IOException ignored) {
                return null;
            }
        }

        String targetPath;
        if (path.startsWith(SOURCE_PREFIX)) {
            ensureResourceMap();
            String source = decodeSource(path.substring(SOURCE_PREFIX.length()));
            targetPath = resolveImagePath(source);
        } else {
            ensureResourceMap();
            String relativePath = documentRelativePath(path);
            targetPath = relativePath == null
                    ? null
                    : DocumentScanner.joinPath(documentDirectory, relativePath);
        }

        if (targetPath == null) {
            return null;
        }

        Uri fileUri = filesByPath.get(targetPath);
        if (fileUri == null) {
            fileUri = filesByLowerPath.get(targetPath.toLowerCase(Locale.ROOT));
        }
        if (fileUri == null) {
            return null;
        }

        try {
            InputStream stream = contentResolver.openInputStream(fileUri);
            if (stream == null) {
                return null;
            }
            return new WebResourceResponse(mimeType(targetPath), "UTF-8", stream);
        } catch (Exception ignored) {
            return null;
        }
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        super.onPageFinished(view, url);
        if (pageFinished != null) {
            pageFinished.run();
        }
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        Uri uri = request.getUrl();
        if (uri == null) {
            return true;
        }
        if (APP_HOST.equals(uri.getHost())) {
            return false;
        }
        String scheme = uri.getScheme();
        if ("http".equals(scheme) || "https".equals(scheme)) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                view.getContext().startActivity(intent);
            } catch (Exception ignored) {
                // Leave the WebView unchanged when no browser is available.
            }
            return true;
        }
        return true;
    }

    private String resolveImagePath(String source) {
        if (source == null || source.trim().isEmpty()) {
            return null;
        }

        String value = source.trim().replace('\\', '/');
        if (value.startsWith("file://")) {
            Uri fileUri = Uri.parse(source);
            if (fileUri.getPath() != null) {
                value = fileUri.getPath();
            }
        }

        String direct = DocumentScanner.normalizeRelativePath(value);
        if (direct != null) {
            String relativeToDocument = DocumentScanner.joinPath(documentDirectory, direct);
            if (relativeToDocument != null && containsPath(relativeToDocument)) {
                return relativeToDocument;
            }
            if (containsPath(direct)) {
                return direct;
            }
        }

        String[] segments = value.split("/");
        for (int start = 0; start < segments.length; start++) {
            if (segments[start].isEmpty() || ".".equals(segments[start])) {
                continue;
            }
            StringBuilder candidate = new StringBuilder();
            for (int index = start; index < segments.length; index++) {
                if (segments[index].isEmpty() || ".".equals(segments[index])) {
                    continue;
                }
                if (candidate.length() > 0) {
                    candidate.append('/');
                }
                candidate.append(segments[index]);
            }
            String normalized = DocumentScanner.normalizeRelativePath(candidate.toString());
            if (normalized != null && containsPath(normalized)) {
                return normalized;
            }
        }

        String fileName = segments.length == 0 ? value : segments[segments.length - 1];
        for (String path : filesByPath.keySet()) {
            if (path.toLowerCase(Locale.ROOT).endsWith("/" + fileName.toLowerCase(Locale.ROOT))
                    || path.equalsIgnoreCase(fileName)) {
                return path;
            }
        }
        return null;
    }

    private boolean containsPath(String path) {
        return filesByPath.containsKey(path)
                || filesByLowerPath.containsKey(path.toLowerCase(Locale.ROOT));
    }

    private static String decodeSource(String encoded) {
        try {
            byte[] decoded = Base64.decode(
                    encoded,
                    Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            return new String(decoded, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String assetNameForPath(String path) {
        if ("/markdown-it.min.js".equals(path)) {
            return "markdown-it.min.js";
        }
        if ("/mermaid.min.js".equals(path)) {
            return "mermaid.min.js";
        }
        if ("/highlight.min.js".equals(path)) {
            return "highlight.min.js";
        }
        return null;
    }

    private static String documentRelativePath(String path) {
        String relative = path.startsWith(DOCUMENT_PREFIX)
                ? path.substring(DOCUMENT_PREFIX.length())
                : path.substring(1);
        if (relative == null || relative.isEmpty()) {
            return null;
        }
        String normalized = DocumentScanner.normalizeRelativePath(relative);
        return normalized == null || normalized.isEmpty() ? null : normalized;
    }

    private static String mimeType(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".bmp")) return "image/bmp";
        return "application/octet-stream";
    }
}
