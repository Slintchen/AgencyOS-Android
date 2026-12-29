package ink.agencyos.android;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Server selection only. The host owns window insets, navigation and persistence. */
public final class ServerScreen {
    private static final String PRIMARY = "https://trpg.agencyos.ink";
    private static final String SECONDARY = "https://trpg.farstar.live";
    private static final String USB = "http://127.0.0.1:5378";

    private final Activity activity;
    private final boolean debug;
    private final Consumer<String> onConnect;
    private final int paper, surface, ink, muted, border, green, onGreen, red;

    private ServerScreen(Activity activity, boolean debug, Consumer<String> onConnect) {
        this.activity = activity;
        this.debug = debug;
        this.onConnect = onConnect;
        boolean night = (activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        paper = night ? 0xff121b18 : 0xfff8f6ef;
        surface = night ? 0xff1e2a25 : 0xfffffef9;
        ink = night ? 0xfff5f2e8 : 0xff172f28;
        muted = night ? 0xffb8c7bf : 0xff52665e;
        border = night ? 0xff56675f : 0xffbbc9be;
        green = night ? 0xffa6dbc2 : 0xff174c3c;
        onGreen = night ? 0xff10372b : 0xffffffff;
        red = night ? 0xffffa493 : 0xffa03629;
    }

    public static View create(Activity activity, String current, boolean debug,
                              Consumer<String> onConnect) {
        return new ServerScreen(activity, debug, onConnect).build(current);
    }

    private View build(String current) {
        ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundColor(paper);
        scroll.setFillViewport(true);
        FrameLayout frame = new FrameLayout(activity);
        scroll.addView(frame, MATCH_PARENT, WRAP_CONTENT);
        LinearLayout column = new LinearLayout(activity) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.min(MeasureSpec.getSize(widthSpec), dp(496));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
            }
        };
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20), dp(24), dp(20), dp(24));
        column.setFocusableInTouchMode(true); // Opening the picker must not open the keyboard.
        frame.addView(column, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER));

        TextView brand = label(R.string.server_brand, 17, red);
        brand.setTypeface(Typeface.SERIF, Typeface.BOLD);
        brand.setLetterSpacing(0.05f);
        column.addView(brand, row(0));
        TextView title = label(R.string.server_title, 28, ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        column.addView(title, row(4));

        TextView error = label(R.string.server_invalid, 14, red);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        error.setVisibility(View.GONE);
        column.addView(preset(R.string.server_default, PRIMARY, current, green, onGreen,
                onGreen, green, error), row(22));
        column.addView(preset(R.string.server_alternate, SECONDARY, current, surface, ink,
                muted, border, error), row(10));
        if (debug) {
            Button usb = preset(R.string.server_usb, USB, current, surface, red, muted, red, error);
            usb.setContentDescription(activity.getString(R.string.server_usb_action));
            column.addView(usb, row(10));
        }

        EditText address = new EditText(activity);
        address.setId(View.generateViewId());
        address.setSaveEnabled(false);
        address.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        address.setSingleLine(true);
        address.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        address.setTextDirection(View.TEXT_DIRECTION_LTR);
        address.setTextSize(16);
        address.setTextColor(ink);
        address.setHintTextColor(muted);
        address.setHint(R.string.server_address_hint);
        address.setMinHeight(dp(52));
        address.setBackground(box(surface, border));
        address.setPadding(dp(14), dp(12), dp(14), dp(12));
        boolean custom = current != null && !current.isEmpty() && !PRIMARY.equals(current)
                && !SECONDARY.equals(current) && !USB.equals(current);
        if (custom) address.setText(current);
        TextView caption = label(R.string.server_custom, 15, ink);
        caption.setTypeface(Typeface.DEFAULT_BOLD);
        caption.setLabelFor(address.getId());
        if (custom) caption.setText(activity.getString(R.string.server_current, caption.getText()));
        column.addView(caption, row(26));
        column.addView(address, row(8));
        column.addView(error, row(6));
        address.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                error.setVisibility(View.GONE);
                caption.setText(custom && current.contentEquals(s)
                        ? activity.getString(R.string.server_current, activity.getString(R.string.server_custom))
                        : activity.getString(R.string.server_custom));
            }
        });
        Button connect = button(surface, green, green);
        connect.setText(R.string.server_connect);
        connect.setTypeface(Typeface.DEFAULT_BOLD);
        connect.setOnClickListener(v -> submit(address.getText().toString(), error));
        address.setOnEditorActionListener((v, action, event) -> {
            if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    connect.performClick();
                }
                return true;
            }
            return action == EditorInfo.IME_ACTION_GO && connect.performClick();
        });
        column.addView(connect, row(10));
        return scroll;
    }

    private void submit(String raw, TextView error) {
        String origin = OriginPolicy.normalize(raw, debug);
        if (origin == null) {
            error.setVisibility(View.VISIBLE);
            error.post(() -> error.requestRectangleOnScreen(
                    new android.graphics.Rect(0, 0, error.getWidth(), error.getHeight())));
            return;
        }
        InputMethodManager ime = activity.getSystemService(InputMethodManager.class);
        if (ime != null) ime.hideSoftInputFromWindow(error.getWindowToken(), 0);
        onConnect.accept(origin);
    }

    private Button preset(int title, String origin, String current, int fill, int text,
                          int detail, int stroke, TextView error) {
        Button button = button(fill, text, stroke);
        button.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        String name = activity.getString(title);
        if (origin.equals(current)) name = activity.getString(R.string.server_current, name);
        SpannableStringBuilder lines = new SpannableStringBuilder(name);
        lines.setSpan(new StyleSpan(Typeface.BOLD), 0, lines.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        lines.append('\n');
        int start = lines.length();
        lines.append(origin.startsWith("https://") ? origin.substring(8) : origin);
        lines.setSpan(new RelativeSizeSpan(0.875f), start, lines.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        lines.setSpan(new ForegroundColorSpan(detail), start, lines.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        button.setText(lines);
        button.setOnClickListener(v -> submit(origin, error));
        return button;
    }

    private Button button(int fill, int text, int stroke) {
        Button button = new Button(activity);
        button.setAllCaps(false);
        button.setSingleLine(false);
        button.setEllipsize(null);
        button.setTextSize(16);
        button.setTextColor(text);
        button.setMinHeight(dp(52));
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x26000000 | (text & 0xffffff)),
                box(fill, stroke), null));
        button.setPadding(dp(16), dp(13), dp(16), dp(13));
        return button;
    }

    private GradientDrawable box(int fill, int stroke) {
        GradientDrawable box = new GradientDrawable();
        box.setCornerRadius(dp(14));
        box.setColor(fill);
        box.setStroke(dp(1), new ColorStateList(new int[][] {
                {android.R.attr.state_focused}, {}
        }, new int[] {stroke == green ? red : green, stroke}));
        return box;
    }

    private TextView label(int text, int size, int color) {
        TextView label = new TextView(activity);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private LinearLayout.LayoutParams row(int margin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = dp(margin);
        return params;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
