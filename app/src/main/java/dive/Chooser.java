package dive;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

final class Chooser {
  static boolean matches(String pkg, String label, boolean video) {
    String p = pkg.toLowerCase(Locale.ROOT), n = Video.norm(label);
    if (video)
      return !p.contains("music")
          && !p.contains("creator")
          && !p.contains("studio")
          && (p.equals("com.google.android.youtube")
              || p.equals("app.morphe.android.youtube")
              || n.equals("youtube")
              || n.equals("youtube revanced")
              || n.equals("youtube morphe"));
    return p.equals("com.whatsapp")
        || p.equals("com.whatsapp.w4b")
        || p.equals("com.gbwhatsapq")
        || p.equals("com.yesiiwhatsapp")
        || n.matches("(?:gb |yo |fm |plus )?whats ?app(?: business| plus)?");
  }

  static String pick(PackageManager pm, boolean video, String preferred, AtomicBoolean stop)
      throws InterruptedException {
    boolean telegram = Messaging.TG.equals(preferred);
    String app = video ? "YouTube" : telegram ? "Telegram" : "WhatsApp";
    final Map<String, String> items = new TreeMap<>();
    if (preferred != null && pm.getLaunchIntentForPackage(preferred) != null)
      items.put(preferred, app);
    Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
    for (ResolveInfo info : pm.queryIntentActivities(query, 0)) {
      if (stop.get()) return null;
      try {
        if (info.activityInfo == null || !info.activityInfo.enabled || !info.activityInfo.exported)
          continue;
        String pkg = info.activityInfo.packageName;
        String name = info.loadLabel(pm).toString().replaceAll("[\\p{Cc}\\p{Cf}]", " ").trim();
        if ((telegram
                ? (pkg.equals(Messaging.TG)
                    || pkg.equals("org.telegram.messenger.web")
                    || pkg.equals("org.telegram.messenges")
                    || pkg.equals("org.thunderdog.challegram")
                    || name.equalsIgnoreCase("Telegram"))
                : matches(pkg, name, video))
            && pm.getLaunchIntentForPackage(pkg) != null) items.put(pkg, name);
      } catch (RuntimeException ignored) {
      }
    }
    if (items.isEmpty()) return null;
    if (items.size() == 1) {
      String only = items.keySet().iterator().next();
      if (telegram && only.equals(Messaging.TG)
          || video
              && (only.equals("app.morphe.android.youtube")
                  || only.equals("com.google.android.youtube"))
          || !video && only.equals("com.whatsapp")) return only;
    }
    return choose(items, app, stop);
  }

  static String choose(Map<String, String> items, String app, AtomicBoolean stop)
      throws InterruptedException {
    if (stop.get() || items.isEmpty()) return null;
    if (items.size() == 1) return items.keySet().iterator().next();
    final Activity a = Panel.screen.get();
    if (a == null || a.isFinishing() || stop.get()) return null;
    final String[] packages = items.keySet().toArray(new String[0]),
        labels = new String[packages.length];
    for (int i = 0; i < labels.length; i++) labels[i] = items.get(packages[i]) + "\n" + packages[i];
    final CountDownLatch done = new CountDownLatch(1);
    final AtomicReference<String> selection = new AtomicReference<>();
    final AtomicReference<AlertDialog> dialog = new AtomicReference<>();
    final AtomicBoolean expired = new AtomicBoolean();
    a.runOnUiThread(
        () -> {
          if (stop.get() || expired.get() || a.isFinishing()) {
            done.countDown();
            return;
          }
          try {
            AlertDialog d =
                new AlertDialog.Builder(a)
                    .setTitle("Choose a " + app + " app")
                    .setItems(
                        labels,
                        (box, which) -> {
                          if (!expired.get() && !stop.get()) selection.set(packages[which]);
                          done.countDown();
                        })
                    .setNegativeButton("Cancel", null)
                    .create();
            dialog.set(d);
            d.setOnDismissListener(x -> done.countDown());
            d.show();
          } catch (RuntimeException ex) {
            done.countDown();
          }
        });
    try {
      for (int i = 0; i < 300 && !stop.get(); i++)
        if (done.await(200, TimeUnit.MILLISECONDS)) return stop.get() ? null : selection.get();
      return null;
    } finally {
      expired.set(true);
      a.runOnUiThread(
          () -> {
            AlertDialog d = dialog.get();
            if (d != null && d.isShowing()) d.dismiss();
          });
    }
  }
}
