package io.github.xzhsxgit.markdownreader;

public final class FavoriteEntry {
    public final boolean section;
    public final String treeUri;
    public final String documentPath;
    public final String documentName;
    public final String documentItemUri;
    public final String externalUri;
    public final String externalFilePath;
    public final long scrollY;
    public final String sectionName;

    public FavoriteEntry(
            boolean section,
            String treeUri,
            String documentPath,
            String documentName,
            String documentItemUri,
            String externalUri,
            String externalFilePath,
            long scrollY,
            String sectionName) {
        this.section = section;
        this.treeUri = treeUri;
        this.documentPath = documentPath;
        this.documentName = documentName;
        this.documentItemUri = documentItemUri;
        this.externalUri = externalUri;
        this.externalFilePath = externalFilePath;
        this.scrollY = scrollY;
        this.sectionName = sectionName;
    }

    public String displayLabel() {
        String base = documentName != null && !documentName.isEmpty() ? documentName : documentPath;
        if (base == null || base.isEmpty()) {
            base = "文档";
        }
        return section && sectionName != null && !sectionName.isEmpty()
                ? base + " · " + sectionName
                : base;
    }
}
