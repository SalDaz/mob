package local.lens.study;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;

public class Capture extends Service {
  Handler main = new Handler(Looper.getMainLooper());
  MediaProjection projection;
  VirtualDisplay display;
  ImageReader reader;
  WindowManager wm;
  TextView bubble;
  LinearLayout card;
  SharedPreferences prefs;
  Answer previous, current;
  boolean expanded;
  WindowManager.LayoutParams pos;
  Link link;
  boolean waitingFrame, partial, regionMode, autoMode, paused, polling, dragging;
  boolean mini;
  Rect crop;
  RegionPicker picker;
  int cropWidth, cropHeight;
  int[] previousPixels, candidate;

  String iconText() {
    return autoMode && crop != null ? (paused ? "Ⅱ" : "А") : "?";
  }

  void iconReady() {
    busy = false;
    bubble.setText(iconText());
    bubble.setVisibility(View.VISIBLE);
  }

  final Runnable tick =
      new Runnable() {
        public void run() {
          if (ended || !autoMode) return;
          if (!paused && !busy && !dragging && card == null && crop != null && picker == null)
            startShot(true);
          main.postDelayed(this, 1450);
        }
      };

  void startShot(boolean automatic) {
    polling = automatic;
    requested = SystemClock.elapsedRealtime();
    partial = false;
    busy = true;
    bubble.setVisibility(View.INVISIBLE);
    Choreographer.getInstance()
        .postFrameCallback(
            time -> Choreographer.getInstance().postFrameCallback(next -> requestFrame()));
  }

  void discardPicker() {
    if (picker == null) return;
    if (picker.isAttachedToWindow()) wm.removeView(picker);
    picker = null;
  }

  void changeRegion() {
    if (busy) return;
    hide();
    crop = null;
    previousPixels = candidate = null;
    paused = false;
    bubble.setText("?");
    startShot(false);
  }

  void selectRegion(Bitmap b) {
    bubble.setVisibility(View.INVISIBLE);
    picker =
        new RegionPicker(
            this,
            b,
            r -> {
              discardPicker();
              if (r == null) {
                b.recycle();
                iconReady();
                return;
              }
              crop = r;
              cropWidth = b.getWidth();
              cropHeight = b.getHeight();
              previousPixels = candidate = null;
              submit(b);
            });
    WindowManager.LayoutParams p = params(-1, -1);
    p.flags |= WindowManager.LayoutParams.FLAG_SECURE;
    try {
      wm.addView(picker, p);
    } catch (Exception e) {
      discardPicker();
      b.recycle();
      stopSelf();
    }
  }

  int[] pixels(Bitmap b) {
    Bitmap small = Bitmap.createScaledBitmap(b, 128, 96, true);
    int[] result = new int[128 * 96];
    small.getPixels(result, 0, 128, 0, 0, 128, 96);
    if (small != b) small.recycle();
    return result;
  }

  boolean similar(int[] a, int[] b) {
    if (a == null || b == null) return false;
    int count = 0;
    for (int i = 0; i < a.length; i++) {
      if (Math.abs(Color.green(a[i]) - Color.green(b[i])) > 30 && ++count > 18) return false;
    }
    return true;
  }

  void submit(Bitmap source) {
    if (crop != null && (source.getWidth() != cropWidth || source.getHeight() != cropHeight)) {
      crop = null;
      previousPixels = candidate = null;
      if (polling) {
        source.recycle();
        iconReady();
        Toast.makeText(this, "Экран изменился. Выберите область заново.", Toast.LENGTH_LONG).show();
        return;
      }
      selectRegion(source);
      return;
    }
    final Bitmap b =
        crop == null
            ? source
            : Bitmap.createBitmap(source, crop.left, crop.top, crop.width(), crop.height());
    if (source != b) source.recycle();
    if (autoMode) {
      int[] now = pixels(b);
      if (polling) {
        if (paused || similar(now, previousPixels)) {
          candidate = null;
          b.recycle();
          iconReady();
          return;
        }
        if (!similar(now, candidate)) {
          candidate = now;
          b.recycle();
          iconReady();
          return;
        }
      }
      previousPixels = now;
      candidate = null;
    }
    bubble.setVisibility(View.VISIBLE);
    bubble.setText("…");
    link.automatic = polling;
    new Thread(
            () -> {
              try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                b.compress(Bitmap.CompressFormat.PNG, 100, bytes);
                if (ended) return;
                sentAt = SystemClock.elapsedRealtime();
                String res =
                    link.call("ask", bytes.toByteArray(), v -> main.post(() -> receive(v, true)));
                if (ended) return;
                if (res.equals("SKIP")) {
                  main.post(
                      () -> {
                        if (!ended) iconReady();
                      });
                  return;
                }
                if (res.startsWith("{"))
                  try {
                    Vault.saveAnswer(this, res);
                  } catch (Exception err) {
                    main.post(
                        () ->
                            Toast.makeText(this, "История не сохранена", Toast.LENGTH_SHORT)
                                .show());
                  }
                main.post(() -> receive(res, false));
              } catch (Exception e) {
                main.post(
                    () -> {
                      if (ended) return;
                      if (autoMode) paused = true;
                      if (partial) {
                        iconReady();
                        partial = false;
                        previous.more = "Пояснение недоступно.";
                        if (current != null) render();
                      } else show(Link.error(e));
                    });
              } finally {
                b.recycle();
              }
            })
        .start();
  }

  int dragX = -1, dragY = -1;
  long requested, frameAt, sentAt;
  final Runnable autoClose = () -> hide();
  final Runnable noImage =
      () -> {
        if (waitingFrame && !this.ended) grab(8);
      };

  void resetTimer() {
    main.removeCallbacks(autoClose);
    int seconds = Appearance.DELAY[prefs.getInt("timeout", 0)];
    if (autoMode && seconds == 0) seconds = 7;
    if (seconds > 0 && !busy && card != null) main.postDelayed(autoClose, seconds * 1000L);
  }

  void watchFrame() {
    reader.setOnImageAvailableListener(
        r -> {
          if (r == reader && waitingFrame && !this.ended) grab(0);
        },
        main);
    display.setSurface(reader.getSurface());
  }

  void requestFrame() {
    if (ended) return;
    try {
      waitingFrame = true;
      watchFrame();
      main.postDelayed(noImage, 1500);
    } catch (Exception e) {
      stopSelf();
    }
  }

  boolean busy;
  volatile boolean ended;

  public IBinder onBind(Intent i) {
    return null;
  }

  int dp(int n) {
    return (int) (getResources().getDisplayMetrics().density * n);
  }

  Point size() {
    Point p = new Point();
    wm.getDefaultDisplay().getRealSize(p);
    return p;
  }

  WindowManager.LayoutParams params(int w, int h) {
    WindowManager.LayoutParams p =
        new WindowManager.LayoutParams(
            w,
            h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT);
    p.gravity = Gravity.TOP | Gravity.LEFT;
    return p;
  }

  void style(View t, int c, int radius) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(c);
    g.setCornerRadius(dp(radius));
    t.setBackground(g);
    t.setElevation(dp(4));
  }

  public int onStartCommand(Intent i, int flags, int start) {
    if (i == null || "stop".equals(i.getAction())) {
      stopSelf();
      return START_NOT_STICKY;
    }
    if (projection != null) {
      if ("crop".equals(i.getAction())) changeRegion();
      return START_NOT_STICKY;
    }
    if ("crop".equals(i.getAction())) {
      stopSelf();
      return START_NOT_STICKY;
    }
    autoMode = i.getBooleanExtra("auto", false);
    regionMode = autoMode || i.getBooleanExtra("region", false);
    try {
      NotificationManager nm = getSystemService(NotificationManager.class);
      nm.createNotificationChannel(
          new NotificationChannel("lens", "Захват экрана", NotificationManager.IMPORTANCE_LOW));
      PendingIntent pi =
          PendingIntent.getService(
              this,
              0,
              new Intent(this, Capture.class).setAction("stop"),
              PendingIntent.FLAG_IMMUTABLE);
      Notification.Builder notif =
          new Notification.Builder(this, "lens")
              .setSmallIcon(R.drawable.logo)
              .setContentTitle(autoMode ? "Линза • автообнаружение" : "Линза • ручной захват")
              .setContentText(
                  autoMode
                      ? "А — пауза или продолжение. Обработка выделенной области."
                      : "Снимок только по нажатию «?»")
              .setOngoing(true);
      if (regionMode)
        notif.addAction(
            new Notification.Action.Builder(
                    null,
                    "Новая область",
                    PendingIntent.getService(
                        this,
                        1,
                        new Intent(this, Capture.class).setAction("crop"),
                        PendingIntent.FLAG_IMMUTABLE))
                .build());
      startForeground(
          7,
          notif.addAction(new Notification.Action.Builder(null, "Остановить", pi).build()).build());
      link = new Link(i.getStringExtra("ip"), i.getStringExtra("code"), i.getStringExtra("hash"));
      link.multi = i.getBooleanExtra("multi", false);
      wm = getSystemService(WindowManager.class);
      projection =
          getSystemService(MediaProjectionManager.class)
              .getMediaProjection(Activity.RESULT_OK, (Intent) i.getParcelableExtra("data"));
      projection.registerCallback(
          new MediaProjection.Callback() {
            public void onStop() {
              stopSelf();
            }

            public void onCapturedContentResize(int w, int h) {
              if (!ended
                  && reader != null
                  && w > 0
                  && h > 0
                  && (w != reader.getWidth() || h != reader.getHeight())) {
                try {
                  resize(w, h);
                } catch (Exception e) {
                  stopSelf();
                }
              }
            }
          },
          main);
      Point p = size();
      resize(p.x, p.y);
      attachButton();
      if (autoMode) main.postDelayed(tick, 1450);
    } catch (Exception e) {
      Toast.makeText(this, "Не удалось включить захват. Проверьте разрешения.", Toast.LENGTH_LONG)
          .show();
      stopSelf();
    }
    return START_NOT_STICKY;
  }

  void resize(int w, int h) {
    if (picker != null) {
      discardPicker();
      iconReady();
    }
    ImageReader old = reader;
    reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3);
    int dpi = getResources().getDisplayMetrics().densityDpi;
    if (display == null)
      display =
          projection.createVirtualDisplay(
              "Lens", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, null, null, main);
    else {
      display.resize(w, h, dpi);
      if (waitingFrame) watchFrame();
    }
    if (old != null) old.close();
  }

  public void onConfigurationChanged(android.content.res.Configuration c) {
    super.onConfigurationChanged(c);
    if (bubble != null && prefs != null) {
      layoutIcon();
      if (current != null) render();
    }
    if (display != null && Build.VERSION.SDK_INT < 34) {
      Point p = size();
      resize(p.x, p.y);
    }
  }

  void grab(int n) {
    if (ended) return;
    try (Image img = reader.acquireLatestImage()) {
      if (img == null) {
        if (n < 8) return;
        show("Кадр недоступен. Проверьте, разрешены ли снимки экрана.");
        return;
      }
      frameAt = SystemClock.elapsedRealtime();
      Image.Plane plane = img.getPlanes()[0];
      int w = img.getWidth(), h = img.getHeight();
      Bitmap full =
          Bitmap.createBitmap(
              plane.getRowStride() / plane.getPixelStride(), h, Bitmap.Config.ARGB_8888);
      full.copyPixelsFromBuffer(plane.getBuffer());
      Bitmap b = Bitmap.createBitmap(full, 0, 0, w, h);
      if (b != full) full.recycle();
      if (regionMode && crop == null) selectRegion(b);
      else submit(b);
    } catch (Exception e) {
      show("Не удалось прочитать кадр. Повторите попытку.");
    } finally {
      if ((picker != null || bubble.getVisibility() == View.VISIBLE) && !ended && waitingFrame) {
        waitingFrame = false;
        main.removeCallbacks(noImage);
        reader.setOnImageAvailableListener(null, null);
        display.setSurface(null);
        ImageReader prev = reader;
        reader =
            ImageReader.newInstance(prev.getWidth(), prev.getHeight(), PixelFormat.RGBA_8888, 3);
        prev.close();
      }
    }
  }

  void attachButton() {
    prefs = getSharedPreferences(Appearance.NAME, MODE_PRIVATE);
    bubble = new TextView(this);
    bubble.setText("?");
    bubble.setContentDescription("Спросить Линзу. Удерживайте для последнего ответа.");
    pos = params(1, 1);
    layoutIcon();
    bubble.setOnClickListener(
        v -> {
          if (card != null) {
            hide();
            return;
          }
          if (autoMode && crop != null) {
            paused = !paused;
            if (!busy) bubble.setText(iconText());
            Toast.makeText(this, paused ? "Пауза" : "Автообнаружение включено", Toast.LENGTH_SHORT)
                .show();
            return;
          }
          if (!busy) startShot(false);
        });
    bubble.setOnLongClickListener(
        v -> {
          if (busy && !partial) return true;
          if (previous == null)
            Toast.makeText(this, "В этом сеансе ещё нет ответа", Toast.LENGTH_SHORT).show();
          else present(previous);
          return true;
        });
    bubble.setOnTouchListener(
        new View.OnTouchListener() {
          float sx, sy;
          int x, y;
          boolean moved, held;
          final Runnable hold =
              () -> {
                held = true;
                bubble.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                bubble.performLongClick();
              };

          public boolean onTouch(View v, MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
              dragging = true;
              sx = e.getRawX();
              sy = e.getRawY();
              x = pos.x;
              y = pos.y;
              moved = held = false;
              main.postDelayed(hold, 550);
            } else if (a == MotionEvent.ACTION_MOVE && !held) {
              int dx = Math.round(e.getRawX() - sx), dy = Math.round(e.getRawY() - sy);
              if (Math.abs(dx) + Math.abs(dy) > dp(6)) {
                moved = true;
                main.removeCallbacks(hold);
              }
              if (moved) {
                Point s = size();
                pos.x = Math.max(0, Math.min(s.x - pos.width, x + dx));
                pos.y = Math.max(0, Math.min(s.y - pos.height - dp(78), y + dy));
                wm.updateViewLayout(v, pos);
              }
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
              main.removeCallbacks(hold);
              dragging = false;
              if (moved) {
                Point s = size();
                prefs
                    .edit()
                    .putFloat("x", pos.x / (float) Math.max(1, s.x - pos.width))
                    .putFloat("y", pos.y / (float) Math.max(1, s.y - pos.height - dp(78)))
                    .apply();
              } else if (!held && a == MotionEvent.ACTION_UP) v.performClick();
            }
            return true;
          }
        });
    wm.addView(bubble, pos);
    prefs.registerOnSharedPreferenceChangeListener(onChange);
  }

  void layoutIcon() {
    Appearance.applyIcon(bubble, prefs);
    int w = dp(prefs.getInt("diameter", 38));
    Point s = size();
    pos.width = pos.height = w;
    pos.x = Math.max(0, Math.round(prefs.getFloat("x", 0.965f) * (s.x - w)));
    pos.y = Math.max(0, Math.round(prefs.getFloat("y", 0.48f) * (s.y - w - dp(78))));
    if (bubble.isAttachedToWindow()) wm.updateViewLayout(bubble, pos);
  }

  final SharedPreferences.OnSharedPreferenceChangeListener onChange =
      (sp, key) -> {
        if (ended || "x".equals(key) || "y".equals(key)) return;
        layoutIcon();
        if (card != null && current != null) {
          if (key == null || key.equals("place")) dragX = dragY = -1;
          if (key == null || key.equals("expanded")) {
            expanded = sp.getInt("expanded", 0) == 1;
            mini = sp.getInt("expanded", 0) == 2;
          }
          render();
        }
      };

  static class Answer {
    String brief, more = "", sources = "", shortLabel = "";

    Answer(String raw) {
      brief = raw;
      if (raw.startsWith("{"))
        try {
          org.json.JSONObject data = new org.json.JSONObject(raw);
          brief = data.getString("brief");
          shortLabel = data.optString("mini", "");
          more = data.optString("explanation", "");
          sources = data.optString("sources", "");
        } catch (Exception ignored) {
        }
      else {
        int split = raw.lastIndexOf("\n\nНайдено в материалах\n");
        if (split > 0) {
          brief = raw.substring(0, split);
          sources = raw.substring(split + "\n\nНайдено в материалах\n".length()).trim();
        }
      }
    }

    String copy(boolean full) {
      return brief + (full && !more.isEmpty() ? "\n\n" + more : "");
    }
  }

  void receive(String raw, boolean pending) {
    if (ended) return;
    boolean update = partial;
    partial = pending;
    busy = pending;
    Answer a = new Answer(raw);
    previous = a;
    bubble.setText(pending ? "…" : iconText());
    bubble.setVisibility(View.VISIBLE);
    if (!update) present(a);
    else if (current != null) {
      current = a;
      render();
    }
    if (!update) {
      long tap = requested, frame = frameAt, send = sentAt;
      if (card != null)
        card.post(
            () ->
                android.util.Log.i(
                    "LensTiming",
                    "capture="
                        + (frame - tap)
                        + " encode="
                        + (send - frame)
                        + " first="
                        + (SystemClock.elapsedRealtime() - tap)
                        + " ms"));
    }
  }

  void hide() {
    main.removeCallbacks(autoClose);
    if (card != null) {
      if (card.isAttachedToWindow()) wm.removeView(card);
      card = null;
    }
    current = null;
  }

  void show(String raw) {
    if (ended) return;
    if (autoMode) paused = true;
    iconReady();
    Answer a = new Answer(raw);
    if (raw.startsWith("{") || previous == null) previous = a;
    present(a);
  }

  void present(Answer a) {
    dragX = dragY = -1;
    current = a;
    expanded = prefs.getInt("expanded", 0) == 1;
    mini = prefs.getInt("expanded", 0) == 2;
    render();
  }

  TextView line(LinearLayout parent, String text, int color, int sp, boolean bold) {
    TextView t = new TextView(this);
    t.setText(text);
    t.setTextSize(sp);
    t.setTextColor(color);
    if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
    Appearance.contrast(t, prefs);
    t.setLineSpacing(dp(1), 1);
    parent.addView(t, new LinearLayout.LayoutParams(-1, -2));
    return t;
  }

  TextView action(LinearLayout bar, String title, int color, float weight) {
    TextView t = line(bar, title, color, 14, true);
    t.setGravity(Gravity.CENTER);
    t.setMinHeight(dp(46));
    t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, weight));
    t.setBackground(
        new RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x3300987e),
            null,
            new ColorDrawable(Color.WHITE)));
    return t;
  }

  void draggable(View grip, LinearLayout panel, WindowManager.LayoutParams params) {
    grip.setContentDescription("Переместить ответ");
    grip.setOnTouchListener(
        new View.OnTouchListener() {
          float sx, sy;
          int left, top;

          public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
              case MotionEvent.ACTION_DOWN:
                sx = e.getRawX();
                sy = e.getRawY();
                left = params.x;
                top = params.y;
                main.removeCallbacks(autoClose);
                break;
              case MotionEvent.ACTION_MOVE:
                if (card == panel && panel.isAttachedToWindow()) {
                  Point s = size();
                  params.x =
                      dragX =
                          Math.max(
                              0, Math.min(s.x - params.width, left + Math.round(e.getRawX() - sx)));
                  params.y =
                      dragY =
                          Math.max(
                              0,
                              Math.min(
                                  s.y - params.height - dp(78),
                                  top + Math.round(e.getRawY() - sy)));
                  wm.updateViewLayout(panel, params);
                }
                break;
              default:
                resetTimer();
                break;
            }
            return true;
          }
        });
  }

  void render() {
    if (ended || current == null) return;
    if (card != null && card.isAttachedToWindow()) wm.removeView(card);
    Point s = size();
    int width =
        Math.min(
            s.x - dp(18),
            Math.max(
                dp(208),
                Math.round(Math.min(s.x - dp(24), dp(430)) * Appearance.width(prefs) / 100f)));
    int fg = Appearance.foreground(prefs),
        accent = Appearance.highlight(prefs),
        font = prefs.getInt("font", 17);
    LinearLayout panel = new LinearLayout(this);
    panel.setOrientation(LinearLayout.VERTICAL);
    Appearance.shape(panel, Appearance.background(prefs), Appearance.radius(prefs));
    panel.setPadding(dp(10), 0, dp(10), dp(3));
    card = panel;
    FrameLayout handle = new FrameLayout(this);
    View pill = new View(this);
    Appearance.shape(pill, accent, 3);
    pill.setAlpha(0.82f);
    handle.addView(pill, new FrameLayout.LayoutParams(dp(42), dp(4), Gravity.CENTER));
    panel.addView(handle, -1, dp(26));
    LinearLayout content = new LinearLayout(this);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(dp(7), 0, dp(7), dp(7));
    boolean numbered =
        mini && !current.shortLabel.isEmpty() && !current.shortLabel.equals(current.brief);
    if (numbered) {
      int miniWidth = Math.min(width, dp(current.shortLabel.contains("\n") ? 168 : 105));
      TextView big = line(content, current.shortLabel, fg, Math.max(21, font + 6), true);
      big.setGravity(Gravity.CENTER);
      big.setContentDescription("Открыть полный ответ");
      big.setOnClickListener(
          v -> {
            mini = false;
            render();
          });
      big.setOnLongClickListener(
          v -> {
            getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("Линза", current.shortLabel));
            resetTimer();
            return true;
          });
      panel.addView(content, -1, -2);
      TextView close = action(panel, "×", accent, 1f);
      close.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(34)));
      close.setMinHeight(0);
      close.setTextSize(20);
      close.setContentDescription("Закрыть");
      close.setOnClickListener(v -> hide());
      place(panel, handle, miniWidth, s);
      return;
    }
    line(content, current.brief, fg, font, true);
    if (expanded && !current.more.isEmpty())
      line(content, current.more, fg, font - 1, false).setPadding(0, dp(7), 0, 0);
    if (expanded && !current.sources.isEmpty())
      line(content, "Материалы\n" + current.sources, accent, Math.max(12, font - 3), false)
          .setPadding(0, dp(10), 0, 0);
    ScrollView scroll = new ScrollView(this);
    scroll.addView(content);
    scroll.setOnTouchListener(
        (v, e) -> {
          int a = e.getActionMasked();
          if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) resetTimer();
          else main.removeCallbacks(autoClose);
          return false;
        });
    scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> resetTimer());
    content.measure(
        View.MeasureSpec.makeMeasureSpec(width - dp(20), View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    int maxBody = Math.max(dp(42), Math.min((int) (s.y * .49), s.y - dp(195)));
    panel.addView(scroll, -1, Math.min(content.getMeasuredHeight(), maxBody));
    LinearLayout bar = new LinearLayout(this);
    bar.setGravity(Gravity.CENTER_VERTICAL);
    panel.addView(bar, -1, -2);
    boolean compact = width < dp(295) || getResources().getConfiguration().fontScale > 1.17f;
    String copyText = compact ? "Копия" : "Копировать";
    TextView copy = action(bar, copyText, accent, 1.17f);
    copy.setContentDescription("Копировать ответ");
    copy.setOnClickListener(
        v -> {
          try {
            ClipboardManager clip = getSystemService(ClipboardManager.class);
            clip.setPrimaryClip(ClipData.newPlainText("Линза", current.copy(expanded)));
            copy.setText(compact ? "✓" : "Готово");
            resetTimer();
            main.postDelayed(() -> copy.setText(copyText), 1300);
          } catch (Exception e) {
            Toast.makeText(this, "Не удалось скопировать ответ", Toast.LENGTH_SHORT).show();
          }
        });
    if (partial) {
      TextView loading = action(bar, "Ещё…", accent, 1f);
      loading.setContentDescription("Готовлю пояснение");
    } else if (!current.more.isEmpty() || !current.sources.isEmpty()) {
      action(bar, expanded ? "Кратко" : compact ? "Ещё" : "Подробнее", accent, 1f)
          .setOnClickListener(
              v -> {
                expanded = !expanded;
                render();
              });
    }
    TextView close = action(bar, "×", fg, 0.52f);
    close.setTextSize(23);
    close.setContentDescription("Закрыть ответ");
    close.setOnClickListener(v -> hide());
    place(panel, handle, width, s);
  }

  void place(LinearLayout panel, FrameLayout handle, int width, Point s) {
    panel.measure(
        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    WindowManager.LayoutParams p = params(width, panel.getMeasuredHeight());
    p.x = (s.x - width) / 2;
    int place = prefs.getInt("place", 0), bottom = Math.max(dp(6), s.y - p.height - dp(96));
    p.y =
        place == 1
                || (place == 0 && pos.y + pos.height + dp(12) > bottom && pos.y > p.height + dp(12))
            ? dp(8)
            : bottom;
    if (dragX >= 0) {
      p.x = Math.max(0, Math.min(s.x - width, dragX));
      p.y = Math.max(0, Math.min(dragY, s.y - p.height - dp(78)));
    }
    draggable(handle, panel, p);
    try {
      wm.addView(panel, p);
      resetTimer();
    } catch (Exception e) {
      card = null;
      stopSelf();
    }
  }

  public void onDestroy() {
    ended = true;
    discardPicker();
    if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(onChange);
    main.removeCallbacksAndMessages(null);
    hide();
    if (bubble != null && bubble.isAttachedToWindow()) wm.removeView(bubble);
    if (display != null) display.release();
    if (reader != null) reader.close();
    if (projection != null) projection.stop();
    super.onDestroy();
  }
}
