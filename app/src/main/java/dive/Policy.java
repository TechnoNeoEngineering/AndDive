package dive;

import android.app.Activity;
import android.content.pm.*;
import android.widget.Toast;
import io.agents.pokeclaw.service.ClawAccessibilityService;
import java.util.*;
import java.util.regex.*;

public final class Policy {
  static final Pattern INFO =
      Pattern.compile(
          "(?iu)^(?:(?:hi|hello|hey|thanks|thank you|good (?:morning|evening|afternoon))[.!?"
              + " ]*|(?:why|who (?:is|was|are|were)|what (?:is|are|was|does)|how (?:do i|can"
              + " i|does|did)|explain|define)\\s+.+)$");
  static final Pattern PLAY =
      Pattern.compile(
          "(?iu)^(?:please +)?(?:open|launch|start) +you ?tube(?: +morphe)? *,? +(?:and +)?(?:then"
              + " +)?play +(?:any |a |the |first |the first )?video[. !]*$");
  static final Pattern LEAK =
      Pattern.compile(
          "(?is).*?(?:<\\|?tool_call|<\\|?function_call|<tool_response|<\\|tool_response|<\\|channel>).*");
  static final Pattern OPEN =
      Pattern.compile(
          "(?iu)^(?:please +)?(?:open|start|launch) +(?:the +)?(?:you ?tube(?: +morphe)?|whats"
              + " ?app)(?: +app)?[. !]*$");

  public static String chatHelp(String raw) {
    if (raw == null || question(raw)) return null;
    if (Batch.parse(raw) != null
        || Launch.name(raw) != null
        || ChatAction.parse(raw) != null
        || PLAY.matcher(raw.trim()).matches()
        || OPEN.matcher(raw.trim()).matches()
        || Video.query(raw) != null)
      return "Chat only answers questions. Select Task and resend this command to run it. No action"
          + " was taken.";
    return null;
  }

  public static boolean question(String s) {
    return s != null && INFO.matcher(s.trim()).matches();
  }

  public static boolean route(String s) {
    return s != null
        && (Batch.parse(s) != null
            || question(s)
            || Launch.name(s) != null
            || Messaging.targeted(s)
            || OPEN.matcher(s.trim()).matches()
            || PLAY.matcher(s.trim()).matches()
            || ChatAction.parse(s) != null
            || Video.query(s) != null);
  }

  public static boolean switching(Activity a) {
    if (!Power.active()) return false;
    Toast.makeText(a, "Task still active. Stop it or wait before switching models.", 1).show();
    return true;
  }

  public static String model(String s) {
    return s == null ? null : s.replaceAll("(?i)gemma-(?:%34|4)-(E[24]B)(?:-it)?", "Gemma 4 $1");
  }

  public static String clean(String s) {
    if (s == null) return null;
    if (LEAK.matcher(s).matches())
      return "The model returned an invalid action. I could not verify completion.";
    if (s.contains("Interrupted during action execution"))
      return "Task interrupted during an action. Check the last action before retrying.";
    return s;
  }

  public static String finish(String s) {
    Flow f = Flow.local.get();
    if (f != null && f.cancel != null && f.cancel.get())
      return "Task cancelled. Check any action already in progress.";
    if (f != null && f.limit != null) return f.limit;
    if (f != null && f.videoFallback)
      return "YouTube results could not be verified. No video was selected.";
    return clean(s);
  }

  public static String alias(String s) {
    if ("open_app_with_app".equals(s)
        || "open_app_app".equals(s)
        || "open_app.com.youtube".equals(s)
        || "open_app.m.orp.android.youtube.youtube".equals(s)) return "open_app";
    if ("get_screen_screen_info".equals(s)) return "get_screen_info";
    if ("get_finish".equals(s)) return "finish";
    if ("find_node_node_info".equals(s)) return "find_node_info";
    if ("get_info".equals(s)) return "get_screen_info";
    if ("find_tap".equals(s) || "find_node_and_tap".equals(s)) return "find_and_tap";
    if ("scroll_to_find_node".equals(s)) return "scroll_to_find";
    return s;
  }

  static String resolve(String requested, ClawAccessibilityService svc) {
    if (svc == null) return null;
    String r = requested.trim().toLowerCase(Locale.ROOT);
    PackageManager pm = svc.getPackageManager();
    if (r.matches("com[.](?:(?:google|android)[.])*youtube")) r = "youtube";
    String[] choices;
    if (r.matches(
        "you ?tube(?:"
            + " morphe)?|(?:app\\.morphe\\.android|com(?:\\.(?:android|google))*)\\.youtube")) {
      choices =
          r.contains("morphe")
              ? new String[] {"app.morphe.android.youtube"}
              : new String[] {"app.morphe.android.youtube", "com.google.android.youtube"};
    } else if (r.matches("whats ?app|com\\.whatsapp")) choices = new String[] {"com.whatsapp"};
    else if (r.matches("whats ?app business|com\\.whatsapp\\.w4b"))
      choices = new String[] {"com.whatsapp.w4b"};
    else choices = new String[] {requested};
    for (String p : choices) if (pm.getLaunchIntentForPackage(p) != null) return p;
    return null;
  }

  public static String stopped() {
    Flow f = Flow.local.get();
    if (f == null) return null;
    if (f.videoFallback && f.steps >= 2)
      return "YouTube results could not be verified. No video was selected.";
    return f.limit;
  }

  static String budget(Flow f, String name, Map params) {
    if (f.limit != null) return f.limit;
    String key = name + " " + params.toString();
    if (key.equals(f.last)) f.repeats++;
    else f.repeats = 1;
    f.last = key;
    if (++f.steps > 24 || f.repeats > 2 && !name.matches("wait|get_screen_info|scroll|swipe"))
      return f.limit =
          "Task stopped after repeated actions or the step limit. Check the current screen before"
              + " retrying.";
    return null;
  }

  static boolean allowed(Flow f, String name) {
    return !f.videoFallback
        || name.matches("get_screen_info|find_node_info|finish|finish_task|wait");
  }
}
