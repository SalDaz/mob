package local.lens.study;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.projection.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import java.util.Locale;
import javax.net.ssl.*;

class Link {
  boolean multi, automatic;
  final String ip, pin;
  String fingerprint;

  Link(String host, String code, String hash) {
    ip = host;
    pin = code;
    fingerprint = hash;
  }

  static String hash(X509Certificate crt) throws CertificateException {
    try {
      StringBuilder b = new StringBuilder();
      for (byte x : MessageDigest.getInstance("SHA-256").digest(crt.getEncoded()))
        b.append(String.format(Locale.US, "%02X", x));
      return b.toString();
    } catch (Exception e) {
      throw new CertificateException(e);
    }
  }

  String call(String path, byte[] data) throws Exception {
    return call(path, data, null);
  }

  String call(String path, byte[] data, java.util.function.Consumer<String> early)
      throws Exception {
    if (!ip.matches("(\\d{1,3}\\.){3}\\d{1,3}") || !pin.matches("(?:\\d{8}|[A-F0-9]{64})"))
      throw new IOException("Укажите IPv4 и 8 цифр кода.");
    SSLContext tls = SSLContext.getInstance("TLS");
    tls.init(
        null,
        new TrustManager[] {
          new X509TrustManager() {
            public X509Certificate[] getAcceptedIssuers() {
              return new X509Certificate[0];
            }

            public void checkClientTrusted(X509Certificate[] c, String t)
                throws CertificateException {
              throw new CertificateException();
            }

            public void checkServerTrusted(X509Certificate[] c, String t)
                throws CertificateException {
              String h = hash(c[0]);
              if (path.equals("verify") && fingerprint.isEmpty()) fingerprint = h;
              if (!h.equals(fingerprint)) throw new CertificateException("Сертификат изменён");
            }
          }
        },
        null);
    HttpsURLConnection conn =
        (HttpsURLConnection)
            new URL("https://" + ip + ":8765/" + path).openConnection(Proxy.NO_PROXY);
    conn.setSSLSocketFactory(tls.getSocketFactory());
    conn.setHostnameVerifier(
        (h, s) -> {
          try {
            return hash((X509Certificate) s.getPeerCertificates()[0]).equals(fingerprint);
          } catch (Exception e) {
            return false;
          }
        });
    conn.setConnectTimeout(6000);
    conn.setReadTimeout(145000);
    conn.setInstanceFollowRedirects(false);
    try {
      if (!path.equals("verify")) conn.setRequestProperty("X-Code", pin);
      if (path.equals("remember")) {
        conn.setRequestMethod("POST");
      }
      if (data != null) {
        if (multi) conn.setRequestProperty("X-Lens-Multi", "1");
        if (automatic) conn.setRequestProperty("X-Lens-Auto", "1");
        conn.setRequestProperty("X-Lens-Format", "parts");
        if (early != null) conn.setRequestProperty("X-Lens-Stream", "1");
        conn.setDoOutput(true);
        conn.setFixedLengthStreamingMode(data.length);
        conn.setRequestProperty("Content-Type", "image/png");
        try (OutputStream out = conn.getOutputStream()) {
          out.write(data);
        }
      }
      int response = conn.getResponseCode();
      if (response == 403) throw new IOException("Код устарел. Введите новый код с ноутбука.");
      if (response == 429) throw new IOException("Повторите попытку через минуту.");
      if (response != 200) throw new IOException("Ошибка сервера " + response);
      if (early != null
          && "application/x-ndjson"
              .equalsIgnoreCase(String.valueOf(conn.getContentType()).split(";")[0])) {
        try (InputStream in = conn.getInputStream()) {
          ByteArrayOutputStream frame = new ByteArrayOutputStream();
          int count = 0, n;
          byte[] buf = new byte[2048];
          while ((n = in.read(buf)) != -1) {
            if ((count += n) > 65536) throw new IOException("Слишком длинный ответ");
            for (int i = 0; i < n; i++) {
              if (buf[i] != '\n') {
                frame.write(buf[i]);
                continue;
              }
              String value = frame.toString("UTF-8");
              frame.reset();
              if (value.isEmpty()) continue;
              if (new org.json.JSONObject(value).optBoolean("pending")) early.accept(value);
              else return value;
            }
          }
          throw new IOException("Не удалось получить пояснение.");
        }
      }
      ByteArrayOutputStream result = new ByteArrayOutputStream();
      try (InputStream s = conn.getInputStream()) {
        byte[] buf = new byte[2048];
        int n;
        while ((n = s.read(buf)) != -1) {
          result.write(buf, 0, n);
          if (result.size() > 65536) throw new IOException("Слишком длинный ответ");
        }
      }
      return result.toString("UTF-8");
    } finally {
      conn.disconnect();
    }
  }

  static String error(Exception e) {
    return e instanceof SSLException
        ? "Проверьте адрес и введите новый код с ноутбука."
        : e instanceof ConnectException || e instanceof java.net.SocketTimeoutException
            ? "Нет связи. Проверьте IP, сеть и брандмауэр."
            : e.getMessage() == null ? "Ошибка связи" : e.getMessage();
  }
}

public class Main extends Activity {
  LinearLayout box;
  EditText ip, code;
  TextView state;
  Button start, permission;
  String known = "";
  Link paired;
  final int green = 0xff125449, ink = 0xff172e2d;

  int dp(int n) {
    return (int) (n * getResources().getDisplayMetrics().density);
  }

  <T extends View> T add(T v, int margin, int height) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, height);
    p.topMargin = dp(margin);
    box.addView(v, p);
    return v;
  }

  TextView label(String s, int size, int m, int color) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setLineSpacing(dp(2), 1);
    return add(t, m, -2);
  }

  Button button(String s, boolean primary) {
    Button b = new Button(this);
    b.setAllCaps(false);
    b.setText(s);
    b.setTextSize(16);
    b.setTextColor(primary ? Color.WHITE : green);
    GradientDrawable g = new GradientDrawable();
    g.setColor(primary ? green : 0xffdcece6);
    g.setCornerRadius(dp(15));
    b.setBackground(g);
    return add(b, 12, dp(54));
  }

  EditText field(String hint, int type) {
    EditText t = new EditText(this);
    t.setHint(hint);
    t.setSingleLine(true);
    t.setInputType(type);
    t.setTextColor(ink);
    t.setHintTextColor(0xff697976);
    return add(t, 2, dp(52));
  }

  Switch automatic, area, remember, multi;
  String saved = "", savedHash = "";
  Button forget;

  Switch option(String text, boolean checked) {
    Switch t = new Switch(this);
    t.setText(text);
    t.setTextSize(16);
    t.setTextColor(ink);
    t.setChecked(checked);
    return add(t, 0, dp(45));
  }

  TextView tab(LinearLayout head, String label, Class<?> target) {
    TextView v = new TextView(this);
    v.setText(label);
    v.setTextColor(green);
    v.setGravity(Gravity.CENTER);
    v.setTextSize(14);
    v.setTypeface(Typeface.DEFAULT_BOLD);
    Appearance.shape(v, 0xffdcece6, 13);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1);
    lp.leftMargin = dp(6);
    head.addView(v, lp);
    v.setOnClickListener(x -> startActivity(new Intent(this, target)));
    return v;
  }

  public void onCreate(Bundle s) {
    super.onCreate(s);
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(0xfff5f8f4);
    box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(box);
    setContentView(scroll);
    scroll.setOnApplyWindowInsetsListener(
        (v, i) -> {
          box.setPadding(
              dp(20),
              dp(12) + i.getSystemWindowInsetTop(),
              dp(20),
              dp(22) + i.getSystemWindowInsetBottom());
          return i;
        });
    LinearLayout head = add(new LinearLayout(this), 0, dp(50));
    head.setGravity(Gravity.CENTER_VERTICAL);
    TextView name = new TextView(this);
    name.setText("Линза");
    name.setTextSize(24);
    name.setTextColor(green);
    name.setTypeface(Typeface.DEFAULT_BOLD);
    head.addView(name, new LinearLayout.LayoutParams(0, -2, 0.85f));
    tab(head, "История", History.class);
    tab(head, "Внешний вид", Appearance.class);
    label("Ноутбук", 20, 16, ink).setTypeface(Typeface.DEFAULT_BOLD);
    ip =
        field(
            "IP-адрес ноутбука",
            android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
    code = field("Код из 8 цифр", 2);
    code.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(8)});
    ip.setText(getPreferences(0).getString("ip", ""));
    String record = Vault.get(this, "pair");
    if (record.matches("[A-F0-9]{128}")) {
      savedHash = record.substring(0, 64);
      saved = record.substring(64);
      code.setHint("Сохранено • код не нужен");
    }
    Uri u = getIntent().getData();
    if (u != null
        && u.isHierarchical()
        && "lensqr".equals(u.getScheme())
        && "pair".equals(u.getHost())) {
      ip.setText(u.getQueryParameter("ip"));
      code.setText(u.getQueryParameter("code"));
      String h = u.getQueryParameter("hash");
      if (h != null && h.matches("[A-F0-9]{64}")) known = h;
    }
    remember = option("Запомнить ноутбук", !saved.isEmpty());
    label("Снимок и ответы", 20, 13, ink).setTypeface(Typeface.DEFAULT_BOLD);
    area = option("Выделить область", getPreferences(0).getBoolean("region", false));
    multi = option("Несколько вопросов", getPreferences(0).getBoolean("multi", false));
    automatic = option("Автообнаружение", false);
    automatic.setOnCheckedChangeListener(
        (v, on) -> {
          if (on) area.setChecked(true);
          area.setEnabled(!on);
        });
    permission = button("Разрешить показ поверх окон", false);
    permission.setOnClickListener(v -> overlay());
    start = button("Подключиться", true);
    start.setOnClickListener(v -> connect());
    button("Остановить захват", false)
        .setOnClickListener(
            v -> {
              stopService(new Intent(this, Capture.class));
              state.setText("Захват остановлен");
            });
    state =
        label(
            "Нажмите «?» для ответа или удерживайте для повторного просмотра. В мини-режиме видна"
                + " только метка варианта.",
            15,
            14,
            green);
    label(
        "Кадр отправляется на ноутбук. В облачном режиме текст и фрагменты материалов получит"
            + " OpenAI. Автообнаружение включается на один сеанс.",
        14,
        12,
        ink);
    forget = button("Забыть ноутбук", false);
    forget.setVisibility(saved.isEmpty() ? View.GONE : View.VISIBLE);
    forget.setOnClickListener(
        v -> {
          stopService(new Intent(this, Capture.class));
          clearPair();
          code.setText("");
          remember.setChecked(false);
          getPreferences(0).edit().remove("ip").apply();
          ip.setText("");
          state.setText("Ноутбук удалён. Доступ можно отозвать в окне на ПК.");
        });
  }

  void clearPair() {
    Vault.forget(this, "pair");
    saved = savedHash = "";
    forget.setVisibility(View.GONE);
    code.setHint("Код из 8 цифр");
  }

  protected void onResume() {
    super.onResume();
    permission.setVisibility(Settings.canDrawOverlays(this) ? View.GONE : View.VISIBLE);
  }

  void overlay() {
    if (Settings.canDrawOverlays(this)) {
      state.setText("Показ поверх окон разрешён");
      return;
    }
    startActivity(
        new Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
  }

  void connect() {
    if (!Settings.canDrawOverlays(this)) {
      overlay();
      return;
    }
    if (Build.VERSION.SDK_INT >= 33
        && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0
        && !getPreferences(0).getBoolean("asked", false)) {
      getPreferences(0).edit().putBoolean("asked", true).apply();
      requestPermissions(new String[] {"android.permission.POST_NOTIFICATIONS"}, 5);
      return;
    }
    String input = code.getText().toString().trim();
    boolean useSaved = input.isEmpty() && !saved.isEmpty();
    Link link =
        new Link(
            ip.getText().toString().trim(), useSaved ? saved : input, useSaved ? savedHash : known);
    known = "";
    test(link, link.fingerprint.isEmpty());
  }

  public void onRequestPermissionsResult(int id, String[] names, int[] result) {
    super.onRequestPermissionsResult(id, names, result);
    if (id == 5) connect();
  }

  void test(Link link, boolean verify) {
    start.setEnabled(false);
    state.setText("Проверяем соединение…");
    new Thread(
            () -> {
              try {
                String msg = link.call(verify ? "verify" : "ready", null);
                runOnUiThread(
                    () -> {
                      if (isFinishing() || isDestroyed()) return;
                      start.setEnabled(true);
                      if (verify) {
                        new AlertDialog.Builder(this)
                            .setTitle("Сверьте отпечаток")
                            .setMessage(
                                "На ноутбуке должно быть указано\n\n"
                                    + link.fingerprint.substring(0, 12)
                                    + "\n\nПродолжайте только при совпадении.")
                            .setPositiveButton("Совпадает", (d, w) -> test(link, false))
                            .setNegativeButton("Отмена", null)
                            .show();
                        return;
                      }
                      state.setText(msg);
                      String warning =
                          automatic.isChecked()
                              ? "\n\n"
                                    + "Автообнаружение отправляет изменившуюся область на ноутбук"
                                    + " без нажатия. Облачные запросы платные. Выберите одно"
                                    + " приложение. Нажмите «А» для паузы."
                              : "";
                      new AlertDialog.Builder(this)
                          .setTitle("Режим обработки")
                          .setMessage(msg + warning)
                          .setPositiveButton("Начать", (d, w) -> begin(link))
                          .setNegativeButton("Отмена", null)
                          .show();
                    });
              } catch (Exception e) {
                runOnUiThread(
                    () -> {
                      state.setText(Link.error(e));
                      start.setEnabled(true);
                    });
              }
            })
        .start();
  }

  void begin(Link link) {
    boolean keep = remember.isChecked();
    start.setEnabled(false);
    new Thread(
            () -> {
              try {
                String token =
                    keep ? (link.pin.length() == 64 ? link.pin : link.call("remember", null)) : "";
                if (keep && !token.matches("[A-F0-9]{64}"))
                  throw new IOException("Обновите Линзу на ПК или отключите запоминание.");
                if (keep) Vault.put(this, "pair", link.fingerprint + token);
                runOnUiThread(
                    () -> {
                      if (isFinishing() || isDestroyed()) return;
                      start.setEnabled(true);
                      if (keep) {
                        savedHash = link.fingerprint;
                        saved = token;
                        forget.setVisibility(View.VISIBLE);
                        code.setText("");
                        code.setHint("Сохранено • код не нужен");
                      } else clearPair();
                      getPreferences(0)
                          .edit()
                          .putString("ip", link.ip)
                          .putBoolean("region", area.isChecked() && !automatic.isChecked())
                          .putBoolean("multi", multi.isChecked())
                          .apply();
                      paired = link;
                      stopService(new Intent(this, Capture.class));
                      startActivityForResult(
                          getSystemService(MediaProjectionManager.class)
                              .createScreenCaptureIntent(),
                          7);
                    });
              } catch (Exception e) {
                runOnUiThread(
                    () -> {
                      state.setText(Link.error(e));
                      start.setEnabled(true);
                    });
              }
            })
        .start();
  }

  protected void onActivityResult(int req, int result, Intent data) {
    super.onActivityResult(req, result, data);
    if (req == 7 && result == RESULT_OK && data != null && paired != null) {
      startForegroundService(
          new Intent(this, Capture.class)
              .putExtra("multi", multi.isChecked())
              .putExtra("region", area.isChecked())
              .putExtra("auto", automatic.isChecked())
              .putExtra("data", data)
              .putExtra("ip", paired.ip)
              .putExtra("code", paired.pin)
              .putExtra("hash", paired.fingerprint));
      state.setText(
          area.isChecked()
              ? "Откройте вопрос и нажмите «?» для выделения области."
              : "Перейдите к вопросу и нажмите «?».");
    }
  }
}
