package io.github.xzhsxgit.markdownreader;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

final class PanelUi {
    private PanelUi() {
    }

    static int dp(Context context, float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static LinearLayout createSheet(Context context) {
        LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundResource(R.drawable.panel_background);
        int horizontal = dp(context, 20);
        sheet.setPadding(horizontal, dp(context, 16), horizontal, dp(context, 18));
        return sheet;
    }

    static ImageButton addHeader(Context context, LinearLayout sheet, String title) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        titleView.setTextColor(context.getColor(R.color.text_primary));
        titleView.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        titleView.setIncludeFontPadding(false);
        titleView.setSingleLine(true);

        ImageButton close = new ImageButton(context);
        close.setImageResource(R.drawable.ic_close);
        close.setImageTintList(ColorStateList.valueOf(context.getColor(R.color.text_secondary)));
        close.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        close.setPadding(dp(context, 11), dp(context, 11), dp(context, 11), dp(context, 11));
        close.setContentDescription(context.getString(R.string.close));
        applyBorderlessBackground(context, close);

        header.addView(titleView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(close, new LinearLayout.LayoutParams(dp(context, 44), dp(context, 44)));
        sheet.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 44)));
        return close;
    }

    static TextView sectionLabel(Context context, String text, int topMarginDp) {
        TextView label = new TextView(context);
        label.setText(text);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        label.setTextColor(context.getColor(R.color.text_tertiary));
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setIncludeFontPadding(false);
        return label;
    }

    static LinearLayout.LayoutParams labelParams(Context context, int topMarginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(context, topMarginDp);
        params.bottomMargin = dp(context, 7);
        return params;
    }

    static void applySelectableBackground(Context context, View view) {
        TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, value, true)) {
            view.setBackgroundResource(value.resourceId);
        }
    }

    static void applyBorderlessBackground(Context context, View view) {
        TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, value, true)) {
            view.setBackgroundResource(value.resourceId);
        }
    }
}
