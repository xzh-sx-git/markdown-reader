package io.github.xzhsxgit.markdownreader;

public final class DocumentSearchResult {
    public final DocumentEntry document;
    public final String excerpt;
    public final int matchCount;

    public DocumentSearchResult(DocumentEntry document, String excerpt, int matchCount) {
        this.document = document;
        this.excerpt = excerpt;
        this.matchCount = matchCount;
    }
}
