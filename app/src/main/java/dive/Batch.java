package dive;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import io.agents.pokeclaw.agent.AgentCallback;
import io.agents.pokeclaw.service.ClawAccessibilityService;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.*;

final class Batch {
  static final String APP = "(whats ?app|telegram)";
  static final Pattern START =
      Pattern.compile(
          "(?iu)^(?:please +)?(?:(?:open|launch|start) +(?:the +)?"
              + APP
              + "(?: +app)? *,? +(?:and +)?(?:then +)?)?(?:(auto) +)?send +(.+)$");
  static final Pattern END =
      Pattern.compile("(?iu) +(?:via|on|using|through|with|in) +" + APP + "(?: +please)?[.! ]*$");
  static final Pattern SPLIT =
      Pattern.compile("(?iu)^(?:\"([^\"]+)\"|“([^”]+)”|'([^']+)'|(.+?)) +to +(.+)$");
  static final Pattern ALL = Pattern.compile("(?iu)^all(?: +|$)");
  static final String INVALID =
      "Specify a message and exact names, for example: auto send \"hello\" to all Alex, Sam on"
          + " WhatsApp. No message sent.";

  static class Person {
    String name;
    boolean all;

    Person(String name, boolean all) {
      this.name = name;
      this.all = all;
    }
  }

  final LinkedHashMap<String, Person> people = new LinkedHashMap<>();
  boolean auto, explicit, invalid;
  String msg, app;

  static String normal(String x) {
    return Messaging.clean(x).toLowerCase(Locale.ROOT);
  }

  static Batch bad() {
    Batch b = new Batch();
    b.invalid = true;
    return b;
  }

  static Batch parse(String raw) {
    if (raw == null) return null;
    String s = raw.trim().replaceAll("[\\t\\p{Z}]", " ");
    Matcher start = START.matcher(s);
    if (!start.matches()) return null;
    Batch b = new Batch();
    b.auto = start.group(2) != null;
    String app = start.group(1), body = start.group(3);
    Matcher suffix = END.matcher(body);
    if (suffix.find()) {
      if (app != null && !app.replace(" ", "").equalsIgnoreCase(suffix.group(1).replace(" ", "")))
        return bad();
      app = suffix.group(1);
      body = body.substring(0, suffix.start());
    }
    b.explicit = app != null;
    b.app = app != null && Messaging.tg(app) ? "Telegram" : "WhatsApp";
    Matcher split = SPLIT.matcher(body);
    if (!split.matches()) return b.auto ? bad() : null;
    String names = split.group(5).trim().replaceFirst("[.! ]+$", "");
    if (!b.auto && names.indexOf(',') < 0 && !ALL.matcher(names).find() && b.explicit) return null;
    if (!b.auto && !b.explicit && names.matches("(?iu).* +(?:on|via|in|using|through|with) +.+"))
      return null;
    b.msg =
        split.group(1) != null
            ? split.group(1)
            : split.group(2) != null
                ? split.group(2)
                : split.group(3) != null ? split.group(3) : split.group(4).trim();
    if (b.msg.trim().isEmpty()
        || split.group(4) != null
            && (b.msg.startsWith("\"") || b.msg.startsWith("“") || b.msg.startsWith("'")))
      return bad();
    boolean global = ALL.matcher(names).find();
    for (String token : names.split(",", -1)) {
      String v = token.trim();
      Matcher m = ALL.matcher(v);
      boolean all = m.find();
      if (all) v = v.substring(m.end()).trim();
      v = Messaging.clean(ChatAction.unquote(v));
      if (v.isEmpty()
          || v.length() > 120
          || ALL.matcher(v).find()
          || Messaging.MENTION.matcher(v).find()
          || v.matches(
              "(?iu).*(?:\\b(?:via|using|in|on|and|then|to|through|with|send)\\b|[;<>\\x22]).*"))
        return bad();
      if (!v.matches("[\\p{L}\\p{M}\\p{N} ._'’@+()\\-]+")) return bad();
      String key = normal(v);
      Person old = b.people.get(key);
      if (old == null) b.people.put(key, new Person(v, global || all));
      else old.all |= all || global;
    }
    return b;
  }

  static List<String> numbers(ChatAction a, String name) {
    LinkedHashSet<String> set = new LinkedHashSet<>();
    if (!Context.class.isInstance(a.svc)) return new ArrayList<>();
    Context ctx = (Context) (Object) a.svc;
    if (!ContactsGate.allowed(ctx)) return new ArrayList<>();
    Cursor cur = null;
    try {
      String region = Phone.region(a);
      cur =
          ctx.getContentResolver()
              .query(
                  Uri.parse("content://com.android.contacts/data/phones"),
                  new String[] {"display_name", "data1", "data4"},
                  "display_name = ? COLLATE NOCASE",
                  new String[] {name},
                  null);
      while (cur != null && !a.stop.get() && cur.moveToNext()) {
        if (!Messaging.same(cur.getString(0), name)) continue;
        String n = cur.getString(2);
        if (n == null || n.isEmpty()) n = cur.getString(1);
        String number = n == null ? null : Phone.canonical(n, region);
        if (number != null) set.add(number);
      }
    } catch (RuntimeException e) {
      set.clear();
    } finally {
      if (cur != null) cur.close();
    }
    return new ArrayList<>(set);
  }

  static final class Roster {
    List<String> keys = new ArrayList<>();
    int index;
    boolean scanned;

    int choose(List<String> labels) {
      if (!scanned) {
        for (String label : labels) if (Collections.frequency(labels, label) == 1) keys.add(label);
        scanned = true;
      }
      if (index >= keys.size()) return -1;
      String key = keys.get(index);
      return Collections.frequency(labels, key) == 1 ? labels.indexOf(key) : -1;
    }

    boolean next() {
      return ++index < keys.size();
    }
  }

  static String select(ChatAction a, boolean auto, boolean tg) throws InterruptedException {
    String first = tg ? Messaging.TG : ChatAction.WA;
    if (auto) {
      if (Context.class.isInstance(a.svc)) {
        Context ctx = (Context) (Object) a.svc;
        String last =
            ctx.getSharedPreferences("anddive_messaging", 0).getString(tg ? "tg" : "wa", "");
        if (!last.isEmpty() && ctx.getPackageManager().getLaunchIntentForPackage(last) != null)
          return last;
      }
      if (a.svc.getPackageManager().getLaunchIntentForPackage(first) != null) return first;
    }
    return Chooser.pick(a.svc.getPackageManager(), false, first, a.stop);
  }

  static void remember(ChatAction a) {
    if (a.other != null || !Context.class.isInstance(a.svc)) return;
    try {
      ((Context) (Object) a.svc)
          .getSharedPreferences("anddive_messaging", 0)
          .edit()
          .putString(a.telegram ? "tg" : "wa", a.selected)
          .apply();
    } catch (Exception ignored) {
    }
  }

  final Set<String> destinations = new HashSet<>();
  final ArrayList<String> report = new ArrayList<>();
  int taps;

  String execute(AtomicBoolean stop, AgentCallback cb) throws InterruptedException {
    if (invalid) return INVALID;
    ChatAction leader = new ChatAction();
    leader.stop = stop;
    leader.cb = cb;
    leader.app = app;
    leader.svc = ClawAccessibilityService.getConnectedInstance(2500);
    if (leader.svc == null) return "Accessibility is disconnected. No message sent.";
    boolean tg = Messaging.tg(app);
    String selected = select(leader, auto, tg);
    if (selected == null || stop.get()) return "No messaging app selected. No message sent.";
    Guard.log(
        (auto ? "Auto send" : "Send") + " · " + app + " · " + people.size() + " requested name(s)");
    for (Person person : people.values()) {
      if (stop.get()) break;
      List<String> matched = new ArrayList<>();
      boolean byName = !Phone.looks(person.name) && !person.name.contains("@");
      if (!tg && person.all && byName) matched = numbers(leader, person.name);
      boolean saved = !matched.isEmpty();
      if (!saved) matched.add(person.name);
      for (String dest : matched) {
        if (stop.get()) break;
        String id = Phone.canonical(dest, Phone.region(leader));
        if (!destinations.add(normal(id == null ? dest : id))) continue;
        Roster roster = person.all && byName && !saved ? new Roster() : null;
        do {
          if (stop.get()) break;
          ChatAction a = new ChatAction();
          a.stop = stop;
          a.cb = cb;
          a.fixedPackage = selected;
          a.auto = auto;
          a.all = person.all;
          a.roster = roster;
          a.app = app;
          String result;
          try {
            Guard.log(
                "Checking "
                    + person.name
                    + (roster != null ? " · match " + (roster.index + 1) : ""));
            result = a.display(a.run(new String[] {dest, msg, app}));
          } catch (InterruptedException e) {
            throw e;
          } catch (Exception e) {
            result = "Action interrupted. Check this conversation before retrying.";
          }
          if (a.sentTap) taps++;
          String line =
              person.name
                  + (roster != null
                      ? " #" + (roster.index + 1)
                      : saved ? " · …" + dest.substring(Math.max(0, dest.length() - 4)) : "")
                  + " — "
                  + result;
          report.add(line);
          Guard.log(line);
          if (a.sentTap && !stop.get()) Pulse.await(650);
        } while (roster != null && roster.next());
      }
    }
    StringBuilder out = new StringBuilder(stop.get() ? "Stopped. " : "");
    out.append(app)
        .append(" · Send tapped ")
        .append(taps)
        .append(" time(s). Delivery unconfirmed.");
    for (String line : report) out.append("\n").append(line);
    return out.toString();
  }
}
