package dive;

import android.view.accessibility.AccessibilityNodeInfo;

final class SmsControls {
  static String norm(String s) {
    return Messaging.clean(s).replaceAll("[.!]$", "");
  }

  static boolean label(String s) {
    return norm(s)
        .matches(
            "(?iu)send(?: (?:sms|mms|text|text message|sms message|mms message|rcs message|chat"
                + " message|(?:encrypted )?message(?: as [^\\r"
                + "\\n"
                + "]{1,90} with profile photo)?))?");
  }

  static boolean transport(String s) {
    return s.matches("(?iu)SMS|MMS|RCS");
  }

  static boolean compatible(String t, String d) {
    t = norm(t);
    d = norm(d);
    if (!d.isEmpty() && !label(d)) return false;
    if (t.isEmpty() || label(t)) return true;
    return transport(t)
        && label(d)
        && (d.equalsIgnoreCase("send")
            || d.equalsIgnoreCase("send " + t)
            || d.equalsIgnoreCase("send " + t + " message")
            || t.equalsIgnoreCase("RCS") && d.matches("(?iu)send (?:encrypted )?message.*"));
  }

  static boolean id(String k) {
    return k.matches(
        "send|send_button|compose_send_button|send_sms_button|send_button_sms|send_message_button|send_message|send_button_container|send_message_icon");
  }

  static boolean safeChildren(AccessibilityNodeInfo parent, int depth) {
    if (parent == null || parent.getChildCount() > 10 || depth > 4) return false;
    for (int i = 0; i < parent.getChildCount(); i++) {
      AccessibilityNodeInfo child = parent.getChild(i);
      if (child == null) return false;
      if (!child.isVisibleToUser()) continue;
      String t = ChatAction.text(child),
          d = Video.str(child.getContentDescription()),
          k = ChatAction.id(child);
      if (child.isClickable()
          || Messaging.window(child) != Messaging.window(parent)
          || !Video.str(parent.getPackageName()).equals(Video.str(child.getPackageName())))
        return false;
      if (!compatible(t, d)
          && !(transport(t) && d.isEmpty() && label(Video.str(parent.getContentDescription()))))
        return false;
      if (Composer.voice(k, d)
          || k.matches(
              "(?iu).*(?:record|camera|attach|voice|payment|location|money|forward|photo|schedule|gift|sticker|contact|emoji|media|reaction|microphone|mic_button).*")
          || !safeChildren(child, depth + 1)) return false;
    }
    return true;
  }

  static void scan(
      ChatAction.Page p,
      AccessibilityNodeInfo n,
      AccessibilityNodeInfo button,
      String k,
      String t,
      String d,
      boolean bottom) {
    if (k.matches(
            "sim_picker|sim_selector_dialog|subscription_picker|sim_selection_dialog|choose_sim")
        || t.matches("(?iu)Choose (?:a )?SIM(?: card)?|Select (?:a )?SIM(?: card)?|Send SMS using"))
      p.simPicker = true;
    if (!bottom || button == null || !button.isEnabled() || !n.isEnabled()) return;
    String parentId = ChatAction.id(button),
        pt = ChatAction.text(button),
        pd = Video.str(button.getContentDescription());
    if (!compatible(t, d) || !compatible(pt, pd)) return;
    if (!label(d) && !label(t) && !label(pd) && !label(pt) && !id(k) && !id(parentId)) return;
    if (Composer.voice(k, d)
        || Composer.voice(parentId, pd)
        || (k + " " + parentId)
            .matches(
                "(?iu).*(?:record|camera|attach|voice|payment|location|money|forward|photo|schedule|gift|sticker|contact|emoji|media|reaction|microphone|mic_button).*"))
      return;
    if (n != button && (!label(d) && !label(t) || Messaging.window(n) != Messaging.window(button)))
      return;
    if (!safeChildren(button, 0)) return;
    if (p.send != null && !p.send.equals(button)) p.ambiguous = true;
    p.send = button;
  }
}
