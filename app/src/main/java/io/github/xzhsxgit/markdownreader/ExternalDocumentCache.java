package io.github.xzhsxgit.markdownreader;

import android.content.SharedPreferences;
import android.net.Uri;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ExternalDocumentCache {
    private static final String DIRECTORY_NAME = "external_docs";
    private static final ExecutorService CLEANUP_EXECUTOR = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "external-document-cache-cleanup");
        thread.setDaemon(true);
        return thread;
    });

    private ExternalDocumentCache() {
    }

    public static synchronized File find(File filesDirectory, Uri uri) {
        try {
            File current = cacheFile(filesDirectory, uri);
            if (current.isFile()) {
                return current;
            }
            File legacy = new File(
                    current.getParentFile(),
                    "external-" + Integer.toHexString(uri.toString().hashCode()) + ".md");
            return legacy.isFile() ? legacy : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static synchronized File write(File filesDirectory, Uri uri, String markdown) throws IOException {
        final File target;
        try {
            target = cacheFile(filesDirectory, uri);
        } catch (Exception exception) {
            throw new IOException("Unable to create external document cache path", exception);
        }
        File directory = target.getParentFile();
        if (directory == null || (!directory.exists() && !directory.mkdirs())) {
            throw new IOException("Unable to create external document cache directory");
        }

        AtomicFile atomicFile = new AtomicFile(target);
        FileOutputStream output = null;
        try {
            output = atomicFile.startWrite();
            output.write(markdown.getBytes(StandardCharsets.UTF_8));
            atomicFile.finishWrite(output);
            output = null;
            return target;
        } catch (IOException | RuntimeException exception) {
            if (output != null) {
                atomicFile.failWrite(output);
            }
            throw exception;
        }
    }

    public static synchronized void prune(
            File filesDirectory,
            SharedPreferences readerPreferences,
            File activeFile) {
        File directory = new File(filesDirectory, DIRECTORY_NAME);
        File[] cachedFiles = directory.listFiles((parent, name) ->
                name.startsWith("external-") && name.endsWith(".md"));
        if (cachedFiles == null || cachedFiles.length == 0) {
            return;
        }

        Set<String> retainedPaths = new HashSet<>();
        File canonicalDirectory;
        try {
            canonicalDirectory = directory.getCanonicalFile();
        } catch (IOException ignored) {
            return;
        }

        addIfCacheFile(retainedPaths, canonicalDirectory,
                readerPreferences.getString("last_document_cache_path", null));
        addUriCache(retainedPaths, canonicalDirectory,
                readerPreferences.getString("last_document_uri", null), filesDirectory);
        addIfCacheFile(retainedPaths, canonicalDirectory,
                activeFile == null ? null : activeFile.getPath());

        List<FavoriteEntry> favorites = FavoriteStore.load(readerPreferences);
        for (FavoriteEntry favorite : favorites) {
            addIfCacheFile(retainedPaths, canonicalDirectory, favorite.externalFilePath);
            addUriCache(retainedPaths, canonicalDirectory, favorite.externalUri, filesDirectory);
        }

        for (File cachedFile : cachedFiles) {
            try {
                if (!retainedPaths.contains(cachedFile.getCanonicalPath())) {
                    cachedFile.delete();
                }
            } catch (IOException ignored) {
            }
        }
    }

    public static void pruneAsync(
            File filesDirectory,
            SharedPreferences readerPreferences,
            File activeFile) {
        CLEANUP_EXECUTOR.execute(() -> prune(filesDirectory, readerPreferences, activeFile));
    }

    private static void addUriCache(
            Set<String> retainedPaths,
            File canonicalDirectory,
            String uriValue,
            File filesDirectory) {
        if (uriValue == null || uriValue.isEmpty()) {
            return;
        }
        try {
            File cachedFile = find(filesDirectory, Uri.parse(uriValue));
            addIfCacheFile(
                    retainedPaths,
                    canonicalDirectory,
                    cachedFile == null ? null : cachedFile.getPath());
        } catch (RuntimeException ignored) {
        }
    }

    private static void addIfCacheFile(
            Set<String> retainedPaths,
            File canonicalDirectory,
            String path) {
        if (path == null || path.isEmpty()) {
            return;
        }
        try {
            File file = new File(path).getCanonicalFile();
            File parent = file.getParentFile();
            if (parent != null
                    && canonicalDirectory.equals(parent)
                    && file.getName().startsWith("external-")
                    && file.getName().endsWith(".md")) {
                retainedPaths.add(file.getPath());
            }
        } catch (IOException ignored) {
        }
    }

    private static File cacheFile(File filesDirectory, Uri uri) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(uri.toString().getBytes(StandardCharsets.UTF_8));
        StringBuilder name = new StringBuilder("external-");
        for (byte value : digest) {
            name.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        }
        name.append(".md");
        return new File(new File(filesDirectory, DIRECTORY_NAME), name.toString());
    }
}
