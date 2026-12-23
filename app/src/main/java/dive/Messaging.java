package dive;

import android.view.accessibility.AccessibilityNodeInfo;
import java.util.*;
import java.util.regex.*;

public final class Messaging {
  static final String TG = "org.telegram.messenger";
  static final String APP = "(telegram|whats ?app)";
  static final String START = "(?iu)^(?:(?:please|can you|could you) +)?";
  static final String VERB = "(?:open|launch|start) +(?:the +)?";
  static final String BODY = "(?:send|text|message) +(.+?) +to +(.+?)";
  static final Pattern OPEN = Pattern.compile(START + VERB + APP + "(?: +app)?[.! ]*$");
  static final Pattern PREFIX =
      Pattern.compile(
          START + VERB + APP + "(?: +app)? *,? +(?:and +)?(?:then +)?" + BODY + "[.! ]*$");
  static final Pattern SUFFIX =
      Pattern.compile(START + BODY + " +(?:on|in|via|using|through|with) +" + APP + "[.! ]*$");
  static final Pattern MENTION = Pattern.compile("(?iu)\\b(?:telegram|whats ?app)\\b");

  static boolean tg(String s) {
    return s.equalsIgnoreCase("telegram");
  }

  static boolean targeted(String raw) {
    return raw != null
        && (Clients.SEND.matcher(raw.trim()).matches()
            || MENTION.matcher(raw).find() && raw.matches("(?isu).*\\b(?:send|text|message)\\b.*"));
  }

  static final Pattern QUOTED =
      Pattern.compile(
          "(?iu)\\b(?:send|text|message) +(?:a message saying"
              + " +)?(?:\"([^\"]+)\"|“([^”]+)”|'([^']+)') +to +");

  static String[] parse(String raw) {
    if (raw == null) return null;
    Matcher find =
        Pattern.compile(
                "(?iu)^(?:find|search for) +([\\p{L}\\p{N} ._-]{1,80}) +(?:on|in) +(whats"
                    + " ?app|telegram)[.! ]*$")
            .matcher(raw.trim());
    if (find.matches()
        && !find.group(1).matches("(?iu).*(?:\\bsend\\b|\\bmessage\\b).*")
        && !Phone.looks(find.group(1)))
      return new String[] {
        find.group(1).trim(), "", tg(find.group(2)) ? "Telegram" : "WhatsApp", "lookup"
      };
    String s = raw.trim().replaceFirst("(?iu) +please[.!? ]*$", "");
    Matcher quote = QUOTED.matcher(s);
    if (quote.find()) {
      int group = quote.group(1) != null ? 1 : quote.group(2) != null ? 2 : 3;
      String payload = quote.group(group);
      if (payload.trim().isEmpty() || s.contains("ANDDIVEPAYLOAD")) return null;
      String[] result =
          plain(
              s.substring(0, quote.start(group) - 1)
                  + "ANDDIVEPAYLOAD"
                  + s.substring(quote.end(group) + 1));
      if (result == null || !result[1].equals("ANDDIVEPAYLOAD")) return null;
      result[1] = payload;
      return result;
    }
    return plain(s);
  }

  static String[] plain(String raw) {
    if (raw == null) return null;
    Matcher find =
        Pattern.compile(
                "(?iu)^(?:find|search for) +([\\p{L}\\p{N} ._-]{1,80}) +(?:on|in) +(whats"
                    + " ?app|telegram)[.! ]*$")
            .matcher(raw.trim());
    if (find.matches()
        && !find.group(1).matches("(?iu).*(?:\\bsend\\b|\\bmessage\\b).*")
        && !Phone.looks(find.group(1)))
      return new String[] {
        find.group(1).trim(), "", tg(find.group(2)) ? "Telegram" : "WhatsApp", "lookup"
      };
    String s = raw.trim();
    Matcher o = OPEN.matcher(s);
    if (o.matches()) return new String[] {"", "", tg(o.group(1)) ? "Telegram" : "WhatsApp"};
    Matcher p = PREFIX.matcher(s), q = SUFFIX.matcher(s);
    String name, msg, app;
    if (p.matches()) {
      app = p.group(1);
      msg = p.group(2);
      name = p.group(3);
    } else if (q.matches()) {
      app = q.group(3);
      msg = q.group(1);
      name = q.group(2);
    } else return Clients.parse(s);
    name = ChatAction.unquote(name.trim());
    msg = ChatAction.unquote(msg.replaceFirst("(?i)^(?:(?:a |the )?message +saying +)", "").trim());
    if (name.isEmpty()
        || msg.trim().isEmpty()
        || name.length() > 120
        || MENTION.matcher(name).find()
        || name.matches("(?iu).*(?:\\b(?:and|then|to|via|using|on|in)\\b|[,;<>]).*")
        || msg.matches("(?iu).*\\bto\\b.*")) return null;
    return new String[] {name, msg, tg(app) ? "Telegram" : "WhatsApp"};
  }

  static boolean telegram(String raw) {
    String[] a = parse(raw);
    return a != null && a[2].equals("Telegram");
  }

  static String clean(String s) {
    return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)
        .replaceAll("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069]", "")
        .replaceAll("[\\p{Z}\\s]+", " ")
        .trim();
  }

  static boolean same(String a, String b) {
    return !clean(a).isEmpty() && clean(a).equalsIgnoreCase(clean(b));
  }

  static int window(AccessibilityNodeInfo n) {
    try {
      return n.getWindowId();
    } catch (Throwable ignored) {
      return -1;
    }
  }

  static boolean editable(AccessibilityNodeInfo n) {
    try {
      return "android.widget.EditText".contentEquals(n.getClassName());
    } catch (Throwable ignored) {
      return false;
    }
  }

  static boolean top(AccessibilityNodeInfo n, int h) {
    if (h < 400) return false;
    android.graphics.Rect b = new android.graphics.Rect();
    n.getBoundsInScreen(b);
    return b.height() > 0 && b.top >= 0 && b.bottom <= h / 6;
  }

  static String hintLabel(AccessibilityNodeInfo n) {
    try {
      return Video.str(
          (CharSequence) AccessibilityNodeInfo.class.getMethod("getHintText").invoke(n));
    } catch (Exception e) {
      return "";
    }
  }

  static boolean search(AccessibilityNodeInfo n, String desc, String val, int h) {
    return editable(n)
        && (desc.matches("(?iu)Search(?: Chats| Contacts| Messages)?")
            || hintLabel(n).matches("(?iu)Search(?: Chats| Contacts| Messages)?")
            || top(n, h));
  }

  static boolean empty(AccessibilityNodeInfo n) {
    return Composer.empty(n);
  }
}
