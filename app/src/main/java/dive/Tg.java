package dive;

import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

final class Tg {
  final ChatAction a;
  final String target, region;
  final boolean handle;
  String proven;
  int window = -1;

  Tg(ChatAction a, String value, String region) {
    this.a = a;
    target = value;
    this.region = region;
    handle = value.startsWith("@");
  }

  static boolean username(String s) {
    return s != null && s.matches("@[a-zA-Z][a-zA-Z0-9_]{0,30}[a-zA-Z0-9]");
  }

  static Intent link(String n, String pkg, boolean web) {
    if (n == null
        || pkg == null
        || pkg.isEmpty()
        || !username(n) && !n.matches("[+][1-9][0-9]{6,14}")) return null;
    boolean user = n.startsWith("@");
    String url =
        web
            ? "https://t.me/" + (user ? n.substring(1) : n)
            : "tg://resolve?" + (user ? "domain=" : "phone=") + n.substring(1);
    return new Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg);
  }

  boolean same(String value) {
    String s = Messaging.clean(value);
    return handle
        ? username(s) && s.equalsIgnoreCase(target)
        : target.equals(Phone.canonical(s, region));
  }

  static String label(AccessibilityNodeInfo n) {
    String t = ChatAction.text(n);
    if (t.isEmpty()) t = Video.str(n.getContentDescription());
    return t.split("\n", 2)[0].trim();
  }

  String row(String key, String value) {
    String v = value.trim();
    String pattern = handle ? "(?i)username" : "(?i)(?:mobile|phone|phone number)";
    if (key.matches(
        handle
            ? "profile_username|user_username|contact_username"
            : "profile_phone|profile_phone_number|user_phone|contact_phone_number")) return v;
    String[] parts = v.split("\\s*:\\s*", 2);
    if (parts.length == 2) {
      if (parts[0].matches(pattern)) return parts[1];
      if (parts[1].matches(pattern)) return parts[0];
    }
    return null;
  }

  void scan(
      ChatAction.Page p,
      AccessibilityNodeInfo n,
      String key,
      String t,
      String desc,
      AccessibilityNodeInfo button) {
    boolean top = Messaging.top(n, p.height);
    String cls = Video.str(n.getClassName());
    if (key.matches(
            "group_info|group_title|channel_title|group_members|channel_info|group_subject|group_participants|subscribers_count")
        || top && (t + " " + desc).matches("(?isu).*\\b(?:members|subscribers|participants)\\b.*"))
      p.group = true;
    if ((key.matches("error_text|alert_message|dialog_message|message") || cls.endsWith("TextView"))
        && t.matches(
            "(?iu)(?:no user found.*|username not found.*|this phone number is not on"
                + " telegram.*|phone number not found.*|this user does not exist.*)"))
      p.unavailable = true;
    if (top
        && n.isClickable()
        && n.isEnabled()
        && (desc.matches("(?iu)Back|Navigate up|Go back")
            || key.matches("back_button|toolbar_back"))) {
      if (p.up != null) p.ambiguous = true;
      p.up = n;
    }
    boolean avatar =
        top
            && n.isClickable()
            && (cls.endsWith("ChatAvatarContainer")
                || desc.contains("\n")
                    && desc.matches(
                        "(?isu)[^\\n]+\\n(?:online|last seen.*|recently|typing.*|bot|offline)"));
    if ((avatar
            || key.matches(
                "chat_title|chat_title_text|conversation_title|conversation_contact_name|chat_header_title"))
        && !label(n).isEmpty()) {
      if (p.title != null && !Messaging.same(label(p.title), label(n))) p.ambiguous = true;
      p.title = n;
      if (button != null
          && (button == n
              || Video.str(button.getClassName()).endsWith("ChatAvatarContainer")
              || ChatAction.id(button).matches("chat_header|chat_title_container")))
        p.header = button;
    }
    if (top
        && key.matches(
            "chat_username|chat_header_username|chat_phone_number|chat_header_phone_number")
        && key.contains(handle ? "username" : "phone")) {
      if (p.subtitle != null) p.ambiguous = true;
      p.subtitle = n;
    }
    String value = row(key, t.isEmpty() ? desc : t);
    boolean profileRow =
        key.matches(
                "profile_username|user_username|contact_username|profile_phone|profile_phone_number|user_phone|contact_phone_number")
            || key.isEmpty()
                && (cls.endsWith("TextDetailCell")
                    || cls.equals("android.widget.FrameLayout") && n.isClickable());
    if (value != null && profileRow && !Messaging.editable(n)) {
      if (p.infoNumber != null) p.ambiguous = true;
      p.infoNumber = n;
      p.identity = value;
    }
    if ((key.matches("profile_name|contact_info_name|profile_title|user_name")
            || top && cls.endsWith("TextView") && looking != null && Messaging.same(t, looking))
        && !t.isEmpty()) {
      if (p.infoName != null && !Messaging.same(ChatAction.text(p.infoName), t)) p.ambiguous = true;
      p.infoName = n;
    }
  }

  String looking;

  boolean base(ChatAction.Page p) {
    return !p.ambiguous
        && !p.locked
        && !p.setup
        && !p.group
        && !p.unavailable
        && p.field == null
        && p.budget > 0
        && p.entry != null
        && p.title != null
        && Messaging.window(p.entry) >= 0
        && Messaging.window(p.entry) == Messaging.window(p.title);
  }

  boolean verified(ChatAction.Page p) {
    if (!base(p)) return false;
    if (p.subtitle != null)
      return Messaging.window(p.subtitle) == Messaging.window(p.entry)
          && same(ChatAction.text(p.subtitle));
    return proven != null
        && window == Messaging.window(p.entry)
        && Messaging.same(label(p.title), proven);
  }

  String failure() {
    if (a.stop.get()) return "Task cancelled.";
    return handle
        ? "Could not verify this Telegram @username in a private chat. Check the username and"
              + " account. No message sent."
        : "Telegram could not verify the phone number. It may be hidden or undiscoverable. Try the"
              + " recipient’s @username. No message sent.";
  }

  String verify() throws InterruptedException {
    a.status(handle ? "Verifying the Telegram username" : "Verifying the Telegram phone number");
    long end = SystemClock.elapsedRealtime() + 45000;
    int count = 0, win = -1;
    String name = "";
    while (!a.stop.get() && SystemClock.elapsedRealtime() < end) {
      Pulse.await(300);
      ChatAction.Page p = a.page(target);
      if (p.unavailable || p.group) return failure();
      if (!base(p)) {
        count = 0;
        continue;
      }
      String title = label(p.title);
      if (win != Messaging.window(p.entry) || !title.equals(name)) {
        count = 0;
        win = Messaging.window(p.entry);
        name = title;
      }
      if (++count < 3) continue;
      if (verified(p)) return null;
      if (p.subtitle != null) return failure();
      if (p.header == null
          || !Pulse.fresh(a.svc, p.title, a.selected, a.generation, a.stop)
          || !a.click(p.header)) return failure();
      looking = name;
      a.status("Checking Telegram profile details");
      long limit = SystemClock.elapsedRealtime() + 12000;
      while (!a.stop.get() && SystemClock.elapsedRealtime() < limit) {
        Pulse.await(250);
        p = a.page(target);
        if (p.group || p.unavailable || p.setup || p.locked || p.ambiguous || p.budget <= 0)
          return failure();
        if (p.entry != null
            || p.field != null
            || p.infoName == null
            || p.infoNumber == null
            || p.up == null) continue;
        int w = Messaging.window(p.infoNumber);
        if (w < 0
            || Messaging.window(p.infoName) != w
            || Messaging.window(p.up) != w
            || !Messaging.same(name, ChatAction.text(p.infoName))
            || !same(p.identity)) return failure();
        if (!Pulse.fresh(a.svc, p.infoName, a.selected, a.generation, a.stop)
            || !Pulse.fresh(a.svc, p.infoNumber, a.selected, a.generation, a.stop)
            || !a.click(p.up)) return failure();
        looking = null;
        long until = SystemClock.elapsedRealtime() + 6500;
        while (!a.stop.get() && SystemClock.elapsedRealtime() < until) {
          Pulse.await(250);
          p = a.page(target);
          if (!base(p)) continue;
          if (win != Messaging.window(p.entry) || !Messaging.same(name, label(p.title)))
            return failure();
          proven = name;
          window = win;
          return verified(p) ? null : failure();
        }
        return failure();
      }
      return failure();
    }
    return failure();
  }
}
