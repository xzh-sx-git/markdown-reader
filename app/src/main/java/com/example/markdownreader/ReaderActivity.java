package com.example.markdownreader;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.util.List;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public final class ReaderActivity extends Activity {
    public static final String EXTRA_TREE_URI = "tree_uri";
    public static final String EXTRA_DOCUMENT_PATH = "document_path";
    public static final String EXTRA_DOCUMENT_NAME = "document_name";
    public static final String EXTRA_DOCUMENT_URI = "document_uri";
    public static final String EXTRA_DOCUMENT_FILE_PATH = "document_file_path";
    public static final String EXTRA_SEARCH_QUERY = "search_query";
    public static final String EXTRA_START_SCROLL_Y = "start_scroll_y";
    public static final String EXTRA_DOCUMENT_ITEM_URI = "document_item_uri";
    public static final String EXTRA_REFRESH_EXTERNAL_CACHE = "refresh_external_cache";

    private static final String PREFS_NAME = "reader_state";
    private static final String STATE_LANDSCAPE_READING = "landscape_reading";

    private WebView webView;
    private LinearLayout searchBar;
    private EditText searchInput;
    private TextView searchStatus;
    private SharedPreferences preferences;
    private String positionKey;
    private Uri externalDocumentUri;
    private Uri documentItemUri;
    private File externalDocumentFile;
    private boolean refreshExternalCache;
    private Handler searchDebounce;
    private Runnable searchRunnable;
    private TextView progressView;
    private TextView loadingView;
    private View loadingContainer;
    private TextView sectionView;
    private Button favoriteStarButton;
    private float fontScale = 1.0f;
    private float lineHeight = 1.75f;
    private int lastScrollY;
    private boolean readerReady;
    private boolean initialPositionRestored;
    private String initialSearchQuery;
    private long startScrollY = -1L;
    private String themeMode = "system";
    private GestureDetector progressGestureDetector;
    private boolean landscapeReadingMode;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        landscapeReadingMode = savedInstanceState != null
                ? savedInstanceState.getBoolean(STATE_LANDSCAPE_READING, false)
                : preferences.getBoolean(STATE_LANDSCAPE_READING, false);
        applyReaderOrientation();
        setContentView(R.layout.activity_reader);
        SystemBarInsets.apply(findViewById(android.R.id.content));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        Button backButton = findViewById(R.id.back_button);
        Button tocButton = findViewById(R.id.toc_button);
        Button searchButton = findViewById(R.id.search_button);
        TextView titleView = findViewById(R.id.document_title);
        loadingView = findViewById(R.id.loading_view);
        webView = findViewById(R.id.web_view);
        searchBar = findViewById(R.id.search_bar);
        searchInput = findViewById(R.id.search_input);
        searchStatus = findViewById(R.id.search_status);
        progressView = findViewById(R.id.reading_progress);
        loadingContainer = findViewById(R.id.loading_container);
        sectionView = findViewById(R.id.current_section);
        progressGestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent event) {
                jumpToTop();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent event) {
                jumpToBottom();
                return true;
            }
        });
        progressView.setOnTouchListener((view, event) -> {
            progressGestureDetector.onTouchEvent(event);
            return true;
        });
        Button settingsButton = findViewById(R.id.settings_button);
        favoriteStarButton = findViewById(R.id.favorite_star_button);
        favoriteStarButton.setEnabled(false);
        favoriteStarButton.setOnClickListener(view -> toggleDocumentFavorite());

        String treeUriValue = getIntent().getStringExtra(EXTRA_TREE_URI);
        String documentPath = getIntent().getStringExtra(EXTRA_DOCUMENT_PATH);
        String documentName = getIntent().getStringExtra(EXTRA_DOCUMENT_NAME);
        String documentItemUriValue = getIntent().getStringExtra(EXTRA_DOCUMENT_ITEM_URI);
        if (documentItemUriValue != null) {
            documentItemUri = Uri.parse(documentItemUriValue);
        }
        String externalFilePath = getIntent().getStringExtra(EXTRA_DOCUMENT_FILE_PATH);
        refreshExternalCache = getIntent().getBooleanExtra(EXTRA_REFRESH_EXTERNAL_CACHE, false);
        if (externalFilePath != null) {
            externalDocumentFile = new File(externalFilePath);
            if (!externalDocumentFile.isFile()) {
                externalDocumentFile = null;
            }
            String externalUriValue = getIntent().getStringExtra(EXTRA_DOCUMENT_URI);
            externalDocumentUri = externalUriValue == null
                    ? (externalDocumentFile == null ? null : Uri.fromFile(externalDocumentFile))
                    : Uri.parse(externalUriValue);
        } else {
            String externalUriValue = getIntent().getStringExtra(EXTRA_DOCUMENT_URI);
            if (externalUriValue == null && getIntent().getData() != null) {
                externalUriValue = getIntent().getData().toString();
            }
            if (externalUriValue != null) {
                externalDocumentUri = Uri.parse(externalUriValue);
            }
        }
        if (externalDocumentUri != null && externalDocumentFile == null && !refreshExternalCache) {
            externalDocumentFile = ExternalDocumentCache.find(getFilesDir(), externalDocumentUri);
        }
        if (externalDocumentUri == null && (treeUriValue == null || documentPath == null)) {
            Toast.makeText(this, R.string.document_error, Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        Uri treeUri = treeUriValue == null ? null : Uri.parse(treeUriValue);
        positionKey = externalDocumentUri != null
                ? "position:content:" + externalDocumentUri
                : "position:" + treeUriValue + ":" + documentPath;
        themeMode = preferences.getString("theme_mode", "system");
        favoriteStarButton.setEnabled(externalDocumentUri == null || externalDocumentFile != null);
        updateFavoriteButton();
        startScrollY = getIntent().getLongExtra(EXTRA_START_SCROLL_Y, -1L);
        lastScrollY = preferences.getInt(positionKey, 0);
        markLastDocumentOpened();
        fontScale = preferences.getFloat("font_scale", 1.0f);
        lineHeight = preferences.getFloat("line_height", 1.75f);

        titleView.setText(documentName != null ? documentName : (documentPath != null ? documentPath : "文档"));
        backButton.setOnClickListener(view -> finish());
        tocButton.setOnClickListener(view -> showTableOfContents());
        searchButton.setOnClickListener(view -> toggleSearch());
        settingsButton.setOnClickListener(view -> showReadingSettings());

        webView.addJavascriptInterface(this, "AndroidReader");
        configureWebView();

        if (externalDocumentUri != null || (documentItemUri != null && treeUri == null)) {
            webView.setWebViewClient(new ResourceWebViewClient(
                    getContentResolver(),
                    getAssets(),
                    () -> {
                        loadingContainer.setVisibility(View.GONE);
                        applyReadingStyle();
                    }));
        } else {
            webView.setWebViewClient(new ResourceWebViewClient(
                    getContentResolver(),
                    getAssets(),
                    treeUri,
                    documentPath,
                    () -> {
                        loadingContainer.setVisibility(View.GONE);
                        applyReadingStyle();
                    }));
        }

        initialSearchQuery = getIntent().getStringExtra(EXTRA_SEARCH_QUERY);
        if (initialSearchQuery != null && !initialSearchQuery.trim().isEmpty()) {
            searchBar.setVisibility(View.VISIBLE);
            searchInput.setText(initialSearchQuery.trim());
        }
        searchDebounce = new Handler(Looper.getMainLooper());
        searchRunnable = this::performSearch;
        setupSearch();

        loadDocumentAsync(treeUri, documentPath);
    }

    private void loadDocumentAsync(final Uri treeUri, final String documentPath) {
        Thread loader = new Thread(() -> {
            try {
                String markdown = readDocument(treeUri, documentPath);
                cacheExternalDocument(markdown);
                String template = readAsset("reader.html");
                final String html = template
                        .replace("{{MARKDOWN_JSON}}", JSONObject.quote(markdown))
                        .replace("{{THEME_MODE}}", JSONObject.quote(themeMode));
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    webView.loadDataWithBaseURL(
                            "https://appassets.local/reader/",
                            html,
                            "text/html",
                            StandardCharsets.UTF_8.name(),
                            null);
                });
            } catch (Exception exception) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    loadingContainer.setVisibility(View.VISIBLE);
                    loadingView.setText(R.string.document_error);
                    Toast.makeText(this, R.string.document_error, Toast.LENGTH_LONG).show();
                });
            }
        }, "markdown-document-loader");
        loader.start();
    }
    private void applyThemePreference() {
        String mode = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getString("theme_mode", "system");
        if ("light".equals(mode)) {
            setTheme(R.style.Theme_MarkdownReader_Light);
        } else if ("dark".equals(mode)) {
            setTheme(R.style.Theme_MarkdownReader_Dark);
        }
    }
    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
    }

    private void jumpToTop() {
        if (webView != null) {
            webView.evaluateJavascript("window.scrollTo(0, 0);", null);
        }
    }

    private void jumpToBottom() {
        if (webView != null) {
            webView.evaluateJavascript(
                    "window.scrollTo(0, document.documentElement.scrollHeight);",
                    null);
        }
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
    private void showReadingSettings() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundResource(R.drawable.panel_background);
        int padding = Math.round(24 * getResources().getDisplayMetrics().density);
        content.setPadding(padding, padding, padding, padding);

        TextView fontLabel = new TextView(this);
        fontLabel.setText("字号");
        fontLabel.setTextSize(16);
        content.addView(fontLabel);

        RadioGroup fontGroup = new RadioGroup(this);
        fontGroup.setOrientation(RadioGroup.HORIZONTAL);
        addRadioOption(fontGroup, "小", 0.90f, fontScale);
        addRadioOption(fontGroup, "标准", 1.00f, fontScale);
        addRadioOption(fontGroup, "大", 1.15f, fontScale);
        content.addView(fontGroup);

        TextView lineLabel = new TextView(this);
        lineLabel.setText("行距");
        lineLabel.setTextSize(16);
        LinearLayout.LayoutParams lineLabelParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        lineLabelParams.topMargin = padding / 2;
        lineLabel.setLayoutParams(lineLabelParams);
        content.addView(lineLabel);

        RadioGroup lineGroup = new RadioGroup(this);
        lineGroup.setOrientation(RadioGroup.HORIZONTAL);
        addRadioOption(lineGroup, "紧凑", 1.55f, lineHeight);
        addRadioOption(lineGroup, "标准", 1.75f, lineHeight);
        addRadioOption(lineGroup, "宽松", 1.95f, lineHeight);
        content.addView(lineGroup);

        TextView themeLabel = new TextView(this);
        themeLabel.setText("主题");
        themeLabel.setTextSize(16);
        LinearLayout.LayoutParams themeLabelParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        themeLabelParams.topMargin = padding / 2;
        themeLabel.setLayoutParams(themeLabelParams);
        content.addView(themeLabel);

        RadioGroup themeGroup = new RadioGroup(this);
        themeGroup.setOrientation(RadioGroup.HORIZONTAL);
        addStringRadioOption(themeGroup, "跟随系统", "system", themeMode);
        addStringRadioOption(themeGroup, "浅色", "light", themeMode);
        addStringRadioOption(themeGroup, "深色", "dark", themeMode);
        content.addView(themeGroup);

        TextView orientationLabel = new TextView(this);
        orientationLabel.setText("屏幕方向");
        orientationLabel.setTextSize(16);
        LinearLayout.LayoutParams orientationLabelParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        orientationLabelParams.topMargin = padding / 2;
        orientationLabel.setLayoutParams(orientationLabelParams);
        content.addView(orientationLabel);

        Switch landscapeSwitch = new Switch(this);
        landscapeSwitch.setText("横屏阅读");
        landscapeSwitch.setTextSize(15);
        landscapeSwitch.setChecked(landscapeReadingMode);
        content.addView(landscapeSwitch);
        boolean[] selectedLandscapeReading = {landscapeReadingMode};
        landscapeSwitch.setOnCheckedChangeListener((button, checked) ->
                selectedLandscapeReading[0] = checked);

        Button resetZoomButton = new Button(this);
        resetZoomButton.setText("恢复默认缩放");
        LinearLayout.LayoutParams resetZoomParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        resetZoomParams.topMargin = padding / 3;
        resetZoomButton.setLayoutParams(resetZoomParams);
        content.addView(resetZoomButton);
        resetZoomButton.setOnClickListener(view -> resetWebViewZoom());

        Button doneButton = new Button(this);
        doneButton.setText("完成");
        LinearLayout.LayoutParams doneParams =
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT);
        doneParams.topMargin = padding / 2;
        doneButton.setLayoutParams(doneParams);
        content.addView(doneButton);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.addView(content);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(scrollView)
                .create();
        doneButton.setOnClickListener(view -> {
            fontScale = selectedRadioValue(fontGroup, fontScale);
            lineHeight = selectedRadioValue(lineGroup, lineHeight);
            String newThemeMode = selectedRadioString(themeGroup, themeMode);
            boolean themeChanged = !newThemeMode.equals(themeMode);
            boolean newLandscapeReadingMode = selectedLandscapeReading[0];
            boolean landscapeChanged = newLandscapeReadingMode != landscapeReadingMode;
            themeMode = newThemeMode;
            preferences.edit()
                    .putFloat("font_scale", fontScale)
                    .putFloat("line_height", lineHeight)
                    .putString("theme_mode", themeMode)
                    .apply();
            dialog.dismiss();
            if (themeChanged) {
                if (landscapeChanged) {
                    landscapeReadingMode = newLandscapeReadingMode;
                    preferences.edit()
                            .putBoolean(STATE_LANDSCAPE_READING, landscapeReadingMode)
                            .apply();
                }
                recreate();
            } else if (landscapeChanged) {
                setLandscapeReadingMode(newLandscapeReadingMode);
            } else {
                applyReadingStyle();
            }
        });
        showBottomDialog(dialog);
    }

    private void setLandscapeReadingMode(boolean landscape) {
        if (landscapeReadingMode == landscape) {
            return;
        }
        landscapeReadingMode = landscape;
        preferences.edit()
                .putBoolean(STATE_LANDSCAPE_READING, landscapeReadingMode)
                .apply();
        if (webView == null) {
            applyReaderOrientation();
            return;
        }
        webView.evaluateJavascript(
                "window.__readerCaptureLayoutAnchor && window.__readerCaptureLayoutAnchor()",
                value -> {
                    if (!isFinishing() && !isDestroyed()) {
                        applyReaderOrientation();
                    }
                });
    }

    private void applyReaderOrientation() {
        setRequestedOrientation(landscapeReadingMode
                ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }

    private void resetWebViewZoom() {
        if (webView == null || webView.getScale() <= 0f) {
            return;
        }
        float resetFactor = 1f / webView.getScale();
        webView.evaluateJavascript(
                "window.__readerCaptureLayoutAnchor && window.__readerCaptureLayoutAnchor()",
                value -> {
                    if (!isFinishing() && !isDestroyed()) {
                        webView.zoomBy(resetFactor);
                        webView.postDelayed(() -> webView.evaluateJavascript(
                                "window.__readerRestoreLayoutAnchor && window.__readerRestoreLayoutAnchor()",
                                null), 180);
                    }
                });
    }

    private void updateFavoriteButton() {
        if (favoriteStarButton == null || preferences == null) {
            return;
        }
        boolean favorite = isCurrentDocumentFavorite();
        favoriteStarButton.setText(favorite ? "★" : "☆");
        favoriteStarButton.setTextColor(getResources().getColor(
                favorite ? R.color.primary : R.color.text_secondary));
    }

    private boolean isCurrentDocumentFavorite() {
        return FavoriteStore.containsDocument(
                preferences,
                getIntent().getStringExtra(EXTRA_TREE_URI),
                getIntent().getStringExtra(EXTRA_DOCUMENT_PATH),
                getIntent().getStringExtra(EXTRA_DOCUMENT_NAME),
                documentItemUri == null ? null : documentItemUri.toString(),
                externalDocumentUri == null ? null : externalDocumentUri.toString(),
                externalDocumentFile == null ? null : externalDocumentFile.getAbsolutePath());
    }

    private void toggleDocumentFavorite() {
        String treeUriValue = getIntent().getStringExtra(EXTRA_TREE_URI);
        String documentPath = getIntent().getStringExtra(EXTRA_DOCUMENT_PATH);
        String documentName = getIntent().getStringExtra(EXTRA_DOCUMENT_NAME);
        String externalUri = externalDocumentUri == null ? null : externalDocumentUri.toString();
        String externalFilePath = externalDocumentFile == null
                ? null
                : externalDocumentFile.getAbsolutePath();
        if (isCurrentDocumentFavorite()) {
            FavoriteStore.removeDocument(
                    preferences,
                    treeUriValue,
                    documentPath,
                    documentName,
                    documentItemUri == null ? null : documentItemUri.toString(),
                    externalUri,
                    externalFilePath);
            Toast.makeText(this, "已取消收藏", Toast.LENGTH_SHORT).show();
        } else {
            FavoriteStore.addDocument(
                    preferences,
                    treeUriValue,
                    documentPath,
                    documentName,
                    documentItemUri == null ? null : documentItemUri.toString(),
                    externalUri,
                    externalFilePath);
            Toast.makeText(this, R.string.favorite_added, Toast.LENGTH_SHORT).show();
        }
        ExternalDocumentCache.pruneAsync(getFilesDir(), preferences, externalDocumentFile);
        updateFavoriteButton();
    }
    private void addFavorite(boolean section) {
        String treeUriValue = getIntent().getStringExtra(EXTRA_TREE_URI);
        String documentPath = getIntent().getStringExtra(EXTRA_DOCUMENT_PATH);
        String documentName = getIntent().getStringExtra(EXTRA_DOCUMENT_NAME);
        String externalUri = externalDocumentUri == null ? null : externalDocumentUri.toString();
        String externalFilePath = externalDocumentFile == null
                ? null
                : externalDocumentFile.getAbsolutePath();
        if (section) {
            FavoriteStore.addSection(
                    preferences,
                    treeUriValue,
                    documentPath,
                    documentName,
                    documentItemUri == null ? null : documentItemUri.toString(),
                    externalUri,
                    externalFilePath,
                    lastScrollY,
                    String.valueOf(sectionView.getText()));
        } else {
            FavoriteStore.addDocument(
                    preferences,
                    treeUriValue,
                    documentPath,
                    documentName,
                    documentItemUri == null ? null : documentItemUri.toString(),
                    externalUri,
                    externalFilePath);
        }
        Toast.makeText(this, R.string.favorite_added, Toast.LENGTH_SHORT).show();
    }

    private void addStringRadioOption(RadioGroup group, String label, String value, String selected) {
        RadioButton button = new RadioButton(this);
        button.setId(View.generateViewId());
        button.setText(label);
        button.setTag(value);
        group.addView(button);
        button.setChecked(value.equals(selected));
    }
    private String selectedRadioString(RadioGroup group, String fallback) {
        int checkedId = group.getCheckedRadioButtonId();
        if (checkedId == View.NO_ID) {
            return fallback;
        }
        View checked = group.findViewById(checkedId);
        return checked instanceof RadioButton
                ? String.valueOf(checked.getTag())
                : fallback;
    }
    private void addRadioOption(RadioGroup group, String label, float value, float selected) {
        RadioButton button = new RadioButton(this);
        button.setId(View.generateViewId());
        button.setText(label);
        button.setTag(value);
        group.addView(button);
        button.setChecked(Math.abs(selected - value) < 0.01f);
    }
    private float selectedRadioValue(RadioGroup group, float fallback) {
        int checkedId = group.getCheckedRadioButtonId();
        if (checkedId == View.NO_ID) {
            return fallback;
        }
        View checked = group.findViewById(checkedId);
        return checked instanceof RadioButton
                ? (Float) checked.getTag()
                : fallback;
    }

    private void applyReadingStyle() {
        float landscapeLineHeight = Math.max(1.55f, lineHeight * 0.93f);
        float landscapeCodeLineHeight = Math.max(1.40f, lineHeight * 0.90f * 0.94f);
        String script = "(function(){"
                + "if(window.__readerCaptureLayoutAnchor){window.__readerCaptureLayoutAnchor();}"
                + "document.documentElement.style.setProperty('--reader-font-scale',"
                + String.format(Locale.US, "%.2f", fontScale)
                + ");"
                + "document.documentElement.style.setProperty('--reader-line-height',"
                + String.format(Locale.US, "%.2f", lineHeight)
                + ");"
                + "document.documentElement.style.setProperty('--reader-landscape-line-height',"
                + String.format(Locale.US, "%.2f", landscapeLineHeight)
                + ");"
                + "document.documentElement.style.setProperty('--reader-code-line-height',"
                + String.format(Locale.US, "%.2f", lineHeight * 0.90f)
                + ");"
                + "document.documentElement.style.setProperty('--reader-landscape-code-line-height',"
                + String.format(Locale.US, "%.2f", landscapeCodeLineHeight)
                + ");"
                + "window.dispatchEvent(new Event('resize'));})();";
        webView.evaluateJavascript(script, null);
    }

    private void updateReadingProgress(int scrollY) {
        if (webView == null || progressView == null) {
            return;
        }
        int contentHeight = Math.round(webView.getContentHeight() * webView.getScale());
        int viewportHeight = webView.getHeight();
        int maxScroll = Math.max(1, contentHeight - viewportHeight);
        int safeScroll = Math.max(0, Math.min(scrollY, maxScroll));
        int percent = Math.round(safeScroll * 100f / maxScroll);
        progressView.setText("阅读进度 " + percent + "%");
    }
    private void setupSearch() {
        Button findButton = findViewById(R.id.search_find);
        Button previousButton = findViewById(R.id.search_previous);
        Button nextButton = findViewById(R.id.search_next);
        Button closeButton = findViewById(R.id.search_close);

        searchInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                performSearch();
                return true;
            }
            return false;
        });
        searchInput.addTextChangedListener(new TextWatcher() {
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
                    webView.evaluateJavascript("window.__readerSearchClear()", null);
                    searchStatus.setText("");
                } else {
                    searchDebounce.postDelayed(searchRunnable, 250);
                }
            }
        });
        findButton.setOnClickListener(view -> performSearch());
        previousButton.setOnClickListener(view -> moveSearch(false));
        nextButton.setOnClickListener(view -> moveSearch(true));
        closeButton.setOnClickListener(view -> closeSearch());
    }

    private void moveSearch(boolean next) {
        String script = next
                ? "window.__readerSearchNext()"
                : "window.__readerSearchPrevious()";
        webView.evaluateJavascript(script, this::applySearchResult);
    }

    private void applySearchResult(String value) {
        try {
            Object decoded = new JSONTokener(value).nextValue();
            JSONObject result;
            if (decoded instanceof JSONObject) {
                result = (JSONObject) decoded;
            } else {
                result = new JSONObject(String.valueOf(decoded));
            }
            int total = result.optInt("total", 0);
            int current = result.optInt("index", 0);
            runOnUiThread(() -> {
                if (total <= 0) {
                    searchStatus.setText("没有匹配结果");
                } else {
                    searchStatus.setText("第 " + current + " / " + total + " 处");
                }
            });
        } catch (Exception exception) {
            runOnUiThread(() -> searchStatus.setText(""));
        }
    }
    private void toggleSearch() {
        if (searchBar.getVisibility() == View.VISIBLE) {
            closeSearch();
            return;
        }
        searchBar.setVisibility(View.VISIBLE);
        searchInput.requestFocus();
        InputMethodManager inputMethodManager =
                (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (inputMethodManager != null) {
            inputMethodManager.showSoftInput(searchInput, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void performSearch() {
        String query = searchInput.getText().toString().trim();
        if (query.isEmpty()) {
            webView.evaluateJavascript("window.__readerSearchClear()", null);
            searchStatus.setText("");
            return;
        }
        webView.evaluateJavascript(
                "window.__readerSearch(" + JSONObject.quote(query) + ")",
                this::applySearchResult);
    }
    private void closeSearch() {
        searchBar.setVisibility(View.GONE);
        searchInput.setText("");
        searchStatus.setText("");
        webView.evaluateJavascript("window.__readerSearchClear()", null);
    }

    private void showTableOfContents() {
        webView.evaluateJavascript(
                "JSON.stringify(window.__readerHeadings || [])",
                value -> {
                    try {
                        Object decoded = new JSONTokener(value).nextValue();
                        JSONArray headings;
                        if (decoded instanceof JSONArray) {
                            headings = (JSONArray) decoded;
                        } else {
                            headings = new JSONArray(String.valueOf(decoded));
                        }
                        if (headings.length() == 0) {
                            Toast.makeText(this, R.string.toc_empty, Toast.LENGTH_SHORT).show();
                            return;
                        }

                        String[] names = new String[headings.length()];
                        String[] ids = new String[headings.length()];
                        for (int index = 0; index < headings.length(); index++) {
                            JSONObject heading = headings.getJSONObject(index);
                            int level = heading.optInt("level", 1);
                            String prefix = level >= 3 ? "　　" : level == 2 ? "　" : "";
                            names[index] = prefix + heading.optString("text", "");
                            ids[index] = heading.optString("id", "");
                        }

                        LinearLayout panel = new LinearLayout(this);
                        panel.setOrientation(LinearLayout.VERTICAL);
                        panel.setBackgroundResource(R.drawable.panel_background);
                        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
                        panel.setPadding(padding, padding, padding, padding);

                        TextView title = new TextView(this);
                        title.setText(R.string.toc_title);
                        title.setTextSize(20);
                        title.setTextColor(getResources().getColor(R.color.text_primary));
                        title.setPadding(0, 0, 0, padding / 2);
                        panel.addView(title);

                        ListView list = new ListView(this);
                        list.setAdapter(new ArrayAdapter<>(
                                this,
                                android.R.layout.simple_list_item_1,
                                names));
                        int desiredHeight = Math.min(
                                Math.round(420 * getResources().getDisplayMetrics().density),
                                Math.max(
                                        Math.round(120 * getResources().getDisplayMetrics().density),
                                        names.length * Math.round(52 * getResources().getDisplayMetrics().density)));
                        panel.addView(list, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                desiredHeight));

                        Button closeButton = new Button(this);
                        closeButton.setText(R.string.close);
                        panel.addView(closeButton);

                        AlertDialog dialog = new AlertDialog.Builder(this)
                                .setView(panel)
                                .create();
                        list.setOnItemClickListener((parent, view, which, id) -> {
                            dialog.dismiss();
                            jumpToHeading(ids[which]);
                        });
                        closeButton.setOnClickListener(view -> dialog.dismiss());
                        showBottomDialog(dialog);
                    } catch (Exception exception) {
                        Toast.makeText(this, R.string.toc_empty, Toast.LENGTH_SHORT).show();
                    }
                });
    }
    private void jumpToHeading(String headingId) {
        if (headingId == null || headingId.isEmpty()) {
            return;
        }
        String script = "(function(){var element=document.getElementById("
                + JSONObject.quote(headingId)
                + ");if(element){element.scrollIntoView({block:'start'});}})();";
        webView.evaluateJavascript(script, null);
    }

    @JavascriptInterface
    public void reportReaderProgress(int percent, int scrollY) {
        runOnUiThread(() -> {
            lastScrollY = Math.max(0, scrollY);
            if (progressView != null) {
                progressView.setText(percent + "%");
            }
        });
    }

    @JavascriptInterface
    public void reportReaderSection(String section) {
        runOnUiThread(() -> {
            if (sectionView != null) {
                sectionView.setText(section == null || section.trim().isEmpty() ? "正文" : section);
            }
        });
    }
    @JavascriptInterface
    public void reportReaderReady() {
        runOnUiThread(() -> {
            readerReady = true;
            if (favoriteStarButton != null
                    && (externalDocumentUri == null || externalDocumentFile != null)) {
                favoriteStarButton.setEnabled(true);
            }
            restoreReadingPosition();
            if (initialSearchQuery != null && !initialSearchQuery.trim().isEmpty()) {
                String query = initialSearchQuery.trim();
                initialSearchQuery = null;
                webView.evaluateJavascript(
                        "window.__readerSearch(" + JSONObject.quote(query) + ")",
                        this::applySearchResult);
            }
        });
    }
    private void restoreReadingPosition() {
        if (preferences == null || positionKey == null || webView == null) {
            return;
        }
        int savedPosition = startScrollY >= 0
                ? (int) startScrollY
                : preferences.getInt(positionKey, 0);
        if (savedPosition <= 0 || initialPositionRestored) {
            return;
        }
        initialPositionRestored = true;
        lastScrollY = savedPosition;
        webView.postDelayed(() -> webView.evaluateJavascript(
                "window.scrollTo(0, " + savedPosition + ");", null), 120);
    }

    private void cacheExternalDocument(String markdown) {
        if (externalDocumentUri == null || preferences == null) {
            return;
        }
        try {
            File cached = externalDocumentFile;
            if (refreshExternalCache || cached == null || !cached.isFile()) {
                cached = ExternalDocumentCache.write(getFilesDir(), externalDocumentUri, markdown);
                externalDocumentFile = cached;
            }

            FavoriteStore.updateExternalCache(
                    preferences,
                    externalDocumentUri.toString(),
                    cached.getAbsolutePath());
            if (externalDocumentUri.toString().equals(
                    preferences.getString("last_document_uri", null))) {
                preferences.edit()
                        .putString("last_document_cache_path", cached.getAbsolutePath())
                        .apply();
            }
            ExternalDocumentCache.prune(getFilesDir(), preferences, cached);
        } catch (Exception ignored) {
            // Keep the readable source available when local caching fails.
        }
    }
    private void markLastDocumentOpened() {
        if (preferences == null) {
            return;
        }
        String treeUriValue = getIntent().getStringExtra(EXTRA_TREE_URI);
        String documentPath = getIntent().getStringExtra(EXTRA_DOCUMENT_PATH);
        String documentName = getIntent().getStringExtra(EXTRA_DOCUMENT_NAME);
        String openedKey = "last_opened:" + treeUriValue + ":" + documentPath;
        SharedPreferences.Editor editor = preferences.edit()
                .putString("last_document_name", documentName)
                .putLong(openedKey, System.currentTimeMillis());
        if (externalDocumentUri != null) {
            editor.putString("last_document_uri", externalDocumentUri.toString());
            editor.remove("last_tree_uri");
            editor.remove("last_document_path");
            editor.remove("last_document_item_uri");
            if (externalDocumentFile != null) {
                editor.putString("last_document_cache_path", externalDocumentFile.getAbsolutePath());
            } else {
                editor.remove("last_document_cache_path");
            }
        } else {
            editor.putString("last_tree_uri", treeUriValue);
            editor.putString("last_document_path", documentPath);
            if (documentItemUri != null) {
                editor.putString("last_document_item_uri", documentItemUri.toString());
            } else {
                editor.remove("last_document_item_uri");
            }
            editor.remove("last_document_uri");
            editor.remove("last_document_cache_path");
        }
        editor.apply();
    }
    private void saveReadingPosition() {
        if (!readerReady || preferences == null || positionKey == null) {
            return;
        }
        if (webView == null) {
            savePosition(lastScrollY);
            return;
        }
        webView.evaluateJavascript("window.scrollY", value -> {
            int scrollY = lastScrollY;
            try {
                scrollY = Math.max(0, (int) Double.parseDouble(String.valueOf(value)));
            } catch (Exception ignored) {
            }
            savePosition(scrollY);
        });
    }

    private void savePosition(int scrollY) {
        lastScrollY = Math.max(0, scrollY);
        preferences.edit().putInt(positionKey, lastScrollY).apply();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean(STATE_LANDSCAPE_READING, landscapeReadingMode);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onPause() {
        saveReadingPosition();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        saveReadingPosition();
        super.onDestroy();
    }

    private String readDocument(Uri treeUri, String documentPath) throws Exception {
        if (documentItemUri != null) {
            InputStream stream = getContentResolver().openInputStream(documentItemUri);
            if (stream == null) {
                throw new IllegalArgumentException("Document not readable");
            }
            return readStream(stream);
        }
        if (externalDocumentFile != null) {
            return readStream(new FileInputStream(externalDocumentFile));
        }
        if (externalDocumentUri != null) {
            InputStream stream = getContentResolver().openInputStream(externalDocumentUri);
            if (stream == null) {
                throw new IllegalArgumentException("Document not readable");
            }
            return readStream(stream);
        }

        String targetPath = DocumentScanner.normalizeRelativePath(documentPath);
        if (targetPath == null) {
            throw new IllegalArgumentException("Invalid document path");
        }
        java.util.Map<String, Uri> files = DocumentScanner.scanAllFiles(getContentResolver(), treeUri);
        Uri documentUri = files.get(targetPath);
        if (documentUri == null) {
            throw new IllegalArgumentException("Document not found");
        }
        InputStream stream = getContentResolver().openInputStream(documentUri);
        if (stream == null) {
            throw new IllegalArgumentException("Document not readable");
        }
        return readStream(stream);
    }

    private String readStream(InputStream stream) throws Exception {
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
    private String readAsset(String name) throws Exception {
        try (InputStream stream = getAssets().open(name);
             BufferedReader reader = new BufferedReader(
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
}
