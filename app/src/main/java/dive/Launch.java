package dive;

import android.content.*;
import android.content.pm.*;
import android.view.accessibility.AccessibilityNodeInfo;
import io.agents.pokeclaw.agent.AgentCallback;
import io.agents.pokeclaw.service.ClawAccessibilityService;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.*;

final class Launch {
  static final Pattern OPEN =
      Pattern.compile(
          "(?iu)^(?:(?:please|can you|could you) +)?(?:open|launch|start) +(?:the"
              + " +)?([\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} +&'._-]{0,55}?)(?: +app)?[!?.]*$");

  static String name(String raw) {
    if (raw == null) return null;
    Matcher m = OPEN.matcher(raw.trim());
    if (!m.matches()) return null;
    String n = m.group(1).trim();
    return n.matches(
            "(?iu).*(?:\\b(?:and|then|send|type|search|play|to|in|on|with|from|for|using|via)\\b|\\.\\.).*")
        ? null
        : n;
  }

  static String run(String n, AtomicBoolean stop, AgentCallback cb) throws InterruptedException {
    ClawAccessibilityService svc = ClawAccessibilityService.getConnectedInstance(1500);
    if (svc == null) return "Enable AndDive Accessibility to verify the app.";
    PackageManager pm = svc.getPackageManager();
    Map<String, String> items = new TreeMap<>();
    for (ResolveInfo r :
        pm.queryIntentActivities(
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
      if (stop.get()) return "Task cancelled.";
      if (r.activityInfo == null || !r.activityInfo.enabled || !r.activityInfo.exported) continue;
      String pkg = r.activityInfo.packageName, label = Video.str(r.loadLabel(pm));
      if (Messaging.same(label, n) && pm.getLaunchIntentForPackage(pkg) != null)
        items.put(pkg, label);
    }
    if (items.isEmpty())
      return "Could not find a launchable app named "
          + n
          + ". Check the app label or selected profile.";
    String pkg =
        items.size() == 1 ? items.keySet().iterator().next() : Chooser.choose(items, n, stop);
    if (pkg == null || stop.get()) return "App selection cancelled.";
    Intent i = pm.getLaunchIntentForPackage(pkg);
    if (i == null) return "Selected app unavailable.";
    cb.onToolCall(1, "anddive_status", "Opening " + n + " · " + pkg, "");
    if (stop.get()) return "Task cancelled.";
    svc.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    long started = System.nanoTime(), end = started + 30000000000L;
    boolean notified = false;
    while (!stop.get() && System.nanoTime() < end) {
      if (!notified && System.nanoTime() - started > 4000000000L) {
        notified = true;
        cb.onToolCall(
            2,
            "anddive_status",
            "Waiting for " + n + " to become active. Unlock or select its profile if prompted.",
            "");
      }
      Pulse.await(300);
      AccessibilityNodeInfo r = svc.getRootInActiveWindow();
      if (r != null && pkg.equals(Video.str(r.getPackageName())) && Messaging.window(r) >= 0)
        return "Opened " + n + " and verified its active window.";
    }
    return stop.get()
        ? "Task cancelled."
        : "Launch requested. Could not verify the selected app. No retry was sent.";
  }
}
