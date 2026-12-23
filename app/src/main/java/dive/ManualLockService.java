package dive;

import android.app.*;
import android.content.*;
import android.os.*;

public final class ManualLockService extends Service {
  static ManualLockService current;
  PowerManager.WakeLock cpu;

  public IBinder onBind(Intent i) {
    return null;
  }

  static boolean held() {
    return current != null && current.cpu != null && current.cpu.isHeld();
  }

  static void release() {
    if (current != null) current.finish(true);
  }

  void clear() {
    try {
      if (cpu != null && cpu.isHeld()) cpu.release();
    } finally {
      cpu = null;
      if (current == this) current = null;
    }
  }

  void finish(boolean idle) {
    clear();
    stopForeground(true);
    stopSelf();
    Locks.update();
    if (idle)
      try {
        Locks.nm().notify(Locks.IDLE, Locks.notification(false, false));
      } catch (Exception e) {
        Locks.log(e);
      }
  }

  public int onStartCommand(Intent i, int flags, int id) {
    if (i == null || !"acquire".equals(i.getAction())) {
      finish(i != null);
      return START_NOT_STICKY;
    }
    try {
      startForeground(Locks.ACTIVE, Locks.notification(true, false));
      if (cpu == null) {
        cpu =
            ((PowerManager) getSystemService(POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, getPackageName() + ":ManualCPU");
        cpu.setReferenceCounted(false);
      }
      if (!cpu.isHeld()) cpu.acquire();
      current = this;
      Locks.nm().cancel(Locks.IDLE);
      Locks.update();
    } catch (Exception e) {
      Locks.log(e);
      finish(false);
      Locks.error();
    }
    return START_NOT_STICKY;
  }

  public void onDestroy() {
    clear();
    Locks.update();
    super.onDestroy();
  }
}
