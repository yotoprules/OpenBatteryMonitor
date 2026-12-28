package org.openbm.monitor; // GPL-3.0-only, with the credit term in ADDITIONAL-TERMS.md

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.method.DigitsKeyListener;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

/** The app's look: colours, and the handful of parts every screen is made of. */
final class Ui {
    interface Act<T> { void on(T value); }
    interface Turn<T> { String of(T value); }

    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, FILL = ViewGroup.LayoutParams.MATCH_PARENT;

    final Context c;
    final boolean dark;
    final int page, card, ink, soft, line, well, go, goInk, warn, bad, chg, band;
    /** The colours that run across the title bar, left to right. */
    final int[] head;
    private final float px;

    Ui(Context base, boolean dark) {
        c = new ContextThemeWrapper(base, dark ? R.style.Dark : R.style.Light);
        this.dark = dark;
        px = base.getResources().getDisplayMetrics().density;
        page = dark ? 0xff0d131c : 0xffedf1f7;
        head = dark ? new int[]{0xff18263f, 0xff153129, 0xff12221f} : new int[]{0xffcfdcf5, 0xffdff6e3, 0xffeef7ee};
        card = dark ? 0xff172130 : 0xffffffff;
        ink = dark ? 0xffe8eef7 : 0xff0e2749;
        soft = dark ? 0xff9dabc0 : 0xff53617a;
        line = dark ? 0xff2a374a : 0xffd9e0ea;
        well = dark ? 0xff243247 : 0xffe3e9f2;
        go = dark ? 0xff3bd089 : 0xff0a7f48;
        goInk = dark ? 0xff06231a : 0xffffffff;
        warn = dark ? 0xfff0a63c : 0xffa35c00;
        bad = dark ? 0xffff7d72 : 0xffc62f2f;
        chg = dark ? 0xff6aa8ff : 0xff1b66d6;
        band = dark ? 0x333bd089 : 0x2b0a7f48;
    }

    static boolean systemDark(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    int dp(double v) { return (int) Math.round(v * px); }

    int colour(String cls) {
        switch (cls) {
            case "ok": return go;
            case "warn": return warn;
            case "bad": return bad;
            case "chg": return chg;
            default: return soft;
        }
    }

    // ---------------------------------------------------------------- surfaces

    GradientDrawable box(int fill, double radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        return d;
    }

    static GradientDrawable blend(GradientDrawable.Orientation way, int... colours) { return new GradientDrawable(way, colours); }

    /** An icon in a rounded square of its own colour. */
    ImageView badge(ViewGroup in, int res, int colour, double size) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        v.setBackground(box(colour, size * .28));
        int p = dp(size * .2);
        v.setPadding(p, p, p, p);
        in.addView(v, size(dp(size), dp(size)));
        return v;
    }

    /** Two halves side by side, for tiles. */
    LinearLayout pair(ViewGroup in) {
        LinearLayout r = row();
        r.setBaselineAligned(false);
        in.addView(r, size(FILL, WRAP));
        return margin(r, 0, 0, 0, 12);
    }

    /** One tile of a pair: a badge, and words the caller adds to the column it gets back. */
    LinearLayout tile(LinearLayout pair, int icon, int colour, Runnable tap) {
        LinearLayout t = row();
        t.setBackground(tap == null ? box(card, 14) : pressable(box(card, 14), 14));
        t.setMinimumHeight(dp(72));
        t.setPadding(dp(12), dp(10), dp(8), dp(10));
        LinearLayout.LayoutParams p = share();
        p.height = FILL;
        p.setMarginStart(pair.getChildCount() == 0 ? 0 : dp(12));
        pair.addView(t, p);
        margin(badge(t, icon, colour, 38), 0, 0, 10, 0);
        LinearLayout words = column();
        t.addView(words, share());
        if (tap != null) {
            t.setOnClickListener(v -> tap.run());
            t.setAccessibilityDelegate(BUTTON);
        }
        return words;
    }

    private GradientDrawable outlined(int fill) {
        GradientDrawable d = box(fill, 10);
        d.setStroke(Math.max(1, dp(1)), line);
        return d;
    }

    Drawable pressable(Drawable content, double radius) {
        return new RippleDrawable(ColorStateList.valueOf(ink & 0xffffff | 0x22000000), content, box(Color.WHITE, radius));
    }

    // ---------------------------------------------------------------- layout

    LinearLayout column() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams size(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    static LinearLayout.LayoutParams share() { return new LinearLayout.LayoutParams(0, WRAP, 1); }

    /** Space around a view that is already in a LinearLayout, in dp. */
    <V extends View> V margin(V v, double l, double t, double r, double b) {
        LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) v.getLayoutParams();
        if (p == null) p = size(FILL, WRAP);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        p.setMarginStart(dp(l));
        p.setMarginEnd(dp(r));
        v.setLayoutParams(p);
        return v;
    }

    LinearLayout card(ViewGroup in) {
        LinearLayout l = column();
        l.setBackground(box(card, 14));
        l.setPadding(dp(16), dp(16), dp(16), dp(16));
        in.addView(l, size(FILL, WRAP));
        return margin(l, 0, 0, 0, 12);
    }

    /** A card of rows with lines between them. */
    LinearLayout list(ViewGroup in) {
        LinearLayout l = card(in);
        l.setPadding(0, 0, 0, 0);
        l.setClipToOutline(true);
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.TRANSPARENT);
        d.setSize(dp(1), Math.max(1, dp(1)));
        d.setColor(line);
        l.setDividerDrawable(new InsetDrawable(d, dp(16), 0, dp(16), 0) {
            @Override public int getIntrinsicHeight() { return Math.max(1, dp(1)); }
        });
        l.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        return l;
    }

    /** A row with a title, an optional line below it, and whatever the caller adds on the right. */
    LinearLayout item(LinearLayout list, String title, String below, Runnable tap) {
        LinearLayout r = row();
        r.setMinimumHeight(dp(56));
        r.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout words = column();
        text(words, title, 16, ink);
        if (below != null && !below.isEmpty()) text(words, below, 14, soft);
        r.addView(words, share());
        if (tap != null) {
            r.setBackground(pressable(null, 0));
            r.setOnClickListener(v -> tap.run());
        }
        list.addView(r, size(FILL, WRAP));
        return r;
    }

    Switch toggle(LinearLayout list, String title, String below, boolean on, Act<Boolean> then) {
        LinearLayout r = item(list, title, below, null);
        Switch s = toggle(r, title, on, then);
        s.setClickable(false);
        s.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        r.setBackground(pressable(null, 0));
        r.setOnClickListener(v -> s.toggle());
        // The row speaks for the switch inside it.
        r.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(v, i);
                i.setClassName(Switch.class.getName());
                i.setCheckable(true);
                i.setChecked(s.isChecked());
            }
        });
        return s;
    }

    Switch toggle(LinearLayout r, String label, boolean on, Act<Boolean> then) {
        Switch s = new Switch(c);
        s.setThumbDrawable(new Knob(dp(28), dp(3)));
        s.setThumbTextPadding(0);
        StateListDrawable t = new StateListDrawable();
        t.addState(new int[]{android.R.attr.state_checked}, sized(box(go, 14), 46, 28));
        t.addState(new int[0], sized(box(dark ? 0xff4a5a54 : 0xffb4bfba, 14), 46, 28));
        s.setTrackDrawable(t);
        s.setTrackTintList(null);
        s.setThumbTintList(null);
        s.setSwitchMinWidth(dp(46));
        s.setTextOn("");
        s.setTextOff("");
        s.setBackground(null);
        s.setChecked(on);
        s.setContentDescription(label);
        s.setOnCheckedChangeListener((b, v) -> then.on(v));
        r.addView(s, size(WRAP, dp(44)));
        return margin(s, 12, 0, 0, 0);
    }

    /** The white dot of a switch. An InsetDrawable will not do: Switch reads its insets as leave to stick out. */
    private static final class Knob extends Drawable {
        private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int size, gap;
        Knob(int size, int gap) { this.size = size; this.gap = gap; p.setColor(Color.WHITE); }
        @Override public void draw(android.graphics.Canvas c) { c.drawCircle(getBounds().exactCenterX(), getBounds().exactCenterY(), size / 2f - gap, p); }
        @Override public int getIntrinsicWidth() { return size; }
        @Override public int getIntrinsicHeight() { return size; }
        @Override public void setAlpha(int a) { p.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { p.setColorFilter(f); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private static GradientDrawable oval(int fill) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        return d;
    }

    private GradientDrawable sized(GradientDrawable d, int w, int h) { d.setSize(dp(w), dp(h)); return d; }

    // ---------------------------------------------------------------- words

    /** Shrinks a little when the longest word does not fit, instead of breaking it in two. */
    private static final class Words extends TextView {
        private float full;
        Words(Context c) { super(c); }
        @Override public void setTextSize(float sp) { super.setTextSize(sp); full = getTextSize(); }
        @Override protected void onMeasure(int w, int h) {
            if (full > 0 && View.MeasureSpec.getMode(w) != View.MeasureSpec.UNSPECIFIED && getEllipsize() == null) {
                super.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, full);
                float room = View.MeasureSpec.getSize(w) - getTotalPaddingLeft() - getTotalPaddingRight(), most = 0;
                for (String s : getText().toString().split("[ \n]")) most = Math.max(most, getPaint().measureText(s));
                if (most > room && room > 0) super.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, Math.max(full * .6f, full * room / most * .98f));
            }
            super.onMeasure(w, h);
        }
    }

    Flow flow(ViewGroup in, double gapX, double gapY) {
        Flow f = new Flow(c, dp(gapX), dp(gapY));
        in.addView(f, size(FILL, WRAP));
        return f;
    }

    TextView text(ViewGroup in, CharSequence s, double sp, int colour) {
        TextView t = new Words(c);
        t.setText(s);
        t.setTextSize((float) sp);
        t.setTextColor(colour);
        t.setFontFeatureSettings("tnum");
        t.setLineSpacing(0, 1.08f);
        if (in != null) in.addView(t, in instanceof LinearLayout && ((LinearLayout) in).getOrientation() == LinearLayout.VERTICAL
                ? size(FILL, WRAP) : size(WRAP, WRAP));
        return t;
    }

    static TextView medium(TextView t) { t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); return t; }

    TextView heading(ViewGroup in, String s) {
        TextView t = margin(medium(text(in, s, 17, ink)), 0, 0, 0, 4);
        t.setAccessibilityDelegate(HEADING);
        return t;
    }

    TextView para(ViewGroup in, String s) { return margin(text(in, s, 16, soft), 0, 0, 0, 12); }
    TextView small(ViewGroup in, String s) { return margin(text(in, s, 14, soft), 0, 0, 0, 12); }

    TextView section(ViewGroup in, String s) {
        TextView t = margin(medium(text(in, s, 15, soft)), 0, 12, 0, 8);
        t.setAccessibilityDelegate(HEADING);
        return t;
    }

    static final View.AccessibilityDelegate HEADING = new View.AccessibilityDelegate() {
        @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(v, i);
            i.setCollectionItemInfo(android.view.accessibility.AccessibilityNodeInfo.CollectionItemInfo.obtain(0, 1, 0, 1, true));
        }
    };

    /** A coloured dot and a word. */
    TextView tag(ViewGroup in, String cls, String s) {
        TextView t = medium(text(in, s, 15, ink));
        t.setCompoundDrawablePadding(dp(7));
        mark(t, cls);
        return t;
    }

    void mark(TextView t, String cls) { t.setCompoundDrawablesRelativeWithIntrinsicBounds(sized(oval(colour(cls)), 9, 9), null, null, null); }

    /** Small label above, figure below, three across: label, figure, label, figure... */
    void figures(LinearLayout in, String... s) {
        for (int i = 0; i < s.length; i += 6) {
            LinearLayout r = row();
            r.setGravity(Gravity.BOTTOM);
            r.setBaselineAligned(false);
            for (int k = i; k < i + 6; k += 2) {
                LinearLayout one = column();
                if (k < s.length) {
                    text(one, s[k], 13, soft);
                    medium(text(one, s[k + 1], 19, ink)).setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                }
                r.addView(one, share());
                margin(one, 0, 0, k < i + 4 ? 10 : 0, 0);
            }
            in.addView(r, size(FILL, WRAP));
            margin(r, 0, 12, 0, 0);
        }
    }

    // ---------------------------------------------------------------- things to press and fill in

    TextView button(ViewGroup in, String s, boolean main, Runnable tap) {
        TextView b = medium(text(in, s, 16, main ? goInk : ink));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(48));
        b.setPadding(dp(18), dp(8), dp(18), dp(8));
        b.setBackground(pressable(box(main ? go : well, 10), 10));
        b.setOnClickListener(v -> tap.run());
        b.setAccessibilityDelegate(BUTTON);
        LinearLayout.LayoutParams p = size(WRAP, WRAP);
        b.setLayoutParams(p);
        return b;
    }

    static final View.AccessibilityDelegate BUTTON = new View.AccessibilityDelegate() {
        @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo i) {
            super.onInitializeAccessibilityNodeInfo(v, i);
            i.setClassName(android.widget.Button.class.getName());
        }
    };

    ImageView icon(ViewGroup in, int res, String label, Runnable tap) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setImageTintList(ColorStateList.valueOf(ink));
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setContentDescription(label);
        v.setBackground(pressable(null, 24));
        v.setOnClickListener(x -> tap.run());
        v.setAccessibilityDelegate(BUTTON);
        in.addView(v, size(dp(48), dp(48)));
        return v;
    }

    /** A row of choices, one of them picked. */
    LinearLayout choice(ViewGroup in, String[] keys, String[] labels, String picked, Act<String> then) {
        LinearLayout l = row();
        l.setBackground(box(well, 10));
        l.setPadding(dp(3), dp(3), dp(3), dp(3));
        l.setBaselineAligned(false);
        l.setTag(picked);
        for (int i = 0; i < keys.length; i++) {
            final String k = keys[i];
            TextView t = text(l, labels[i], 14, soft);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(42));
            t.setPadding(dp(4), dp(4), dp(4), dp(4));
            t.setTag(k);
            LinearLayout.LayoutParams p = share();
            p.height = FILL;
            t.setLayoutParams(p);
            t.setOnClickListener(v -> {
                if (k.equals(l.getTag())) return;
                l.setTag(k);
                paintChoice(l);
                then.on(k);
            });
            t.setAccessibilityDelegate(BUTTON);
        }
        paintChoice(l);
        in.addView(l, size(FILL, WRAP));
        return margin(l, 0, 0, 0, 12);
    }

    private void paintChoice(LinearLayout l) {
        for (int i = 0; i < l.getChildCount(); i++) {
            TextView t = (TextView) l.getChildAt(i);
            boolean on = t.getTag().equals(l.getTag());
            t.setSelected(on);
            t.setTextColor(on ? ink : soft);
            t.setTypeface(Typeface.create(on ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
            t.setBackground(pressable(on ? box(card, 8) : null, 8));
        }
    }

    /** A drop-down list. */
    Spinner drop(ViewGroup in, String label, String[] options, int picked, int fill, Act<Integer> then) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(outlined(fill));
        Spinner s = new Spinner(c, Spinner.MODE_DROPDOWN);
        ArrayAdapter<String> a = new ArrayAdapter<String>(c, android.R.layout.simple_spinner_item, options) {
            @Override public View getView(int i, View old, ViewGroup p) {
                TextView t = (TextView) super.getView(i, old, p);
                t.setTextSize(16);
                t.setTextColor(ink);
                t.setPadding(dp(12), 0, 0, 0);
                t.setEllipsize(TextUtils.TruncateAt.END);
                return t;
            }
        };
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(a);
        s.setSelection(picked, false);
        s.setContentDescription(label);
        s.setPopupBackgroundDrawable(box(card, 10));
        final int[] now = {picked};
        s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int i, long id) {
                if (i == now[0]) return;
                now[0] = i;
                then.on(i);
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        f.addView(s, new FrameLayout.LayoutParams(FILL, dp(48)));
        in.addView(f, size(FILL, WRAP));
        margin(f, 0, 0, 0, 12);
        return s;
    }

    EditText input(ViewGroup in, String label, String value, boolean number) {
        EditText e = new EditText(c);
        e.setText(value);
        e.setTextSize(16);
        e.setTextColor(ink);
        e.setHintTextColor(soft);
        e.setSingleLine(true);
        e.setMinHeight(dp(48));
        e.setPadding(dp(12), 0, dp(12), 0);
        e.setBackground(outlined(page));
        e.setContentDescription(null);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        if (number) {
            e.setKeyListener(DigitsKeyListener.getInstance("0123456789.,-"));
            e.setRawInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
            e.setSelectAllOnFocus(true);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        }
        e.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo i) {
                super.onInitializeAccessibilityNodeInfo(v, i);
                i.setContentDescription(label);
            }
        });
        in.addView(e, size(FILL, WRAP));
        return e;
    }

    /** A labelled box to type in. */
    EditText field(ViewGroup in, String label, String value, boolean number) {
        margin(text(in, label, 14, soft), 0, 0, 0, 4);
        return margin(input(in, label, value, number), 0, 0, 0, 12);
    }

    /** A number at the right of a list row. */
    EditText number(LinearLayout row, String label, String value, String unit) {
        EditText e = input(row, label, value, true);
        e.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        e.setLayoutParams(size(dp(76), WRAP));
        if (unit != null) {
            TextView t = text(row, unit, 15, soft);
            t.setMinWidth(dp(26));
            margin(t, 8, 0, 0, 0);
        }
        return e;
    }

    ProgressBar bar(ViewGroup in) {
        ProgressBar p = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(1000);
        p.setProgressTintList(ColorStateList.valueOf(go));
        p.setProgressBackgroundTintList(ColorStateList.valueOf(soft));
        in.addView(p, size(FILL, dp(16)));
        return margin(p, 0, 6, 0, 0);
    }

    static Drawable clear() { return new ColorDrawable(Color.TRANSPARENT); }
}
