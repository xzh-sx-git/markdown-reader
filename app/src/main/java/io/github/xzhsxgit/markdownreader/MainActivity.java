package io.github.xzhsxgit.markdownreader;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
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
    private static final int ROW_GROUP = 0;
    private static final int ROW_DOCUMENT = 1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Uri treeUri;
    private List<DocumentEntry> documents = new ArrayList<>();
    private final List<HomeRow> homeRows = new ArrayList<>();
    private List<DocumentSearchResult> searchResults = new ArrayList<>();
    private ArrayAdapter<HomeRow> adapter;
    private ArrayAdapter<DocumentSearchResult> searchAdapter;
    private SharedPreferences preferences;
    private SharedPreferences readerPreferences;
    private String sortMode = SORT_RECENT;
    private String appliedThemeMode = "system";
    private boolean searchMode;
    private volatile int searchGeneration;
    private volatile boolean loadingDocuments;
    private Handler searchDebounce;
    private Runnable searchRunnable;
    private View continueCard;
    private TextView continueTitle;
    private TextView continueMeta;
    private TextView continuePercent;
    private ProgressBar continueProgress;
    private EditText globalSearchInput;
    private LinearLayout globalSearchBar;
    private TextView documentSectionTitle;
    private TextView documentCountView;
    private TextView searchResultsHint;
    private TextView emptyView;
    private ListView documentList;

    private static final class HomeRow {
        final int type;
        final String groupTitle;
        final int groupCount;
        final DocumentEntry entry;

        private HomeRow(int type, String groupTitle, int groupCount, DocumentEntry entry) {
            this.type = type;
            this.groupTitle = groupTitle;
            this.groupCount = groupCount;
            this.entry = entry;
        }

        static HomeRow group(String title, int count) {
            return new HomeRow(ROW_GROUP, title, count, null);
        }

        static HomeRow document(DocumentEntry entry) {
            return new HomeRow(ROW_DOCUMENT, null, 0, entry);
        }
    }

    @Override
    protected void attachBaseContext(Context newBase) {
        String mode = newBase.getSharedPreferences(READER_PREFS_NAME, MODE_PRIVATE)
                .getString("theme_mode", "system");
        if ("dark".equals(mode) || "light".equals(mode)) {
            Configuration configuration =
                    new Configuration(newBase.getResources().getConfiguration());
            configuration.uiMode =
                    (configuration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                            | ("dark".equals(mode)
                            ? Configuration.UI_MODE_NIGHT_YES
                            : Configuration.UI_MODE_NIGHT_NO);
            super.attachBaseContext(newBase.createConfigurationContext(configuration));
        } else {
            super.attachBaseContext(newBase);
        }
    }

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
        appliedThemeMode = readerPreferences.getString("theme_mode", "system");

        emptyView = findViewById(R.id.empty_view);
        documentList = findViewById(R.id.document_list);
        View chooseButton = findViewById(R.id.choose_folder_button);
        Button sortButton = findViewById(R.id.sort_button);
        View globalSearchButton = findViewById(R.id.global_search_button);
        continueCard = findViewById(R.id.continue_card);
        continueTitle = findViewById(R.id.continue_title);
        continueMeta = findViewById(R.id.continue_meta);
        continuePercent = findViewById(R.id.continue_percent);
        continueProgress = findViewById(R.id.continue_progress);
        globalSearchBar = findViewById(R.id.global_search_bar);
        globalSearchInput = findViewById(R.id.global_search_input);
        documentSectionTitle = findViewById(R.id.document_section_title);
        documentCountView = findViewById(R.id.document_count);
        searchResultsHint = findViewById(R.id.search_results_hint);

        adapter = new ArrayAdapter<HomeRow>(this, R.layout.item_document, homeRows) {
            @Override
            public int getViewTypeCount() {
                return 2;
            }

            @Override
            public int getItemViewType(int position) {
                HomeRow item = getItem(position);
                return item == null ? ROW_DOCUMENT : item.type;
            }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                HomeRow item = getItem(position);
                View row = convertView;
                if (item != null && item.type == ROW_GROUP) {
                    if (row == null || row.findViewById(R.id.document_group_title) == null) {
                        row = LayoutInflater.from(getContext()).inflate(
                                R.layout.item_document_group, parent, false);
                    }
                    TextView groupTitle = row.findViewById(R.id.document_group_title);
                    TextView groupCount = row.findViewById(R.id.document_group_count);
                    groupTitle.setText(item.groupTitle);
                    groupCount.setText(getContext().getString(R.string.document_count, item.groupCount));
                    return row;
                }
                if (row == null || row.findViewById(R.id.document_name) == null) {
                    row = LayoutInflater.from(getContext()).inflate(R.layout.item_document, parent, false);
                }
                TextView name = row.findViewById(R.id.document_name);
                TextView path = row.findViewById(R.id.document_path);
                DocumentEntry document = item == null ? null : item.entry;
                if (document != null) {
                    name.setText(document.name);
                    String parentPath = DocumentScanner.parentPath(document.path);
                    path.setText(parentPath.isEmpty()
                            ? "根目录"
                            : parentPath.replace("/", " / "));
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
        continueCard.setOnClickListener(view -> openLastDocument());
        globalSearchButton.setOnClickListener(view -> toggleGlobalSearch());
        findViewById(R.id.favorite_button).setOnClickListener(view -> showFavoritesDialog());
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
            if (position < 0 || position >= homeRows.size()) {
                return;
            }
            HomeRow row = homeRows.get(position);
            DocumentEntry entry = row == null ? null : row.entry;
            if (row != null && row.type == ROW_DOCUMENT && entry != null && treeUri != null) {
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
        String currentThemeMode = readerPreferences.getString("theme_mode", "system");
        if (!currentThemeMode.equals(appliedThemeMode)) {
            appliedThemeMode = currentThemeMode;
            recreate();
            return;
        }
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
        homeRows.clear();
        adapter.notifyDataSetChanged();
        updateDocumentCount();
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
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.32f);
            window.getAttributes().windowAnimations = R.style.PanelAnimations;
            window.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
    private void showFavoritesDialog() {
        List<FavoriteEntry> favorites = FavoriteStore.load(readerPreferences);
        LinearLayout panel = PanelUi.createSheet(this);
        ImageButton closeButton = PanelUi.addHeader(this, panel, getString(R.string.favorites));

        if (favorites.isEmpty()) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            int verticalPadding = PanelUi.dp(this, 26);
            empty.setPadding(0, verticalPadding, 0, verticalPadding);

            ImageView icon = new ImageView(this);
            icon.setImageResource(R.drawable.ic_star_outline);
            icon.setImageTintList(ColorStateList.valueOf(getColor(R.color.text_tertiary)));
            empty.addView(icon, new LinearLayout.LayoutParams(
                    PanelUi.dp(this, 40), PanelUi.dp(this, 40)));

            TextView emptyTitle = new TextView(this);
            emptyTitle.setText(R.string.favorites_empty);
            emptyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            emptyTitle.setTextColor(getColor(R.color.text_secondary));
            emptyTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams emptyTitleParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            emptyTitleParams.topMargin = PanelUi.dp(this, 12);
            empty.addView(emptyTitle, emptyTitleParams);

            TextView emptyHint = new TextView(this);
            emptyHint.setText(R.string.favorites_empty_hint);
            emptyHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            emptyHint.setTextColor(getColor(R.color.text_tertiary));
            LinearLayout.LayoutParams emptyHintParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            emptyHintParams.topMargin = PanelUi.dp(this, 6);
            empty.addView(emptyHint, emptyHintParams);

            panel.addView(empty, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            AlertDialog dialog = new AlertDialog.Builder(this)
                    .setView(panel)
                    .create();
            closeButton.setOnClickListener(view -> dialog.dismiss());
            showBottomDialog(dialog);
            return;
        }

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setClipToPadding(false);
        list.setPadding(0, PanelUi.dp(this, 4), 0, 0);
        int desiredHeight = Math.min(
                PanelUi.dp(this, 430),
                favorites.size() * PanelUi.dp(this, 68) + PanelUi.dp(this, 4));
        panel.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                desiredHeight));

        final AlertDialog[] dialogRef = new AlertDialog[1];
        final Runnable[] closeOpenSwipe = {null};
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
                ImageView icon = row.findViewById(R.id.favorite_icon);
                TextView name = row.findViewById(R.id.favorite_name);
                TextView subtitle = row.findViewById(R.id.favorite_subtitle);
                Button deleteButton = row.findViewById(R.id.favorite_delete);
                View content = row.findViewById(R.id.favorite_content);
                if (item != null) {
                    String documentLabel = item.documentName != null && !item.documentName.trim().isEmpty()
                            ? item.documentName
                            : item.documentPath;
                    if (documentLabel == null || documentLabel.trim().isEmpty()) {
                        documentLabel = "文档";
                    }
                    if (item.section && item.sectionName != null && !item.sectionName.trim().isEmpty()) {
                        name.setText(item.sectionName);
                        subtitle.setText("章节 · " + documentLabel);
                        icon.setImageResource(R.drawable.ic_bookmark);
                    } else {
                        name.setText(documentLabel);
                        subtitle.setText("文档");
                        icon.setImageResource(R.drawable.ic_file_text);
                    }
                }

                final float[] downX = {0f};
                final float[] downY = {0f};
                final boolean[] dragging = {false};
                int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
                content.setTranslationX(0f);
                final Runnable hideDelete = () -> {
                    deleteButton.setAlpha(0f);
                    deleteButton.setVisibility(View.INVISIBLE);
                };
                hideDelete.run();
                content.setOnClickListener(view -> {
                    if (closeOpenSwipe[0] != null && closeOpenSwipe[0] != hideDelete) {
                        closeOpenSwipe[0].run();
                        closeOpenSwipe[0] = null;
                        return;
                    }
                    if (deleteButton.getVisibility() == View.VISIBLE) {
                        hideDelete.run();
                        closeOpenSwipe[0] = null;
                        return;
                    }
                    AlertDialog dialog = dialogRef[0];
                    if (dialog != null) {
                        dialog.dismiss();
                    }
                    if (item != null) {
                        openFavorite(item);
                    }
                });
                deleteButton.setOnClickListener(view -> {
                    if (item != null) {
                        closeOpenSwipe[0] = null;
                        FavoriteStore.remove(readerPreferences, item);
                        ExternalDocumentCache.pruneAsync(getFilesDir(), readerPreferences, null);
                        favorites.remove(item);
                        notifyDataSetChanged();
                        if (favorites.isEmpty()) {
                            AlertDialog dialog = dialogRef[0];
                            if (dialog != null) {
                                dialog.dismiss();
                            }
                            if (!isFinishing()) {
                                handler.post(MainActivity.this::showFavoritesDialog);
                            }
                        } else {
                            ViewGroup.LayoutParams listParams = list.getLayoutParams();
                            listParams.height = Math.min(
                                    PanelUi.dp(MainActivity.this, 430),
                                    favorites.size() * PanelUi.dp(MainActivity.this, 68)
                                            + PanelUi.dp(MainActivity.this, 4));
                            list.setLayoutParams(listParams);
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
                                && dx < -slop
                                && Math.abs(dx) > Math.abs(dy)) {
                            dragging[0] = true;
                            Runnable previous = closeOpenSwipe[0];
                            if (previous != null) {
                                previous.run();
                            }
                            closeOpenSwipe[0] = hideDelete;
                        }
                        if (dragging[0]) {
                            list.requestDisallowInterceptTouchEvent(true);
                            int width = Math.max(deleteButton.getWidth(), PanelUi.dp(MainActivity.this, 68));
                            float progress = Math.max(0f, Math.min(1f, -dx / width));
                            deleteButton.setVisibility(View.VISIBLE);
                            deleteButton.setAlpha(progress);
                            return true;
                        }
                        return false;
                    }
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        if (dragging[0]) {
                            float progress = deleteButton.getAlpha();
                            boolean open = progress >= 0.35f;
                            deleteButton.setAlpha(open ? 1f : 0f);
                            deleteButton.setVisibility(open ? View.VISIBLE : View.INVISIBLE);
                            list.requestDisallowInterceptTouchEvent(false);
                            dragging[0] = false;
                            if (!open && closeOpenSwipe[0] == hideDelete) {
                                closeOpenSwipe[0] = null;
                            }
                            return true;
                        }
                    }
                    return false;
                });
                return row;
            }
        };
        list.setAdapter(favoriteAdapter);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(panel)
                .create();
        dialogRef[0] = dialog;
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
            continueCard.setVisibility(View.GONE);
            return;
        }
        String label = lastName != null ? lastName : (lastUri != null ? lastUri : lastCachePath);
        if (label == null || label.trim().isEmpty()) {
            label = lastPath;
        }
        if (label == null || label.trim().isEmpty()) {
            label = "文档";
        }
        continueCard.setVisibility(View.VISIBLE);
        continueTitle.setText(label);

        int percent = readerPreferences.getInt("last_progress_percent", 0);
        percent = Math.max(0, Math.min(100, percent));
        continueProgress.setProgress(percent);
        continuePercent.setText(percent > 0
                ? percent + "%"
                : getString(R.string.continue_empty));

        String section = readerPreferences.getString("last_section", "");
        if (section != null && !section.trim().isEmpty() && !"正文".equals(section.trim())) {
            continueMeta.setText(section.trim());
        } else {
            continueMeta.setText(R.string.continue_saved_position);
        }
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
        updateDocumentCount();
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
        rebuildHomeRows();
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

        LinearLayout panel = PanelUi.createSheet(this);
        ImageButton closeButton = PanelUi.addHeader(this, panel, getString(R.string.sort_title));
        final AlertDialog[] dialogRef = new AlertDialog[1];
        for (int index = 0; index < labels.length; index++) {
            final int which = index;
            boolean active = index == selected;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(PanelUi.dp(this, 8), 0, PanelUi.dp(this, 8), 0);
            PanelUi.applySelectableBackground(this, row);

            TextView label = new TextView(this);
            label.setText(labels[index]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            label.setTextColor(getColor(active ? R.color.primary : R.color.text_primary));
            label.setTypeface(Typeface.create(
                    active ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
            row.addView(label, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            ImageView check = new ImageView(this);
            check.setImageResource(R.drawable.ic_check);
            check.setImageTintList(ColorStateList.valueOf(getColor(R.color.primary)));
            check.setVisibility(active ? View.VISIBLE : View.INVISIBLE);
            row.addView(check, new LinearLayout.LayoutParams(
                    PanelUi.dp(this, 20), PanelUi.dp(this, 20)));

            row.setOnClickListener(view -> {
                sortMode = modes[which];
                preferences.edit().putString("list_sort", sortMode).apply();
                sortDocuments();
                AlertDialog dialog = dialogRef[0];
                if (dialog != null) {
                    dialog.dismiss();
                }
            });
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, PanelUi.dp(this, 48));
            if (index == 0) {
                rowParams.topMargin = PanelUi.dp(this, 2);
            }
            panel.addView(row, rowParams);
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(panel)
                .create();
        dialogRef[0] = dialog;
        closeButton.setOnClickListener(view -> dialog.dismiss());
        showBottomDialog(dialog);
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
        if (!searchMode) {
            rebuildHomeRows();
        }
    }

    private void rebuildHomeRows() {
        homeRows.clear();
        int index = 0;
        while (index < documents.size()) {
            String parentPath = DocumentScanner.parentPath(documents.get(index).path);
            int end = index + 1;
            while (end < documents.size()
                    && parentPath.equals(DocumentScanner.parentPath(documents.get(end).path))) {
                end++;
            }
            homeRows.add(HomeRow.group(
                    parentPath.isEmpty() ? "根目录" : parentPath.replace("/", " / "),
                    end - index));
            for (int cursor = index; cursor < end; cursor++) {
                homeRows.add(HomeRow.document(documents.get(cursor)));
            }
            index = end;
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        updateDocumentCount();
    }

    private void updateDocumentCount() {
        if (documentCountView == null) {
            return;
        }
        if (searchMode || loadingDocuments || treeUri == null || documents.isEmpty()) {
            documentCountView.setVisibility(View.GONE);
            return;
        }
        documentCountView.setText(getString(R.string.document_count, documents.size()));
        documentCountView.setVisibility(View.VISIBLE);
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
            setEmptyIcon(R.drawable.ic_empty_documents);
            documentList.setVisibility(View.GONE);
            updateDocumentCount();
            return;
        }
        boolean empty = searchMode ? searchResults.isEmpty() : documents.isEmpty();
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        documentList.setVisibility(empty ? View.GONE : View.VISIBLE);
        if (searchMode && empty) {
            emptyView.setText(R.string.search_no_result);
            setEmptyIcon(R.drawable.ic_search);
        } else if (treeUri != null) {
            emptyView.setText(R.string.empty_markdown_documents);
            setEmptyIcon(R.drawable.ic_empty_documents);
        } else {
            emptyView.setText(R.string.empty_documents);
            setEmptyIcon(R.drawable.ic_empty_documents);
        }
        updateDocumentCount();
    }

    private void setEmptyIcon(int drawableRes) {
        Drawable drawable = getDrawable(drawableRes);
        if (drawable == null) {
            return;
        }
        drawable = drawable.mutate();
        drawable.setTint(getColor(R.color.text_tertiary));
        int size = PanelUi.dp(this, drawableRes == R.drawable.ic_search ? 30 : 40);
        drawable.setBounds(0, 0, size, size);
        emptyView.setCompoundDrawables(null, drawable, null, null);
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
