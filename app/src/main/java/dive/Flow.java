package dive;

import android.accessibilityservice.AccessibilityService;
import android.os.SystemClock;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import io.agents.pokeclaw.agent.AgentCallback;
import io.agents.pokeclaw.tool.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

public final class Flow {
  static final ThreadLocal<Flow> local = new ThreadLocal<>();

  static Flow state() {
    Flow f = local.get();
    if (f == null) {
      f = new Flow();
      local.set(f);
    }
    return f;
  }

  AtomicBoolean cancel;
  Set<String> prev, now;
  String last, limit;
  int repeats, steps;
  boolean videoFallback;
  String raw;
  AgentCallback callback;
  boolean failed;
  String err, action;
  int unknown, step;

  public static void start(AtomicBoolean c) {
    Flow f = new Flow();
    f.cancel = c;
    local.set(f);
  }

  public static void clear() {
    local.remove();
  }

  public static Set<String> extend(Set<String> s) {
    Set<String> a = new HashSet<>(s);
    Collections.addAll(
        a,
        "find_and_tap",
        "tap_node",
        "search_app_in_store",
        "double_tap",
        "scroll",
        "click",
        "click_node",
        "press_key",
        "launch_app",
        "open_url",
        "open_link",
        "send_message",
        "make_call",
        "navigate",
        "go_back",
        "go_home",
        "paste",
        "switch_app");
    return a;
  }

  static Set<String> lines(String body) {
    Set<String> s = new HashSet<>();
    for (String l : body.split("\\n")) {
      l = l.trim().replaceAll("\\[n[0-9]+\\]", "").trim();
      if (!l.isEmpty()) s.add(l);
    }
    return s;
  }

  public static int capture(String body) {
    Flow f = state();
    f.now = lines(body);
    return f.now.hashCode();
  }

  public static int changes() {
    Flow f = state();
    if (f.now == null) return -1;
    int count = f.now.size();
    if (f.prev != null) {
      count += f.prev.size();
      for (String x : f.now) if (f.prev.contains(x)) count -= 2;
    }
    f.prev = f.now;
    f.now = null;
    return count;
  }

  public static int fingerprint(int value, int count) {
    return count < 0 ? Integer.MIN_VALUE + (++state().unknown) : value;
  }

  public static void result(ToolResult r, String name) {
    Flow f = state();
    f.action = name;
    f.err = null;
    if (!r.isSuccess()) f.err = r.getError() == null ? "Action failed" : r.getError();
  }

  public static String error() {
    Flow f = state();
    String e = f.err;
    f.err = null;
    return e;
  }

  public static ToolResult settle(BaseTool tool, Map params) throws InterruptedException {
    Flow f = state();
    long t = SystemClock.elapsedRealtime();
    Set<String> last = null;
    ToolResult r = null;
    for (int i = 0; i < 7; i++) {
      if (f.cancel != null && f.cancel.get()) break;
      Thread.sleep(i < 2 ? 170 : 250);
      if (f.cancel != null && f.cancel.get()) break;
      r = tool.execute(params);
      if (r == null || !r.isSuccess() || r.getData() == null) break;
      Set<String> current = lines(r.getData());
      long dt = SystemClock.elapsedRealtime() - t;
      if (dt > 1800
          || (!current.isEmpty()
              && current.equals(last)
              && (dt >= 950 || f.prev != null && !current.equals(f.prev)))) break;
      last = current;
    }
    return r;
  }

  public static void report(AgentCallback cb, int n) {
    Flow f = state();
    if (f.action == null) return;
    boolean data =
        f.action.matches(
            "find_node_info|kb_search|get_installed_apps|read|take_screenshot|list_files|web_search|search_web");
    String status =
        f.err == null && data
            ? "Tool completed · "
            : f.err != null
                ? "Failed · "
                : n < 0 ? "No fresh screen · " : n == 0 ? "Unchanged · " : "Updated · ";
    String text = status + f.action + (data || n < 0 ? "" : " · " + n + " line changes");
    if (f.err != null) {
      String x = f.err.toLowerCase(Locale.ROOT);
      text +=
          x.contains("missing required")
              ? " · Missing parameter"
              : x.contains("wrong application")
                  ? " · Wrong app blocked"
                  : x.contains("previous action")
                      ? " · Prerequisite failed"
                      : x.contains("accessibility")
                          ? " · Check accessibility"
                          : x.contains("focus")
                              ? " · Check field focus"
                              : x.contains("clipboard")
                                  ? " · Clipboard unavailable"
                                  : x.contains("not found")
                                      ? " · Target missing"
                                      : " · Check target";
    }
    cb.onToolCall(++f.step, "anddive_status", text, "");
    f.action = null;
  }

  public static boolean key(AccessibilityService svc, boolean tab) {
    try {
      AccessibilityNodeInfo root = svc.getRootInActiveWindow();
      if (root == null) return false;
      AccessibilityNodeInfo focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
      if (focus == null && tab) focus = root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
      if (focus == null || !focus.isEnabled() || !focus.isVisibleToUser()) return false;
      if (tab) {
        AccessibilityNodeInfo next = focus.focusSearch(View.FOCUS_FORWARD);
        return next != null
            && next.isEnabled()
            && next.isVisibleToUser()
            && next.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
      }
      if (android.os.Build.VERSION.SDK_INT >= 30) {
        Object act =
            Class.forName("android.view.accessibility.AccessibilityNodeInfo$AccessibilityAction")
                .getField("ACTION_IME_ENTER")
                .get(null);
        int id = (Integer) act.getClass().getMethod("getId").invoke(act);
        if (focus.performAction(id)) return true;
      }
      return false;
    } catch (Exception ex) {
      return false;
    }
  }

  public static long ink(String t, long bg) {
    int c = (int) (bg >>> 32);
    boolean dark = (((c >>> 16) & 255) * 3 + ((c >>> 8) & 255) * 6 + (c & 255)) < 1300;
    String s = t.toLowerCase(Locale.ROOT);
    int color =
        s.contains("fail") || s.contains("error")
            ? (dark ? 0xffff8585 : 0xff9d1723)
            : s.contains("unchanged") || s.contains("no fresh")
                ? (dark ? 0xffffc36e : 0xff874000)
                : s.contains("updated") || s.contains("verified")
                    ? (dark ? 0xff75ffac : 0xff006333)
                    : (dark ? 0xff66eeff : 0xff005973);
    return ((long) color) << 32;
  }
}
