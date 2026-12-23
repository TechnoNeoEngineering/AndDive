package dive;

import android.view.accessibility.AccessibilityNodeInfo;
import java.util.concurrent.atomic.AtomicBoolean;

final class Composer {
  final ChatAction a;
  final String to, msg;
  int win = -1;
  String key;
  final AtomicBoolean attempted = new AtomicBoolean();

  Composer(ChatAction a, String to, String msg) {
    this.a = a;
    this.to = to;
    this.msg = msg;
  }

  static Object property(AccessibilityNodeInfo n, String prop) {
    try {
      return AccessibilityNodeInfo.class.getMethod(prop).invoke(n);
    } catch (Exception ex) {
      return null;
    }
  }

  static int position(AccessibilityNodeInfo n, String which) {
    Object v = property(n, "getTextSelection" + which);
    return v instanceof Integer ? (Integer) v : -1;
  }

  static boolean placeholder(String s) {
    return s.matches(
        "(?iu)(?:message|type a message|write a message|send a message|text message|chat"
            + " message|rcs message|rcs|mms|sms|type something|write something|signal"
            + " message|message someone|type here|compose message|send message|aa)(?:[.… ]*)");
  }

  static boolean empty(AccessibilityNodeInfo n) {
    if (n == null || Boolean.TRUE.equals(property(n, "isPassword"))) return false;
    int start = position(n, "Start"), end = position(n, "End");
    if (start > 0 || end > 0 || start != end) return false;
    CharSequence t = n.getText();
    if (t == null || t.length() == 0) return true;
    if (!ChatAction.hint(n)) return false;
    String hint = Messaging.hintLabel(n);
    return hint.isEmpty() ? placeholder(t.toString()) : hint.contentEquals(t);
  }

  static boolean voice(String id, String desc) {
    return id.matches(
            "voice_note_btn|voice_note_button|voice_message_button|record_button|microphone|mic_button|audio_record_button|voice_record_button|voice_message")
        || desc.matches(
            "(?iu)(?:hold to )?(?:record|send)(?: a)? (?:voice|audio)"
                + " (?:message|note)|microphone|voice message|record audio");
  }

  static boolean send(AccessibilityNodeInfo n, String id, String d, boolean allowLabel) {
    if (!Rules.label(Messaging.clean(d)) || !Rules.label(Messaging.clean(ChatAction.text(n))))
      return false;
    if (!n.isEnabled()
        || !n.isClickable()
        || voice(id, d)
        || id.matches(
            ".*(?:attach|camera|gif|sticker|emoji|record|voice|microphone|like_button).*"))
      return false;
    if (!d.isEmpty()
        && d.matches(
            "(?iu).*(?:attach|camera|sticker|photo|video|payment|record|voice|audio|location|schedule|like"
                + " button|send like|send a like|send emoji).*"))
      return false;
    return id.matches(
            "send|send_button|send_message_btn|send_message_button|send_message|button_send|sendbutton|send_text|send_text_button|compose_send_button|direct_send_button|direct_text_send_button|messaging_send_button|send_sms_button|send_button_sms|send_message_icon|send_btn|send_button_container|sendbuttonview|btn_send")
        || allowLabel
            && (d.matches(
                    "(?iu)send|send message|send text|send sms|send text message|send rcs"
                        + " message|send chat message")
                || ChatAction.text(n).matches("(?iu)send|send message")
                    && Video.str(n.getClassName()).endsWith("Button"));
  }

  static void inspect(ChatAction.Page p, AccessibilityNodeInfo n, String id, String d) {
    if (voice(id, d)) p.mic = true;
    if (id.matches(
        "attachment_preview|attachment_strip|attachment_thumbnail|media_preview|quoted_message_preview|pending_attachment|reply_preview|attachment_draft|reply_container_preview|edit_message_header|edit_message_preview|scheduled_message_preview"))
      p.attachment = true;
  }

  static boolean allowedPlaceholder(String value, String hint, int start, int end) {
    return start == end
        && start <= 0
        && placeholder(value)
        && (hint.isEmpty() || value.equals(hint));
  }

  boolean directApp() {
    return a.other == null
        && (a.telegram
            || "WhatsApp".equalsIgnoreCase(a.app)
            || "WhatsApp Business".equalsIgnoreCase(a.app));
  }

  String confirmInput(ChatAction.Page p, String displayed) throws InterruptedException {
    if (a.auto) return applyConfirmed(displayed);
    a.status("Waiting for Input is empty or Stop");
    String preview = msg.length() > 160 ? msg.substring(0, 157) + "…" : msg;
    if (Assist.ask(
            a,
            "Send to "
                + to
                + " in "
                + a.app
                + "?\n“"
                + preview
                + "”\n"
                + "Input is empty will append the message and tap Send immediately. Any existing"
                + " text will also be sent.",
            new String[] {"Input is empty"})
        != 0)
      return a.stop.get() ? "Task cancelled." : "No confirmation received. No message sent.";
    return applyConfirmed(displayed);
  }

  String applyConfirmed(String displayed) throws InterruptedException {
    a.status("Focusing the chat box and appending the message");
    long until = System.nanoTime() + 2200000000L;
    boolean focused = false, typed = false;
    while (!a.stop.get() && System.nanoTime() < until) {
      ChatAction.Page p = a.page(to);
      if (!same(p)) {
        Pulse.await(120);
        continue;
      }
      if (!focused) {
        p.entry.performAction(1);
        focused = true;
        Pulse.await(140);
        continue;
      }
      String visible = Video.str(p.entry.getText());
      String prefix = ChatAction.hint(p.entry) || visible.equals(displayed) ? "" : visible;
      android.os.Bundle args = new android.os.Bundle();
      args.putCharSequence("ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE", prefix + msg);
      if (a.stop.get()) return "Task cancelled.";
      if (a.auto && !prefix.isEmpty()) return "Existing draft preserved. No message sent.";
      if (!p.entry.performAction(0x200000, args))
        return "The chat box rejected text input. No send attempted.";
      typed = true;
      break;
    }
    if (a.stop.get()) return "Task cancelled.";
    if (!typed) return "The selected chat box was unavailable. No send attempted.";
    a.status("Sending the message");
    until = System.nanoTime() + 4000000000L;
    while (!a.stop.get() && System.nanoTime() < until) {
      Pulse.await(130);
      ChatAction.Page p = a.page(to);
      if (!same(p)
          || p.send == null
          || Messaging.window(p.send) != win
          || !Rules.paired(p.entry, p.send)) continue;
      if (a.auto && !msg.equals(Video.str(p.entry.getText()))) continue;
      if (a.stop.get()) return "Task cancelled.";
      if (!attempted.compareAndSet(false, true) || !Retry.check(a, to, msg, true))
        return Retry.BLOCKED;
      if (a.stop.get()) return "Task cancelled.";
      if (!p.send.performAction(16))
        return "Send was not accepted. Check the chat before retrying.";
      a.sentTap = true;
      return "Tapped Send once in " + a.app + ". Delivery is unconfirmed.";
    }
    return a.stop.get()
        ? "Task cancelled."
        : "Send was unavailable. Check the draft in " + a.app + ".";
  }

  boolean same(ChatAction.Page p) {
    return !a.stop.get()
        && p.chat(to)
        && !p.attachment
        && !p.group
        && p.field == null
        && win >= 0
        && Messaging.window(p.entry) == win
        && Messaging.window(p.title) == win
        && key.equals(ChatAction.id(p.entry))
        && (a.other == null || a.other.bound == null || a.other.bound.equals(p.entry))
        && !Boolean.TRUE.equals(property(p.entry, "isPassword"));
  }

  boolean fresh(ChatAction.Page p) {
    return same(p)
        && (p.subtitle == null || Pulse.fresh(a.svc, p.subtitle, a.selected, a.generation, a.stop))
        && Pulse.fresh(a.svc, p.title, a.selected, a.generation, a.stop)
        && Pulse.fresh(a.svc, p.entry, a.selected, a.generation, a.stop)
        && same(p);
  }

  String send() throws InterruptedException {
    if (a.stop.get()) return "Task cancelled.";
    a.currentText = msg;
    if (!Retry.check(a, to, msg, false)) return Retry.BLOCKED;
    ChatAction.Page p = a.page(to);
    if (!p.chat(to))
      return "The active recipient changed or the chat is ambiguous. No message sent.";
    win = Messaging.window(p.entry);
    key = ChatAction.id(p.entry);
    if (p.attachment)
      return "A reply, edit or attachment is pending. Review it before retrying. No message sent.";
    if (!same(p))
      return "Could not verify the private chat and message field in one window. No message sent.";
    a.status("Checking the message field and existing drafts");
    boolean focused = false, assisted = false, tapped = false, existing = false;
    int clear = 0;
    long until = System.nanoTime() + 2400000000L;
    while (true) {
      if (a.stop.get()) return "Task cancelled.";
      if (!same(p)) return "The chat, composer or attachment changed. No message sent.";
      String actual = Video.str(p.entry.getText());
      if (empty(p.entry)) {
        if (++clear >= 2) break;
      } else {
        clear = 0;
        if (directApp()
            && p.send == null
            && p.mic
            && (tapped
                || actual.equals(msg)
                || position(p.entry, "Start") > 0
                || position(p.entry, "End") > 0)
            && (placeholder(actual)
                || actual.isEmpty()
                || actual.equals(Messaging.hintLabel(p.entry)))) return confirmInput(p, actual);
        if (actual.equals(msg) && !ChatAction.hint(p.entry)) {
          if (a.auto) return "Matching draft already present. No duplicate sent.";
          a.status("Matching draft found · waiting for confirmation");
          if (Assist.ask(
                  a,
                  "The draft already matches your request for "
                      + to
                      + ". Review it before sending.",
                  new String[] {"Send existing draft", "Keep draft"})
              != 0)
            return "The requested text is already in the composer. No send button was pressed.";
          p = a.page(to);
          if (!fresh(p) || ChatAction.hint(p.entry) || !msg.equals(Video.str(p.entry.getText())))
            return "The chat or matching draft changed. No message sent.";
          existing = true;
          break;
        }
        boolean possible =
            placeholder(actual)
                || (!actual.isEmpty() && actual.equals(Messaging.hintLabel(p.entry)))
                || actual.isEmpty();
        if (!possible
            || !actual.isEmpty()
                && !ChatAction.hint(p.entry)
                && (position(p.entry, "Start") > 0 || position(p.entry, "End") > 0))
          return "An existing draft or selection is present. It was preserved. No message sent.";
        if (!focused && Messaging.editable(p.entry) && !p.entry.isFocused() && fresh(p)) {
          focused = true;
          a.status("Rechecking the field after focus");
          p.entry.performAction(1);
        }
      }
      if (clear == 0
          && p.mic
          && p.send == null
          && !tapped
          && Messaging.editable(p.entry)
          && p.entry.isClickable()
          && (!focused || System.nanoTime() > until - 1800000000L)
          && fresh(p)) {
        tapped = true;
        a.status("Refreshing the message field with the keyboard open");
        a.click(p.entry);
      }
      if (clear == 0 && !assisted && System.nanoTime() >= until) {
        if (directApp()) return confirmInput(p, actual);
        assisted = true;
        a.status("Waiting for an empty message field · Recheck or Stop");
        if (Assist.ask(
                a,
                "Open the keyboard and check the message field. Recheck resumes this task only if"
                    + " Android confirms the field is empty.",
                new String[] {"Recheck"})
            == 0) {
          until = System.nanoTime() + 1800000000L;
          p = a.page(to);
          continue;
        }
        if (a.stop.get()) return "Task cancelled.";
      }
      if (System.nanoTime() >= until)
        return p.mic
            ? "The microphone is visible but the app did not confirm an empty field. No text was"
                  + " replaced."
            : "The app did not distinguish a placeholder from a draft. No text was replaced.";
      Pulse.await(clear == 0 ? 210 : 160);
      p = a.page(to);
    }
    if (!existing && (!fresh(p) || !empty(p.entry)))
      return "The recipient or draft changed before typing. No message sent.";
    if (a.other != null) a.other.bound = p.entry;
    a.status(
        existing ? "Checking the confirmed draft" : "Entering and checking the requested message");
    if (!existing && !a.type(p.entry, msg)) return "Text input failed. No message sent.";
    boolean simAsked = false;
    until = System.nanoTime() + 4000000000L;
    while (true) {
      Pulse.await(180);
      p = a.page(to);
      if (a.stop.get()) return "Task cancelled. Check any draft in " + a.app + ".";
      if (p.simPicker && a.other != null && a.other.sms) {
        if (!simAsked) {
          a.notifyUser("Choose the sending SIM in Messages. AndDive will not pick a SIM.");
          simAsked = true;
          until = System.nanoTime() + 30000000000L;
        }
        if (System.nanoTime() >= until)
          return "SIM selection timed out. Review the conversation before retrying.";
        continue;
      }
      if (!same(p))
        return "Chat or composer changed after typing. Review the draft. No send action taken.";
      boolean exact = !ChatAction.hint(p.entry) && msg.equals(Video.str(p.entry.getText()));
      if (exact
          && p.send != null
          && Messaging.window(p.send) == win
          && Rules.paired(p.entry, p.send)) break;
      if (System.nanoTime() >= until)
        return exact
            ? "No unique enabled Send button was verified. Review the draft."
            : "The entered text did not match the requested message. Review the draft.";
    }
    AccessibilityNodeInfo candidate = p.send;
    Pulse.await(100);
    p = a.page(to);
    if (!fresh(p)
        || p.simPicker
        || p.send == null
        || !candidate.equals(p.send)
        || ChatAction.hint(p.entry)
        || !msg.equals(Video.str(p.entry.getText()))
        || !Rules.paired(p.entry, p.send)
        || !SmsControls.safeChildren(p.send, 0)
        || !attempted.compareAndSet(false, true))
      return "Recipient, text or Send control changed. No tap was sent.";
    if (!Retry.check(a, to, msg, true)) return Retry.BLOCKED;
    int before = p.outgoing;
    if (!a.click(p.send))
      return "Could not confirm the Send action. Check the chat before retrying.";
    a.sentTap = true;
    until = System.nanoTime() + 3000000000L;
    while (!a.stop.get() && System.nanoTime() < until) {
      Pulse.await(250);
      p = a.page(to);
      if (p.simPicker)
        return "Finish SIM selection in Messages. Send was tapped once. Check the thread before"
                   + " retrying.";
      if (same(p) && empty(p.entry) && p.outgoing > before)
        return "A new matching outgoing message is visible. Delivery remains unconfirmed.";
      if (same(p) && empty(p.entry) && p.send == null)
        return "Tapped Send in the verified chat. The composer cleared. Delivery is unconfirmed.";
    }
    return "Send was tapped once. Check " + a.app + " before retrying.";
  }
}
