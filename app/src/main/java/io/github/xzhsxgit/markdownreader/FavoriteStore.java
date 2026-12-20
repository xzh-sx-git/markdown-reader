package io.github.xzhsxgit.markdownreader;

import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public final class FavoriteStore {
    private static final String KEY = "favorites_json";

    private FavoriteStore() {
    }

    public static List<FavoriteEntry> load(SharedPreferences preferences) {
        List<FavoriteEntry> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(preferences.getString(KEY, "[]"));
            for (int index = 0; index < array.length(); index++) {
                JSONObject item = array.getJSONObject(index);
                result.add(new FavoriteEntry(
                        item.optBoolean("section", false),
                        item.optString("treeUri", null),
                        item.optString("documentPath", null),
                        item.optString("documentName", null),
                        item.optString("documentItemUri", null),
                        item.optString("externalUri", null),
                        item.optString("externalFilePath", null),
                        item.optLong("scrollY", 0L),
                        item.optString("sectionName", null)));
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    public static void addDocument(
            SharedPreferences preferences,
            String treeUri,
            String documentPath,
            String documentName,
            String documentItemUri,
            String externalUri,
            String externalFilePath) {
        add(preferences, new FavoriteEntry(
                false,
                treeUri,
                documentPath,
                documentName,
                documentItemUri,
                externalUri,
                externalFilePath,
                0L,
                null));
    }

    public static void addSection(
            SharedPreferences preferences,
            String treeUri,
            String documentPath,
            String documentName,
            String documentItemUri,
            String externalUri,
            String externalFilePath,
            long scrollY,
            String sectionName) {
        add(preferences, new FavoriteEntry(
                true,
                treeUri,
                documentPath,
                documentName,
                documentItemUri,
                externalUri,
                externalFilePath,
                scrollY,
                sectionName));
    }

    public static boolean containsDocument(
            SharedPreferences preferences,
            String treeUri,
            String documentPath,
            String documentName,
            String documentItemUri,
            String externalUri,
            String externalFilePath) {
        String key = key(new FavoriteEntry(
                false,
                treeUri,
                documentPath,
                documentName,
                documentItemUri,
                externalUri,
                externalFilePath,
                0L,
                null));
        for (FavoriteEntry entry : load(preferences)) {
            boolean sameItem = documentItemUri != null
                    && documentItemUri.equals(entry.documentItemUri);
            if (key.equals(key(entry)) || sameItem) {
                return true;
            }
        }
        return false;
    }

    public static void removeDocument(
            SharedPreferences preferences,
            String treeUri,
            String documentPath,
            String documentName,
            String documentItemUri,
            String externalUri,
            String externalFilePath) {
        remove(preferences, new FavoriteEntry(
                false,
                treeUri,
                documentPath,
                documentName,
                documentItemUri,
                externalUri,
                externalFilePath,
                0L,
                null));
    }

    public static void addDocument(
            SharedPreferences preferences,
            String treeUri,
            String documentPath,
            String documentName,
            String externalUri,
            String externalFilePath) {
        addDocument(preferences, treeUri, documentPath, documentName, null, externalUri, externalFilePath);
    }

    public static void addSection(
            SharedPreferences preferences,
            String treeUri,
            String documentPath,
            String documentName,
            String externalUri,
            String externalFilePath,
            long scrollY,
            String sectionName) {
        addSection(preferences, treeUri, documentPath, documentName, null, externalUri, externalFilePath, scrollY, sectionName);
    }

    public static boolean containsDocument(
            SharedPreferences preferences,
            String treeUri,
            String documentPath,
            String documentName,
            String externalUri,
            String externalFilePath) {
        return containsDocument(preferences, treeUri, documentPath, documentName, null, externalUri, externalFilePath);
    }

    public static void removeDocument(
            SharedPreferences preferences,
            String treeUri,
            String documentPath,
            String documentName,
            String externalUri,
            String externalFilePath) {
        removeDocument(preferences, treeUri, documentPath, documentName, null, externalUri, externalFilePath);
    }
    public static void remove(SharedPreferences preferences, FavoriteEntry entry) {
        List<FavoriteEntry> favorites = load(preferences);
        String key = key(entry);
        for (int index = favorites.size() - 1; index >= 0; index--) {
            if (key.equals(key(favorites.get(index)))) {
                favorites.remove(index);
            }
        }
        save(preferences, favorites);
    }

    public static void updateExternalCache(
            SharedPreferences preferences,
            String externalUri,
            String externalFilePath) {
        if (externalUri == null || externalFilePath == null) {
            return;
        }
        List<FavoriteEntry> favorites = load(preferences);
        boolean changed = false;
        for (int index = 0; index < favorites.size(); index++) {
            FavoriteEntry entry = favorites.get(index);
            if (!externalUri.equals(entry.externalUri)
                    || externalFilePath.equals(entry.externalFilePath)) {
                continue;
            }
            favorites.set(index, new FavoriteEntry(
                    entry.section,
                    entry.treeUri,
                    entry.documentPath,
                    entry.documentName,
                    entry.documentItemUri,
                    entry.externalUri,
                    externalFilePath,
                    entry.scrollY,
                    entry.sectionName));
            changed = true;
        }
        if (changed) {
            save(preferences, favorites);
        }
    }

    private static void add(SharedPreferences preferences, FavoriteEntry entry) {
        List<FavoriteEntry> favorites = load(preferences);
        String key = key(entry);
        for (FavoriteEntry existing : favorites) {
            if (key.equals(key(existing))) {
                return;
            }
        }
        favorites.add(entry);
        save(preferences, favorites);
    }

    private static void save(SharedPreferences preferences, List<FavoriteEntry> favorites) {
        try {
            JSONArray array = new JSONArray();
            for (FavoriteEntry entry : favorites) {
                JSONObject item = new JSONObject();
                item.put("section", entry.section);
                item.put("treeUri", entry.treeUri);
                item.put("documentPath", entry.documentPath);
                item.put("documentName", entry.documentName);
                item.put("documentItemUri", entry.documentItemUri);
                item.put("externalUri", entry.externalUri);
                item.put("externalFilePath", entry.externalFilePath);
                item.put("scrollY", entry.scrollY);
                item.put("sectionName", entry.sectionName);
                array.put(item);
            }
            preferences.edit().putString(KEY, array.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private static String key(FavoriteEntry entry) {
        String documentIdentity;
        if (entry.treeUri != null && !entry.treeUri.isEmpty()) {
            documentIdentity = entry.treeUri + "|" + entry.documentPath;
        } else if (entry.externalUri != null && !entry.externalUri.isEmpty()) {
            documentIdentity = entry.externalUri;
        } else {
            documentIdentity = entry.externalFilePath;
        }
        String key = (entry.section ? "section:" : "document:") + documentIdentity;
        return entry.section
                ? key + "|" + entry.scrollY + "|" + entry.sectionName
                : key;
    }
}
