package dive;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import java.util.*;

final class Sms {
  static boolean enabled(String app) {
    String p = Clients.known(app);
    return p.equals("sms")
        || p.equals("com.google.android.apps.messaging")
        || p.equals("com.samsung.android.messaging");
  }

  static Intent link(String n, String pkg) {
    if (n == null || !n.matches("[+][1-9][0-9]{6,14}") || pkg == null || pkg.isEmpty()) return null;
    return new Intent("android.intent.action.SENDTO", Uri.parse("smsto:" + n)).setPackage(pkg);
  }

  static String resolve(Clients c) throws InterruptedException {
    if (c.number != null || !Context.class.isInstance(c.a.svc)) return null;
    Context ctx = (Context) (Object) c.a.svc;
    if (!ContactsGate.request(c, ctx)) {
      c.a.status(
          "Checking visible conversations. For name lookup, open Settings → Apps → AndDive →"
              + " Permissions → Contacts, or use a full phone number");
      return null;
    }
    LinkedHashSet<String> numbers = new LinkedHashSet<>();
    Cursor cur = null;
    boolean unknown = false;
    try {
      cur =
          ctx.getContentResolver()
              .query(
                  Uri.parse("content://com.android.contacts/data/phones"),
                  new String[] {"display_name", "data1", "data4"},
                  "display_name = ? COLLATE NOCASE",
                  new String[] {c.to},
                  null);
      while (cur != null && cur.moveToNext() && !c.a.stop.get()) {
        if (!Messaging.same(cur.getString(0), c.to)) continue;
        String raw = cur.getString(2);
        if (raw == null || raw.isEmpty()) raw = cur.getString(1);
        String num = raw == null ? null : Phone.canonical(raw, c.region);
        if (num != null) numbers.add(num);
        else unknown = true;
      }
    } catch (RuntimeException ex) {
      c.a.status("Contact lookup unavailable · checking visible conversations");
      return null;
    } finally {
      if (cur != null) cur.close();
    }
    if (c.a.stop.get()) return "Task cancelled.";
    if (unknown || numbers.size() > 4)
      return "Contact numbers are ambiguous. Specify the full number including country code. No"
                 + " message sent.";
    if (numbers.isEmpty()) return null;
    String[] options = numbers.toArray(new String[0]);
    if (options.length > 1) {
      int k = Assist.ask(c.a, "Select a number for " + c.to, options);
      if (k < 0) return "No number selected. No message sent.";
      c.destination = options[k];
      c.multiple = true;
    } else c.destination = options[0];
    return null;
  }
}
