package dive;

import android.view.accessibility.*;
import io.agents.pokeclaw.service.ClawAccessibilityService;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Pulse {
  static final Object gate = new Object();
  static volatile long epoch, seq;

  public static void event(AccessibilityEvent e) {
    if (e != null) signal(e.getEventType());
  }

  static void signal(int type) {
    if ((type & (1 | 8 | 16 | 32 | 2048 | 4096 | 4194304)) == 0) return;
    synchronized (gate) {
      if ((type & (32 | 4194304)) != 0) epoch++;
      seq++;
      gate.notifyAll();
    }
  }

  static boolean cancelled() {
    Flow f = Flow.local.get();
    return f != null && f.cancel != null && f.cancel.get();
  }

  public static void await(long ms) throws InterruptedException {
    long t = System.nanoTime(), seen = seq;
    synchronized (gate) {
      for (; ; ) {
        long elapsed = (System.nanoTime() - t) / 1000000;
        if (elapsed >= ms || cancelled()) return;
        if (seq != seen && elapsed >= 85) return;
        gate.wait(Math.min(ms - elapsed, seq != seen ? 85 - elapsed : 85));
      }
    }
  }

  static void note(String s) {
    try {
      android.util.Log.i("AndDiveLookup", s);
    } catch (Throwable ignored) {
    }
  }

  static void refreshService(ClawAccessibilityService svc) {
    try {
      svc.getClass().getMethod("clearCache").invoke(svc);
    } catch (Exception ignored) {
    }
  }

  static AccessibilityNodeInfo active(ClawAccessibilityService svc, String pkg) {
    AccessibilityNodeInfo n = null;
    try {
      n = svc.getRootInActiveWindow();
    } catch (RuntimeException ignored) {
    }
    if (n != null
        && pkg.equals(Video.str(n.getPackageName()))
        && Boolean.TRUE.equals(Composer.property(n, "refresh"))) return n;
    try {
      Object windows = svc.getClass().getMethod("getWindows").invoke(svc);
      for (Object w : (java.util.List<?>) windows) {
        Class<?> k = w.getClass();
        if (!Boolean.TRUE.equals(k.getMethod("isActive").invoke(w))
            || !Integer.valueOf(1).equals(k.getMethod("getType").invoke(w))) continue;
        AccessibilityNodeInfo r = (AccessibilityNodeInfo) k.getMethod("getRoot").invoke(w);
        if (r != null
            && pkg.equals(Video.str(r.getPackageName()))
            && Boolean.TRUE.equals(Composer.property(r, "refresh"))) return r;
      }
    } catch (Exception ignored) {
    }
    if (n != null && pkg.equals(Video.str(n.getPackageName()))) return null;
    return n;
  }

  static boolean fresh(
      ClawAccessibilityService svc,
      AccessibilityNodeInfo node,
      String pkg,
      long generation,
      AtomicBoolean stop) {
    if (node == null || stop.get() || generation != epoch) return false;
    try {
      int win = Messaging.window(node);
      if (win < 0 || !pkg.equals(Video.str(node.getPackageName()))) return false;
      String key = Video.id(node), label = Video.label(node);
      AccessibilityNodeInfo root = active(svc, pkg);
      if (root == null
          || win != Messaging.window(root)
          || !pkg.equals(Video.str(root.getPackageName()))) return false;
      if (!Boolean.TRUE.equals(AccessibilityNodeInfo.class.getMethod("refresh").invoke(node)))
        return false;
      return generation == epoch
          && !stop.get()
          && node.isEnabled()
          && node.isVisibleToUser()
          && win == Messaging.window(node)
          && pkg.equals(Video.str(node.getPackageName()))
          && key.equals(Video.id(node))
          && label.equals(Video.label(node));
    } catch (Exception ex) {
      return false;
    }
  }
}
