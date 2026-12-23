package dive;

import android.app.*;
import android.content.*;
import android.database.ContentObserver;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.concurrent.Executor;

public final class Locks {
  static final String A = "io.agents.pokeclaw.service.ClawAccessibilityService",
      CHANNEL = "anddive_control_1";
  static final int ACTIVE = 7103, IDLE = 7104, WARN = 7105, FLAGS = 0x04000000 | 0x08000000;
  static Context app;
  static Handler main;
  static volatile Object bound;
  static WeakReference<Button> access = new WeakReference<>(null), lock = new WeakReference<>(null);
  static boolean was, settings;
  static Runnable pending;
  static final Runnable refresh = () -> update();

  public static void init(Context c) {
    app = c.getApplicationContext();
    main = new Handler(Looper.getMainLooper());
    was = enabled() == 1;
    try {
      ContentObserver o =
          new ContentObserver(main) {
            public void onChange(boolean self) {
              changed();
            }
          };
      for (String k : new String[] {"enabled_accessibility_services", "accessibility_enabled"})
        app.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(k), false, o);
    } catch (Exception e) {
      log(e);
    }
    changed();
  }

  static void log(Exception e) {
    android.util.Log.w("AndDiveControls", "Control unavailable", e);
  }

  static int enabled() {
    try {
      ContentResolver r = app.getContentResolver();
      String s = Settings.Secure.getString(r, "enabled_accessibility_services");
      if (Settings.Secure.getInt(r, "accessibility_enabled", 0) == 0 || s == null) return 0;
      ComponentName a = new ComponentName(app, A);
      for (String k : s.split(":")) if (a.equals(ComponentName.unflattenFromString(k))) return 1;
      return 0;
    } catch (Exception e) {
      return -1;
    }
  }

  static String label(int v) {
    return v < 0
        ? "Status unavailable"
        : v == 0 ? "Off" : bound == null ? "Waiting for connection" : "Connected";
  }

  public static void connected(Object s) {
    bound = s;
    changed();
  }

  public static void lost(Object s) {
    if (bound == s) {
      bound = null;
      changed();
    }
  }

  static void changed() {
    main.removeCallbacks(refresh);
    main.postDelayed(refresh, 850);
  }

  static NotificationManager nm() {
    return (NotificationManager) app.getSystemService("notification");
  }

  static Intent accessIntent() {
    return new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
  }

  static Notification notification(boolean held, boolean warn) throws Exception {
    Class<?> channel = Class.forName("android.app.NotificationChannel");
    Object ch =
        channel
            .getConstructor(String.class, CharSequence.class, int.class)
            .newInstance(CHANNEL, "CPU lock and accessibility", 2);
    NotificationManager.class.getMethod("createNotificationChannel", channel).invoke(nm(), ch);
    Object actual =
        NotificationManager.class
            .getMethod("getNotificationChannel", String.class)
            .invoke(nm(), CHANNEL);
    if (!(Boolean) NotificationManager.class.getMethod("areNotificationsEnabled").invoke(nm())
        || (Integer) channel.getMethod("getImportance").invoke(actual) == 0)
      throw new IllegalStateException("Notifications disabled");
    Notification.Builder b =
        Notification.Builder.class
            .getConstructor(Context.class, String.class)
            .newInstance(app, CHANNEL);
    int icon = android.R.drawable.ic_lock_idle_lock;
    b.setSmallIcon(icon)
        .setOnlyAlertOnce(true)
        .setOngoing(held)
        .setAutoCancel(!held)
        .setContentTitle(
            warn
                ? "AndDive accessibility is off"
                : held ? "AndDive · CPU lock held" : "AndDive · CPU lock released")
        .setContentText(
            warn
                ? "Tap to review Android accessibility settings."
                : held
                    ? "CPU stays awake. Battery use may increase."
                    : "Tap Acquire lock to keep the CPU awake.");
    Intent open =
        warn
            ? accessIntent()
            : new Intent()
                .setClassName(app, "io.agents.pokeclaw.ui.settings.SettingsActivity")
                .addFlags(0x14000000);
    b.setContentIntent(PendingIntent.getActivity(app, warn ? 21 : 22, open, FLAGS));
    if (!warn) {
      Intent i = new Intent(app, ManualLockService.class).setAction(held ? "release" : "acquire");
      PendingIntent p =
          held
              ? PendingIntent.getService(app, 23, i, FLAGS)
              : (PendingIntent)
                  PendingIntent.class
                      .getMethod(
                          "getForegroundService", Context.class, int.class, Intent.class, int.class)
                      .invoke(null, app, 24, i, FLAGS);
      b.addAction(icon, held ? "Release lock" : "Acquire lock", p);
    }
    return b.build();
  }

  static void update() {
    int v = enabled();
    Button a = access.get(), l = lock.get();
    if (a != null) {
      a.setText("Accessibility · " + label(v) + "  ›");
      a.setTextColor(v == 1 && bound != null ? 0xff72ffbf : 0xffffd36c);
    }
    if (l != null) l.setText(ManualLockService.held() ? "Release lock" : "Acquire lock");
    try {
      if (v == 0 && was) nm().notify(WARN, notification(false, true));
      if (v == 1) nm().cancel(WARN);
    } catch (Exception e) {
      log(e);
    }
    if (v >= 0) was = v == 1;
  }

  static void error() {
    Toast.makeText(
            app,
            "CPU lock unavailable. Check AndDive notifications and battery settings.",
            Toast.LENGTH_LONG)
        .show();
  }

  public static void add(LinearLayout group) {
    Context c = group.getContext();
    LinearLayout panel = new LinearLayout(c);
    panel.setOrientation(LinearLayout.VERTICAL);
    group.addView(panel, 0, new LinearLayout.LayoutParams(-1, -2));
    Button a =
        Manager.button(
            panel,
            "Accessibility",
            v -> {
              try {
                c.startActivity(accessIntent());
              } catch (Exception e) {
                log(e);
              }
            });
    access = new WeakReference<>(a);
    a.setBackgroundColor(0xff152731);
    Button l =
        Manager.button(
            panel,
            "Acquire lock",
            v -> {
              try {
                if (ManualLockService.held()) {
                  ManualLockService.release();
                  return;
                }
                Context.class
                    .getMethod("startForegroundService", Intent.class)
                    .invoke(c, new Intent(c, ManualLockService.class).setAction("acquire"));
              } catch (Exception e) {
                log(e);
                error();
              }
            });
    lock = new WeakReference<>(l);
    l.setTextColor(0xff66f6ff);
    l.setBackgroundColor(0xff23353f);
    TextView help = new TextView(c);
    help.setText(
        "Keeps the CPU awake until released or the service stops. Uses extra battery. Android"
            + " controls accessibility.");
    help.setTextSize(13);
    help.setTextColor(0xfff1eff5);
    help.setPadding(24, 12, 24, 18);
    help.setBackgroundColor(0xff152731);
    panel.addView(help);
    update();
  }

  public static void settings(boolean on) {
    settings = on;
    update();
    if (pending != null) {
      main.removeCallbacks(pending);
      if (!on) main.postDelayed(pending, 1500);
    }
  }

  public static void schedule(Executor ex, Runnable work) {
    main.post(
        () -> {
          if (pending != null) main.removeCallbacks(pending);
          pending =
              () -> {
                if (settings) return;
                pending = null;
                try {
                  ex.execute(work);
                } catch (Exception e) {
                  log(e);
                }
              };
          if (!settings) main.postDelayed(pending, 1500);
        });
  }
}
