package dive;

import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

final class Assist {
  static int ask(ChatAction a, String title, String[] choices) throws InterruptedException {
    if (a.stop.get() || !Context.class.isInstance(a.svc)) return -1;
    Context c = (Context) (Object) a.svc;
    Handler h = new Handler(Looper.getMainLooper());
    WindowManager wm = (WindowManager) c.getSystemService("window");
    CountDownLatch done = new CountDownLatch(1);
    AtomicInteger answer = new AtomicInteger(-1);
    AtomicBoolean closed = new AtomicBoolean();
    AtomicReference<View> overlay = new AtomicReference<>();
    h.post(
        () -> {
          if (closed.get() || a.stop.get()) {
            done.countDown();
            return;
          }
          try {
            LinearLayout panel = new LinearLayout(c);
            panel.setOrientation(LinearLayout.VERTICAL);
            int pad = (int) (12 * c.getResources().getDisplayMetrics().density);
            panel.setPadding(pad, pad, pad, pad);
            panel.setBackgroundColor(0xff192234);
            TextView text = new TextView(c);
            text.setText("AndDive · " + a.app + "\n" + title);
            text.setTextColor(Color.WHITE);
            text.setTextSize(16);
            panel.addView(text);
            for (int i = 0; i <= choices.length; i++) {
              final int k = i;
              Button b = new Button(c);
              b.setAllCaps(false);
              b.setText(i == choices.length ? "Stop" : choices[i]);
              b.setTextColor(i == choices.length ? 0xffffb49d : 0xff69efff);
              b.setBackgroundColor(0xff243146);
              b.setOnClickListener(
                  v -> {
                    if (closed.compareAndSet(false, true)) {
                      if (k < choices.length) answer.set(k);
                      else a.stop.set(true);
                      done.countDown();
                    }
                  });
              panel.addView(b);
            }
            WindowManager.LayoutParams lp =
                new WindowManager.LayoutParams(
                    -2,
                    -2,
                    2032,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_SECURE,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.y = pad * 4;
            if (!closed.get() && !a.stop.get()) {
              wm.addView(panel, lp);
              overlay.set(panel);
            } else done.countDown();
          } catch (RuntimeException e) {
            done.countDown();
          }
        });
    try {
      for (int i = 0; i < 150 && !a.stop.get(); i++)
        if (done.await(200, TimeUnit.MILLISECONDS)) break;
    } finally {
      closed.set(true);
      h.post(
          () -> {
            View view = overlay.getAndSet(null);
            if (view != null)
              try {
                wm.removeViewImmediate(view);
              } catch (RuntimeException ignored) {
              }
          });
    }
    if (answer.get() >= 0) Pulse.await(250);
    return a.stop.get() ? -1 : answer.get();
  }
}
