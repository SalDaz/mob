package local.lens.study;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

public class History extends Activity {
  LinearLayout list;
  EditText filter;
  JSONArray data;

  int dp(int n) {
    return Appearance.dp(this, n);
  }

  TextView label(LinearLayout parent, String s, int size, boolean bold) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextColor(Appearance.INK);
    t.setTextSize(size);
    if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
    t.setPadding(dp(10), dp(7), dp(10), dp(7));
    parent.addView(t, -1, -2);
    return t;
  }

  public void onCreate(Bundle state) {
    super.onCreate(state);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    LinearLayout page = new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    page.setBackgroundColor(0xfff5f8f4);
    page.setOnApplyWindowInsetsListener(
        (v, i) -> {
          page.setPadding(
              dp(16),
              dp(14) + i.getSystemWindowInsetTop(),
              dp(16),
              dp(12) + i.getSystemWindowInsetBottom());
          return i;
        });
    setContentView(page);
    LinearLayout top = new LinearLayout(this);
    top.setGravity(Gravity.CENTER_VERTICAL);
    page.addView(top, -1, dp(54));
    TextView back = label(top, "‹  История", 24, true);
    back.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
    back.setOnClickListener(v -> finish());
    TextView clear = label(top, "Очистить", 15, true);
    clear.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
    clear.setTextColor(0xff9a3430);
    clear.setOnClickListener(
        v ->
            new AlertDialog.Builder(this)
                .setTitle("Удалить все записи?")
                .setPositiveButton(
                    "Удалить",
                    (d, w) -> {
                      Vault.forget(this, "answers");
                      reload();
                    })
                .setNegativeButton("Отмена", null)
                .show());
    Switch enabled = new Switch(this);
    enabled.setText("Сохранять на телефоне");
    enabled.setTextColor(Appearance.INK);
    enabled.setTextSize(16);
    enabled.setPadding(dp(10), 0, dp(9), 0);
    enabled.setChecked(Vault.prefs(this).getBoolean("history", false));
    enabled.setOnCheckedChangeListener(
        (v, b) -> Vault.prefs(this).edit().putBoolean("history", b).apply());
    page.addView(enabled, -1, dp(48));
    label(
        page,
        "До 60 вопросов и ответов без снимков. Нажмите на запись, чтобы открыть её.",
        14,
        false);
    filter = new EditText(this);
    filter.setHint("Поиск по вопросам и ответам");
    filter.setSingleLine();
    filter.setTextSize(16);
    page.addView(filter, -1, dp(56));
    ScrollView scroll = new ScrollView(this);
    page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    list = new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(list);
    filter.addTextChangedListener(
        new TextWatcher() {
          public void beforeTextChanged(CharSequence s, int a, int b, int c) {}

          public void onTextChanged(CharSequence s, int a, int b, int c) {}

          public void afterTextChanged(Editable s) {
            render();
          }
        });
  }

  public void onResume() {
    super.onResume();
    reload();
  }

  void reload() {
    try {
      data = new JSONArray(Vault.get(this, "answers"));
    } catch (Exception e) {
      data = new JSONArray();
    }
    render();
  }

  void render() {
    if (data == null) return;
    list.removeAllViews();
    String query = filter.getText().toString().toLowerCase(Locale.ROOT).trim();
    for (int i = 0; i < data.length(); i++) {
      JSONObject row = data.optJSONObject(i);
      if (row == null) continue;
      String q = row.optString("question"),
          a = row.optString("brief"),
          more = row.optString("explanation"),
          sources = row.optString("sources");
      if (!(q + " " + a + " " + more + " " + sources).toLowerCase(Locale.ROOT).contains(query))
        continue;
      LinearLayout box = new LinearLayout(this);
      box.setOrientation(LinearLayout.VERTICAL);
      box.setPadding(dp(6), dp(6), dp(6), dp(6));
      Appearance.shape(box, Color.WHITE, 16);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
      lp.topMargin = dp(12);
      list.addView(box, lp);
      label(
              box,
              android.text.format.DateFormat.format("dd.MM.yyyy    HH:mm", row.optLong("time"))
                  .toString(),
              13,
              false)
          .setTextColor(Appearance.GREEN);
      TextView question = label(box, q, 15, false);
      question.setMaxLines(3);
      question.setEllipsize(TextUtils.TruncateAt.END);
      label(box, a, 17, true).setTextColor(Appearance.GREEN);
      box.setOnClickListener(
          v ->
              new AlertDialog.Builder(this)
                  .setTitle("Ответ")
                  .setMessage(
                      q + "\n\n" + a + "\n\n" + more + (sources.isEmpty() ? "" : "\n\n" + sources))
                  .setPositiveButton(
                      "Копировать",
                      (d, w) ->
                          getSystemService(android.content.ClipboardManager.class)
                              .setPrimaryClip(ClipData.newPlainText("Линза", a)))
                  .setNegativeButton("Закрыть", null)
                  .show());
    }
    if (list.getChildCount() == 0)
      label(
          list,
          data.length() == 0 ? "Здесь появятся сохранённые ответы." : "Совпадений нет",
          16,
          false);
  }
}
