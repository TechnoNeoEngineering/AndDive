package dive;

import android.content.*;
import android.net.Uri;
import android.os.SystemClock;
import java.util.Locale;

final class Phone {
  static String compact(String s) {
    return Messaging.clean(s).replaceAll("[ ()‐‑–.-]", "");
  }

  static boolean looks(String s) {
    return !s.isEmpty()
        && (s.startsWith("+") || compact(s).matches("[0-9]+") || s.matches(".*[0-9]{6,}.*"));
  }

  static String canonical(String s, String region) {
    String n = compact(s);
    if (n.startsWith("00")) n = "+" + n.substring(2);
    if (n.matches("[+][1-9][0-9]{6,14}")) return n;
    if (n.matches("[0-9]{7,15}") && region != null && region.matches("[A-Z]{2}")) {
      try {
        String e =
            (String)
                Class.forName("android.telephony.PhoneNumberUtils")
                    .getMethod("formatNumberToE164", String.class, String.class)
                    .invoke(null, n, region);
        if (e != null && e.matches("[+][1-9][0-9]{6,14}")) return e;
      } catch (Exception ignored) {
      }
    }
    return null;
  }

  static String region(ChatAction a) {
    try {
      Object t = a.svc.getSystemService("phone");
      return ((String) t.getClass().getMethod("getSimCountryIso").invoke(t))
          .toUpperCase(Locale.ROOT);
    } catch (Exception ignored) {
      return "";
    }
  }

  static Intent link(String number, String pkg) {
    if (number == null || !number.matches("[+][1-9][0-9]{6,14}") || pkg == null || pkg.isEmpty())
      return null;
    return new Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + number.substring(1)))
        .setPackage(pkg);
  }

  final ChatAction action;
  final String number, region;
  String provenName;
  int provenWindow = -1;

  Phone(ChatAction a, String n, String country) {
    action = a;
    number = n;
    region = country;
  }

  boolean matches(String s) {
    return number.equals(canonical(s, region));
  }

  boolean base(ChatAction.Page p) {
    return p != null
        && !p.ambiguous
        && !p.setup
        && !p.locked
        && !p.group
        && p.budget > 0
        && p.title != null
        && p.entry != null
        && Messaging.window(p.entry) >= 0
        && Messaging.window(p.entry) == Messaging.window(p.title);
  }

  boolean verified(ChatAction.Page p) {
    if (!base(p)) return false;
    String title = ChatAction.text(p.title);
    if (p.subtitle != null && !matches(ChatAction.text(p.subtitle))) return false;
    if (looks(title)) return matches(title);
    if (p.subtitle != null && Messaging.window(p.subtitle) == Messaging.window(p.entry))
      return true;
    return provenName != null
        && provenWindow == Messaging.window(p.entry)
        && Messaging.same(title, provenName);
  }

  String verify() throws InterruptedException {
    action.status("Checking the WhatsApp number");
    long end = SystemClock.elapsedRealtime() + (action.savedTarget == null ? 45000 : 12000);
    int stable = 0, lastWin = -1;
    String last = "";
    while (!action.stop.get() && SystemClock.elapsedRealtime() < end) {
      Pulse.await(320);
      ChatAction.Page p = action.page(number);
      if (p.setup) return ChatAction.SETUP;
      if (!base(p)) {
        stable = 0;
        continue;
      }
      int win = Messaging.window(p.entry);
      String title = ChatAction.text(p.title);
      if (win != lastWin || !title.equals(last)) {
        last = title;
        lastWin = win;
        stable = 0;
      }
      if (++stable < 2) continue;
      if (verified(p)) return null;
      if (stable < 5) continue;
      if (looks(title) || p.subtitle != null)
        return "The WhatsApp number did not match. No message sent.";
      if (p.header == null
          || !Pulse.fresh(action.svc, p.title, action.selected, action.generation, action.stop)
          || !action.click(p.header))
        return "The chat shows a name but its phone number is unavailable. No message sent.";
      action.status("Verifying the saved contact in WhatsApp");
      return details(title, win);
    }
    return action.stop.get()
        ? "Task cancelled."
        : "WhatsApp did not open a verifiable one-to-one chat. Check the number and selected"
              + " account. No message sent.";
  }

  String details(String name, int win) throws InterruptedException {
    long end = SystemClock.elapsedRealtime() + 15000;
    boolean sawName = false, sawNumber = false, sawBack = false;
    int stableDetails = 0;
    while (!action.stop.get() && SystemClock.elapsedRealtime() < end) {
      Pulse.await(250);
      ChatAction.Page p = action.page(number);
      if (p.group || p.ambiguous || p.locked || p.setup || p.budget <= 0) break;
      if (p.infoNumber != null && !matches(ChatAction.text(p.infoNumber)))
        return "The WhatsApp number did not match. No message sent.";
      sawName |= p.infoName != null;
      sawNumber |= p.infoNumber != null;
      sawBack |= p.up != null;
      if (p.entry != null || p.infoNumber == null || p.infoName == null || p.up == null) {
        stableDetails = 0;
        continue;
      }
      int w = Messaging.window(p.infoNumber);
      if (w < 0
          || Messaging.window(p.infoName) != w
          || Messaging.window(p.up) != w
          || !Messaging.same(name, ChatAction.text(p.infoName))
          || !matches(ChatAction.text(p.infoNumber))) break;
      if (++stableDetails < 2) continue;
      if (!Pulse.fresh(action.svc, p.infoName, action.selected, action.generation, action.stop)
          || !Pulse.fresh(
              action.svc, p.infoNumber, action.selected, action.generation, action.stop)) continue;
      if (!action.click(p.up))
        return "The number matched, but WhatsApp did not confirm Back. Return to the chat and"
                   + " retry. No message sent.";
      action.status("Number matched. Checking the conversation after returning");
      long until = SystemClock.elapsedRealtime() + 6000;
      while (!action.stop.get() && SystemClock.elapsedRealtime() < until) {
        Pulse.await(250);
        p = action.page(number);
        if (!base(p)) continue;
        if (!Messaging.same(ChatAction.text(p.title), name))
          return "The returned chat title did not match. No message sent.";
        if (Messaging.window(p.entry) != win) {
          int next = Messaging.window(p.entry);
          if (p.subtitle != null && !matches(ChatAction.text(p.subtitle)))
            return "The WhatsApp number did not match. No message sent.";
          if (action.auto) return "The WhatsApp window changed. No message sent.";
          if (Assist.ask(
                  action,
                  "The number matched, but WhatsApp reopened the chat in a new window. Verify "
                      + name
                      + " and "
                      + number
                      + " before continuing.",
                  new String[] {"Confirm this private chat"})
              != 0) return "Changed chat window not confirmed. No message sent.";
          p = action.page(number);
          if (!base(p)
              || Messaging.window(p.entry) != next
              || !Messaging.same(ChatAction.text(p.title), name))
            return "The confirmed chat changed again. No message sent.";
          win = next;
        }
        provenWindow = win;
        provenName = name;
        if (verified(p)) return null;
        break;
      }
      return action.stop.get()
          ? "Task cancelled."
          : "The number matched, but the private chat did not reopen. No message sent.";
    }
    return action.stop.get()
        ? "Task cancelled."
        : !sawNumber
            ? "WhatsApp did not show a verifiable number in contact details. No message sent."
            : !sawName
                ? "Contact details did not show a verifiable name. No message sent."
                : !sawBack
                    ? "Could not identify Back in contact details. No message sent."
                    : "Contact details did not match a stable private chat. No message sent.";
  }
}
