package dive;

import android.content.Intent;
import android.os.*;
import android.view.accessibility.AccessibilityNodeInfo;
import io.agents.pokeclaw.agent.AgentCallback;
import io.agents.pokeclaw.service.ClawAccessibilityService;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.*;

final class ChatAction {
  static final String WA = "com.whatsapp";
  static final Pattern OPEN =
      Pattern.compile("(?iu)^(?:please +)?(?:open|launch|start) +whats ?app[.! ]*$");
  static final Pattern SEND =
      Pattern.compile(
          "(?iu)^(?:please +)?(?:(?:open|launch|start) +whats ?app *,? +(?:and +)?(?:then +)?send"
              + " +(.+?) +to +(.+?)|send +(.+?) +to +(.+?) +(?:on|via|using) +whats ?app)[.! ]*$");

  static String unquote(String x) {
    return x.trim().replaceFirst("^[“\u0027\"](.+)[”\u0027\"]$", "$1");
  }

  static String[] parse(String raw) {
    return Messaging.parse(raw);
  }

  boolean auto, all, sentTap;
  String fixedPackage, recipientKey;
  Batch.Roster roster;
  String currentText;
  boolean telegram;
  String app = "WhatsApp";

  String display(String s) {
    return s.replace("WhatsApp", app);
  }

  String selected = WA;
  ClawAccessibilityService svc;
  AtomicBoolean stop;
  AgentCallback cb;
  int step;

  void status(String s) {
    cb.onToolCall(++step, "anddive_status", display(s), "");
  }

  static String text(AccessibilityNodeInfo n) {
    return Video.str(n.getText()).trim();
  }

  static String id(AccessibilityNodeInfo n) {
    String s = Video.id(n);
    return s.substring(s.lastIndexOf('/') + 1);
  }

  Phone phone;
  Tg tg;
  Clients other;
  String savedTarget;
  boolean savedChoice;

  static boolean direct(String to, boolean wa, boolean haveNumber) {
    return wa && !haveNumber && !to.trim().isEmpty() && !Phone.looks(to);
  }

  static boolean exactRow(String value, String to) {
    String x = Messaging.clean(value.split("\n", 2)[0]);
    return Messaging.same(x, to)
        || x.length() > to.length()
            && Messaging.same(x.substring(0, to.length()), to)
            && x.substring(to.length())
                .matches("(?iu), (?:online|offline|last seen.*|recently|mobile|contact)");
  }

  static boolean titleMatches(AccessibilityNodeInfo n, String to) {
    return n != null
        && (Messaging.same(Rules.title(n), to)
            || exactRow(Video.str(n.getContentDescription()), to));
  }

  static boolean privateRow(String s, String name) {
    String v = Messaging.clean(s), target = Messaging.clean(name);
    if (target.isEmpty()
        || v.length() <= target.length()
        || !v.regionMatches(true, 0, target, 0, target.length())) return false;
    return v.substring(target.length())
            .matches(
                "(?iu), (?:online|offline|last seen(?: recently| within (?:a week|a month)| a long"
                    + " time ago| (?:today|yesterday|on .+|[0-9]+ .+)(?: at .+)?| at .+|"
                    + " [0-9]+:[0-9]+(?: [ap]m)?)|recently)")
        && !v.matches("(?isu).*(?:@|[0-9]+ (?:members|subscribers)|https?://).*");
  }

  static android.graphics.Rect bounds(AccessibilityNodeInfo n) {
    android.graphics.Rect r = new android.graphics.Rect();
    n.getBoundsInScreen(r);
    return r;
  }

  final class Page {
    final List<AccessibilityNodeInfo> localRows = new ArrayList<>();
    int publicTop = Integer.MAX_VALUE;

    void finishRows(String to) {
      if (!telegram
          || tg != null
          || field == null
          || !Messaging.same(text(field), to)
          || !safeQuery(this)) {
        localRows.clear();
        return;
      }
      int y = bounds(field).bottom;
      for (int j = localRows.size() - 1; j >= 0; j--) {
        AccessibilityNodeInfo row = localRows.get(j);
        android.graphics.Rect b = bounds(row);
        if (b.top < y
            || b.bottom > publicTop
            || b.height() <= 0
            || b.bottom > height
            || Messaging.window(field) != Messaging.window(row)) localRows.remove(j);
      }
      localRows.sort((a, b) -> Integer.compare(bounds(a).top, bounds(b).top));
      if (!localRows.isEmpty()) {
        count += localRows.size();
        contact = localRows.get(0);
        ready = true;
      }
    }

    AccessibilityNodeInfo navigate;
    boolean manyFields, lockHint, detailsScreen, inChatSearch;
    boolean simPicker;
    int outgoing;
    boolean attachment, mic;
    boolean unavailable;
    String identity;
    boolean group;
    AccessibilityNodeInfo header, subtitle, infoName, infoNumber, up;
    int height;
    boolean back, chatInput;
    AccessibilityNodeInfo topTitle;
    int budget = 660, count;
    boolean ambiguous;
    boolean ready, locked, setup;
    AccessibilityNodeInfo contact, title, entry, send, search, field, newChat;

    void walk(AccessibilityNodeInfo n, String to, int depth, AccessibilityNodeInfo button) {
      if (n == null
          || --budget < 0
          || depth > 32
          || !selected.contentEquals(Video.str(n.getPackageName()))) return;
      if (depth == 0) {
        android.graphics.Rect rect = new android.graphics.Rect();
        n.getBoundsInScreen(rect);
        height = rect.height();
      }
      if (n.isVisibleToUser()) {
        String key = id(n), t = text(n), desc = Video.str(n.getContentDescription());
        if (n.isClickable() && n.isEnabled()) button = n;
        Composer.inspect(this, n, key, desc);
        if (!telegram && other == null) {
          if (key.matches(
              "action_search_chat|contact_info_header|contact_info_header_name|contact_subtitle|contact_info_phone|contact_info_phone_number|contact_info_number|contact_info_header_phone"))
            detailsScreen = true;
          if (key.matches(
              "action_search_up|action_search_down|search_chat_up|search_chat_down|conversation_search_view"))
            inChatSearch = true;
        }
        if (telegram && tg == null) {
          if ((t.isEmpty() ? desc : t)
                  .matches("(?iu)Global search|Public posts|Messages|Channels|Media|Links|Files")
              && Video.str(n.getClassName()).endsWith("TextView"))
            publicTop = Math.min(publicTop, bounds(n).top);
          if (!n.isClickable()
              && n.isEnabled()
              && Video.str(n.getClassName()).endsWith("ViewGroup")
              && privateRow(t.isEmpty() ? desc : t, to)) localRows.add(n);
        }
        if (Rules.group(key, t, desc, Messaging.top(n, height))) group = true;
        if (telegram
            && tg == null
            && Rules.telegramHeader(n, desc, height)
            && !Rules.title(n).isEmpty()) {
          if (title != null && !Messaging.same(Rules.title(title), Rules.title(n)))
            ambiguous = true;
          title = n;
        }
        if (other != null) other.scan(this, n, key, t, desc, button);
        else {
          if (tg != null) tg.scan(this, n, key, t, desc, button);
          if (phone != null) {
            if (key.matches(
                "group_info_header|group_info_title|group_participants|conversation_group_subtitle|group_subject|group_info_container"))
              group = true;
            if (key.matches(
                    "conversation_contact_number|conversation_phone_number|conversation_header_phone_number")
                && !t.isEmpty()) {
              if (subtitle != null) ambiguous = true;
              subtitle = n;
            }
            if (key.matches(
                    "contact_subtitle|contact_info_phone|contact_info_phone_number|contact_info_number|contact_phone_number|contact_info_phone_text|contact_info_subtitle|contact_info_header_subtitle|contact_info_header_phone")
                && Phone.looks(t)) {
              if (infoNumber != null && !Messaging.same(text(infoNumber), t)) ambiguous = true;
              infoNumber = n;
            }
            if (key.matches(
                    "contact_title|contact_info_name|contact_info_title|contact_info_header_name|contact_info_header_title|contact_name|toolbar_title|action_bar_title")
                && !t.isEmpty()) {
              if (infoName != null && !Messaging.same(text(infoName), t)) ambiguous = true;
              infoName = n;
            }
            if (n.isClickable()
                && n.isEnabled()
                && Messaging.top(n, height)
                && (desc.matches("(?iu)Back|Navigate up|Go back")
                    || key.matches("back|back_button|toolbar_back|wds_toolbar_nav_button"))) {
              if (up != null) ambiguous = true;
              up = n;
            }
          }
          if (telegram && Messaging.top(n, height)) {
            if (desc.matches("(?iu)Back|Navigate up|Go back") && n.isClickable()) back = true;
            if (!Messaging.editable(n)
                && Messaging.same(t, to)
                && Video.str(n.getClassName()).endsWith("TextView")) topTitle = n;
          }
          boolean searchEdit =
              Messaging.editable(n)
                      && Messaging.top(n, height)
                      && !Boolean.TRUE.equals(Composer.property(n, "isPassword"))
                      && !key.matches(
                          "entry|message_entry|conversation_entry|chat_message_input|message_input")
                      && (key.contains("search")
                          || searchLabel(desc)
                          || searchLabel(Messaging.hintLabel(n))
                          || searchLabel(t))
                  || (telegram
                      ? Messaging.search(n, desc, t, height)
                      : Messaging.editable(n)
                          && Messaging.top(n, height)
                          && (key.contains("search")
                              || desc.matches(
                                  "(?iu)Search(?: chats| contacts| WhatsApp)?|Ask Meta AI or"
                                      + " Search")
                              || Messaging.hintLabel(n)
                                  .matches(
                                      "(?iu)Search(?: chats| contacts| WhatsApp)?|Ask Meta AI or"
                                          + " Search")));
          if (telegram
              && Messaging.editable(n)
              && !searchEdit
              && (desc.matches("(?iu)Message|Type a message|Write a message")
                  || Messaging.hintLabel(n).matches("(?iu)Message|Type a message|Write a message")
                  || t.equals("Message") && hint(n))) chatInput = true;
          if (key.startsWith("eula_")
              || key.startsWith("register_phone_")
              || t.matches(
                  "(?iu)Welcome to WhatsApp|Agree and continue|Enter your phone number|You.ve been"
                      + " logged out"))
            setup = true;
          if (key.equals("new_chat_fab") || desc.equalsIgnoreCase("New chat")) newChat = button;
          if (Boolean.TRUE.equals(Composer.property(n, "isPassword"))
              || key.matches(
                  "app_lock|fingerprint_prompt|authentication_prompt|passcode_view|pin_input|passcode_input|lock_screen"))
            locked = true;
          if ((Messaging.top(n, height) || depth < 4)
              && t.matches(
                  "(?i)WhatsApp locked|Unlock WhatsApp|Use fingerprint to unlock|App"
                      + " locked|Telegram locked|Unlock Telegram|Enter your passcode|Enter"
                      + " passcode|Verify your identity|Use biometrics to unlock"))
            lockHint = true;
          if (telegram
              && tg == null
              && Messaging.top(n, height)
              && !Messaging.editable(n)
              && titleMatches(n, to)
              && Video.str(n.getClassName()).endsWith("FrameLayout")
              && n.isClickable()) topTitle = n;
          if (tg == null
              && (key.matches(
                      "conversation_contact_name|conversation_title|conversation_contact|conversation_contact_name_text|conversation_header_title|chat_title|conversation_title_text|toolbar_title|conversation_contact_name_view|chat_title_text|action_bar_title")
                  || telegram
                      && button != null
                      && Video.str(button.getClassName()).endsWith("ChatAvatarContainer"))
              && !t.isEmpty()
              && (!telegram || Messaging.same(t, to))) {
            if (title != null && !Messaging.same(Rules.title(title), t)) ambiguous = true;
            title = n;
            if (phone != null
                && button != null
                && (button == n
                    || id(button)
                        .matches(
                            "conversation_contact|conversation_contact_name|conversation_header|conversation_title|conversation_contact_name_container|conversation_contact_container|conversation_header_container|conversation_contact_name_layout")))
              header = button;
          }
          if (anchored(n) && Messaging.editable(n) && Messaging.top(n, height)) searchEdit = true;
          if (n.isEnabled()
              && (key.matches(
                      "entry|message_entry|conversation_entry|message_input|chat_message_input|message_edit_text|edit_field")
                  || telegram && Messaging.editable(n) && !key.contains("search") && !searchEdit)) {
            if (entry != null) ambiguous = true;
            entry = n;
          }
          if (Composer.send(n, key, desc, telegram || !key.isEmpty() && key.contains("send"))) {
            if (send != null) ambiguous = true;
            send = n;
          }
          if (Messaging.top(n, height)
              && button != null
              && (key.matches(
                      "back|back_button|toolbar_back|up|back_btn|whatsapp_toolbar_home|wds_toolbar_nav_button")
                  || desc.matches("(?iu)Back|Navigate up|Go back"))) navigate = button;
          if (anchored(n) && Messaging.editable(n) && Messaging.top(n, height)) searchEdit = true;
          if (searchEdit) {
            if (field != null && field != n) manyFields = true;
            field = n;
          }
          if (field == null
              && Messaging.editable(n)
              && key.matches(
                  "search_src_text|search_input|search_edit_text|search_text_input|search_view_edit_text|search_query|search_view_input"))
            field = n;
          if (button != null
              && (key.matches(
                      "menuitem_search|search_bar|search_button|menu_search|persistent_search_bar|my_search_bar|search_bar_container|search_bar_inner_layout|search_bar_layout|search_btn|search_hint|search_view|search_input_container")
                  || desc.matches("(?iu)Search(?: chats| contacts| WhatsApp)?")
                  || t.matches("(?iu)Search|Search chats|Ask Meta AI or Search"))
              && (key.contains("search") || !desc.isEmpty() || key.isEmpty())) search = button;
          if (button != null
              && Messaging.top(n, height)
              && !Messaging.editable(n)
              && (searchLabel(desc)
                  || searchLabel(t)
                  || key.matches(
                      "search_action|action_search|search_icon|search_menu|search_container|search_box|search_bar_view|search_bar_text|search_view_container|search_chats")))
            search = button;
          if (telegram
                  && (key.matches("dialog_name|contact_title|user_name|search_result_title")
                      || field != null
                          && Messaging.same(text(field), to)
                          && !Messaging.top(n, height)
                          && !Messaging.editable(n)
                          && Messaging.same(t, to)
                          && Video.str(n.getClassName()).endsWith("TextView"))
              || key.matches(
                  "contact_row_name|contact_picker_row_name|contactpicker_contact_name|contact_picker_contact_name|search_result_chat_name|conversations_row_contact_name_text|contactpicker_row_contact_name|conversation_row_name|search_result_contact_name")
              || key.equals("conversations_row_contact_name")
              || key.equals("contactpicker_row_name")
              || key.equals("contact_name")
              || key.equals("conversation_row_contact_name")) {
            ready = true;
            if (Messaging.same(t, to) && button != null) {
              contact = button;
              count++;
            }
          } else if (!localRows.contains(n)
              && button != null
              && !Messaging.editable(n)
              && !Messaging.top(n, height)
              && (telegram ? exactRow(Tg.label(n), to) : Messaging.same(Tg.label(n), to))
              && (key.matches(
                      "contact_picker_name|contact_row_title|chat_row_title|conversation_name|contact_picker_contact_name_text|conversations_row_name|search_result_name|chat_name|contact_name_text")
                  || telegram
                      && (Video.str(n.getClassName())
                              .matches(".*(?:ProfileSearchCell|UserCell|DialogCell|ContactCell)")
                          || field != null
                              && Messaging.same(text(field), to)
                              && n.isClickable()
                              && Video.str(n.getClassName())
                                  .matches(".*(?:FrameLayout|ViewGroup|View)")
                              && !desc.matches(
                                  "(?isu).*(?:subscribers|members|group|channel|bot).*"))
                  || field != null
                      && Messaging.same(text(field), to)
                      && Video.str(n.getClassName()).endsWith("TextView")
                      && key.isEmpty())) {
            contact = button;
            count++;
            ready = true;
          }
          if (key.equals("conversations_list")
              || key.equals("fab")
              || key.equals("home_tab_chats")
              || key.equals("chats")
              || desc.equalsIgnoreCase("New chat")) ready = true;
        }
      }
      for (int i = 0; i < n.getChildCount() && budget > 0; i++)
        walk(n.getChild(i), to, depth + 1, button);
    }

    boolean chat(String to) {
      if (group || attachment && entry == null) return false;
      if (other != null) return other.verified(this);
      if (tg != null) return tg.verified(this);
      if (phone != null) return phone.verified(this);
      if (telegram
          && title == null
          && topTitle != null
          && field == null
          && entry != null
          && (back
              || navigate != null
              || Rules.telegramHeader(
                  topTitle, Video.str(topTitle.getContentDescription()), height))
          && (chatInput
              || send != null
              || Composer.voice(id(entry), Video.str(entry.getContentDescription()))
              || mic)) title = topTitle;
      return !ambiguous
          && budget > 0
          && !setup
          && !locked
          && field == null
          && entry != null
          && title != null
          && Messaging.window(entry) >= 0
          && Messaging.window(entry) == Messaging.window(title)
          && (telegram ? titleMatches(title, to) : Messaging.same(text(title), to));
    }

    boolean usable() {
      return !setup
          && !locked
          && (telegram && entry != null
              || newChat != null
              || ready
              || entry != null && title != null
              || field != null
              || search != null);
    }
  }

  long generation;

  AccessibilityNodeInfo root() {
    try {
      if (android.content.Context.class.isInstance(svc)
          && Locks.bound != null
          && Locks.bound != svc) {
        svc = (ClawAccessibilityService) Locks.bound;
        searchAnchor = null;
        searchWindow = -1;
        Pulse.note("Reconnected accessibility service");
      }
      return Pulse.active(svc, selected);
    } catch (RuntimeException e) {
      return null;
    }
  }

  Page page(String name) {
    generation = Pulse.epoch;
    Page p = new Page();
    p.walk(root(), name, 0, null);
    p.finishRows(name);
    if (p.lockHint && (p.entry == null || p.title == null && p.topTitle == null)) p.locked = true;
    return p;
  }

  static boolean hint(AccessibilityNodeInfo n) {
    try {
      return Boolean.TRUE.equals(
          AccessibilityNodeInfo.class.getMethod("isShowingHintText").invoke(n));
    } catch (Exception e) {
      return false;
    }
  }

  boolean click(AccessibilityNodeInfo n) {
    return Pulse.fresh(svc, n, selected, generation, stop) && n.performAction(16);
  }

  boolean type(AccessibilityNodeInfo n, String value) {
    Bundle args = new Bundle();
    args.putCharSequence("ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE", value);
    return Pulse.fresh(svc, n, selected, generation, stop) && n.performAction(0x200000, args);
  }

  static final String SETUP =
      "This WhatsApp instance is on its sign-in or setup screen. Choose a signed-in instance. No"
          + " message sent.";

  void notifyUser(String s) {
    status(s);
    try {
      android.app.Activity a = Panel.screen.get();
      if (a != null) a.runOnUiThread(() -> android.widget.Toast.makeText(a, display(s), 1).show());
    } catch (Exception ignored) {
    }
  }

  Page waitForChat(String to) throws InterruptedException {
    notifyUser("Open the intended chat in this WhatsApp instance. Waiting up to 30 seconds.");
    long end = SystemClock.elapsedRealtime() + 30000;
    Page p = null;
    int stable = 0;
    while (!stop.get() && SystemClock.elapsedRealtime() < end) {
      Pulse.await(350);
      p = page(to);
      if (p.setup) return p;
      if (p.group && p.entry != null) return p;
      if (p.chat(to)) {
        if (++stable == 2) return p;
      } else stable = 0;
    }
    return null;
  }

  static boolean searchLabel(String s) {
    return s.matches(
        "(?iu)(?:search(?: for)?(?: (?:in"
            + " )?(?:chats|contacts|messages|whatsapp|telegram|people|chats and contacts))?|ask"
            + " meta ai or search|search or start new chat)[. …]*");
  }

  String issue = "Recipient lookup incomplete";
  boolean fallbackAllowed;
  AccessibilityNodeInfo searchAnchor;
  int searchWindow = -1;

  boolean anchored(AccessibilityNodeInfo n) {
    return n != null
        && searchAnchor != null
        && searchWindow >= 0
        && Messaging.window(n) == searchWindow
        && searchAnchor.equals(n)
        && selected.equals(Video.str(n.getPackageName()));
  }

  boolean enterViaIme(Page p, String value) {
    if (!safeQuery(p)
        || !anchored(p.field)
        || !Boolean.TRUE.equals(Composer.property(p.field, "isFocused"))
        || !Messaging.empty(p.field)
        || !Pulse.fresh(svc, p.field, selected, generation, stop)) return false;
    try {
      Object method = svc.getClass().getMethod("getInputMethod").invoke(svc);
      Object conn = method.getClass().getMethod("getCurrentInputConnection").invoke(method);
      if (conn == null || stop.get() || generation != Pulse.epoch) return false;
      conn.getClass()
          .getMethod(
              "commitText",
              CharSequence.class,
              int.class,
              Class.forName("android.view.inputmethod.TextAttribute"))
          .invoke(conn, value, 1, null);
      return true;
    } catch (Exception unavailable) {
      return false;
    }
  }

  Page fail(String s) {
    issue = s;
    status(s);
    return null;
  }

  boolean safeQuery(Page p) {
    if (p == null
        || p.detailsScreen
        || p.inChatSearch
        || p.field == null
        || p.manyFields
        || p.entry != null
        || p.locked
        || p.setup
        || p.ambiguous
        || p.budget <= 0) return false;
    AccessibilityNodeInfo n = p.field;
    return Messaging.editable(n)
        && Messaging.top(n, p.height)
        && !Boolean.TRUE.equals(Composer.property(n, "isPassword"))
        && !Composer.placeholder(Messaging.hintLabel(n))
        && (anchored(n)
            || id(n).contains("search")
            || searchLabel(Messaging.hintLabel(n))
            || searchLabel(Video.str(n.getContentDescription()))
            || searchLabel(text(n))
            || telegram && p.back && p.title == null);
  }

  boolean selectedDuplicate;

  boolean openLocal(AccessibilityNodeInfo row) {
    try {
      android.graphics.Rect b = bounds(row);
      if (b.width() < b.height() * 2
          || b.height() < 36
          || b.left < 0
          || b.top < 0
          || !Pulse.fresh(svc, row, selected, generation, stop)) return false;
      if (!b.equals(bounds(row)) || stop.get() || generation != Pulse.epoch) return false;
      return Boolean.TRUE.equals(
          svc.getClass()
              .getMethod("o", int.class, int.class)
              .invoke(svc, b.centerX(), b.centerY()));
    } catch (Exception e) {
      return false;
    }
  }

  Page localChoice(Page before, String to) throws InterruptedException {
    int n = before.localRows.size(), pick = 0;
    if (roster != null && n != before.count)
      return fail("Mixed result types prevented reliable identification");
    if (roster == null && (n != before.count || n > 4)) {
      issue = "Multiple matches. Open the intended private conversation";
      selectedDuplicate = true;
      return waitForChat(to);
    }
    String[] labels = new String[n];
    for (int j = 0; j < n; j++)
      labels[j] = (j + 1) + " · " + Messaging.clean(Tg.label(before.localRows.get(j)));
    status("Found " + n + " matching local Telegram " + (n == 1 ? "chat" : "chats"));
    if (roster != null) {
      List<String> identities = new ArrayList<>();
      for (AccessibilityNodeInfo row : before.localRows)
        identities.add(Batch.normal(Tg.label(row)));
      pick = roster.choose(identities);
      if (roster.keys.size() < n)
        status("Some same-name profiles are indistinguishable and will be skipped");
      if (pick < 0) return fail("Could not distinguish the matching local Telegram profiles");
      recipientKey = "tg-row:" + identities.get(pick);
    } else if (n > 1) {
      selectedDuplicate = true;
      pick = Assist.ask(this, "Choose a private chat by its status. Stop if unsure.", labels);
      if (pick < 0) return fail("No recipient selected");
    }
    Pulse.await(350);
    Page now = page(to);
    if (!safeQuery(now)
        || now.group
        || now.count != n
        || now.localRows.size() != n
        || Messaging.window(before.field) != Messaging.window(now.field)
        || !Messaging.same(text(now.field), to))
      return fail("The search changed. Check the recipient and retry");
    for (int j = 0; j < n; j++) {
      AccessibilityNodeInfo old = before.localRows.get(j), row = now.localRows.get(j);
      if (!old.equals(row)
          || !Messaging.same(Tg.label(old), Tg.label(row))
          || !bounds(old).equals(bounds(row)))
        return fail("The contact list changed. Check the recipient and retry");
    }
    if (!openLocal(now.localRows.get(pick)))
      return fail("Could not safely open the matching Telegram row");
    return verifyOpened(to);
  }

  Page verifyOpened(String to) throws InterruptedException {
    status("Contact selected. Checking private chat title and message field");
    for (int j = 0; j < 22 && !stop.get(); j++) {
      Pulse.await(280);
      Page p = page(to);
      if (p.setup || p.chat(to) || p.group) return p;
    }
    return fail(
        "Opened a result but could not verify its exact private chat title and message field");
  }

  Page locate(String to, Page p) throws InterruptedException {
    if (roster == null && p.chat(to) || p.setup || stop.get()) return p;
    if (p.inChatSearch || p.detailsScreen)
      return fail("This is a conversation search or contact details screen. Return to Chats first");
    if (p.entry != null) {
      if (p.navigate == null
          || !(Messaging.empty(p.entry)
              || p.mic && p.send == null && Composer.placeholder(text(p.entry)))
          || p.attachment
          || p.locked
          || p.ambiguous)
        return fail(
            "Another chat is open. Return to the chat list first. Existing drafts are preserved");
      status("Returning to the conversation list");
      if (!click(p.navigate)) return fail("Could not return safely to the chat list");
      for (int j = 0; j < 15 && !stop.get(); j++) {
        Pulse.await(250);
        p = page(to);
        if (p.entry == null && p.usable()) break;
      }
      if (p.entry != null) return fail("The previous chat is still open");
    }
    if (p.setup || p.locked || p.group || p.budget <= 0)
      return fail("A private chat list could not be verified");
    boolean queried = false;
    if (roster != null || p.count == 0 || p.field != null) {
      status(
          telegram ? "Looking for Telegram global search" : "Looking for WhatsApp contact search");
      for (int n = 0;
          n < 3 && p.field == null && (roster != null || p.count == 0) && !stop.get();
          n++) {
        if (p.detailsScreen || p.inChatSearch || p.entry != null || p.locked || p.setup)
          return fail("Chat list changed before search");
        AccessibilityNodeInfo b = p.search != null ? p.search : p.newChat;
        if (b != null && click(b)) {
          for (int j = 0; j < 14 && !stop.get(); j++) {
            Pulse.await(260);
            p = page(to);
            if (p.entry != null
                || p.field != null
                || p.count != 0
                || p.locked
                || p.setup
                || j > 5 && p.search != null) break;
          }
        } else {
          Pulse.await(320);
          p = page(to);
        }
      }
      if (p.field != null) {
        if (!safeQuery(p)) return fail("Could not distinguish the search box from a message field");
        status("Focusing the search box");
        searchAnchor = p.field;
        searchWindow = Messaging.window(p.field);
        if (!Messaging.same(text(p.field), to)) {
          click(p.field);
          Pulse.await(300);
          p = page(to);
          if (safeQuery(p)
              && anchored(p.field)
              && Pulse.fresh(svc, p.field, selected, generation, stop)) p.field.performAction(1);
        }
        long deadline = System.nanoTime() + 6500000000L, attemptAt = 0;
        int attempts = 0;
        while (!stop.get() && System.nanoTime() < deadline) {
          Pulse.await(300);
          p = page(to);
          if (p.locked || p.setup || p.entry != null || p.manyFields) break;
          if (!safeQuery(p) || Messaging.window(p.field) != searchWindow) continue;
          if (Messaging.same(text(p.field), to)) break;
          if (System.nanoTime() < attemptAt || attempts >= 4) continue;
          status(attempts == 0 ? "Entering the recipient name" : "Refreshing the search field");
          if (attempts != 2 || !enterViaIme(p, to)) type(p.field, to);
          attempts++;
          attemptAt = System.nanoTime() + 1100000000L;
        }
        if (!safeQuery(p) || !Messaging.same(text(p.field), to)) {
          fallbackAllowed =
              !p.locked
                  && !p.setup
                  && !p.ambiguous
                  && p.entry == null
                  && !p.manyFields
                  && p.budget > 0;
          return fail("Name entry was not confirmed in the search box");
        }
        status("Search text verified. Waiting for exact matches");
        queried = true;
        long end = System.nanoTime() + 8500000000L, first = 0;
        while (!stop.get() && System.nanoTime() < end) {
          Pulse.await(300);
          p = page(to);
          if (p.chat(to)) return p;
          if (p.budget == 660) {
            first = 0;
            continue;
          }
          if (!safeQuery(p) || !Messaging.same(text(p.field), to))
            return fail("Search changed while results were loading");
          if (p.count > 0) {
            if (first == 0) first = System.nanoTime();
            if (System.nanoTime() - first > 800000000L) break;
          } else first = 0;
        }
      }
    }
    if (stop.get()) return null;
    if (p.count == 0) {
      fallbackAllowed = p.entry == null && !p.locked && !p.setup && !p.ambiguous && p.budget > 0;
      return fail(
          queried
              ? "No exact contact row was found for the verified search"
              : "No accessible contact search box was found");
    }
    if (roster != null && !queried) return fail("Could not verify a complete contact search");
    if (queried && !p.localRows.isEmpty()) return localChoice(p, to);
    if (roster != null && (p.count > 1 || roster.scanned))
      return fail("These contacts lack distinct identifiers. No automatic selection was made");
    if (p.count > 1) {
      selectedDuplicate = true;
      issue = "Several contacts matched. Select the intended private chat";
      return waitForChat(to);
    }
    Pulse.await(300);
    p = page(to);
    if (p.chat(to)) return p;
    if (p.locked
        || p.setup
        || p.entry != null
        || p.count != 1
        || p.ambiguous
        || p.group
        || p.budget <= 0
        || queried && (!safeQuery(p) || !Messaging.same(text(p.field), to)))
      return fail("The matching result changed before it could be opened");
    if (!click(p.contact)) return fail("The contact row could not be activated");
    return verifyOpened(to);
  }

  String contactFallback(String to) throws Exception {
    if (telegram) {
      Page current = page(to);
      if (current.chat(to)) {
        Pulse.await(300);
        if (page(to).chat(to)) return null;
      }
    }
    if (!android.content.Context.class.isInstance(svc)
        || !ContactsGate.allowed((android.content.Context) (Object) svc))
      return issue + ". Contacts permission is optional for phone lookup. No message sent.";
    Clients c = new Clients(this, to);
    status("Checking exact saved contact numbers");
    String err = Sms.resolve(c);
    if (err != null) return err;
    if (c.destination == null || stop.get())
      return issue + ". No unique saved number selected. No message sent.";
    if (Assist.ask(this, "Use this saved number for " + to + "?", new String[] {c.destination})
        != 0) return "Number lookup cancelled. No message sent.";
    Intent i;
    if (telegram) {
      tg = new Tg(this, c.destination, c.region);
      i = Tg.link(c.destination, selected, false);
    } else {
      phone = new Phone(this, c.destination, c.region);
      i = Phone.link(c.destination, selected);
    }
    if (i == null || i.resolveActivity(svc.getPackageManager()) == null || stop.get())
      return "Recipient link unavailable. No message sent.";
    svc.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    String lock = awaitUnlock(to);
    if (lock != null) return lock;
    return telegram ? tg.verify() : phone.verify();
  }

  String awaitUnlock(String to) throws InterruptedException {
    long start = SystemClock.elapsedRealtime(), until = start + 60000;
    boolean sawLock = false;
    boolean prompted = false;
    int stable = 0, scans = 0;
    while (!stop.get() && SystemClock.elapsedRealtime() < until) {
      Pulse.await(300);
      if (++scans == 3 || scans % 12 == 0) {
        Pulse.refreshService(svc);
        if (android.content.Context.class.isInstance(svc) && Locks.enabled() == 0)
          return "Accessibility is off. Open AndDive Settings → Permissions to reconnect. No"
                     + " message sent.";
      }
      AccessibilityNodeInfo root = root();
      if (scans == 3 || scans % 20 == 0)
        Pulse.note(
            root == null
                ? "No active application root"
                : selected.equals(Video.str(root.getPackageName()))
                    ? "Selected app has focus"
                    : "Another window has focus");
      if (root != null && selected.contentEquals(Video.str(root.getPackageName()))) {
        Page p = new Page();
        p.walk(root, to, 0, null);
        if (p.lockHint && (p.entry == null || p.title == null && p.topTitle == null))
          p.locked = true;
        sawLock = p.locked;
        if (scans == 3 || scans % 20 == 0)
          Pulse.note(
              "Lock indication="
                  + p.locked
                  + " title="
                  + (p.title != null || p.topTitle != null)
                  + " composer="
                  + (p.entry != null));
        if (!p.locked && p.budget < 660) {
          if (++stable >= 2) {
            if (prompted) status("Application active · verifying the current screen");
            return null;
          }
          continue;
        }
      }
      stable = 0;
      if (!prompted && SystemClock.elapsedRealtime() - start >= 2200) {
        prompted = true;
        notifyUser(
            "Waiting for "
                + app
                + ". Choose the profile or unlock it manually. AndDive will resume automatically"
                + " within 60 seconds.");
      }
    }
    return stop.get()
        ? "Task cancelled."
        : sawLock
            ? "Unlock " + app + " manually and retry. No message sent."
            : "Accessibility could not read the active "
                + app
                + " window. Check the chosen profile and Accessibility service. No message sent.";
  }

  String run(String[] a) throws Exception {
    String to = a[0], msg = a[1];
    app = a.length > 2 ? a[2] : "WhatsApp";
    telegram = app.equalsIgnoreCase("Telegram") || app.equalsIgnoreCase("Telegram X");
    boolean wa = app.equalsIgnoreCase("WhatsApp") || app.equalsIgnoreCase("WhatsApp Business");
    svc = ClawAccessibilityService.getConnectedInstance(1500);
    if (svc == null && Locks.enabled() == 1 && !stop.get()) {
      status("Waiting for Android to reconnect Accessibility");
      svc = ClawAccessibilityService.getConnectedInstance(3500);
    }
    if (svc == null)
      return "Check AndDive Settings → Permissions → Accessibility. No message sent.";
    if (telegram && (to.contains("@") || Phone.looks(to))) {
      boolean user = to.contains("@");
      String country = user ? "" : Phone.region(this);
      if (user && !Tg.username(to))
        return "Use a Telegram @username without spaces or links. No message sent.";
      String value = user ? to : Phone.canonical(to, country);
      if (value == null)
        return "Use a full Telegram number with + and the country code. No message sent.";
      tg = new Tg(this, value, country);
    }
    if (wa && Phone.looks(to)) {
      String region = Phone.region(this), number = Phone.canonical(to, region);
      if (number == null)
        return "Use a full WhatsApp number with + and the country code. No message sent.";
      phone = new Phone(this, number, region);
    }
    if (!wa && !telegram) {
      other = new Clients(this, to);
      if (Phone.looks(to) && other.number == null)
        return "Use a complete phone number with its country code. No message sent.";
    }
    selected =
        fixedPackage != null
            ? fixedPackage
            : other != null
                    || app.equalsIgnoreCase("Telegram X")
                    || app.equalsIgnoreCase("WhatsApp Business")
                ? Clients.pick(this)
                : Chooser.pick(svc.getPackageManager(), false, telegram ? Messaging.TG : WA, stop);
    if (selected == null)
      return stop.get() ? "Task cancelled." : "No WhatsApp app selected. No message sent.";
    status("Selected " + selected + " · choose the intended profile if prompted");
    if (other != null && other.sms) {
      String err = Sms.resolve(other);
      if (err != null) return err;
    }
    if (direct(to, wa, phone != null) && android.content.Context.class.isInstance(svc)) {
      status("Checking Android Contacts for an exact WhatsApp name");
      Clients resolved = new Clients(this, to);
      String err = Sms.resolve(resolved);
      if (err != null) return err;
      if (resolved.destination != null) {
        Intent link = Phone.link(resolved.destination, selected);
        savedTarget = resolved.destination;
        savedChoice = resolved.multiple;
        if (link != null && link.resolveActivity(svc.getPackageManager()) != null) {
          phone = new Phone(this, resolved.destination, resolved.region);
          status("Opening the saved number in the selected WhatsApp profile");
        } else if (savedChoice)
          return "The selected app cannot verify this number. No message sent.";
      }
      if (phone == null) status("Using WhatsApp name search");
    }
    Intent i =
        other != null && other.sms && other.destination != null
            ? Sms.link(other.destination, selected)
            : tg != null
                ? Tg.link(tg.target, selected, false)
                : phone == null
                    ? svc.getPackageManager().getLaunchIntentForPackage(selected)
                    : Phone.link(phone.number, selected);
    if (other != null && other.sms && other.destination != null) {
      if (i == null || i.resolveActivity(svc.getPackageManager()) == null)
        return "The selected SMS app cannot open this number. No message sent.";
      status("Opening the SMS conversation without inserting text");
    }
    if (tg != null && (i == null || i.resolveActivity(svc.getPackageManager()) == null)) {
      i = Tg.link(tg.target, selected, true);
      if (i == null || i.resolveActivity(svc.getPackageManager()) == null)
        return "This Telegram client cannot open the recipient link. No message sent.";
    }
    if (phone != null && (i == null || i.resolveActivity(svc.getPackageManager()) == null))
      return "The selected WhatsApp app cannot open number links. No message sent.";
    if (i == null) return "WhatsApp is unavailable. Check the installed app and selected profile.";
    if (stop.get()) return "Task cancelled.";
    status("Opening " + app + " · unlock if prompted");
    if (stop.get()) return "Task cancelled.";
    svc.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    Pulse.note("App launched");
    String lockResult = awaitUnlock(to);
    if (lockResult != null) return lockResult;
    Page p;
    if (other != null) {
      String problem = other.locate();
      if (problem != null) return problem;
    } else if (tg != null) {
      String problem = tg.verify();
      if (problem != null) return problem;
    } else if (phone != null) {
      String problem = phone.verify();
      if (problem != null) {
        if (savedTarget == null
            || savedChoice
            || stop.get()
            || problem.contains("did not match")
            || problem.equals(SETUP)) return problem;
        Page current = page(to);
        if (current.detailsScreen
            || current.inChatSearch
            || current.infoName != null
            || current.group
            || current.locked
            || current.setup
            || current.ambiguous
            || current.subtitle != null
            || current.infoNumber != null) return problem;
        phone = null;
        status("Number not visible. Checking the exact WhatsApp name");
        Page result = locate(to, page(to));
        if (result == null || !result.chat(to)) return issue + ". No message sent.";
        if (auto && !msg.isEmpty()) return "Number not verified. No message sent.";
        if (!msg.isEmpty()
            && Assist.ask(
                    this,
                    "WhatsApp shows "
                        + to
                        + " but hides the number. Confirm the open private chat.",
                    new String[] {"Confirm this chat"})
                != 0) return "Chat not confirmed. No message sent.";
      }
    } else {
      long end = SystemClock.elapsedRealtime() + 45000;
      int stable = 0;
      p = null;
      while (!stop.get() && SystemClock.elapsedRealtime() < end) {
        Pulse.await(350);
        p = page(to);
        if (p.setup) return SETUP;
        if (p.usable() || telegram && to.isEmpty() && p.budget < 660 && !p.locked) {
          if (++stable >= 2) break;
        } else stable = 0;
      }
      if (stop.get()) return "Task cancelled.";
      if (stable < 2)
        return "WhatsApp did not reach a recognised unlocked screen. No message sent.";
      if (to.isEmpty()) return "WhatsApp opened and the active screen was verified.";
      status("Checking the WhatsApp recipient");
      p = locate(to, p);
      if (p != null && p.group)
        return "Group, channel or bot detected. Select a private chat. No message sent.";
      if (stop.get()) return "Task cancelled.";
      if (p == null) {
        if (all || auto || !fallbackAllowed || a.length > 3) return issue + ". No message sent.";
        String err = contactFallback(to);
        if (err != null) return err;
      } else if (p.setup) return SETUP;
    }
    if (stop.get()) return "Task cancelled.";
    if (a.length > 3 && "lookup".equals(a[3]) || msg.isEmpty()) {
      Pulse.note("Verified search only");
      return "Verified private chat for " + to + ". Search only. No message sent.";
    }
    if (stop.get()) return "Task cancelled.";
    if (selectedDuplicate && !auto) {
      Page chosen = page(to);
      if (!chosen.chat(to)
          || Assist.ask(
                  this,
                  "Several contacts share this name. Check the open chat before sending to "
                      + to
                      + ".",
                  new String[] {"Confirm this private chat"})
              != 0) return "Chat not confirmed. No message sent.";
      Page again = page(to);
      if (!again.chat(to)
          || !chosen.title.equals(again.title)
          || Messaging.window(chosen.entry) != Messaging.window(again.entry))
        return "Chat changed. No message sent.";
    }
    String result = new Composer(this, to, msg).send();
    if (sentTap) Batch.remember(this);
    return result;
  }
}
