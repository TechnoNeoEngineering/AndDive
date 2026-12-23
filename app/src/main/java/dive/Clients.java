package dive;

import android.content.*;
import android.content.pm.*;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.*;
import java.util.regex.*;

final class Clients {
  static final String NAME = "([\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M} &+._'-]{0,44}?)";
  static final Pattern BEFORE =
      Pattern.compile(
          Messaging.START
              + Messaging.VERB
              + NAME
              + "(?: +app)? *,? +(?:and +|then +)(?:then +)?"
              + Messaging.BODY
              + "[.! ]*$");
  static final Pattern AFTER =
      Pattern.compile(
          Messaging.START
              + Messaging.BODY
              + " +(?:on|in|via|using|through|with) +"
              + NAME
              + "[.! ]*$");
  static final Pattern SEND =
      Pattern.compile(
          "(?iu)^(?:(?:please|can you|could you) +)?(?:(?:open|launch|start) +.+? +(?:and |then"
              + " )?)?(?:send|text|message) +.+? +to +.+");

  static String[] parse(String s) {
    Matcher a = BEFORE.matcher(s), b = AFTER.matcher(s);
    String app, to, msg;
    if (a.matches()) {
      app = a.group(1);
      to = a.group(3);
      msg = a.group(2);
    } else if (b.matches()) {
      app = b.group(3);
      to = b.group(2);
      msg = b.group(1);
    } else return null;
    app = Messaging.clean(app);
    to = ChatAction.unquote(to);
    msg = ChatAction.unquote(msg.replaceFirst("(?i)^(?:(?:a |the )?message +saying +)", ""));
    if (app.matches("(?iu).*(?:\\b(?:and|then|send|open|via|using)\\b).*")
        || to.isEmpty()
        || to.length() > 120
        || to.matches("(?iu).*(?:\\b(?:and|then|via|on|in|to|using)\\b|[,;<>]).*")
        || msg.isEmpty()
        || msg.matches("(?iu).*\\bto\\b.*")) return null;
    return new String[] {to, msg, app};
  }

  static String known(String app) {
    switch (app.toLowerCase(Locale.ROOT)) {
      case "signal":
        return "org.thoughtcrime.securesms";
      case "facebook messenger":
      case "messenger":
        return "com.facebook.orca";
      case "instagram":
      case "instagram direct":
        return "com.instagram.android";
      case "linkedin":
      case "linkedin messaging":
        return "com.linkedin.android";
      case "google messages":
        return "com.google.android.apps.messaging";
      case "samsung messages":
        return "com.samsung.android.messaging";
      case "whatsapp business":
        return "com.whatsapp.w4b";
      case "telegram x":
        return "org.thunderdog.challegram";
      case "sms":
      case "messages":
        return "sms";
      default:
        return "";
    }
  }

  static String pick(ChatAction a) throws InterruptedException {
    PackageManager pm = a.svc.getPackageManager();
    Map<String, String> items = new TreeMap<>();
    String preferred = known(a.app);
    if (preferred.equals("sms")) {
      try {
        String p =
            (String)
                Class.forName("android.provider.Telephony$Sms")
                    .getMethod("getDefaultSmsPackage", Context.class)
                    .invoke(null, a.svc);
        if (p != null && pm.getLaunchIntentForPackage(p) != null) items.put(p, "Default SMS app");
      } catch (Exception ignored) {
      }
    } else if (!preferred.isEmpty() && pm.getLaunchIntentForPackage(preferred) != null)
      items.put(preferred, a.app);
    for (ResolveInfo r :
        pm.queryIntentActivities(
            new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
      if (a.stop.get()) return null;
      if (r.activityInfo == null || !r.activityInfo.enabled || !r.activityInfo.exported) continue;
      String pkg = r.activityInfo.packageName, label = Messaging.clean(Video.str(r.loadLabel(pm)));
      if ((Messaging.same(a.app, label)
              || preferred.equals("sms")
                  && (pkg.equals("com.google.android.apps.messaging")
                      || pkg.equals("com.samsung.android.messaging")
                      || label.equalsIgnoreCase("Messages")))
          && pm.getLaunchIntentForPackage(pkg) != null) items.put(pkg, label);
    }
    if (items.isEmpty()) return null;
    if (items.size() == 1) return items.keySet().iterator().next();
    return Chooser.choose(items, a.app, a.stop);
  }

  AccessibilityNodeInfo bound;
  final ChatAction a;
  final String to, region, number;
  final boolean sms;
  String destination;
  boolean multiple;

  Clients(ChatAction a, String to) {
    this.a = a;
    this.to = to;
    region = Phone.region(a);
    number = Phone.looks(to) ? Phone.canonical(to, region) : null;
    sms = Sms.enabled(a.app);
    destination = number;
  }

  boolean recipient(String t) {
    return destination != null && destination.equals(Phone.canonical(t, region))
        || number == null && !multiple && Messaging.same(t, to);
  }

  void scan(
      ChatAction.Page p,
      AccessibilityNodeInfo n,
      String id,
      String t,
      String d,
      AccessibilityNodeInfo button) {
    boolean top = Messaging.top(n, p.height);
    android.graphics.Rect rect = new android.graphics.Rect();
    n.getBoundsInScreen(rect);
    boolean bottom = p.height >= 400 && rect.bottom > p.height / 2;
    boolean edit = Messaging.editable(n) || Boolean.TRUE.equals(Composer.property(n, "isEditable"));
    if (id.matches(
            "group_title|group_participants|group_avatar|group_subject|channel_title|group_members|group_info_header|group_name|group_chat_title")
        || top && (t + " " + d).matches("(?iu).*\\b(?:members|participants|subscribers)\\b.*"))
      p.group = true;
    if (id.matches("app_lock|fingerprint|password|pin_input")
        || Boolean.TRUE.equals(Composer.property(n, "isPassword"))) p.locked = true;
    if (sms
        && top
        && !edit
        && button != null
        && (id.matches("action_search|search_button|search_bar|search_view|search_bar_container")
            || d.matches("(?iu)Search|Search messages|Search conversations"))) p.search = button;
    if (sms
        && top
        && id.matches(
            "recipient_number|contact_number|conversation_phone_number|recipient_phone_number|phone_number")
        && !t.isEmpty()) {
      if (p.subtitle != null) p.ambiguous = true;
      p.subtitle = n;
    }
    if (sms
        && id.matches("outgoing_message_text|outgoing_text|message_text_outgoing|sent_message_text")
        && a.currentText != null
        && a.currentText.equals(Video.str(n.getText()))) p.outgoing++;
    if (edit && (top || id.contains("search"))) {
      if (p.field != null) p.ambiguous = true;
      p.field = n;
      return;
    }
    if (top && n.isClickable() && d.matches("(?iu)Back|Navigate up|Go back")) p.back = true;
    if (top
        && !edit
        && !t.isEmpty()
        && (id.matches(
                "title|toolbar_title|action_bar_title|toolbar_name|conversation_title|conversation_name|chat_title|contact_name|thread_name|thread_title|recipient_name|name_text|contact_title|conversation_title_text|conversation_title_view|messaging_title|messaging_thread_title|direct_thread_title|direct_thread_title_view|header_title|recipient_title|name|conversation_contact_name|conversation_title_text_view|title_text")
            || id.isEmpty() && recipient(t) && Video.str(n.getClassName()).endsWith("TextView"))) {
      if (p.title != null && !Messaging.same(ChatAction.text(p.title), t)) p.ambiguous = true;
      p.title = n;
    }
    if (edit
        && n.isEnabled()
        && (id.matches(
                "entry|compose_text|compose_edit_text|compose_text_field|compose_message_text|compose_message|message_entry|message_text_input|message_input|message_edit_text|chat_input|text_input|text_editor|direct_text_editor|messaging_input|messaging_message_input|composer_input|composer_edit_text|edit_text|embedded_text_editor|sms_body|message_editor|send_message_text")
            || bottom
                && (Composer.placeholder(d)
                    || Composer.placeholder(Messaging.hintLabel(n))
                    || ChatAction.hint(n) && Composer.placeholder(t)
                    || bound != null && bound.equals(n)))) {
      if (p.entry != null) p.ambiguous = true;
      p.entry = n;
    }
    if (sms) SmsControls.scan(p, n, button, id, t, d, bottom);
    else if (bottom && Composer.send(n, id, d, true)) {
      if (p.send != null) p.ambiguous = true;
      p.send = n;
    }
    if (!edit
        && button != null
        && recipient(t)
        && id.matches(
            "contact_picker_name|search_result_contact_name|contact_display_name|conversation_list_item_name|conversation_name|thread_name|thread_title|contact_row_name|recipient_name|conversation_list_name|conversation_item_name|conversation_title|chat_list_title|contact_name|user_name|direct_user_name|messaging_conversation_title")
        && !top) {
      p.contact = button;
      p.count++;
    }
  }

  boolean verified(ChatAction.Page p) {
    if (p.ambiguous
        || p.group
        || p.budget <= 0
        || p.setup
        || p.locked
        || p.field != null
        || p.entry == null
        || p.title == null) return false;
    if (ChatAction.id(p.title).isEmpty() && !p.back) return false;
    if (sms && destination != null && p.subtitle != null) {
      if (Messaging.window(p.subtitle) != Messaging.window(p.entry)
          || !destination.equals(Phone.canonical(ChatAction.text(p.subtitle), region)))
        return false;
      if (multiple && Messaging.same(ChatAction.text(p.title), to))
        return Messaging.window(p.entry) >= 0
            && Messaging.window(p.title) == Messaging.window(p.entry);
    }
    return recipient(ChatAction.text(p.title))
        && Messaging.window(p.title) == Messaging.window(p.entry)
        && Messaging.window(p.entry) >= 0;
  }

  String locate() throws InterruptedException {
    long end = SystemClock.elapsedRealtime() + 35000;
    boolean searched = false, typed = false, clicked = false, asked = false;
    int stable = 0, rows = 0, last = -1;
    ChatAction.Page p = null;
    a.status("Checking the recipient and message field in " + a.app);
    for (int i = 0; !a.stop.get() && SystemClock.elapsedRealtime() < end; i++) {
      Pulse.await(300);
      p = a.page(to);
      if (verified(p)) {
        int w = Messaging.window(p.entry);
        if (w != last) stable = 0;
        last = w;
        if (++stable >= 2) return null;
      } else stable = 0;
      if (p.group && p.entry != null)
        return "A group or channel is open. Select the intended private chat. No message sent.";
      if (sms
          && destination == null
          && !clicked
          && !p.ambiguous
          && !p.locked
          && p.entry == null
          && p.count == 0
          && i >= 2) {
        if (!searched && p.field == null && p.search != null) {
          searched = true;
          a.status("Searching SMS conversations");
          a.click(p.search);
          continue;
        }
        if (!typed
            && p.field != null
            && Messaging.editable(p.field)
            && Composer.empty(p.field)
            && (ChatAction.id(p.field).contains("search")
                || Messaging.hintLabel(p.field).matches("(?iu)Search.*")
                || Video.str(p.field.getContentDescription()).matches("(?iu)Search.*"))) {
          typed = true;
          a.type(p.field, to);
          continue;
        }
      }
      if (!clicked
          && !p.ambiguous
          && !p.locked
          && p.budget > 0
          && p.entry == null
          && p.count == 1
          && p.contact != null) {
        if (++rows >= 2) {
          clicked = true;
          if (!a.click(p.contact)) return "The matching chat changed. No message sent.";
          continue;
        }
      } else rows = 0;
      if (!asked && i >= 9) {
        a.notifyUser(
            "Open the intended private chat in "
                + a.app
                + ". Waiting for a matching recipient and composer.");
        asked = true;
      }
    }
    if (a.stop.get()) return "Task cancelled.";
    if (p != null && p.ambiguous)
      return "Multiple message fields, headers or Send buttons were found. No message sent.";
    if (p != null && p.locked) return "Unlock the messaging app and retry. No message sent.";
    return "Could not verify a matching private chat and message field in "
        + a.app
        + ". Open the intended chat and retry. No message sent.";
  }
}
