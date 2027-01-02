package app.codownloader;

import android.app.*;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.os.*;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;

/** The card "How to use it" (rule of 078, 31 Dec 2026: RULES/HOW_TO_USE_RULE.md). Made by jobs/HOW-TO-USE-IT/apply.py: change the words in texts.py, not here. */
public final class HowToUse {
  private static final int BG = 0xFF000000, CARD = 0xFF1C1C1C, INK = 0xFFFFFFFF, HEAD = 0xFFFFFFFF, BTN = 0xFFFFFFFF, BTNINK = 0xFF000000;
  static final String NAME = "CO-Downloader", WORDS = "# What it can do\n"
    + "Saves the sound (MP3) or the video behind a link on your phone. Only save what you are allowed to save.\n"
    + "# Save from a link\n"
    + "1. Press Get and paste a link, or use Share in the YouTube app and choose CO-Downloader.\n"
    + "2. Choose MP3 or Video, and the quality.\n"
    + "3. Press Download. For a playlist you can choose This one or Whole playlist.\n"
    + "# Save from a website\n"
    + "Press Browse, open a site or type an address, find the video, then press Download.\n"
    + "# Your downloads\n"
    + "Downloads shows each file with its progress. You can Pause, Resume, Retry, Open or Cancel. Hide only takes a finished one off the list, the file stays.\n"
    + "# Settings\n"
    + "Download on Wi-Fi only saves your mobile data. You can also choose the folders for MP3 and video files.\n"
    + "# If something does not work\n"
    + "A link fails again and again: open Settings, press Update engine, then Retry.\n"
    + "Nothing starts: check the internet, or switch Download on Wi-Fi only off.";
  private static Dialog open; private static Activity owner; private static boolean again, watching;
  private final Activity act;
  public HowToUse(Activity a) { act = a; }
  /** for the apps that are drawn as a web page */
  @android.webkit.JavascriptInterface public void open() { act.runOnUiThread(() -> show(act)); }

  private static int dp(Activity a, float n) { return Math.round(n * a.getResources().getDisplayMetrics().density); }
  private static TextView text(Activity a, String t, float sp, int ink, boolean bold) { TextView v = new TextView(a); v.setText(t); v.setTextColor(ink); v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp); v.setLineSpacing(0, 1.15f); if (bold) v.setTypeface(Typeface.DEFAULT, Typeface.BOLD); return v; }
  private static GradientDrawable box(Activity a, int c) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(dp(a, 14)); return g; }
  private static void head(View v) { if (Build.VERSION.SDK_INT >= 28) v.setAccessibilityHeading(true); }

  @SuppressWarnings("deprecation") public static void show(Activity a) {
    if (a.isFinishing() || open != null && open.isShowing()) return; watch(a);
    Dialog d = new Dialog(a, android.R.style.Theme_Black_NoTitleBar); d.setTitle("How to use it");
    LinearLayout all = new LinearLayout(a); all.setOrientation(LinearLayout.VERTICAL); all.setBackgroundColor(BG);
    all.setOnApplyWindowInsetsListener((v, i) -> { v.setPadding(i.getSystemWindowInsetLeft(), i.getSystemWindowInsetTop(), i.getSystemWindowInsetRight(), i.getSystemWindowInsetBottom()); return i.consumeSystemWindowInsets(); });
    LinearLayout top = new LinearLayout(a); top.setGravity(Gravity.CENTER_VERTICAL); top.setPadding(dp(a, 12), dp(a, 8), dp(a, 12), dp(a, 8));
    TextView back = text(a, "‹ Back", 16, BTNINK, true); back.setGravity(Gravity.CENTER); back.setMinHeight(dp(a, 48)); back.setPadding(dp(a, 16), 0, dp(a, 18), 0); back.setContentDescription("Back"); back.setFocusable(true);
    back.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55888888), box(a, BTN), null)); back.setOnClickListener(v -> close()); top.addView(back);
    TextView t = text(a, "How to use it", 20, INK, true); head(t); LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1); tl.leftMargin = dp(a, 14); top.addView(t, tl); all.addView(top);
    ScrollView s = new ScrollView(a); LinearLayout col = new LinearLayout(a); col.setOrientation(LinearLayout.VERTICAL); int side = Math.max(dp(a, 12), (a.getResources().getDisplayMetrics().widthPixels - dp(a, 640)) / 2); col.setPadding(side, 0, side, dp(a, 16));
    TextView n = text(a, NAME, 16, INK, true); n.setPadding(dp(a, 2), dp(a, 2), 0, dp(a, 8)); col.addView(n);
    for (String p : WORDS.split("\n# ")) { if (p.startsWith("# ")) p = p.substring(2); int i = p.indexOf('\n'); LinearLayout c = new LinearLayout(a); c.setOrientation(LinearLayout.VERTICAL); c.setBackground(box(a, CARD)); c.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 12));
      TextView h = text(a, p.substring(0, i), 16, HEAD, true); head(h); c.addView(h); for (String l : p.substring(i + 1).trim().split("\n")) { TextView x = text(a, l, 15, INK, false); x.setPadding(0, dp(a, 4), 0, 0); c.addView(x); }
      LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2); cl.bottomMargin = dp(a, 8); col.addView(c, cl); }
    s.addOnLayoutChangeListener((sv, x1, y1, x2, y2, o1, o2, o3, o4) -> { int m = Math.max(dp(a, 12), (x2 - x1 - dp(a, 640)) / 2); if (m != col.getPaddingLeft()) col.post(() -> col.setPadding(m, 0, m, dp(a, 16))); });
    s.addView(col); all.addView(s, new LinearLayout.LayoutParams(-1, 0, 1)); d.setContentView(all, new ViewGroup.LayoutParams(-1, -1));
    Window w = d.getWindow(); if (w != null) { w.setBackgroundDrawable(new ColorDrawable(BG)); w.setLayout(-1, -1); boolean light = ((BG >> 16 & 255) * 3 + (BG >> 8 & 255) * 6 + (BG & 255)) / 10 > 140;
      if (Build.VERSION.SDK_INT < 35) { w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS); boolean dark = light && Build.VERSION.SDK_INT < 26; w.setStatusBarColor(dark ? 0xFF000000 : BG); w.setNavigationBarColor(dark ? 0xFF000000 : BG); }
      if (light && Build.VERSION.SDK_INT >= 26) w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR); }
    open = d; owner = a; d.setOnDismissListener(x -> { if (open == x) { open = null; owner = null; } }); d.show();
  }
  private static void close() { Dialog d = open; open = null; owner = null; if (d != null) try { d.dismiss(); } catch (RuntimeException e) { } }

  /** Turning the phone makes a new window: the card comes back by itself. */
  private static void watch(Activity a) { if (watching) return; watching = true;
    a.getApplication().registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
      @Override public void onActivityDestroyed(Activity x) { if (x == owner) { again = x.isChangingConfigurations(); cls = x.getClass(); close(); } }
      @Override public void onActivityResumed(Activity x) { if (again && x.getClass() == cls) { again = false; show(x); } }
      private Class<?> cls;
      @Override public void onActivityCreated(Activity x, Bundle b) { } @Override public void onActivityStarted(Activity x) { } @Override public void onActivityPaused(Activity x) { } @Override public void onActivityStopped(Activity x) { } @Override public void onActivitySaveInstanceState(Activity x, Bundle b) { }
    }); }
}
