package dive;

import android.app.ActivityManager;
import android.content.Context;
import io.agents.pokeclaw.agent.AgentCallback;
import io.agents.pokeclaw.tool.*;
import java.util.*;
import java.util.regex.*;

public final class Guard {
  static final Pattern WA = Pattern.compile("(?iu)\\bwhats ?app\\b"),
      YT = Pattern.compile("(?iu)\\byou ?tube\\b");

  static String tag(String raw) {
    Batch b = Batch.parse(raw);
    if (b != null) return "AndDive · " + (b.invalid ? "Messaging" : b.app);
    String[] parsed = ChatAction.parse(raw);
    if (parsed != null) return "AndDive · " + parsed[2];
    if (Launch.name(raw) != null && ChatAction.parse(raw) == null && !YT.matcher(raw).find())
      return "AndDive · Apps";
    return Messaging.telegram(raw)
        ? "AndDive · Telegram"
        : Messaging.targeted(raw) && ChatAction.parse(raw) == null
            ? "AndDive · Messaging"
            : ChatAction.parse(raw) != null ? "AndDive · WhatsApp" : "AndDive · YouTube";
  }

  public static String begin(
      String raw, java.util.concurrent.atomic.AtomicBoolean stop, AgentCallback cb) {
    Flow f = Flow.state();
    f.cancel = stop;
    f.raw = raw;
    f.callback = cb;
    Batch batch = Batch.parse(raw);
    if (batch != null) {
      try {
        return batch.execute(stop, cb);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return "Task cancelled.";
      } catch (Exception e) {
        return "Messaging stopped. Check the last reported recipient before retrying.";
      }
    }
    String[] a = ChatAction.parse(raw);
    if (a != null) {
      ChatAction w = new ChatAction();
      w.stop = stop;
      w.cb = cb;
      try {
        return w.display(w.run(a));
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return "Task cancelled.";
      } catch (Exception e) {
        return a[2] + " stopped during step " + w.step + ". Check the chat before retrying.";
      }
    }
    if (Messaging.targeted(raw))
      return "Specify one app, recipient and message. Use Send [message] to [contact] on [app"
          + " name]. No action taken.";
    String video = Video.attempt(raw, stop, cb);
    if (video != null) return video;
    String n = Launch.name(raw);
    if (n == null) return null;
    try {
      return Launch.run(n, stop, cb);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return "Task cancelled.";
    } catch (RuntimeException e) {
      return "Unable to verify the app launch. No automatic retry.";
    }
  }

  public static String title(String raw) {
    return tag(raw);
  }

  static void log(String s) {
    Flow f = Flow.local.get();
    if (f != null && f.callback != null)
      try {
        f.callback.onToolCall(++f.step, "anddive_status", s, "");
      } catch (Exception ignored) {
      }
  }

  static void backend(Context ctx, String backend) {
    if (Flow.local.get() == null) return;
    try {
      ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
      ((ActivityManager) ctx.getSystemService("activity")).getMemoryInfo(m);
      log("Local task · " + backend + " · " + m.availMem / 1048576 + " MiB available");
    } catch (Exception ignored) {
    }
  }

  static void timing(long start) {
    if (Flow.local.get() != null)
      log("Inference · " + (System.nanoTime() - start) / 1000000 + " ms");
  }

  static String value(Map args, String k) {
    Object v = args.get(k);
    return v == null ? "" : String.valueOf(v).trim();
  }

  static String mismatch(String raw, String requested) {
    boolean wa = WA.matcher(raw).find(), yt = YT.matcher(raw).find();
    String p = requested.trim().toLowerCase(Locale.ROOT);
    if (Messaging.telegram(raw)
        && !p.matches(
            "telegram|org[.]telegram[.]messenger(?:[.]web)?|org[.]telegram[.]messenges|org[.]thunderdog[.]challegram"))
      return "Expected Telegram. Wrong application blocked.";
    if (wa && !yt && !p.matches("whats ?app(?: business)?|com\\.whatsapp(?:\\.w4b)?"))
      return "Expected WhatsApp. Wrong application blocked.";
    if (yt
        && !wa
        && !p.matches(
            "you ?tube(?:"
                + " morphe)?|app\\.morphe\\.android\\.youtube|com\\.google\\.android\\.youtube"))
      return "Expected YouTube. Wrong application blocked.";
    return null;
  }

  public static ToolResult execute(ToolRegistry registry, String action, Map args) {
    Flow f = Flow.state();
    if (f.raw == null) return registry.executeTool(action, args);
    if (f.cancel != null && f.cancel.get()) return ToolResult.error("Task cancelled.");
    if (!Policy.allowed(f, action)) {
      f.limit = "No verified video target. No tap was sent.";
      return ToolResult.error(f.limit);
    }
    String limit = Policy.budget(f, action, args);
    if (limit != null) return ToolResult.error(limit);
    if (action.equals("open_app")) {
      String pkg = value(args, "package_name");
      for (String key :
          new String[] {"app_name", "package", "packageName", "app", "package for", "for"}) {
        if (!pkg.isEmpty()) break;
        pkg = value(args, key);
      }
      String original = pkg;
      try {
        String resolved =
            Policy.resolve(
                pkg, io.agents.pokeclaw.service.ClawAccessibilityService.getConnectedInstance(300));
        if (resolved != null) pkg = resolved;
      } catch (Exception ignored) {
      }
      String reason = mismatch(f.raw, pkg);
      if (reason != null) {
        log(
            "Blocked app · "
                + (original.matches("[a-zA-Z0-9_. ]{1,90}") ? original : "invalid target"));
        f.failed = true;
        return ToolResult.error(reason);
      }
      if (!pkg.isEmpty() && !pkg.equals(value(args, "package_name"))) {
        args = new HashMap(args);
        args.put("package_name", pkg);
      }
    }
    if (f.failed
        && action.matches(
            "send_message|send_file|make_call|tap|tap_node|phone_tap|phone_click_node|click|click_node|find_and_tap|system_key|press_key|paste"))
      return ToolResult.error(
          "Previous action failed. Verify the screen and correct the failed step first.");
    BaseTool tool = registry.getTool(action);
    if (tool == null)
      return ToolResult.error(
          "Unknown tool. Select only registered tools and do not invent names.");
    if (tool.getParameters() != null)
      for (ToolParameter p : tool.getParameters())
        if (p.isRequired() && value(args, p.getName()).isEmpty()) {
          f.failed = true;
          return ToolResult.error(
              "Missing required parameter: "
                  + p.getName()
                  + ". Ask for clarification if absent from the request.");
        }
    if (action.equals("send_message")) {
      if (Messaging.targeted(f.raw))
        return ToolResult.error("Use verified messaging with the selected app and recipient.");
      String msg = value(args, "message"), name = value(args, "contact");
      if (msg.isEmpty()
          || name.isEmpty()
          || !f.raw.contains(msg)
          || !Pattern.compile(
                  "(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}])")
              .matcher(f.raw)
              .find()) return ToolResult.error("Recipient or message did not match the request.");
      if (WA.matcher(f.raw).find()
          || value(args, "app").toLowerCase(Locale.ROOT).contains("whatsapp")
          || value(args, "app").isEmpty())
        return ToolResult.error(
            "Use the verified format Open WhatsApp and send [message] to [contact].");
    }
    ToolResult result = registry.executeTool(action, args);
    if (action.matches("input_text|type_text|open_app|find_node_info|find_and_tap"))
      f.failed = result == null || !result.isSuccess();
    return result;
  }
}
