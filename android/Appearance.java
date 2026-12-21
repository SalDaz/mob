package local.lens.study;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;

public class Appearance extends Activity {
  static final String NAME = "display";
  static final int GREEN = 0xff125449, INK = 0xff152f2d, SOFT = 0xffdfece6;
  static final String[] PLACES = {"Авто", "Сверху", "Снизу"};

  static int dp(Context c, int value) {
    return Math.round(value * c.getResources().getDisplayMetrics().density);
  }

  static void shape(View view, int color, int radius) {
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(color);
    bg.setCornerRadius(dp(view.getContext(), radius));
    view.setBackground(bg);
  }

  static void applyIcon(TextView t, SharedPreferences pref) {
    int size = pref.getInt("diameter", 38);
    shape(t, 0xff104d46, 60);
    t.setGravity(Gravity.CENTER);
    t.setIncludeFontPadding(false);
    t.setTypeface(Typeface.DEFAULT_BOLD);
    t.setTextColor(0xffdcffbf);
    t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, size * 0.56f);
    t.setAlpha(pref.getInt("opacity", 65) / 100f);
  }

  static int background(SharedPreferences pref) {
    int color = pref.getInt("light", 0) == 0 ? 0x103c37 : 0xfcfffc;
    return color | (Math.round((100 - pref.getInt("transparency", 10)) * 2.55f) << 24);
  }

  static void contrast(TextView t, SharedPreferences pref) {
    if (pref.getInt("transparency", 10) >= 35)
      t.setShadowLayer(
          dp(t.getContext(), 3), 0, 1, pref.getInt("light", 0) == 0 ? 0xff000000 : 0xffffffff);
    else t.setShadowLayer(0, 0, 0, 0);
  }

  static final int[] DELAY = {0, 5, 10, 20};

  static int width(SharedPreferences pref) {
    return pref.getInt("width", 100);
  }

  static int radius(SharedPreferences pref) {
    return pref.getInt("radius", 18);
  }

  static int foreground(SharedPreferences pref) {
    return pref.getInt("light", 0) == 0 ? 0xfffafffb : INK;
  }

  static int highlight(SharedPreferences pref) {
    return pref.getInt("light", 0) == 0 ? 0xffceffa5 : GREEN;
  }

  SharedPreferences pref;
  LinearLayout root, preview;
  TextView sample, icon, sub;

  int dp(int n) {
    return dp(this, n);
  }

  <T extends View> T put(LinearLayout group, T v, int width, int height, int margin) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
    p.topMargin = dp(margin);
    group.addView(v, p);
    return v;
  }

  TextView text(LinearLayout group, String s, int size, int color, int margin, boolean bold) {
    TextView v = new TextView(this);
    v.setText(s);
    v.setTextColor(color);
    v.setTextSize(size);
    if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
    return put(group, v, -1, -2, margin);
  }

  void refresh() {
    sample.setText(pref.getInt("expanded", 0) == 2 ? "Б" : "Б. Канберра");
    applyIcon(icon, pref);
    int w = dp(pref.getInt("diameter", 38));
    icon.setLayoutParams(new LinearLayout.LayoutParams(w, w));
    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) preview.getLayoutParams();
    lp.weight = width(pref) / 100f;
    preview.setLayoutParams(lp);
    shape(preview, background(pref), radius(pref));
    contrast(sample, pref);
    contrast(sub, pref);
    sample.setTextColor(foreground(pref));
    sample.setTextSize(pref.getInt("font", 17));
    sub.setTextColor(foreground(pref));
    sub.setTextSize(pref.getInt("font", 17) - 2);
    sub.setVisibility(pref.getInt("expanded", 0) == 1 ? View.VISIBLE : View.GONE);
  }

  void slider(String key, String label, int lo, int hi, int step, int def, String suffix) {
    TextView title = text(root, "", 15, INK, 13, true);
    SeekBar bar = put(root, new SeekBar(this), -1, dp(38), 2);
    bar.setProgressTintList(android.content.res.ColorStateList.valueOf(GREEN));
    bar.setThumbTintList(android.content.res.ColorStateList.valueOf(GREEN));
    int initial = pref.getInt(key, def);
    bar.setMax((hi - lo) / step);
    bar.setProgress((initial - lo) / step);
    bar.setContentDescription(label);
    title.setText(label + "   " + initial + suffix);
    bar.setOnSeekBarChangeListener(
        new SeekBar.OnSeekBarChangeListener() {
          public void onStartTrackingTouch(SeekBar s) {}

          public void onStopTrackingTouch(SeekBar s) {}

          public void onProgressChanged(SeekBar s, int value, boolean fromUser) {
            if (!fromUser) return;
            int n = lo + step * value;
            title.setText(label + "   " + n + suffix);
            pref.edit().putInt(key, n).apply();
            refresh();
          }
        });
  }

  void choose(String key, String label, String... names) {
    text(root, label, 15, INK, 15, true);
    LinearLayout row = put(root, new LinearLayout(this), -1, dp(46), 7);
    TextView[] buttons = new TextView[names.length];
    Runnable update =
        () -> {
          for (int j = 0; j < buttons.length; j++) {
            boolean active = j == pref.getInt(key, 0);
            buttons[j].setSelected(active);
            buttons[j].setTextColor(active ? Color.WHITE : GREEN);
            shape(buttons[j], active ? GREEN : SOFT, 12);
          }
        };
    for (int i = 0; i < names.length; i++) {
      int j = i;
      TextView t = new TextView(this);
      buttons[i] = t;
      t.setText(names[i]);
      t.setTextSize(14);
      t.setGravity(Gravity.CENTER);
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
      if (i != 0) p.leftMargin = dp(6);
      row.addView(t, p);
      t.setOnClickListener(
          v -> {
            pref.edit().putInt(key, j).apply();
            update.run();
            refresh();
          });
    }
    update.run();
  }

  public void onCreate(Bundle state) {
    super.onCreate(state);
    pref = getSharedPreferences(NAME, MODE_PRIVATE);
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    LinearLayout page = new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    page.setBackgroundColor(0xfff5f8f4);
    setContentView(page);
    page.setOnApplyWindowInsetsListener(
        (v, i) -> {
          page.setPadding(
              dp(20),
              dp(6) + i.getSystemWindowInsetTop(),
              dp(20),
              dp(6) + i.getSystemWindowInsetBottom());
          return i;
        });
    LinearLayout header = put(page, new LinearLayout(this), -1, dp(50), 0);
    TextView h = text(header, "Внешний вид", 23, INK, 0, true);
    h.setGravity(Gravity.CENTER_VERTICAL);
    h.setLayoutParams(new LinearLayout.LayoutParams(0, -1, 1));
    TextView done = text(header, "Готово", 16, GREEN, 0, true);
    done.setGravity(Gravity.CENTER);
    done.setLayoutParams(new LinearLayout.LayoutParams(dp(80), -1));
    done.setOnClickListener(v -> finish());
    LinearLayout demo = put(page, new LinearLayout(this), -1, -2, 8);
    demo.setGravity(Gravity.CENTER_VERTICAL);
    demo.setPadding(dp(9), dp(10), dp(3), dp(10));
    demo.setWeightSum(1f);
    GradientDrawable wallpaper =
        new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, new int[] {0xffbccac9, 0xffdce6f2, 0xffb6d7ca});
    wallpaper.setCornerRadius(dp(18));
    demo.setBackground(wallpaper);
    preview = new LinearLayout(this);
    preview.setOrientation(LinearLayout.VERTICAL);
    preview.setPadding(dp(14), dp(13), dp(14), dp(13));
    demo.addView(preview, new LinearLayout.LayoutParams(0, -2, 1));
    sample = text(preview, "Б. Канберра", 17, INK, 0, true);
    sub = text(preview, "Столица Австралии", 15, INK, 4, false);
    sub.setMaxLines(2);
    sample.setMaxLines(2);
    LinearLayout slot = new LinearLayout(this);
    slot.setGravity(Gravity.CENTER);
    demo.addView(slot, dp(64), dp(62));
    icon = new TextView(this);
    icon.setText("?");
    slot.addView(icon);
    refresh();
    ScrollView scroll = new ScrollView(this);
    page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(root);
    text(root, "Окно ответа", 19, GREEN, 16, true);
    slider("transparency", "Прозрачность фона", 0, 100, 5, 10, "%");
    slider("width", "Ширина окна", 65, 100, 5, 100, "%");
    slider("font", "Размер текста", 13, 25, 1, 17, "");
    choose("light", "Тема", "Тёмная", "Светлая");
    choose("place", "Положение", PLACES);
    choose("expanded", "Показывать сразу", "Кратко", "Подробно", "Мини");
    choose("timeout", "Скрывать автоматически", "Нет", "5 с", "10 с", "20 с");
    slider("radius", "Скругление углов", 0, 28, 2, 18, " dp");
    text(
        root,
        "Тяните за полоску вверху окна, чтобы переместить ответ. Удерживайте «?» для повторного"
            + " просмотра.",
        14,
        0xff465e59,
        8,
        false);
    text(root, "Плавающая кнопка", 19, GREEN, 20, true);
    slider("diameter", "Размер кнопки", 28, 60, 2, 38, " dp");
    slider("opacity", "Непрозрачность кнопки", 20, 100, 5, 65, "%");
    text(
        root,
        "Изменения сохраняются сразу. Чтобы переместить кнопку, перетащите её.",
        14,
        0xff465e59,
        9,
        false);
    TextView reset = text(root, "Вернуть исходные настройки", 15, GREEN, 15, true);
    reset.setGravity(Gravity.CENTER);
    reset.setMinHeight(dp(49));
    shape(reset, SOFT, 14);
    reset.setOnClickListener(
        v -> {
          pref.edit().clear().apply();
          recreate();
        });
    root.setPadding(0, 0, 0, dp(16));
  }
}
