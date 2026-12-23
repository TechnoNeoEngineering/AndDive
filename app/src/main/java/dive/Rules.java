package dive;

import android.view.accessibility.AccessibilityNodeInfo;

final class Rules {
  static boolean group(String id, String text, String desc, boolean top) {
    if (id.matches(
        "group_info_header|group_info_title|group_participants|conversation_group_subtitle|group_subject|group_info_container|group_title|group_info|group_members|group_name|group_avatar|group_chat_title|channel_title|channel_info|subscribers_count|participant_count|group_conversation_title|group_chat_header"))
      return true;
    return top
        && (text + " " + desc)
            .matches(
                "(?isu).*(?:\\b(?:members|participants|subscribers|group chat|group info|channel"
                    + " info|broadcast list)\\b|\\n"
                    + "(?:bot|channel)\\s*$).*");
  }

  static String title(AccessibilityNodeInfo n) {
    return n == null ? "" : Tg.label(n);
  }

  static boolean telegramHeader(AccessibilityNodeInfo n, String d, int height) {
    return Messaging.top(n, height)
        && n.isClickable()
        && (Video.str(n.getClassName()).endsWith("ChatAvatarContainer")
            || d.matches("(?isu)[^\\n]+\\n(?:online|last seen.*|recently|typing.*|offline)"));
  }

  static boolean label(String s) {
    return s.isEmpty()
        || s.matches(
            "(?iu)send(?: (?:a )?(?:message|text|sms|text message|rcs message|chat message|sms"
                + " message|mms|mms message))?[.!]?");
  }

  static boolean paired(AccessibilityNodeInfo entry, AccessibilityNodeInfo send) {
    if (entry == null || send == null || Messaging.window(entry) != Messaging.window(send))
      return false;
    android.graphics.Rect e = new android.graphics.Rect(), b = new android.graphics.Rect();
    entry.getBoundsInScreen(e);
    send.getBoundsInScreen(b);
    int gap = Math.max(20, Math.max(e.height(), b.height()));
    return e.height() > 0 && b.height() > 0 && b.top < e.bottom + gap && b.bottom > e.top - gap;
  }
}
