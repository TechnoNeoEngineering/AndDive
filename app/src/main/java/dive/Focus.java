package dive;

import java.util.*;
import java.util.regex.*;

public final class Focus {
  public static String request() {
    Flow f = Flow.local.get();
    return f == null || f.raw == null ? "" : f.raw.trim().toLowerCase(Locale.ROOT);
  }

  static boolean hit(String q, String terms) {
    return Pattern.compile("(?iu)\\b(?:" + terms + ")\\b").matcher(q).find();
  }

  public static boolean tool(String name) {
    return matches(request(), name);
  }

  public static boolean matches(String objective, String name) {
    String q = objective == null ? "" : objective.toLowerCase(Locale.ROOT);
    if (q.isEmpty() || name == null) return true;
    switch (name) {
      case "finish_task":
      case "finish":
      case "get_screen_info":
      case "wait":
        return true;
      case "get_device_info":
        return hit(
            q,
            "device|phone|storage|memory|battery|charging|network|wifi|wi-fi|bluetooth|volume|brightness|cpu|gpu|ram|system|android|model|temperature");
      case "get_notifications":
      case "collapse_notifications":
        return hit(q, "notification[s]?|alert[s]?|unread|notifications?|inbox");
      case "get_installed_apps":
        return hit(q, "apps?|installed|launch|open|start|package|application[s]?");
      case "take_screenshot":
        return hit(q, "screenshot[s]?|capture|image|picture|visually|photo|ocr|color|colour");
      case "clipboard_tool":
      case "clipboard":
        return hit(q, "clipboard|paste|copy");
      case "send_file":
        return hit(q, "share|attach|send|upload")
            && hit(q, "file|attachment|pdf|document|image|photo|video");
      case "send_message":
        return hit(q, "send|message|reply|sms|text|whatsapp|telegram");
      case "make_call":
        return hit(q, "call|phone|dial|ring");
      case "list_scheduled_tasks":
      case "schedule_task":
      case "cancel_scheduled_task":
        return hit(
            q, "schedule[d]?|later|remind|reminder[s]?|every|tomorrow|daily|weekly|alarm|timer");
      case "search_app_in_store":
        return hit(q, "install|download|store|update");
      case "kb_search":
        return hit(q, "knowledge|notes|memory|saved|document|kb");
      case "repeat_actions":
        return hit(q, "repeat|times|loop");
      case "long_press":
        return hit(q, "hold|long|menu|select|drag|copy");
      case "input_text":
        return hit(
            q,
            "enter|type|find|search|write|fill|text|message|send|reply|compose|look|rename|create|edit|add|set|post|ask|play|form|query|paste|note|email");
      case "swipe":
      case "scroll":
      case "scroll_to_find":
        return hit(
            q,
            "swipe|scroll|find|search|list|browse|read|look|locate|next|previous|page|show|play|video|settings|bottom|top");
      case "tap":
        return hit(q, "tap|click|coordinate[s]?|press|select|touch");
      case "open_app":
        return !hit(q, "here|this screen|current screen") || hit(q, "launch|open|start|switch");
      case "find_and_tap":
      case "find_node_info":
      case "tap_node":
      case "system_key":
        return !q.matches(
            "(?iu)(?:check|show|read|tell me|what is|how much) (?:my |the"
                + " )?(?:battery|storage|ram|memory|device info|notifications|clipboard)(?: level|"
                + " left| remaining)?[?.! ]*");
      default:
        return true;
    }
  }

  static String screen(String body, int max) {
    if (body.isEmpty()) return body;
    String q = request();
    Set<String> words = new HashSet<>();
    for (String s : q.split("[^\\p{L}\\p{N}]+"))
      if (s.length() > 2
          && !s.matches(
              "and|the|this|that|open|please|with|from|for|then|show|what|get|can|you|using|find"))
        words.add(s);
    ArrayList<String> rows = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    List<Integer> scores = new ArrayList<>();
    boolean cut = false;
    int total = 0;
    for (String s : body.split("\n")) {
      String t = s.trim();
      if (t.isEmpty() || !seen.add(t)) continue;
      String l = t.toLowerCase(Locale.ROOT);
      if (l.matches(
          "(?:[-=─• ]{3,}|(?:\\[n[0-9]+\\]"
              + " )?(?:framelayout|linearlayout|viewgroup|spacer|divider|android.view.view)(?:"
              + " \\(.*\\))?)")) {
        cut = true;
        continue;
      }
      int score = rows.isEmpty() || l.startsWith("package=") || l.startsWith("activity=") ? 100 : 0;
      if (hit(
          l,
          "password|warning|locked|error|denied|failed|permission|confirm|cancel|delete|pay|send|disabled|unsafe|allow|dialog"))
        score += 30;
      if (hit(
          l, "editable|focused|input|edittext|selected|checked|search|button|clickable|tap|click"))
        score += 8;
      for (String w : words) if (l.contains(w)) score += 18;
      rows.add(s);
      scores.add(score);
      total += s.length() + 1;
    }
    BitSet keep = new BitSet();
    List<Integer> order = new ArrayList<>();
    for (int i = 0; i < rows.size(); i++) order.add(i);
    order.sort((a, b) -> Integer.compare(scores.get(b), scores.get(a)));
    int left = max - (total > max || cut ? 48 : 0);
    for (int i : order) {
      int cost = rows.get(i).length() + 1;
      if (cost <= left) {
        left -= cost;
        keep.set(i);
      } else cut = true;
    }
    StringBuilder out = new StringBuilder();
    for (int i = keep.nextSetBit(0); i >= 0; i = keep.nextSetBit(i + 1)) {
      if (out.length() > 0) out.append('\n');
      out.append(rows.get(i));
    }
    if (cut) out.append("\n[Partial screen. Verify missing controls.]");
    return out.toString();
  }
}
