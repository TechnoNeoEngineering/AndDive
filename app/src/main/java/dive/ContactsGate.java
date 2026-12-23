package dive;

import android.app.Activity;
import android.content.Context;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public final class ContactsGate {
  static final int REQUEST = 27163;
  static final String READ = "android.permission.READ_CONTACTS";
  static final AtomicReference<CountDownLatch> pending = new AtomicReference<>();

  public static boolean complete(int code) {
    if (code != REQUEST) return false;
    CountDownLatch l = pending.getAndSet(null);
    if (l != null) l.countDown();
    return true;
  }

  static boolean allowed(Context c) {
    return c.checkCallingOrSelfPermission(READ) == 0;
  }

  static boolean request(Clients c, Context ctx) throws InterruptedException {
    if (allowed(ctx)) return true;
    Activity screen = Panel.screen.get();
    if (screen == null || screen.isFinishing() || c.a.stop.get()) return false;
    android.content.SharedPreferences prefs = ctx.getSharedPreferences("anddive_contacts", 0);
    if (prefs.getBoolean("asked", false)) return false;
    CountDownLatch gate = new CountDownLatch(1);
    if (!pending.compareAndSet(null, gate)) return false;
    c.a.status("Contacts is optional for recipient lookup. Deny to search visible chats instead");
    try {
      screen.runOnUiThread(
          () -> {
            if (pending.get() != gate
                || c.a.stop.get()
                || !screen.hasWindowFocus()
                || screen.isFinishing()) {
              complete(REQUEST);
              return;
            }
            try {
              Activity.class
                  .getMethod("requestPermissions", String[].class, int.class)
                  .invoke(screen, new String[] {READ}, REQUEST);
              prefs.edit().putBoolean("asked", true).apply();
            } catch (Exception ex) {
              complete(REQUEST);
            }
          });
      for (int i = 0; i < 225 && !c.a.stop.get(); i++)
        if (gate.await(200, TimeUnit.MILLISECONDS)) return allowed(ctx);
      if (!c.a.stop.get()) c.a.stop.set(true);
      return false;
    } finally {
      pending.compareAndSet(gate, null);
    }
  }
}
