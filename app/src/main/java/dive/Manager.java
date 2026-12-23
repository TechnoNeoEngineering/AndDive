package dive;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.os.*;
import android.view.*;
import android.widget.*;
import io.agents.pokeclaw.agent.llm.EngineHolder;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;

public final class Manager implements ComponentCallbacks2 {
  static Context ctx;
  static SharedPreferences prefs, failures;
  static final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
  static volatile String path = "", backend = "", state = "Unloaded", reason = "", selected = "";
  static volatile long last;
  static volatile boolean cloud, pressure;
  static volatile int tokens;
  static volatile boolean gpuInitError;
  static volatile long gpuStart;
  static volatile long lastFrame;
  static final long GPU_SLOW = 15000;

  static boolean task() {
    return Power.active() || Flow.local.get() != null;
  }

  static int capacity(int option, long size, long free, boolean task) {
    return task && option == 0 ? 8192 : limit(option, size, free);
  }

  static void watch(final String name, final long start) {
    if (gpuStart != start || !"Loading".equals(state)) return;
    final Handler main = new Handler(Looper.getMainLooper());
    if (now() - lastFrame >= GPU_SLOW) {
      android.util.Log.w(
          "AndDiveMemory", "Slow UI during GPU initialization. Awaiting engine result.");
      return;
    }
    main.post(
        () -> {
          if (gpuStart == start) lastFrame = now();
        });
    worker.schedule(() -> watch(name, start), 800, TimeUnit.MILLISECONDS);
  }

  static void pauseFile(String f) {
    String note = "gpu_init_crash: " + f + ": interrupted or stalled during initialization";
    failures.edit().putString(f, note).commit();
    prefs.edit().remove("paused." + f).apply();
  }

  static int gpuBudget(int selection) {
    return selection == 2 ? 8192 : 4096;
  }

  public static boolean resize(String p) {
    if ("GPU".equals(backend))
      return "Loaded".equals(state)
          && p.equals(path)
          && tokens != gpuBudget(prefs.getInt("limit", 0));
    return "Loaded".equals(state)
        && p.equals(path)
        && tokens == 4096
        && prefs.getInt("limit", 0) == 0
        && task();
  }

  public static void manualRetry(String f) {
    if (prefs != null) {
      failures.edit().remove(f).apply();
      SharedPreferences.Editor retry =
          prefs.edit().remove("paused." + f).remove("until." + f).remove("count." + f);
      if (prefs.getInt("limit", 0) == 2) retry.putInt("limit", 0);
      retry.commit();
      if (f.equals(file(path)))
        reason =
            "GPU retry queued for the next load. Switch models or unload the current engine first.";
    }
  }

  static final String[] modes = {"Auto", "GPU preferred", "CPU", "GPU only"};
  static final int[] minutes = {1, 5, 10, 15, 0};
  static final String[] times = {"1 minute", "5 minutes", "10 minutes", "15 minutes", "Never"};
  static final String[] limits = {"Adaptive", "4,096", "8,192"};
  static final long MIN = 60000L;

  static long now() {
    return SystemClock.elapsedRealtime();
  }

  static String file(String p) {
    return p == null ? "" : new File(p).getName();
  }

  public static synchronized void init(Context c) {
    if (ctx != null) return;
    ctx = c.getApplicationContext();
    prefs = ctx.getSharedPreferences("anddive_runtime_v2", 0);
    failures = ctx.getSharedPreferences("gpu_by_file_v1", 0);
    if (!prefs.getBoolean("adaptiveDefault1", false)) {
      SharedPreferences.Editor migration = prefs.edit().putBoolean("adaptiveDefault1", true);
      if (prefs.getInt("limit", 0) == 2) migration.putInt("limit", 0);
      migration.commit();
    }
    if (!prefs.getBoolean("retryV3", false)) {
      SharedPreferences.Editor e = prefs.edit().putBoolean("retryV3", true);
      for (String k : failures.getAll().keySet())
        if (failures.getString(k, "").startsWith("gpu_init_crash") && !prefs.contains("until." + k))
          e.putLong("until." + k, System.currentTimeMillis());
      e.commit();
    }
    String prev = prefs.getString("gpuPending", "");
    if (!prev.isEmpty()) {
      String cause = "Previous process ended during model loading (cause unknown)";
      try {
        Object am = ctx.getSystemService("activity");
        java.util.List<?> history =
            (java.util.List<?>)
                am.getClass()
                    .getMethod(
                        "getHistoricalProcessExitReasons", String.class, int.class, int.class)
                    .invoke(am, ctx.getPackageName(), prefs.getInt("loadPid", 0), 1);
        if (!history.isEmpty()) {
          Object info = history.get(0);
          int r = (Integer) info.getClass().getMethod("getReason").invoke(info);
          long time = (Long) info.getClass().getMethod("getTimestamp").invoke(info);
          if (time >= prefs.getLong("loadWhen", Long.MAX_VALUE))
            cause =
                r == 4
                    ? "Application exception during startup"
                    : r == 3
                        ? "Android memory pressure"
                        : r == 6
                            ? "Application unresponsive during startup"
                            : r == 5
                                ? "Native crash during startup"
                                : "Process exited during startup (Android reason " + r + ")";
        }
      } catch (Exception ignored) {
      }
      failures.edit().putString(prev, cause).commit();
      failed(prev, cause);
      prefs.edit().remove("gpuPending").commit();
    }
    ctx.registerComponentCallbacks(new Manager());
    worker.scheduleWithFixedDelay(
        () -> {
          try {
            tick();
          } catch (Exception e) {
            android.util.Log.w("AndDiveMemory", "Release deferred", e);
          }
        },
        15,
        15,
        TimeUnit.SECONDS);
  }

  public static void touch() {
    last = now();
  }

  static ActivityManager.MemoryInfo mem() {
    ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
    ((ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
    return m;
  }

  static int limit(int option, long size, long free) {
    return option == 2 ? 8192 : option == 1 || size >= 3000000000L || free < 4096 ? 4096 : 8192;
  }

  public static int loading(String p, String b) {
    if ("CPU".equals(b)) {
      allowCpu();
      if (reason.isEmpty()) reason = "CPU requested by runtime";
      android.util.Log.i("AndDiveMemory", "CPU reason: " + reason);
      Guard.log("CPU · " + reason);
    }
    touch();
    path = p;
    backend = b;
    tokens = 0;
    state = "Loading";
    gpuInitError = false;
    if ("GPU".equals(b)) {
      prefs
          .edit()
          .putString("gpuPending", file(p))
          .putInt("loadPid", android.os.Process.myPid())
          .putLong("loadWhen", System.currentTimeMillis())
          .commit();
      long start = now();
      gpuStart = start;
      lastFrame = start;
      worker.execute(() -> watch(file(p), start));
    }
    int n = task() ? 8192 : 4096;
    try {
      n =
          capacity(
              prefs.getInt("limit", 0), new File(p).length(), mem().availMem / 1048576, task());
    } catch (Exception ignored) {
    }
    if ("GPU".equals(b)) n = gpuBudget(prefs.getInt("limit", 0));
    tokens = n;
    android.util.Log.i(
        "AndDiveMemory", "Loading " + file(p) + " on " + b + " with " + n + " tokens");
    return n;
  }

  public static void ready(String p, String b) {
    path = p;
    backend = b;
    touch();
    state = "Loaded";
    gpuStart = 0;
    gpuInitError = false;
    if ("GPU".equals(b)) {
      String f = file(p);
      prefs.edit().remove("gpuPending").commit();
      clear(f);
      prefs.edit().remove("paused." + f).putBoolean(proof(p, tokens), true).apply();
      reason = "";
    }
    android.util.Log.i("AndDiveMemory", "Ready " + file(p) + " on " + b);
  }

  public static void closed() {
    state = "Unloaded";
    path = "";
    backend = "";
    tokens = 0;
  }

  public static void error(Throwable e) {
    gpuInitError = "GPU".equals(backend);
    gpuStart = 0;
    if (gpuInitError) prefs.edit().remove("gpuPending").commit();
    state = "Failed";
    reason = brief(e.getMessage());
    backend = "";
    tokens = 0;
  }

  static String brief(String s) {
    return s == null
        ? "Engine error"
        : s.split("\n")[0].substring(0, Math.min(s.split("\n")[0].length(), 170));
  }

  static void clear(String f) {
    if (prefs == null || f.isEmpty()) return;
    failures.edit().remove(f).apply();
    prefs.edit().remove("until." + f).remove("count." + f).apply();
  }

  static long delay(boolean crash, int count, int mode) {
    return MIN * (crash ? Math.min(240, 60 * count) : Math.min(120, (mode == 1 ? 5 : 15) * count));
  }

  public static boolean recordFailure(String why) {
    if (failures == null
        || why == null
        || !(why.startsWith("gpu_failure: ") || why.startsWith("gpu_init_crash: "))) return false;
    String[] parts = why.split(": ", 3);
    if (parts.length < 2 || parts[1].isEmpty()) return false;
    failures.edit().putString(parts[1], why).apply();
    failed(parts[1], why);
    return true;
  }

  public static synchronized void failed(String f, String why) {
    if (prefs == null || f == null || f.isEmpty()) return;
    long t = System.currentTimeMillis();
    if (t - prefs.getLong("at." + f, 0) > 5000) {
      int n = Math.min(5, prefs.getInt("count." + f, 0) + 1);
      prefs
          .edit()
          .putLong("at." + f, t)
          .putInt("count." + f, n)
          .putLong(
              "until." + f, t + delay(why.startsWith("gpu_init_crash"), n, prefs.getInt("mode", 0)))
          .apply();
    }
    reason = brief(why);
  }

  static boolean pinnedGpu(String f) {
    return "gemma-%34-E2B-it.litertlm".equals(f) || "gemma-%34-E4B-it.litertlm".equals(f);
  }

  static boolean warm(long free, boolean low, boolean pressure) {
    return free >= 5120 && !low && !pressure;
  }

  static boolean cold(int mode, long size, boolean proven) {
    return mode == 0 && size >= 3000000000L && !proven;
  }

  static String proof(String p, int context) {
    File f = new File(p);
    return "gpuOk."
        + context
        + "."
        + file(p)
        + "."
        + f.length()
        + "."
        + f.lastModified()
        + "."
        + android.os.Build.FINGERPRINT;
  }

  public static void allowCpu() {
    if (prefs != null && prefs.getInt("mode", 0) == 3) {
      reason = "GPU only: CPU fallback disabled. " + brief(reason);
      throw new IllegalStateException(reason);
    }
  }

  public static boolean cpu(String p, boolean force, boolean safe) {
    String f = file(p);
    int m = prefs.getInt("mode", 0);
    if (m == 2) {
      reason = "CPU selected in settings";
      return true;
    }
    if (force || safe) {
      reason =
          (force ? "CPU recovery requested" : "Device safety setting")
              + (failures.contains(f) ? " · " + brief(failures.getString(f, "")) : "");
      allowCpu();
      return true;
    }
    if ("Loaded".equals(state) && p.equals(path) && "GPU".equals(backend) && !resize(p))
      return false;
    if (prefs.getBoolean("paused." + f, false)) pauseFile(f);
    if (failures.contains(f)) {
      String why = failures.getString(f, "GPU initialization interrupted");
      if (why.startsWith("gpu_init_crash")) why = "Interrupted GPU startup. Cause unconfirmed";
      String k = "until." + f;
      if (!prefs.contains(k)) failed(f, why);
      long remain = prefs.getLong(k, 0) - System.currentTimeMillis();
      if (remain > 0) {
        reason = "GPU retry in " + ((remain + MIN - 1) / MIN) + " min · " + brief(why);
        allowCpu();
        return true;
      }
      failures.edit().remove(f).apply();
    }
    if (m == 3) {
      reason = "";
      return false;
    }
    if (pinnedGpu(f)) {
      reason = "";
      return false;
    }
    long size = p == null ? 0 : new File(p).length();
    if (cold(m, size, false)
        && !prefs.getBoolean(proof(p, gpuBudget(prefs.getInt("limit", 0))), false)) {
      reason =
          "Auto used CPU for a large model without a successful GPU start. GPU preferred allows a"
              + " trial.";
      return true;
    }
    reason = "";
    return false;
  }

  public static void fallback(String p) {
    if (prefs == null) return;
    allowCpu();
    String f = file(p);
    if (!failures.contains(f) && "GPU".equals(backend)) {
      String why = "gpu_failure: " + f + ": inference failed";
      failures.edit().putString(f, why).apply();
      failed(f, why);
    }
  }

  public static boolean canResume(String p) {
    return !cloud && (selected.isEmpty() || selected.equals(p));
  }

  public static void select(String p) {
    cloud = false;
    selected = p == null ? "" : p;
    if (!path.isEmpty() && !path.equals(selected)) worker.execute(() -> tick());
  }

  public static void cloud() {
    cloud = true;
    worker.execute(() -> tick());
  }

  static boolean due(
      boolean cloud, boolean changed, boolean low, boolean keep, int timeout, long idle) {
    return cloud || changed || low || (!keep && timeout > 0 && idle >= timeout * MIN);
  }

  static void tick() {
    if (!"Loaded".equals(state)) return;
    boolean low = pressure || mem().lowMemory;
    boolean changed = !selected.isEmpty() && !selected.equals(path);
    if (due(
        cloud,
        changed,
        low,
        prefs.getBoolean("keep", false) && selected.equals(path),
        minutes[prefs.getInt("timeout", 1)],
        now() - last)) {
      String why =
          cloud
              ? "Cloud selected"
              : changed ? "Model switched" : low ? "Memory pressure" : "Idle timeout";
      if (release(why, last)) pressure = false;
    }
  }

  static boolean release(String why, long stamp) {
    if (!"Loaded".equals(state) || Power.active()) return false;
    synchronized (EngineHolder.INSTANCE) {
      if (!"Loaded".equals(state) || last != stamp || Power.active()) return false;
      if (!Sessions.releaseIdle(stamp)) return false;
      android.util.Log.i("AndDiveMemory", "Released · " + why);
      return true;
    }
  }

  public void onConfigurationChanged(Configuration c) {}

  public void onLowMemory() {
    onTrimMemory(15);
  }

  public void onTrimMemory(int level) {
    if ((level >= 10 && level <= 15) || level >= 60) {
      if (!"Loaded".equals(state)) return;
      pressure = true;
      worker.execute(() -> tick());
    }
  }

  static void toast(String s) {
    new Handler(Looper.getMainLooper())
        .post(() -> Toast.makeText(ctx, s, Toast.LENGTH_LONG).show());
  }

  static String status() {
    String f = file(path);
    String s =
        state
            + (backend.isEmpty() ? "" : " · " + backend)
            + (tokens == 0 ? "" : " · " + tokens + " tokens");
    if (!f.isEmpty())
      s += "\nEngine · " + (pinnedGpu(f) ? "Built-in " : "Custom ") + f.replace("%34", "4");
    if (!selected.isEmpty() && !selected.equals(path))
      s +=
          "\nPending · "
              + (pinnedGpu(file(selected)) ? "Built-in " : "Custom ")
              + file(selected).replace("%34", "4");
    s += "\n" + mem().availMem / 1048576 + " MiB RAM available";
    if (!reason.isEmpty()) s += "\n" + reason;
    long left = prefs.getLong("until." + f, 0) - System.currentTimeMillis();
    if (failures.contains(f))
      s +=
          "\n"
              + (left > 0
                  ? "Next GPU trial in " + ((left + 59999) / 60000) + " min"
                  : "GPU retry available on next load");
    return s;
  }

  static Button button(LinearLayout l, String title, View.OnClickListener click) {
    Button b = new Button(l.getContext());
    b.setAllCaps(false);
    b.setText(title);
    b.setOnClickListener(click);
    l.addView(b, new LinearLayout.LayoutParams(-1, -2));
    return b;
  }

  public static void add(LinearLayout parent) {
    button(parent, "Local memory & GPU", v -> dialog(v.getContext()));
  }

  static void choose(Context c, String title, String key, String[] names, int def, Button b) {
    new AlertDialog.Builder(c)
        .setTitle(title)
        .setSingleChoiceItems(
            names,
            prefs.getInt(key, def),
            (d, i) -> {
              prefs.edit().putInt(key, i).apply();
              b.setText(title + " · " + names[i]);
              d.dismiss();
              if (!key.equals("timeout")) toast("Applies on the next engine load.");
            })
        .show();
  }

  static void dialog(Context c) {
    ScrollView sv = new ScrollView(c);
    LinearLayout l = new LinearLayout(c);
    l.setOrientation(1);
    int pad = (int) (16 * c.getResources().getDisplayMetrics().density);
    l.setPadding(pad, pad, pad, pad);
    sv.addView(l);
    TextView info = new TextView(c);
    info.setTextSize(16);
    info.setPadding(pad, pad, pad, pad);
    info.setBackgroundColor(0xff13262b);
    info.setTextColor(0xff82f5ff);
    info.setTextIsSelectable(true);
    l.addView(info);
    button(
        l,
        "Backend · " + modes[prefs.getInt("mode", 0)],
        v -> choose(c, "Backend", "mode", modes, 0, (Button) v));
    button(
        l,
        "Context · " + limits[prefs.getInt("limit", 0)],
        v -> choose(c, "Context", "limit", limits, 0, (Button) v));
    button(
        l,
        "Idle timeout · " + times[prefs.getInt("timeout", 1)],
        v -> choose(c, "Idle timeout", "timeout", times, 1, (Button) v));
    CheckBox keep = new CheckBox(c);
    keep.setText("Keep selected local model loaded while idle");
    keep.setChecked(prefs.getBoolean("keep", false));
    keep.setOnCheckedChangeListener((v, on) -> prefs.edit().putBoolean("keep", on).apply());
    l.addView(keep);
    TextView note = new TextView(c);
    note.setText(
        "Cloud mode and low memory release idle models. Active tasks and replies are protected."
            + " Unloading clears the live model context. Saved chats stay on the device."
            + " Recommended for daily tasks: built-in E2B with Adaptive. GPU retries use Adaptive"
            + " if 8,192 was selected. Adaptive keeps GPU sessions at 4,096 tokens and uses 8,192"
            + " for CPU tasks. Selecting 8,192 explicitly may stall GPU startup. Auto tries GPU"
            + " first for the built-in Gemma 4 E2B and E4B. It starts other models of 3 GB or more"
            + " on CPU until a successful GPU preferred trial at the same context size. GPU trials"
            + " may freeze the app. Interrupted loads retry on a later engine start after cooldown."
            + " GPU only blocks CPU recovery. Unload the current engine to apply a mode change.");
    note.setPadding(0, pad, 0, pad);
    l.addView(note);
    button(
        l,
        "Unload model now",
        v -> {
          long stamp = last;
          worker.execute(
              () -> {
                try {
                  toast(
                      release("Manual", stamp)
                          ? "Model unloaded"
                          : state.equals("Loaded")
                              ? "Model busy. Try after the task finishes."
                              : "No idle model loaded");
                } catch (Exception e) {
                  toast("Unload deferred");
                }
              });
        });
    button(
        l,
        "Manage GPU retries",
        v -> {
          String[] files = failures.getAll().keySet().toArray(new String[0]);
          AlertDialog.Builder builder = new AlertDialog.Builder(c).setTitle("GPU retries");
          if (files.length == 0) builder.setMessage("No models are in GPU cooldown.");
          else
            builder.setItems(
                files,
                (dialog, index) -> {
                  manualRetry(files[index]);
                  toast("GPU retry enabled for the next model load");
                });
          builder.setNegativeButton("Close", null).show();
        });
    AlertDialog dialog =
        new AlertDialog.Builder(c)
            .setTitle("Local memory & GPU")
            .setView(sv)
            .setPositiveButton("Done", null)
            .create();
    Runnable refresh =
        new Runnable() {
          public void run() {
            if (dialog.isShowing()) {
              info.setText(status());
              info.postDelayed(this, 1500);
            }
          }
        };
    dialog.setOnDismissListener(d -> info.removeCallbacks(refresh));
    dialog.show();
    refresh.run();
  }
}
