package com.saturday.morning;

import android.app.Activity;
import android.content.Context;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Toon Relay look: colors, type and building blocks shared by every screen. Sizes are written for a 1920-wide screen and scaled. */
final class Ui {
    static final int GROUND = 0xFF190B37, PANEL = 0xFF2A1B4A, PANEL_FOCUS = 0xFF382456, LINE = 0xFF4C376C,
            TEXT = 0xFFFFF7DD, SUB = 0xFFD4C6E8, YELLOW = 0xFFFFE52E, CYAN = 0xFF35E4FA, INK = 0xFF13072D;

    static float k(Context c) { return c.getResources().getDisplayMetrics().widthPixels / 1920f; }
    static int px(Context c, float v) { return Math.max(1, Math.round(v * k(c))); }

    static TextView text(Context c, CharSequence s, float size, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s); t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * k(c)); t.setTextColor(color);
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return t;
    }

    static GradientDrawable rounded(Context c, int fill, int stroke, float strokeW, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(px(c, radius));
        if (strokeW > 0) g.setStroke(px(c, strokeW), stroke);
        return g;
    }

    static StateListDrawable focusStates(Drawable normal, Drawable focused) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_focused}, focused);
        s.addState(new int[]{}, normal);
        return s;
    }

    /** Full-screen vertical layout with the dark purple ground and padding. */
    static LinearLayout root(Activity a) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF2D1560, GROUND});
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientCenter(0.15f, 0f);
        g.setGradientRadius(a.getResources().getDisplayMetrics().widthPixels * 0.55f);
        r.setBackground(g);
        r.setPadding(px(a, 104), px(a, 56), px(a, 104), px(a, 40));
        return r;
    }

    /** Draws a picture so only its lighter parts show over the background (the logo's dark backdrop disappears). */
    static final class LightenView extends View {
        private final android.graphics.Bitmap bmp;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        LightenView(Context c, int res) {
            super(c);
            bmp = android.graphics.BitmapFactory.decodeResource(c.getResources(), res);
            paint.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.LIGHTEN));
        }
        @Override protected void onDraw(android.graphics.Canvas cv) {
            cv.drawBitmap(bmp, null, new android.graphics.Rect(0, 0, getWidth(), getHeight()), paint);
        }
    }

    static TextView brand(Context c) {
        SpannableString s = new SpannableString("TOON RELAY");
        s.setSpan(new ForegroundColorSpan(YELLOW), 5, 10, 0);
        TextView t = text(c, "", 31, TEXT, true);
        t.setText(s);
        t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
        t.setShadowLayer(3 * k(c), 2 * k(c), 3 * k(c), 0xFF090414);
        return t;
    }

    /** Title (with a small cyan label above it) on the left, the brand or another view on the right. */
    static LinearLayout header(Context c, String title, String kicker, View accessory) {
        LinearLayout h = new LinearLayout(c);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setMinimumHeight(px(c, 105));
        LinearLayout left = new LinearLayout(c);
        left.setOrientation(LinearLayout.VERTICAL);
        if (kicker != null && kicker.length() > 0) {
            TextView k = text(c, kicker.toUpperCase(), 24, CYAN, true);
            k.setLetterSpacing(0.08f);
            left.addView(k);
        }
        left.addView(text(c, title, 60, TEXT, true));
        h.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));
        h.addView(accessory != null ? accessory : brand(c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = px(c, 22);
        h.setLayoutParams(lp);
        return h;
    }

    /** A scrolling column that fills the space under the header; returns the column to add rows to. */
    static LinearLayout list(Context c, LinearLayout root) {
        ScrollView sv = new ScrollView(c);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        sv.addView(l, new ScrollView.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return l;
    }

    static LinearLayout footer(Context c, String left, String right) {
        LinearLayout f = new LinearLayout(c);
        f.setOrientation(LinearLayout.HORIZONTAL);
        f.setPadding(0, px(c, 14), 0, 0);
        f.addView(text(c, left, 25, SUB, false), new LinearLayout.LayoutParams(0, -2, 1f));
        TextView r = text(c, right, 25, SUB, false);
        r.setGravity(Gravity.END);
        f.addView(r, new LinearLayout.LayoutParams(-2, -2));
        return f;
    }

    /** style 0 = normal, 1 = yellow (main action), 2 = muted. */
    static TextView pill(Context c, String s, int style, boolean focusable) {
        TextView t = text(c, s, 28, style == 1 ? INK : TEXT, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(px(c, 62));
        t.setPadding(px(c, 26), px(c, 12), px(c, 26), px(c, 12));
        int fill = style == 1 ? YELLOW : style == 2 ? 0xFF30214A : 0xFF251443;
        int line = style == 1 ? YELLOW : 0xFF806A9E;
        t.setBackground(focusStates(rounded(c, fill, line, 2, 16), rounded(c, fill, style == 1 ? 0xFFFFFFFF : YELLOW, 5, 16)));
        t.setFocusable(focusable); t.setClickable(focusable);
        return t;
    }

    /** A big home-screen card: picture on top, name and a small glyph below. */
    static LinearLayout card(Context c, int art, String title, String glyph) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true); card.setClickable(true);
        final float r = px(c, 31);
        card.setBackground(focusStates(rounded(c, 0xFF260F4C, 0xFF0F0627, 5, 31), rounded(c, 0xFF260F4C, YELLOW, 8, 31)));
        card.setPadding(px(c, 6), px(c, 6), px(c, 6), px(c, 6));
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); }
        });
        card.setClipToOutline(true);
        ImageView img = new ImageView(c);
        img.setImageResource(art); img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(img, new LinearLayout.LayoutParams(-1, px(c, 290)));
        LinearLayout row = new LinearLayout(c);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(c, 23), 0, px(c, 23), 0);
        TextView t = text(c, title, 38, TEXT, true);
        t.setSingleLine(true);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(text(c, glyph, 32, YELLOW, true));
        card.addView(row, new LinearLayout.LayoutParams(-1, px(c, 130)));
        return card;
    }

    static LinearLayout panel(Context c) {
        LinearLayout p = new LinearLayout(c);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setBackground(rounded(c, PANEL, LINE, 3, 24));
        p.setPadding(px(c, 35), px(c, 28), px(c, 35), px(c, 28));
        return p;
    }

    static TextView badge(Context c, String s, boolean active) {
        TextView t = text(c, s, 26, active ? 0xFFC9FFF3 : TEXT, true);
        t.setBackground(rounded(c, active ? 0xFF175254 : 0xFF48305C, 0, 0, 10));
        t.setPadding(px(c, 13), px(c, 7), px(c, 13), px(c, 7));
        return t;
    }

    static LinearLayout steps(Context c, int done, int total) {
        LinearLayout s = new LinearLayout(c);
        for (int i = 0; i < total; i++) {
            View v = new View(c);
            v.setBackground(rounded(c, i < done ? YELLOW : 0xFF644986, 0, 0, 8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(c, 48), px(c, 8));
            lp.leftMargin = px(c, 9);
            s.addView(v, lp);
        }
        return s;
    }

    /** One selectable line: [symbol] label  secondary  end. Used for every list in the app. */
    static final class Row extends LinearLayout {
        final TextView sym, label, side, end;
        private final LinearLayout mid;
        private TextView detail;

        Row(Context c, String symbol, String text, String sideText, String endText) {
            super(c);
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setFocusable(true); setClickable(true);
            setMinimumHeight(px(c, 82));
            setPadding(px(c, 27), px(c, 8), px(c, 27), px(c, 8));
            LayoutParams lp = new LayoutParams(-1, -2);
            lp.setMargins(0, px(c, 5), 0, px(c, 5));
            setLayoutParams(lp);
            Drawable on = new LayerDrawable(new Drawable[]{rounded(c, YELLOW, YELLOW, 3, 17), rounded(c, PANEL_FOCUS, 0, 0, 14)});
            ((LayerDrawable) on).setLayerInset(1, px(c, 11), px(c, 3), px(c, 3), px(c, 3));
            setBackground(focusStates(rounded(c, PANEL, 0xFF4C376C, 3, 17), on));
            sym = Ui.text(c, symbol, 34, CYAN, false);
            sym.setGravity(Gravity.CENTER);
            addView(sym, new LayoutParams(px(c, 60), -2));
            mid = new LinearLayout(c);
            mid.setOrientation(VERTICAL);
            label = Ui.text(c, text, 32, TEXT, true);
            label.setSingleLine(true); label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            mid.addView(label);
            LayoutParams mp = new LayoutParams(0, -2, 1f);
            mp.leftMargin = px(c, 14);
            addView(mid, mp);
            side = Ui.text(c, sideText == null ? "" : sideText, 27, SUB, false);
            LayoutParams sp = new LayoutParams(-2, -2);
            sp.leftMargin = px(c, 20);
            addView(side, sp);
            end = Ui.text(c, endText == null ? "" : endText, 32, 0xFFDAC7FA, true);
            end.setGravity(Gravity.END);
            LayoutParams ep = new LayoutParams(px(c, 30), -2);
            ep.leftMargin = px(c, 16);
            addView(end, ep);
            setOnFocusChangeListener((v, f) -> end.setTextColor(f ? YELLOW : 0xFFDAC7FA));
        }

        Row detail(CharSequence d) {
            if (detail == null) { detail = Ui.text(getContext(), "", 26, SUB, false); mid.addView(detail); }
            detail.setText(d);
            return this;
        }

        Row check(boolean on) {
            Context c = getContext();
            sym.setText(on ? "\u2713" : "\u00D7");
            sym.setTextSize(TypedValue.COMPLEX_UNIT_PX, 27 * k(c));
            sym.setBackground(rounded(c, on ? 0xFF143E47 : 0, on ? CYAN : 0xFF8272A2, 2, 10));
            LayoutParams lp = new LayoutParams(px(c, 42), px(c, 42));
            lp.rightMargin = px(c, 18);
            sym.setLayoutParams(lp);
            return this;
        }

        Row sourcePill() {
            Context c = getContext();
            side.setBackground(rounded(c, 0xFF201236, 0xFF816E9C, 1, 9));
            side.setPadding(px(c, 14), px(c, 6), px(c, 14), px(c, 6));
            side.setTextColor(0xFFF8E8FD); side.setTextSize(TypedValue.COMPLEX_UNIT_PX, 25 * k(c));
            side.setGravity(Gravity.CENTER); side.setMinWidth(px(c, 167));
            return this;
        }

        void setLabel(CharSequence s) { label.setText(s); }
        void setSide(CharSequence s) { side.setText(s); }
    }
}
