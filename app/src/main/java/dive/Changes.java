package dive;

import java.util.*;

public final class Changes {
  static final ThreadLocal<Changes> cache = new ThreadLocal<>();
  static final String MARK = "\n\nScreen after action:\n";
  String lastBody;
  String[] previous;
  long epoch;
  int age;

  public static void reset() {
    cache.remove();
  }

  public static String result(int limit, String data) {
    int pos = data.indexOf(MARK);
    if (pos < 0 || Flow.local.get() == null || pos > limit || data.indexOf(MARK, pos + 1) >= 0) {
      reset();
      return data.substring(0, Math.min(data.length(), limit));
    }
    Changes c = cache.get();
    if (c == null) {
      c = new Changes();
      cache.set(c);
    }
    int start = pos + MARK.length();
    String body = data.substring(start);
    int cut = body.indexOf("\nNew on screen: ");
    if (cut < 0) cut = body.indexOf("\nGone from screen: ");
    if (cut >= 0) body = body.substring(0, cut);
    String filtered = Focus.screen(body, Manager.tokens == 4096 ? 580 : 1050);
    if (filtered.contains("[Partial screen.") && !body.equals(c.lastBody)) c.previous = null;
    c.lastBody = body;
    body = filtered;
    return data.substring(0, start) + c.update(body, Pulse.epoch);
  }

  String update(String body, long generation) {
    String[] rows = body.split("\n", -1);
    String out = body;
    if (previous != null
        && generation == epoch
        && age < 3
        && previous.length == rows.length
        && rows[0].equals(previous[0])) {
      StringBuilder diff = new StringBuilder();
      for (int i = 0; i < rows.length; i++)
        if (!rows[i].equals(previous[i]))
          diff.append("\nLine ").append(i + 1).append(" now: ").append(rows[i]);
      String d =
          diff.length() == 0
              ? "[Screen unchanged]"
              : "[Only changed lines, numbered from 1]" + diff;
      if (d.length() < body.length()) out = d;
    }
    age = out.equals(body) ? 0 : age + 1;
    previous = rows;
    epoch = generation;
    return out;
  }
}
