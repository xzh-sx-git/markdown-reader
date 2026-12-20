package io.github.xzhsxgit.markdownreader;

import android.net.Uri;

public final class DocumentEntry {
    public final Uri uri;
    public final String path;
    public final String name;
    public final long size;
    public final long lastModified;

    public DocumentEntry(Uri uri, String path, String name, long size, long lastModified) {
        this.uri = uri;
        this.path = path;
        this.name = name;
        this.size = size;
        this.lastModified = lastModified;
    }

    @Override
    public String toString() {
        return name;
    }
}
