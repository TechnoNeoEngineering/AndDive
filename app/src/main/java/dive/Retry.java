package dive;

import android.content.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

final class Retry {
  static final long HOLD = 120000L;

  static boolean recent(long then, long now) {
    return then > 0 && now >= then && now - then < HOLD;
  }

  static String key(String pkg, String target, String msg) {
    try {
      String s = pkg + "\n" + Messaging.clean(target).toLowerCase(Locale.ROOT) + "\n" + msg;
      byte[] data = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
      StringBuilder b = new StringBuilder();
      for (byte x : data) b.append(Integer.toHexString((x & 255) + 256).substring(1));
      return b.toString();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static synchronized boolean check(ChatAction a, String to, String msg, boolean reserve) {
    if (!Context.class.isInstance(a.svc)) return true;
    SharedPreferences p = ((Context) (Object) a.svc).getSharedPreferences("anddive_send_guard", 0);
    String dest =
        a.other != null && a.other.destination != null
            ? a.other.destination
            : a.phone != null ? a.phone.number : a.tg != null ? a.tg.target : to;
    if (a.recipientKey != null) dest = a.recipientKey;
    String k = key(a.selected, dest, msg),
        alias = key(a.selected, a.recipientKey == null ? to : dest, msg);
    long now = System.currentTimeMillis();
    if (recent(p.getLong(k, 0), now) || recent(p.getLong(alias, 0), now)) return false;
    if (!reserve) return true;
    SharedPreferences.Editor e = p.edit();
    for (Map.Entry<String, ?> x : p.getAll().entrySet())
      if (!(x.getValue() instanceof Long) || !recent((Long) x.getValue(), now))
        e.remove(x.getKey());
    return e.putLong(k, now).putLong(alias, now).commit();
  }

  static final String BLOCKED =
      "A matching send was attempted recently. Check the conversation before retrying in two"
          + " minutes. No new tap was sent.";
}
