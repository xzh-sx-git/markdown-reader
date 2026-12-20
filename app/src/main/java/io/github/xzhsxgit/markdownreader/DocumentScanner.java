package io.github.xzhsxgit.markdownreader;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class DocumentScanner {
    private static final String[] COLUMNS = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
    };

    private DocumentScanner() {
    }

    public static List<DocumentEntry> scanMarkdownDocuments(ContentResolver resolver, Uri treeUri) {
        List<DocumentEntry> markdown = new ArrayList<>();
        try {
            collect(resolver, treeUri, DocumentsContract.getTreeDocumentId(treeUri), "", markdown, null);
        } catch (Throwable ignored) {
        }
        Collections.sort(markdown, new Comparator<DocumentEntry>() {
            @Override
            public int compare(DocumentEntry left, DocumentEntry right) {
                return left.path.compareToIgnoreCase(right.path);
            }
        });
        return markdown;
    }

    public static Map<String, Uri> scanAllFiles(ContentResolver resolver, Uri treeUri) {
        Map<String, Uri> allFiles = new HashMap<>();
        try {
            collect(resolver, treeUri, DocumentsContract.getTreeDocumentId(treeUri), "", new ArrayList<DocumentEntry>(), allFiles);
        } catch (Throwable ignored) {
        }
        return allFiles;
    }

    public static String normalizeRelativePath(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String[] segments = input.replace('\\', '/').split("/");
        List<String> output = new ArrayList<>();
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (output.isEmpty()) {
                    return null;
                }
                output.remove(output.size() - 1);
                continue;
            }
            output.add(segment);
        }
        if (output.isEmpty()) {
            return null;
        }
        StringBuilder result = new StringBuilder();
        for (String segment : output) {
            if (result.length() > 0) {
                result.append('/');
            }
            result.append(segment);
        }
        return result.toString();
    }

    public static String parentPath(String path) {
        if (path == null) {
            return "";
        }
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash);
    }

    public static String joinPath(String parent, String child) {
        if (parent == null || parent.isEmpty()) {
            return normalizeRelativePath(child);
        }
        return normalizeRelativePath(parent + "/" + child);
    }

    private static void collect(
            ContentResolver resolver,
            Uri treeUri,
            String documentId,
            String parentPath,
            List<DocumentEntry> markdown,
            Map<String, Uri> allFiles) {
        if (documentId == null) {
            return;
        }
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId);
        Cursor cursor = null;
        try {
            cursor = resolver.query(childrenUri, COLUMNS, null, null, null);
            if (cursor == null) {
                return;
            }
            int idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
            int nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
            int mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
            int sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
            int modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);

            while (cursor.moveToNext()) {
                String childId = idIndex >= 0 ? cursor.getString(idIndex) : null;
                String name = nameIndex >= 0 ? cursor.getString(nameIndex) : null;
                String mime = mimeIndex >= 0 ? cursor.getString(mimeIndex) : null;
                long size = sizeIndex >= 0 && !cursor.isNull(sizeIndex) ? cursor.getLong(sizeIndex) : 0L;
                long lastModified = modifiedIndex >= 0 && !cursor.isNull(modifiedIndex) ? cursor.getLong(modifiedIndex) : 0L;
                String path = joinPath(parentPath, name);
                if (path == null || childId == null) {
                    continue;
                }

                boolean isDirectory = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)
                        || "resource/folder".equals(mime)
                        || (mime != null && (mime.endsWith("/directory") || mime.endsWith("/folder")));
                if (isDirectory) {
                    collect(resolver, treeUri, childId, path, markdown, allFiles);
                    continue;
                }

                Uri childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId);
                if (allFiles != null) {
                    allFiles.put(path, childUri);
                }
                if (name != null && (name.toLowerCase(Locale.ROOT).endsWith(".md")
                        || name.toLowerCase(Locale.ROOT).endsWith(".markdown"))) {
                    markdown.add(new DocumentEntry(childUri, path, name, size, lastModified));
                }
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }
}
