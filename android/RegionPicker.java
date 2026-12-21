package local.lens.study;

import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.function.Consumer;

// Draw the actual captured app with letterboxing, then map the drag back into bitmap coordinates.
final class RegionPicker extends LinearLayout {
  final Bitmap source;
  Rect crop;

  RegionPicker(Context c, Bitmap image, Consumer<Rect> finish) {
    super(c);
    source = image;
    setOrientation(VERTICAL);
    setBackgroundColor(0xff112d2c);
    TextView hint = new TextView(c);
    hint.setText("Обведите вопрос вместе с вариантами");
    hint.setTextSize(16);
    hint.setGravity(Gravity.CENTER);
    hint.setTextColor(Color.WHITE);
    addView(hint, -1, Appearance.dp(c, 50));
    View editor =
        new View(c) {
          final RectF dst = new RectF(), selection = new RectF();
          final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
          float startX, startY;

          protected void onDraw(Canvas canvas) {
            float scale =
                Math.min(
                    getWidth() / (float) image.getWidth(), getHeight() / (float) image.getHeight());
            float x = (getWidth() - image.getWidth() * scale) / 2,
                y = (getHeight() - image.getHeight() * scale) / 2;
            dst.set(x, y, getWidth() - x, getHeight() - y);
            paint.setStyle(Paint.Style.FILL);
            paint.setAlpha(255);
            canvas.drawBitmap(image, null, dst, paint);
            canvas.save();
            canvas.clipRect(dst);
            canvas.clipOutRect(selection);
            canvas.drawColor(0x69000000);
            canvas.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Appearance.dp(c, 3));
            paint.setColor(0xff59e7ab);
            canvas.drawRect(selection, paint);
          }

          public boolean onTouchEvent(MotionEvent e) {
            if (dst.isEmpty()) return false;
            float x = Math.max(dst.left, Math.min(dst.right, e.getX())),
                y = Math.max(dst.top, Math.min(dst.bottom, e.getY()));
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
              startX = x;
              startY = y;
              crop = null;
            }
            selection.set(startX, startY, x, y);
            selection.sort();
            invalidate();
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
              float sx = image.getWidth() / dst.width(), sy = image.getHeight() / dst.height();
              crop =
                  new Rect(
                      Math.round((selection.left - dst.left) * sx),
                      Math.round((selection.top - dst.top) * sy),
                      Math.round((selection.right - dst.left) * sx),
                      Math.round((selection.bottom - dst.top) * sy));
              if (crop.width() < 55 || crop.height() < 36) {
                crop = null;
                hint.setText("Выделите область побольше");
              } else hint.setText("На ноутбук уйдёт только выделенная часть");
            }
            return true;
          }
        };
    addView(editor, new LayoutParams(-1, 0, 1));
    LinearLayout actions = new LinearLayout(c);
    addView(actions, -1, Appearance.dp(c, 60));
    for (String title : new String[] {"Отмена", "Готово"}) {
      TextView b = new TextView(c);
      b.setText(title);
      b.setTextSize(17);
      b.setTextColor(0xffccffa9);
      b.setGravity(Gravity.CENTER);
      b.setTypeface(Typeface.DEFAULT_BOLD);
      actions.addView(b, new LayoutParams(0, -1, 1));
      b.setOnClickListener(
          v -> {
            if (title.equals("Отмена")) finish.accept(null);
            else if (crop != null) finish.accept(crop);
            else hint.setText("Проведите пальцем по вопросу");
          });
    }
  }
}
