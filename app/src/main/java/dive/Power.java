package dive;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.*;
import android.util.Log;

public final class Power implements Runnable {
  private static volatile Power current;
  private static final long CAP = 30 * 60000L, LEASE = 90000L, TICK = 40000L;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final long started = SystemClock.elapsedRealtime();
  private final Context ctx;
  private PowerManager.WakeLock lock;
  private int level;
  private boolean stopping;

  private Power(Context c) {
    ctx = c;
  }

  public static boolean active() {
    return current != null;
  }

  public static synchronized void begin(Context c) {
    if (current != null) return;
    Power p = new Power(c.getApplicationContext());
    current = p;
    p.run();
  }

  public static synchronized void finish() {
    Power p = current;
    current = null;
    if (p != null) {
      p.handler.removeCallbacks(p);
      p.drop();
    }
  }

  public static synchronized void stopping() {
    Power p = current;
    if (p != null) {
      p.stopping = true;
      p.handler.removeCallbacks(p);
      p.drop();
    }
  }

  private void drop() {
    if (lock != null)
      try {
        if (lock.isHeld()) lock.release();
      } catch (RuntimeException ignored) {
      } finally {
        lock = null;
      }
  }

  static int choose(boolean screen, boolean locked) {
    return screen && !locked ? 6 : PowerManager.PARTIAL_WAKE_LOCK;
  }

  static long remaining(long elapsed) {
    return Math.max(0, Math.min(LEASE, CAP - elapsed));
  }

  @SuppressWarnings("deprecation")
  public void run() {
    synchronized (Power.class) {
      if (current != this || stopping) return;
      long duration = remaining(SystemClock.elapsedRealtime() - started);
      if (duration <= 0) {
        drop();
        return;
      }
      try {
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        KeyguardManager kg = (KeyguardManager) ctx.getSystemService(Context.KEYGUARD_SERVICE);
        int next = choose(pm.isScreenOn(), kg == null || kg.inKeyguardRestrictedInputMode());
        if (lock == null || level != next) {
          drop();
          level = next;
          lock = pm.newWakeLock(level, "tech.agnisystems.anddive:ActiveTask");
          lock.setReferenceCounted(false);
        }
        lock.acquire(duration);
      } catch (RuntimeException e) {
        drop();
        Log.w("AndDive", "Wake lock unavailable");
      }
      handler.postDelayed(this, Math.min(TICK, duration));
    }
  }
}
