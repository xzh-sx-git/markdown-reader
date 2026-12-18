package com.example.markdownreader;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int REQUEST_PICK_FOLDER = 1001;
    private static final String PREFS_NAME = "markdown_reader";
    private static final String PREF_TREE_URI = "tree_uri";
    private static final String READER_PREFS_NAME = "reader_state";

    private static final String SORT_RECENT = "recent";
    private static final String SORT_NAME = "name";
    private static final String SORT_MODIFIED = "modified";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Uri treeUri;
    private List<DocumentEntry> documents = new ArrayList<>();
    private List<DocumentSearchResult> searchResults = new ArrayList<>();
    private ArrayAdapter<DocumentEntry> adapter;
    private ArrayAdapter<DocumentSearchResult> searchAdapter;
    private SharedPreferences preferences;
    private SharedPreferences readerPreferences;
    private String sortMode = SORT_RECENT;
    private boolean searchMode;
    private volatile int searchGeneration;
    private volatile boolean loadingDocuments;
    private Handler searchDebounce;
    private Runnable searchRunnable;
    private Button continueButton;
    private EditText globalSearchInput;
    private LinearLayout globalSearchBar;
    private TextView documentSectionTitle;
    private TextView searchResultsHint;
    private TextView emptyView;
    private ListView documentList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyThemePreference();
        if (handleViewIntent()) {
            return;
        }
        setContentView(R.layout.activity_main);
        SystemBarInsets.apply(findViewById(android.R.id.content));

        preferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        readerPreferences = getSharedPreferences(READER_PREFS_NAME, MODE_PRIVATE);
        sortMode = preferences.getString("list_sort", SORT_RECENT);

        emptyView = findViewById(R.id.empty_view);
        documentList = findViewById(R.id.document_list);
        Button chooseButton = findViewById(R.id.choose_folder_button);
        Button sortButton = findViewById(R.id.sort_button);
        Button globalSearchButton = findViewById(R.id.global_search_button);
        continueButton = findViewById(R.id.continue_button);
        globalSearchBar = findViewById(R.id.global_search_bar);
        globalSearchInput = findViewById(R.id.global_search_input);
        documentSectionTitle = findViewById(R.id.document_section_title);
        searchResultsHint = findViewById(R.id.search_results_hint);

        adapter = new ArrayAdapter<DocumentEntry>(this, R.layout.item_document, documents) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = convertView;
                if (row == null) {
                    row = LayoutInflater.from(getContext()).inflate(R.layout.item_document, parent, false);
                }
                DocumentEntry item = getItem(position);
                TextView name = row.findViewById(R.id.document_name);
                if (item != null) {
                    name.setText(item.path);
                }
                return row;
            }
        };

        searchAdapter = new ArrayAdapter<DocumentSearchResult>(this, R.layout.item_search_result, searchResults) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = convertView;
                if (row == null) {
                    row = LayoutInflater.from(getContext()).inflate(R.layout.item_search_result, parent, false);
                }
                DocumentSearchResult item = getItem(position);
                if (item != null) {
                    TextView name = row.findViewById(R.id.search_document_name);
                    TextView excerpt = row.findViewById(R.id.search_excerpt);
                    TextView count = row.findViewById(R.id.search_match_count);
                    name.setText(item.document.path);
                    excerpt.setText(item.excerpt);
                    count.setText("匹配 " + item.matchCount + " 处");
                }
                return row;
            }
        };
        documentList.setAdapter(adapter);

        chooseButton.setOnClickListener(view -> pickFolder());
        sortButton.setOnClickListener(view -> showSortDialog());
        continueButton.setOnClickListener(view -> openLastDocument());
        globalSearchButton.setOnClickListener(view -> toggleGlobalSearch());
        findViewById(R.id.favorite_button).setOnClickListener(view -> showFavoritesDialog());
        findViewById(R.id.global_search_submit).setOnClickListener(view -> performGlobalSearch());
        findViewById(R.id.global_search_clear).setOnClickListener(view -> clearGlobalSearch());
        searchDebounce = new Handler(Looper.getMainLooper());
        searchRunnable = this::performGlobalSearch;
        globalSearchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence text, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable text) {
                searchDebounce.removeCallbacks(searchRunnable);
                if (text.toString().trim().isEmpty()) {
                    clearGlobalSearch();
                    globalSearchBar.setVisibility(View.VISIBLE);
                    globalSearchInput.requestFocus();
                } else {
                    searchDebounce.postDelayed(searchRunnable, 300);
                }
            }
        });
        globalSearchInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                performGlobalSearch();
                return true;
            }
            return false;
        });

        documentList.setOnItemClickListener((parent, view, position, id) -> {
            if (searchMode) {
                DocumentSearchResult result = searchResults.get(position);
                if (result != null && treeUri != null) {
                    openDocument(
                            treeUri.toString(),
                            result.document.path,
                            result.document.name,
                            globalSearchInput.getText().toString().trim(),
                            result.document.uri.toString());
                }
                return;
            }
            DocumentEntry entry = documents.get(position);
            if (entry != null && treeUri != null) {
                openDocument(treeUri.toString(), entry.path, entry.name, null, entry.uri.toString());
            }
        });

        String savedUri = preferences.getString(PREF_TREE_URI, null);
        if (savedUri != null) {
            treeUri = Uri.parse(savedUri);
            loadDocuments();
        }

        updateContinueButton();
        updateEmptyState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        ExternalDocumentCache.pruneAsync(getFilesDir(), readerPreferences, null);
        updateContinueButton();
        if (!searchMode) {
            if (treeUri != null && documents.isEmpty()) {
                loadDocuments();
            } else {
                sortDocuments();
            }
        }
    }

    private void applyThemePreference() {
        String mode = getSharedPreferences(READER_PREFS_NAME, MODE_PRIVATE)
                .getString("theme_mode", "system");
        if ("light".equals(mode)) {
            setTheme(R.style.Theme_MarkdownReader_Light);
        } else if ("dark".equals(mode)) {
            setTheme(R.style.Theme_MarkdownReader_Dark);
        }
    }
    private Uri extractViewUri(Intent intent) {
        Uri uri = intent.getData();
        if (uri != null) {
            return uri;
        }
        if (intent.getClipData() != null && intent.getClipData().getItemCount() > 0) {
            Uri clipUri = intent.getClipData().getItemAt(0).getUri();
            if (clipUri != null) {
                return clipUri;
            }
        }
        Object extra = intent.getExtras() == null ? null : intent.getExtras().get(Intent.EXTRA_STREAM);
        if (extra instanceof Uri) {
            return (Uri) extra;
        }
        if (extra instanceof java.util.ArrayList) {
            java.util.ArrayList<?> values = (java.util.ArrayList<?>) extra;
            if (!values.isEmpty() && values.get(0) instanceof Uri) {
                return (Uri) values.get(0);
            }
        }
        return null;
    }

    private boolean handleViewIntent() {
        Intent intent = getIntent();
        if (!Intent.ACTION_VIEW.equals(intent.getAction())) {
            return false;
        }
        Uri documentUri = extractViewUri(intent);
        if (documentUri == null) {
            return false;
        }
        try {
            getContentResolver().takePersistableUriPermission(
                    documentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {
            // Some file managers grant only temporary access.
        }
        String name = queryDisplayName(documentUri);
        Intent readerIntent = new Intent(this, ReaderActivity.class);
        readerIntent.setData(documentUri);
        readerIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        readerIntent.putExtra(ReaderActivity.EXTRA_DOCUMENT_URI, documentUri.toString());
        readerIntent.putExtra(ReaderActivity.EXTRA_REFRESH_EXTERNAL_CACHE, true);
        readerIntent.putExtra(ReaderActivity.EXTRA_DOCUMENT_NAME, name);
        startActivity(readerIntent);
        finish();
        return true;
    }

    private String queryDisplayName(Uri uri) {
        String name = uri.getLastPathSegment();
        try (android.database.Cursor cursor = getContentResolver().query(
                uri,
                new String[]{android.provider.OpenableColumns.DISPLAY_NAME},
                null,
                null,
                null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String displayName = cursor.getString(index);
                    if (displayName != null && !displayName.isEmpty()) {
                        name = displayName;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return name != null ? name : "文档";
    }

    private void pickFolder() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(intent, REQUEST_PICK_FOLDER);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_PICK_FOLDER || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }

        Uri selected = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(
                    selected,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception exception) {
            Toast.makeText(this, "无法保存文件夹访问权限", Toast.LENGTH_LONG).show();
            return;
        }

        treeUri = selected;
        documents.clear();
        adapter.notifyDataSetChanged();
        preferences.edit()
                .putString(PREF_TREE_URI, selected.toString())
                .apply();
        clearGlobalSearch();
        loadDocuments();
        updateContinueButton();
    }

    private void openDocument(String treeUriValue, String documentPath, String documentName, String searchQuery) {
        openDocument(treeUriValue, documentPath, documentName, searchQuery, null);
    }

    private void openDocument(String treeUriValue, String documentPath, String documentName, String searchQuery, String itemUri) {
        Intent intent = new Intent(this, ReaderActivity.class);
        intent.putExtra(ReaderActivity.EXTRA_TREE_URI, treeUriValue);
        intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_PATH, documentPath);
        intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_NAME, documentName);
        if (searchQuery != null && !searchQuery.trim().isEmpty()) {
            intent.putExtra(ReaderActivity.EXTRA_SEARCH_QUERY, searchQuery.trim());
        }
        if (itemUri != null) {
            intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_ITEM_URI, itemUri);
        }
        startActivity(intent);
    }
    private void showBottomDialog(AlertDialog dialog) {
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.getAttributes().windowAnimations = R.style.PanelAnimations;
            window.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
    private void showFavoritesDialog() {
        List<FavoriteEntry> favorites = FavoriteStore.load(readerPreferences);
        if (favorites.isEmpty()) {
            Toast.makeText(this, "暂无收藏", Toast.LENGTH_SHORT).show();
            return;
        }

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundResource(R.drawable.panel_background);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        panel.setPadding(padding, padding, padding, padding);

        TextView title = new TextView(this);
        title.setText(R.string.favorites);
        title.setTextSize(20);
        title.setTextColor(getResources().getColor(R.color.text_primary));
        title.setPadding(0, 0, 0, padding / 2);
        panel.addView(title);

        ListView list = new ListView(this);
        int desiredHeight = Math.min(
                Math.round(420 * getResources().getDisplayMetrics().density),
                Math.max(
                        Math.round(140 * getResources().getDisplayMetrics().density),
                        favorites.size() * Math.round(68 * getResources().getDisplayMetrics().density)));
        panel.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                desiredHeight));

        Button closeButton = new Button(this);
        closeButton.setText(R.string.close);
        panel.addView(closeButton);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(panel)
                .create();

        ArrayAdapter<FavoriteEntry> favoriteAdapter = new ArrayAdapter<FavoriteEntry>(
                this,
                R.layout.item_favorite,
                favorites) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = convertView;
                if (row == null) {
                    row = LayoutInflater.from(getContext()).inflate(R.layout.item_favorite, parent, false);
                }
                FavoriteEntry item = getItem(position);
                TextView name = row.findViewById(R.id.favorite_name);
                TextView subtitle = row.findViewById(R.id.favorite_subtitle);
                Button deleteButton = row.findViewById(R.id.favorite_delete);
                View content = row.findViewById(R.id.favorite_content);
                if (item != null) {
                    name.setText(item.displayLabel());
                    subtitle.setText(item.section && item.sectionName != null
                            ? "章节 · " + item.sectionName
                            : "文档");
                }

                final float[] downX = {0f};
                final float[] downY = {0f};
                final boolean[] dragging = {false};
                int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
                content.setTranslationX(0f);
                deleteButton.setVisibility(View.INVISIBLE);
                content.setOnClickListener(view -> {
                    if (deleteButton.getVisibility() == View.VISIBLE) {
                        deleteButton.setVisibility(View.INVISIBLE);
                        deleteButton.setAlpha(0f);
                        return;
                    }
                    dialog.dismiss();
                    if (item != null) {
                        openFavorite(item);
                    }
                });
                deleteButton.setOnClickListener(view -> {
                    if (item != null) {
                        FavoriteStore.remove(readerPreferences, item);
                        ExternalDocumentCache.pruneAsync(getFilesDir(), readerPreferences, null);
                        favorites.remove(item);
                        notifyDataSetChanged();
                        if (favorites.isEmpty()) {
                            dialog.dismiss();
                        }
                    }
                });
                content.setOnTouchListener((view, event) -> {
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        downX[0] = event.getX();
                        downY[0] = event.getY();
                        dragging[0] = false;
                        return false;
                    }
                    if (action == MotionEvent.ACTION_MOVE) {
                        float dx = event.getX() - downX[0];
                        float dy = event.getY() - downY[0];
                        if (!dragging[0]
                                && Math.abs(dx) > slop
                                && Math.abs(dx) > Math.abs(dy)) {
                            dragging[0] = true;
                        }
                        if (dragging[0]) {
                            list.requestDisallowInterceptTouchEvent(true);
                            int width = Math.max(deleteButton.getWidth(), Math.round(72 * getResources().getDisplayMetrics().density));
                            float progress = Math.max(0f, Math.min(1f, -dx / width));
                            deleteButton.setVisibility(View.VISIBLE);
                            deleteButton.setAlpha(progress);
                            return true;
                        }
                        return false;
                    }
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        if (dragging[0]) {
                            int width = Math.max(deleteButton.getWidth(), Math.round(72 * getResources().getDisplayMetrics().density));
                            float progress = deleteButton.getAlpha();
                            boolean open = progress >= 0.35f;
                            deleteButton.setAlpha(open ? 1f : 0f);
                            deleteButton.setVisibility(open ? View.VISIBLE : View.INVISIBLE);
                            list.requestDisallowInterceptTouchEvent(false);
                            dragging[0] = false;
                            return true;
                        }
                    }
                    return false;
                });                return row;
            }
        };
        list.setAdapter(favoriteAdapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            openFavorite(favorites.get(position));
        });
        closeButton.setOnClickListener(view -> dialog.dismiss());
        showBottomDialog(dialog);
    }
    private void openFavorite(FavoriteEntry favorite) {
        Intent intent = new Intent(this, ReaderActivity.class);
        File cachedFile = favorite.externalFilePath == null
                ? null
                : new File(favorite.externalFilePath);
        if (cachedFile != null && cachedFile.isFile()) {
            intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_FILE_PATH, favorite.externalFilePath);
            if (favorite.externalUri != null) {
                intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_URI, favorite.externalUri);
            }
        } else if (favorite.externalUri != null) {
            Uri uri = Uri.parse(favorite.externalUri);
            intent.setData(uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_URI, favorite.externalUri);
        } else {
            intent.putExtra(ReaderActivity.EXTRA_TREE_URI, favorite.treeUri);
            intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_PATH, favorite.documentPath);
            String itemUri = favorite.documentItemUri;
            if (itemUri == null) {
                itemUri = findDocumentItemUri(favorite.treeUri, favorite.documentPath);
            }
            if (itemUri != null) {
                intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_ITEM_URI, itemUri);
            }
        }
        intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_NAME, favorite.documentName);
        if (favorite.section) {
            intent.putExtra(ReaderActivity.EXTRA_START_SCROLL_Y, favorite.scrollY);
        }
        startReaderActivity(intent);
    }
    private void openLastDocument() {
        String lastItemUri = readerPreferences.getString("last_document_item_uri", null);
        String lastTree = readerPreferences.getString("last_tree_uri", null);
        String lastPath = readerPreferences.getString("last_document_path", null);
        String lastName = readerPreferences.getString("last_document_name", null);
        if (lastTree != null
                && lastPath != null
                && hasPersistedReadPermission(Uri.parse(lastTree))) {
            String itemUri = lastItemUri;
            if (itemUri == null) {
                itemUri = findDocumentItemUri(lastTree, lastPath);
            }
            openDocument(lastTree, lastPath, lastName, null, itemUri);
            return;
        }

        String lastCachePath = readerPreferences.getString("last_document_cache_path", null);
        String lastUri = readerPreferences.getString("last_document_uri", null);
        if (lastCachePath != null && new File(lastCachePath).isFile()) {
            Intent intent = new Intent(this, ReaderActivity.class);
            intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_FILE_PATH, lastCachePath);
            if (lastUri != null) {
                intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_URI, lastUri);
            }
            intent.putExtra(
                    ReaderActivity.EXTRA_DOCUMENT_NAME,
                    readerPreferences.getString("last_document_name", null));
            startReaderActivity(intent);
            return;
        }

        if (lastUri != null) {
            Uri uri = Uri.parse(lastUri);
            Intent intent = new Intent(this, ReaderActivity.class);
            intent.setData(uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            intent.putExtra(ReaderActivity.EXTRA_DOCUMENT_URI, lastUri);
            intent.putExtra(
                    ReaderActivity.EXTRA_DOCUMENT_NAME,
                    readerPreferences.getString("last_document_name", null));
            if (!startReaderActivity(intent)) {
                readerPreferences.edit()
                        .remove("last_document_uri")
                        .remove("last_document_cache_path")
                        .apply();
                updateContinueButton();
            }
            return;
        }

        if (lastTree == null || lastPath == null || !hasPersistedReadPermission(Uri.parse(lastTree))) {
            updateContinueButton();
            return;
        }
        String itemUri = findDocumentItemUri(lastTree, lastPath);
        openDocument(lastTree, lastPath, lastName, null, itemUri);
    }

    private boolean startReaderActivity(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException exception) {
            Toast.makeText(
                    this,
                    "无法访问该文件，请从原文件重新打开",
                    Toast.LENGTH_LONG).show();
            return false;
        }
    }

    private String findDocumentItemUri(String treeUriValue, String documentPath) {
        if (treeUriValue == null || documentPath == null || treeUri == null
                || !treeUriValue.equals(treeUri.toString())) {
            return null;
        }
        for (DocumentEntry entry : documents) {
            if (documentPath.equals(entry.path)) {
                return entry.uri.toString();
            }
        }
        return null;
    }
    private void updateContinueButton() {
        String lastCachePath = readerPreferences.getString("last_document_cache_path", null);
        String lastUri = readerPreferences.getString("last_document_uri", null);
        String lastTree = readerPreferences.getString("last_tree_uri", null);
        String lastPath = readerPreferences.getString("last_document_path", null);
        String lastName = readerPreferences.getString("last_document_name", null);
        boolean hasCache = lastCachePath != null && new File(lastCachePath).isFile();
        if (!hasCache && lastUri == null && (lastTree == null || lastPath == null || !hasPersistedReadPermission(Uri.parse(lastTree)))) {
            continueButton.setVisibility(View.GONE);
            return;
        }
        continueButton.setVisibility(View.VISIBLE);
        String label = lastName != null ? lastName : (lastUri != null ? lastUri : lastCachePath);
        if (label == null) {
            label = lastPath;
        }
        continueButton.setText("继续阅读：" + label);
    }

    private void toggleGlobalSearch() {
        if (globalSearchBar.getVisibility() == View.VISIBLE) {
            clearGlobalSearch();
            return;
        }
        globalSearchBar.setVisibility(View.VISIBLE);
        globalSearchInput.requestFocus();
        InputMethodManager inputMethodManager =
                (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (inputMethodManager != null) {
            inputMethodManager.showSoftInput(globalSearchInput, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void performGlobalSearch() {
        String query = globalSearchInput.getText().toString().trim();
        if (query.isEmpty()) {
            clearGlobalSearch();
            return;
        }
        if (treeUri == null) {
            Toast.makeText(this, "请先选择文档目录", Toast.LENGTH_SHORT).show();
            return;
        }

        searchMode = true;
        final int generation = ++searchGeneration;
        documentSectionTitle.setText(R.string.search_results);
        searchResultsHint.setVisibility(View.VISIBLE);
        searchResultsHint.setText("正在搜索…");
        emptyView.setVisibility(View.GONE);
        documentList.setAdapter(searchAdapter);
        searchResults.clear();
        searchAdapter.notifyDataSetChanged();

        final Uri searchTreeUri = treeUri;
        final String normalizedQuery = query.toLowerCase(Locale.ROOT);
        new Thread(() -> {
            if (generation != searchGeneration) {
                return;
            }
            List<DocumentEntry> source = DocumentScanner.scanMarkdownDocuments(
                    getContentResolver(), searchTreeUri);
            List<DocumentSearchResult> results = new ArrayList<>();
            for (DocumentEntry entry : source) {
                if (generation != searchGeneration) {
                    return;
                }
                try {
                    String text = readDocumentText(entry);
                    if (generation != searchGeneration) {
                        return;
                    }
                    String lowerText = text.toLowerCase(Locale.ROOT);
                    int count = 0;
                    int index = lowerText.indexOf(normalizedQuery);
                    int firstIndex = index;
                    while (index >= 0) {
                        count++;
                        index = lowerText.indexOf(normalizedQuery, index + normalizedQuery.length());
                    }
                    if (count > 0) {
                        results.add(new DocumentSearchResult(
                                entry,
                                buildExcerpt(text, firstIndex, query.length()),
                                count));
                    }
                } catch (Throwable ignored) {
                }
            }
            if (generation != searchGeneration) {
                return;
            }
            Collections.sort(results, (left, right) -> Integer.compare(right.matchCount, left.matchCount));
            handler.post(() -> {
                if (generation != searchGeneration || !searchMode || isFinishing()) {
                    return;
                }
                searchResults.clear();
                searchResults.addAll(results);
                searchAdapter.notifyDataSetChanged();
                searchResultsHint.setText("找到 " + results.size() + " 个文档");
                updateEmptyState();
            });
        }).start();
    }

    private String readDocumentText(DocumentEntry entry) throws Exception {
        InputStream stream = getContentResolver().openInputStream(entry.uri);
        if (stream == null) {
            throw new IllegalArgumentException("Document not readable");
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            StringBuilder text = new StringBuilder();
            char[] buffer = new char[8192];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                text.append(buffer, 0, count);
            }
            return text.toString();
        }
    }

    private String buildExcerpt(String text, int matchIndex, int queryLength) {
        int start = Math.max(0, matchIndex - 28);
        int end = Math.min(text.length(), matchIndex + queryLength + 42);
        String excerpt = text.substring(start, end)
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replaceAll("\\s+", " ")
                .trim();
        return (start > 0 ? "…" : "") + excerpt + (end < text.length() ? "…" : "");
    }

    private void clearGlobalSearch() {
        searchGeneration++;
        searchMode = false;
        globalSearchBar.setVisibility(View.GONE);
        if (globalSearchInput.getText().length() > 0) {
            globalSearchInput.setText("");
        }
        searchResultsHint.setVisibility(View.GONE);
        documentSectionTitle.setText(R.string.recent_documents);
        documentList.setAdapter(adapter);
        searchResults.clear();
        adapter.notifyDataSetChanged();
        updateEmptyState();
    }

    private void showSortDialog() {
        String[] labels = {
                getString(R.string.sort_recent),
                getString(R.string.sort_name),
                getString(R.string.sort_modified)
        };
        String[] modes = {SORT_RECENT, SORT_NAME, SORT_MODIFIED};
        int selected = 0;
        for (int index = 0; index < modes.length; index++) {
            if (modes[index].equals(sortMode)) {
                selected = index;
                break;
            }
        }

        new AlertDialog.Builder(this)
                .setTitle(R.string.sort_title)
                .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                    sortMode = modes[which];
                    preferences.edit().putString("list_sort", sortMode).apply();
                    sortDocuments();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.close, null)
                .show();
    }

    private void loadDocuments() {
        if (treeUri == null || loadingDocuments) {
            return;
        }
        loadingDocuments = true;
        updateEmptyState();
        final Uri uri = treeUri;
        new Thread(() -> {
            List<DocumentEntry> result;
            try {
                result = DocumentScanner.scanMarkdownDocuments(getContentResolver(), uri);
            } catch (Throwable exception) {
                result = new ArrayList<>();
                handler.post(() -> Toast.makeText(
                        MainActivity.this,
                        "读取文档目录失败：" + exception.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
            final List<DocumentEntry> loaded = result;
            handler.post(() -> {
                loadingDocuments = false;
                if (treeUri == null) {
                    updateEmptyState();
                    return;
                }
                if (!uri.equals(treeUri)) {
                    loadDocuments();
                    return;
                }
                documents.clear();
                documents.addAll(loaded);
                sortDocuments();
                updateEmptyState();
            });
        }).start();
    }

    private void sortDocuments() {
        Comparator<DocumentEntry> secondary;
        if (SORT_NAME.equals(sortMode)) {
            secondary = (left, right) -> left.name.compareToIgnoreCase(right.name);
        } else if (SORT_MODIFIED.equals(sortMode)) {
            secondary = (left, right) -> {
                int modified = Long.compare(right.lastModified, left.lastModified);
                return modified != 0 ? modified : left.name.compareToIgnoreCase(right.name);
            };
        } else {
            secondary = (left, right) -> {
                int recent = Long.compare(lastOpenedTime(right), lastOpenedTime(left));
                return recent != 0 ? recent : left.name.compareToIgnoreCase(right.name);
            };
        }

        Comparator<DocumentEntry> comparator = (left, right) -> {
            int hierarchy = compareHierarchy(left.path, right.path);
            return hierarchy != 0 ? hierarchy : secondary.compare(left, right);
        };
        Collections.sort(documents, comparator);
        if (adapter != null && !searchMode) {
            adapter.notifyDataSetChanged();
        }
    }

    private int compareHierarchy(String leftPath, String rightPath) {
        String[] left = DocumentScanner.parentPath(leftPath).split("/");
        String[] right = DocumentScanner.parentPath(rightPath).split("/");
        int count = Math.min(left.length, right.length);
        for (int index = 0; index < count; index++) {
            int result = left[index].compareToIgnoreCase(right[index]);
            if (result != 0) {
                return result;
            }
        }
        return Integer.compare(left.length, right.length);
    }
    private long lastOpenedTime(DocumentEntry entry) {
        if (treeUri == null) {
            return 0L;
        }
        return readerPreferences.getLong(
                "last_opened:" + treeUri + ":" + entry.path,
                0L);
    }

    private void updateEmptyState() {
        if (!searchMode && loadingDocuments) {
            emptyView.setVisibility(View.VISIBLE);
            emptyView.setText(R.string.scanning_documents);
            documentList.setVisibility(View.GONE);
            return;
        }
        boolean empty = searchMode ? searchResults.isEmpty() : documents.isEmpty();
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        documentList.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (searchMode && empty) {
            emptyView.setText(R.string.search_no_result);
        } else if (treeUri != null) {
            emptyView.setText(R.string.empty_markdown_documents);
        } else {
            emptyView.setText(R.string.empty_documents);
        }
    }

    private boolean hasPersistedReadPermission(Uri uri) {
        for (android.content.UriPermission permission : getContentResolver().getPersistedUriPermissions()) {
            if (uri.equals(permission.getUri()) && permission.isReadPermission()) {
                return true;
            }
        }
        return false;
    }
}
