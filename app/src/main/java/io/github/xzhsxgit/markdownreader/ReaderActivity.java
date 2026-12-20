package io.github.xzhsxgit.markdownreader;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.Gravity;
import android.view.LayoutInflater;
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
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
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
import java.util.ArrayList;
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
    private static final float[] FONT_FACTORS = {0.90f, 1.00f, 1.15f};
    private static final float[] LINE_HEIGHTS = {1.55f, 1.75f, 1.95f};
    private static final String[] THEME_MODES = {"system", "light", "dark"};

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
    private ProgressBar progressTrack;
    private ImageButton favoriteStarButton;
    private float fontScale = 1.0f;
    private float lineHeight = 1.75f;
    private int lastScrollY;
    private int lastReportedPercent;
    private String lastReportedSection = "";
    private boolean readerReady;
    private boolean initialPositionRestored;
    private String initialSearchQuery;
    private long startScrollY = -1L;
    private String themeMode = "system";
    private GestureDetector progressGestureDetector;
    private boolean landscapeReadingMode;

    @Override
    protected void attachBaseContext(Context newBase) {
        String mode = newBase.getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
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
        preferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        landscapeReadingMode = savedInstanceState != null
                ? savedInstanceState.getBoolean(STATE_LANDSCAPE_READING, false)
                : preferences.getBoolean(STATE_LANDSCAPE_READING, false);
        applyReaderOrientation();
        setContentView(R.layout.activity_reader);
        SystemBarInsets.apply(findViewById(android.R.id.content));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        ImageButton backButton = findViewById(R.id.back_button);
        ImageButton tocButton = findViewById(R.id.toc_button);
        ImageButton searchButton = findViewById(R.id.search_button);
        TextView titleView = findViewById(R.id.document_title);
        loadingView = findViewById(R.id.loading_view);
        webView = findViewById(R.id.web_view);
        searchBar = findViewById(R.id.search_bar);
        searchInput = findViewById(R.id.search_input);
        searchStatus = findViewById(R.id.search_status);
        progressView = findViewById(R.id.reading_progress);
        progressTrack = findViewById(R.id.reading_progress_track);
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
        lastReportedPercent = 0;
        lastReportedSection = "";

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
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.32f);
            window.getAttributes().windowAnimations = R.style.PanelAnimations;
            window.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }
    private void showReadingSettings() {
        LinearLayout content = PanelUi.createSheet(this);
        ImageButton closeButton = PanelUi.addHeader(
                this, content, getString(R.string.reading_settings_title));

        int[] fontSelection = {nearestIndex(FONT_FACTORS, fontScale)};
        int[] lineSelection = {nearestIndex(LINE_HEIGHTS, lineHeight)};
        int[] themeSelection = {themeIndex(themeMode)};

        content.addView(PanelUi.sectionLabel(
                this, getString(R.string.reading_settings_font_size), 8),
                PanelUi.labelParams(this, 8));
        content.addView(createSegmentedControl(
                new String[]{"小", "标准", "大"}, fontSelection));

        content.addView(PanelUi.sectionLabel(
                this, getString(R.string.reading_settings_line_height), 14),
                PanelUi.labelParams(this, 14));
        content.addView(createSegmentedControl(
                new String[]{"紧凑", "标准", "宽松"}, lineSelection));

        content.addView(PanelUi.sectionLabel(
                this, getString(R.string.reading_settings_theme), 14),
                PanelUi.labelParams(this, 14));
        content.addView(createSegmentedControl(
                new String[]{"跟随系统", "浅色", "深色"}, themeSelection));

        content.addView(PanelUi.sectionLabel(
                this, getString(R.string.reading_settings_orientation), 14),
                PanelUi.labelParams(this, 14));

        Switch landscapeSwitch = new Switch(this);
        landscapeSwitch.setText(R.string.reading_settings_landscape);
        landscapeSwitch.setTextColor(getColor(R.color.text_primary));
        landscapeSwitch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        landscapeSwitch.setChecked(landscapeReadingMode);
        landscapeSwitch.setThumbTintList(getColorStateList(R.color.switch_thumb_tint));
        landscapeSwitch.setTrackTintList(getColorStateList(R.color.switch_track_tint));
        content.addView(landscapeSwitch, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, PanelUi.dp(this, 44)));

        Button resetZoomButton = new Button(this);
        resetZoomButton.setText(R.string.reading_settings_reset_zoom);
        resetZoomButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        resetZoomButton.setTextColor(getColor(R.color.primary));
        resetZoomButton.setAllCaps(false);
        resetZoomButton.setBackgroundResource(R.drawable.button_secondary);
        resetZoomButton.setStateListAnimator(null);
        resetZoomButton.setMinWidth(0);
        resetZoomButton.setMinHeight(0);
        resetZoomButton.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams resetParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, PanelUi.dp(this, 46));
        resetParams.topMargin = PanelUi.dp(this, 14);
        content.addView(resetZoomButton, resetParams);
        resetZoomButton.setOnClickListener(view -> resetWebViewZoom());

        Button doneButton = new Button(this);
        doneButton.setText(R.string.done);
        doneButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        doneButton.setTextColor(getColor(R.color.on_primary));
        doneButton.setAllCaps(false);
        doneButton.setBackgroundResource(R.drawable.button_primary);
        doneButton.setStateListAnimator(null);
        doneButton.setMinWidth(0);
        doneButton.setMinHeight(0);
        doneButton.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams doneParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, PanelUi.dp(this, 48));
        doneParams.topMargin = PanelUi.dp(this, 10);
        content.addView(doneButton, doneParams);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.addView(content);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(scrollView)
                .create();
        closeButton.setOnClickListener(view -> dialog.dismiss());
        doneButton.setOnClickListener(view -> {
            fontScale = FONT_FACTORS[fontSelection[0]];
            lineHeight = LINE_HEIGHTS[lineSelection[0]];
            String newThemeMode = THEME_MODES[themeSelection[0]];
            boolean themeChanged = !newThemeMode.equals(themeMode);
            boolean newLandscapeReadingMode = landscapeSwitch.isChecked();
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
        favoriteStarButton.setImageResource(
                favorite ? R.drawable.ic_star_filled : R.drawable.ic_star_outline);
        favoriteStarButton.setImageTintList(ColorStateList.valueOf(getColor(
                favorite ? R.color.primary : R.color.text_secondary)));
        favoriteStarButton.setAlpha(favoriteStarButton.isEnabled() ? 1f : 0.38f);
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

    private LinearLayout createSegmentedControl(String[] labels, final int[] selectedIndex) {
        LinearLayout group = new LinearLayout(this);
        group.setOrientation(LinearLayout.HORIZONTAL);
        group.setBaselineAligned(false);
        final TextView[] options = new TextView[labels.length];
        for (int index = 0; index < labels.length; index++) {
            TextView option = new TextView(this);
            option.setText(labels[index]);
            option.setGravity(Gravity.CENTER);
            option.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            option.setSingleLine(true);
            option.setIncludeFontPadding(false);
            option.setClickable(true);
            option.setFocusable(true);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, PanelUi.dp(this, 40), 1f);
            params.leftMargin = index == 0 ? 0 : PanelUi.dp(this, 3);
            params.rightMargin = index == labels.length - 1 ? 0 : PanelUi.dp(this, 3);
            option.setLayoutParams(params);
            final int selected = index;
            option.setOnClickListener(view -> {
                selectedIndex[0] = selected;
                for (int optionIndex = 0; optionIndex < options.length; optionIndex++) {
                    styleOption(options[optionIndex], optionIndex == selectedIndex[0]);
                }
            });
            group.addView(option);
            options[index] = option;
        }
        for (int index = 0; index < options.length; index++) {
            styleOption(options[index], index == selectedIndex[0]);
        }
        return group;
    }

    private void styleOption(TextView option, boolean selected) {
        option.setBackgroundResource(selected
                ? R.drawable.bg_option_selected
                : R.drawable.bg_option_unselected);
        option.setTextColor(getColor(selected ? R.color.primary : R.color.text_secondary));
        option.setTypeface(Typeface.create(
                selected ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        option.setSelected(selected);
    }

    private static int nearestIndex(float[] values, float selected) {
        int best = 0;
        float distance = Float.MAX_VALUE;
        for (int index = 0; index < values.length; index++) {
            float current = Math.abs(values[index] - selected);
            if (current < distance) {
                distance = current;
                best = index;
            }
        }
        return best;
    }

    private static int themeIndex(String mode) {
        for (int index = 0; index < THEME_MODES.length; index++) {
            if (THEME_MODES[index].equals(mode)) {
                return index;
            }
        }
        return 0;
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
        progressView.setText(percent + "%");
        if (progressTrack != null) {
            progressTrack.setProgress(percent);
        }
    }
    private void setupSearch() {
        ImageButton previousButton = findViewById(R.id.search_previous);
        ImageButton nextButton = findViewById(R.id.search_next);
        ImageButton closeButton = findViewById(R.id.search_close);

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

                        ArrayList<TocItem> items = new ArrayList<>();
                        for (int index = 0; index < headings.length(); index++) {
                            JSONObject heading = headings.getJSONObject(index);
                            String text = heading.optString("text", "").trim();
                            if (!text.isEmpty()) {
                                items.add(new TocItem(
                                        text,
                                        heading.optInt("level", 1),
                                        heading.optString("id", "")));
                            }
                        }
                        if (items.isEmpty()) {
                            Toast.makeText(this, R.string.toc_empty, Toast.LENGTH_SHORT).show();
                            return;
                        }

                        final int activeIndex = findCurrentHeading(items);
                        LinearLayout panel = PanelUi.createSheet(this);
                        ImageButton closeButton = PanelUi.addHeader(
                                this, panel, getString(R.string.toc_title));

                        ListView list = new ListView(this);
                        list.setDivider(null);
                        list.setDividerHeight(0);
                        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
                        list.setClipToPadding(false);
                        list.setPadding(0, PanelUi.dp(this, 2), 0, 0);
                        list.setAdapter(new ArrayAdapter<TocItem>(
                                this, R.layout.item_toc, items) {
                            @Override
                            public View getView(int position, View convertView, ViewGroup parent) {
                                View row = convertView;
                                if (row == null) {
                                    row = LayoutInflater.from(getContext()).inflate(
                                            R.layout.item_toc, parent, false);
                                }
                                TocItem item = getItem(position);
                                if (item == null) {
                                    return row;
                                }
                                int level = Math.max(1, Math.min(3, item.level));
                                row.setPadding(
                                        PanelUi.dp(ReaderActivity.this, 8 + (level - 1) * 16),
                                        0,
                                        PanelUi.dp(ReaderActivity.this, 8),
                                        0);
                                TextView text = row.findViewById(R.id.toc_item_text);
                                View indicator = row.findViewById(R.id.toc_indicator);
                                text.setText(item.text);
                                text.setTextSize(TypedValue.COMPLEX_UNIT_SP,
                                        level == 1 ? 15f : level == 2 ? 14f : 13.5f);
                                boolean active = position == activeIndex;
                                if (active) {
                                    row.setBackgroundResource(R.drawable.bg_toc_active);
                                    indicator.setVisibility(View.VISIBLE);
                                    text.setTextColor(getColor(R.color.primary));
                                    text.setTypeface(Typeface.create(
                                            "sans-serif-medium", Typeface.NORMAL));
                                } else {
                                    PanelUi.applySelectableBackground(ReaderActivity.this, row);
                                    indicator.setVisibility(View.INVISIBLE);
                                    text.setTextColor(getColor(level <= 2
                                            ? R.color.text_primary
                                            : R.color.text_secondary));
                                    text.setTypeface(Typeface.create(
                                            level == 1 ? "sans-serif-medium" : "sans-serif",
                                            Typeface.NORMAL));
                                }
                                return row;
                            }
                        });
                        if (activeIndex > 0) {
                            final int selection = Math.max(0, activeIndex - 1);
                            list.post(() -> list.setSelection(selection));
                        }
                        int rowHeight = PanelUi.dp(this, 46);
                        int desiredHeight = Math.min(
                                PanelUi.dp(this, 420),
                                Math.max(rowHeight, items.size() * rowHeight));
                        panel.addView(list, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                desiredHeight));

                        AlertDialog dialog = new AlertDialog.Builder(this)
                                .setView(panel)
                                .create();
                        list.setOnItemClickListener((parent, view, which, id) -> {
                            dialog.dismiss();
                            jumpToHeading(items.get(which).id);
                        });
                        closeButton.setOnClickListener(view -> dialog.dismiss());
                        showBottomDialog(dialog);
                    } catch (Exception exception) {
                        Toast.makeText(this, R.string.toc_empty, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private int findCurrentHeading(List<TocItem> items) {
        String current = sectionView == null ? "" : String.valueOf(sectionView.getText()).trim();
        if (current.isEmpty() || "正文".equals(current)) {
            return -1;
        }
        for (int index = 0; index < items.size(); index++) {
            if (current.equals(items.get(index).text.trim())) {
                return index;
            }
        }
        return -1;
    }

    private static final class TocItem {
        final String text;
        final int level;
        final String id;

        TocItem(String text, int level, String id) {
            this.text = text;
            this.level = level;
            this.id = id;
        }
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
            lastReportedPercent = Math.max(0, Math.min(100, percent));
            if (progressView != null) {
                progressView.setText(lastReportedPercent + "%");
            }
            if (progressTrack != null) {
                progressTrack.setProgress(lastReportedPercent);
            }
        });
    }

    @JavascriptInterface
    public void reportReaderSection(String section) {
        runOnUiThread(() -> {
            lastReportedSection = section == null || section.trim().isEmpty()
                    ? "正文"
                    : section.trim();
            if (sectionView != null) {
                sectionView.setText(lastReportedSection);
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
                updateFavoriteButton();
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
        savePosition(lastScrollY);
        if (webView == null) {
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
        preferences.edit()
                .putInt(positionKey, lastScrollY)
                .putInt("last_progress_percent", Math.max(0, Math.min(100, lastReportedPercent)))
                .putString("last_section", lastReportedSection == null ? "" : lastReportedSection)
                .apply();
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
