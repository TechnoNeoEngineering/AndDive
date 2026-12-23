package dive;

import android.app.SearchManager;
import android.content.*;
import android.graphics.Rect;
import android.net.Uri;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import io.agents.pokeclaw.agent.AgentCallback;
import io.agents.pokeclaw.service.ClawAccessibilityService;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.*;

public final class Video {
  static final Pattern CMD =
      Pattern.compile(
          "(?iu)^(?:(?:please|can you|could you) +)?(?:(?:open|launch|start) +you ?tube(?:"
              + " +morphe)? *,? +(?:and +)?search(?: +for)?|search +you ?tube(?: +morphe)? +for)"
              + " +(.{1,240}?) *[,]? +(?:and +)?(?:then +)?play +(?:the"
              + " +)?(first|1st|second|2nd|third|3rd|fourth|4th|fifth|5th) +(?:video|result)(?:"
              + " +please)?[.!?]*$");
  static final Pattern BAD =
      Pattern.compile(
          "(?iu)\\b(?:ad|ads|sponsored|promoted|advertisement|shorts|playlist|mix|subscribe|more"
              + " options|play all|channel settings|install|buy|rent|shop now|visit site|add to"
              + " queue|download|premiere|live now)\\b");
  static final Pattern DURATION =
      Pattern.compile(
          "(?iu)\\b(?:[0-9]{1,3}:[0-5][0-9](?::[0-5][0-9])?|[0-9]+"
              + " +(?:seconds?|minutes?|hours?|secs?|mins?))\\b");
  static final Pattern VIEWS =
      Pattern.compile("(?iu)\\b(?:[0-9][0-9.,]*[kmb]? +views?|no views)\\b");
  static final Pattern NAMED =
      Pattern.compile(
          "(?iu)^(?:(?:please|can you|could you) +)?(?:(?:open|launch|start) +you ?tube(?:"
              + " +morphe)? *,? +(?:and +)?(?:then +)?play +(.+?)|play +(.+?) +(?:on|in) +you"
              + " ?tube(?: +morphe)?)[.!?]*$");

  static String named(String input) {
    Matcher m = NAMED.matcher(input);
    if (!m.matches()) return null;
    String title = (m.group(1) == null ? m.group(2) : m.group(1)).trim();
    if (title.matches(
        "(?iu)(?:(?:the |a |any |first |the first |this |that |next |previous |the next |the second"
            + " |second )?video|it|anything|something|the first result|the second result|the"
            + " song|any song)"))
      return null;
    if (title.length() > 180
        || title.matches(
            "(?iu).*(?:https?://|[;<>]|\\b(?:then|and)"
                + " +(send|open|share|delete|upload|subscribe|buy|post|call|download)\\b).*"))
      return null;
    title = title.replaceFirst("(?iu) +(?:music +)?video$", "").trim();
    title = ChatAction.unquote(title);
    return norm(title).length() < 2 ? null : title;
  }

  static String query(String s) {
    if (s == null) return null;
    Matcher m = CMD.matcher(s.trim().replaceAll("\\s+", " "));
    if (!m.matches()) return named(s.trim().replaceAll("\\s+", " "));
    String q = m.group(1).trim().replaceAll("^[\"'“‘]|[\"'”’]$", "").trim();
    return q.isEmpty() ? null : q;
  }

  static String norm(String s) {
    return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
  }

  static boolean candidate(String s) {
    return s.length() >= 12
        && !BAD.matcher(s).find()
        && (DURATION.matcher(s).find() || VIEWS.matcher(s).find());
  }

  static boolean matches(String label, String title) {
    String s = norm(title);
    if (s.length() < 4) return false;
    return norm(label).contains(s.substring(0, Math.min(30, s.length())));
  }

  boolean browse;
  String pkg, q, chosen;
  ClawAccessibilityService svc;
  AtomicBoolean stop;
  AgentCallback cb;
  int step, rank = 1;

  static int rank(String raw) {
    Matcher m = CMD.matcher(raw.trim().replaceAll("\\s+", " "));
    if (!m.matches()) return 1;
    String k = m.group(2).toLowerCase(Locale.ROOT);
    return k.matches("second|2nd")
        ? 2
        : k.matches("third|3rd") ? 3 : k.matches("fourth|4th") ? 4 : k.matches("fifth|5th") ? 5 : 1;
  }

  final LinkedHashSet<String> found = new LinkedHashSet<>();

  static String key(String name) {
    return norm(name.split(" – ", 2)[0]);
  }

  static final class Row {
    final String name;
    final AccessibilityNodeInfo hit;

    Row(String n, AccessibilityNodeInfo h) {
      name = n;
      hit = h;
    }
  }

  void choose(Screen s, boolean commit) {
    if (!browse && (!s.query || s.editing || s.ad || s.loading)) return;
    if (commit) for (Row row : s.rows.values()) found.add(key(row.name));
    if (found.size() < rank) return;
    String wanted = new ArrayList<String>(found).get(rank - 1);
    for (Map.Entry<Integer, Row> item : s.rows.entrySet()) {
      Row r = item.getValue();
      if (key(r.name).equals(wanted)) {
        s.name = r.name;
        s.hit = r.hit;
        s.top = item.getKey();
        return;
      }
    }
  }

  void log(String s) {
    cb.onToolCall(++step, "anddive_video", s, "");
  }

  static String str(CharSequence x) {
    return x == null ? "" : x.toString();
  }

  static String label(AccessibilityNodeInfo n) {
    return (str(n.getContentDescription()) + " " + str(n.getText())).trim();
  }

  static String id(AccessibilityNodeInfo n) {
    try {
      return str((String) AccessibilityNodeInfo.class.getMethod("getViewIdResourceName").invoke(n));
    } catch (Exception ex) {
      return "";
    }
  }

  static class Screen {
    final long generation = Pulse.epoch;
    final TreeMap<Integer, Row> rows = new TreeMap<>();
    AccessibilityNodeInfo scroll;
    int height;
    boolean editing;

    String signature() {
      StringBuilder b = new StringBuilder("screen");
      for (Map.Entry<Integer, Row> e : rows.entrySet())
        b.append('|').append(e.getKey()).append(key(e.getValue().name));
      return b.toString();
    }

    boolean query, playing, player, ad, loading, titleMatch;
    int count, top = Integer.MAX_VALUE;
    String name = "";
    AccessibilityNodeInfo hit, play;
  }

  static final Pattern UNSAFE =
      Pattern.compile(
          "(?iu)\\b(?:ad|ads|sponsored|advertisement|promoted|shorts|playlist|install|shop now|buy"
              + " now|visit site)\\b");

  boolean unsafe(AccessibilityNodeInfo n, int depth, int[] budget) {
    if (n == null || stop.get() || --budget[0] < 0 || depth > 8) return true;
    if (!n.isVisibleToUser()) return false;
    String key = id(n);
    if (UNSAFE.matcher(label(n)).find()
        || key.contains("ad_badge")
        || key.contains("reel_shelf")
        || key.contains("promoted_")) return true;
    for (int i = 0; i < n.getChildCount(); i++)
      if (unsafe(n.getChild(i), depth + 1, budget)) return true;
    return false;
  }

  boolean same(AccessibilityNodeInfo n) {
    return n != null && pkg.equals(str(n.getPackageName()));
  }

  void walk(
      AccessibilityNodeInfo n, int depth, Screen s, AccessibilityNodeInfo parent, int distance) {
    if (depth > 30 || s.count++ > 420 || stop.get() || !same(n)) return;
    boolean visible = n.isVisibleToUser();
    String name = visible ? label(n) : "", rid = visible ? id(n) : "";
    if (visible
        && (rid.contains("upload")
            || rid.contains("create_button")
            || rid.contains("shorts_shelf")
            || norm(name).matches("create a short|upload a video|create|go live|buy|subscribe")))
      return;
    if (visible && n.isClickable() && n.isEnabled()) {
      parent = n;
      distance = 0;
    }
    if (visible) {
      String clean = norm(name);
      if (rid.endsWith("/search_edit_text") && n.isFocused() || rid.endsWith("/edit_suggestion"))
        s.editing = true;
      if (n.isScrollable() && n.isEnabled()) {
        Rect box = new Rect();
        n.getBoundsInScreen(box);
        if (box.height() > s.height && box.height() > box.width() / 2) {
          s.height = box.height();
          s.scroll = n;
        }
      }
      if (!browse
          && q != null
          && q.length() >= 3
          && rid.matches(
              ".*/(?:search_query|search_edit_text|search_input_text|search_src_text|search_box|search_bar|search_text_field)")
          && (" " + clean + " ").contains(" " + q + " ")) s.query = true;
      if (chosen != null && clean.length() >= 10 && matches(chosen, name)) s.titleMatch = true;
      if ((rid.contains("search")
              || clean.startsWith("search ")
              || clean.startsWith("results for "))
          && (" " + clean + " ").contains(" " + q + " ")) s.query = true;
      if (clean.equals(q)
          || clean.equals("search " + q)
          || clean.equals("search for " + q)
          || clean.equals("search results for " + q)
          || norm(str(n.getText())).equals(q)
          || norm(str(n.getContentDescription())).equals(q)) s.query = true;
      if (!rid.contains("inline_player")
          && !rid.contains("no_player")
          && (rid.contains("player_view")
              || rid.contains("watch_player")
              || rid.endsWith("/player_container")
              || rid.endsWith("/player_fragment_container")
              || rid.endsWith("/player_video_view")
              || rid.contains("player_control_play_pause")
              || rid.endsWith("/play_pause_button"))) s.player = true;
      if ((clean.equals("play") || clean.equals("play video") || clean.equals("resume playback"))
          && n.isClickable()
          && n.isEnabled()
          && !rid.contains("inline")
          && (rid.contains("play_pause")
              || rid.endsWith("/play_button")
              || rid.endsWith("/player_play"))) s.play = n;
      if (clean.equals("pause") || clean.equals("pause video")) s.playing = true;
      if (clean.equals("skip ad") || clean.equals("skip ads") || rid.contains("ad_overlay"))
        s.ad = true;
      if (clean.equals("loading") || clean.equals("loading results")) s.loading = true;
      if (parent != null
          && distance <= 3
          && candidate(name)
          && !BAD.matcher(label(parent)).find()) {
        Rect r = new Rect();
        parent.getBoundsInScreen(r);
        if (r.width() > 0
            && r.height() > 0
            && r.top >= 0
            && !s.rows.containsKey(r.top)
            && !unsafe(parent, 0, new int[] {60})) {
          s.rows.put(r.top, new Row(name, parent));
        }
      }
    }
    if (BAD.matcher(name).find() && name.length() < 350
        || rid.contains("reel_shelf")
        || rid.contains("ad_badge")) return;
    for (int i = 0; i < n.getChildCount() && s.count < 420 && !stop.get(); i++)
      walk(n.getChild(i), depth + 1, s, parent, distance + 1);
  }

  Screen read() {
    Screen s = new Screen();
    AccessibilityNodeInfo root = Pulse.active(svc, pkg);
    if (same(root)) walk(root, 0, s, null, 0);
    choose(s, false);
    return s;
  }

  static Object get(Object o, String method) throws Exception {
    return o.getClass().getMethod(method).invoke(o);
  }

  String media() {
    try {
      Object mgr = svc.getSystemService("media_session");
      ComponentName listener =
          new ComponentName(
              svc.getPackageName(), "io.agents.pokeclaw.service.ClawNotificationListener");
      List<?> sessions =
          (List<?>)
              mgr.getClass()
                  .getMethod("getActiveSessions", ComponentName.class)
                  .invoke(mgr, listener);
      for (Object c : sessions) {
        if (!pkg.equals(get(c, "getPackageName"))) continue;
        Object state = get(c, "getPlaybackState");
        if (state == null || !Integer.valueOf(3).equals(get(state, "getState"))) continue;
        Object m = get(c, "getMetadata");
        if (m == null) continue;
        String title =
            (String)
                m.getClass()
                    .getMethod("getString", String.class)
                    .invoke(m, "android.media.metadata.TITLE");
        if (title != null && !title.isEmpty()) return title;
      }
    } catch (Exception ignored) {
    }
    return "";
  }

  boolean available(String target) {
    try {
      return svc.getPackageManager().getLaunchIntentForPackage(target) != null;
    } catch (Exception e) {
      return false;
    }
  }

  String run(String raw, String term) throws Exception {
    if (stop.get()) return "Task cancelled.";
    svc = ClawAccessibilityService.getConnectedInstance(1500L);
    if (svc == null) return "Enable AndDive in Accessibility settings to select a video.";
    pkg = "app.morphe.android.youtube";
    if (!raw.toLowerCase(Locale.ROOT).contains("youtube morphe"))
      pkg = Chooser.pick(svc.getPackageManager(), true, pkg, stop);
    if (pkg == null || !available(pkg))
      return stop.get() ? "Task cancelled." : "No available YouTube app was selected.";
    browse = term == null;
    rank = rank(raw);
    q = browse ? "" : norm(term);
    if (browse) {
      Intent open = svc.getPackageManager().getLaunchIntentForPackage(pkg);
      if (open == null) return "YouTube has no available launcher.";
      log("Opening " + pkg);
      if (stop.get()) return "Task cancelled.";
      svc.startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      for (long jEnd = System.nanoTime() + 7200000000L, j = 0;
          System.nanoTime() < jEnd && !stop.get();
          j++) {
        Pulse.await(300);
        if (!same(Pulse.active(svc, pkg))) continue;
        if (Policy.OPEN.matcher(raw.trim()).matches())
          return "YouTube opened and its active window was verified.";
        if (!media().isEmpty() && !read().ad) return "YouTube playback is already active.";
        break;
      }
      if (Policy.OPEN.matcher(raw.trim()).matches()) return "Could not verify the YouTube window.";
      log("Checking the player and regular videos");
    } else {
      if (q.isEmpty()) return "Please include a search term.";
      log("Opening YouTube search · " + term);
      Intent i =
          new Intent(
                  Intent.ACTION_VIEW,
                  Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(term)))
              .setPackage(pkg)
              .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      if (i.resolveActivity(svc.getPackageManager()) == null)
        i =
            new Intent(Intent.ACTION_SEARCH)
                .setPackage(pkg)
                .putExtra(SearchManager.QUERY, term)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      if (stop.get()) return "Task cancelled.";
      svc.startActivity(i);
      log("Waiting for matching results");
    }
    int pages = 0;
    String prev = "", scrolled = null;
    long pageAt = SystemClock.elapsedRealtime();
    long end = pageAt + 20000;
    boolean seen = false, retried = false, announced = false;
    String last = "";
    int top = -1;
    while (!stop.get() && SystemClock.elapsedRealtime() < end) {
      Pulse.await(360);
      Screen s = read();
      seen |= s.query && !s.editing;
      if (browse && s.player && s.playing && !s.ad) return "YouTube playback is active.";
      if (browse && s.player && !s.playing && !s.ad && s.play != null) {
        Screen live = read();
        if (!live.player || live.play == null || live.ad || live.playing || stop.get()) continue;
        if (stop.get()) return "Task cancelled.";
        if (!Pulse.fresh(svc, live.play, pkg, live.generation, stop)
            || !live.play.performAction(16)) return "YouTube rejected Play.";
        for (long kEnd = System.nanoTime() + 7200000000L, k = 0;
            System.nanoTime() < kEnd && !stop.get();
            k++) {
          Pulse.await(400);
          Screen check = read();
          if (!check.ad && check.player && check.playing)
            return "Verified playback in the current player.";
        }
        return "Play was tapped once. Playback could not be verified.";
      }
      if (browse
          && !raw.toLowerCase(Locale.ROOT).matches(".*play +(any|a|the first|first) +video.*")) {
        if (end - SystemClock.elapsedRealtime() >= 10000) continue;
        if (s.player) continue;
        if (!announced) {
          log("No active player · looking for the first regular video");
          announced = true;
        }
      }
      if (!browse && !seen && end - SystemClock.elapsedRealtime() < 8200 && !retried) {
        retried = true;
        log("Retrying YouTube search by URL");
        Intent retry =
            new Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(term)))
                .setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (!stop.get() && retry.resolveActivity(svc.getPackageManager()) != null) {
          svc.startActivity(retry);
          end = SystemClock.elapsedRealtime() + 12000;
        }
        last = "";
        continue;
      }
      if ((!browse && (!s.query || s.editing)) || browse && s.player || s.loading || s.ad) {
        last = prev = "";
        continue;
      }
      String sig = s.signature();
      if (!sig.equals(prev)) {
        prev = sig;
        last = "";
        continue;
      }
      choose(s, true);
      if (s.hit == null) {
        last = "";
        if (browse
            || s.scroll == null
            || found.size() >= rank
            || SystemClock.elapsedRealtime() - pageAt < 1450) continue;
        if (pages >= 6 || sig.equals(scrolled) && !s.rows.isEmpty()) break;
        Screen check = read();
        if (stop.get()
            || !check.query
            || check.editing
            || check.ad
            || check.loading
            || check.scroll == null
            || !sig.equals(check.signature())) continue;
        log("Looking for video " + rank + " · " + found.size() + " regular videos found");
        if (stop.get()
            || !Pulse.fresh(svc, check.scroll, pkg, check.generation, stop)
            || !check.scroll.performAction(4096)) break;
        scrolled = sig;
        pages++;
        prev = "";
        pageAt = SystemClock.elapsedRealtime();
        Pulse.await(500);
        continue;
      }
      if (!s.name.equals(last) || top != s.top) {
        last = s.name;
        top = s.top;
        continue;
      }
      chosen = s.name;
      String before = media();
      log("Selecting video " + rank + " · " + chosen.split(" – ", 2)[0]);
      Screen fresh = read();
      if (stop.get()) return "Task cancelled.";
      if ((!browse && (!fresh.query || fresh.editing))
          || browse && fresh.player
          || fresh.hit == null
          || fresh.loading
          || fresh.ad
          || fresh.top != top
          || !chosen.equals(fresh.name)) {
        last = "";
        continue;
      }
      if (stop.get()) return "Task cancelled.";
      if (!Pulse.fresh(svc, fresh.hit, pkg, fresh.generation, stop)
          || !fresh.hit.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        return "YouTube rejected the result tap. No further taps were sent.";
      log("Checking playback");
      long limit = SystemClock.elapsedRealtime() + 14000;
      while (!stop.get() && SystemClock.elapsedRealtime() < limit) {
        Pulse.await(500);
        if (stop.get()) break;
        String title = media();
        if (!title.isEmpty() && !title.equals(before) && matches(chosen, title) && !read().ad)
          return "Verified playback in YouTube for the selected video.";
        Screen after = read();
        if (!after.ad && after.player && after.playing && after.titleMatch)
          return "Verified playback in the YouTube player for the selected video.";
      }
      return stop.get()
          ? "Task cancelled."
          : "Selected video "
              + rank
              + ", but playback could not be verified. No further taps were sent.";
    }
    if (browse) return "No verified playable target. Specify the video title or ask for any video.";
    return stop.get()
        ? "Task cancelled."
        : seen
            ? "Could not verify video "
                + rank
                + " among "
                + found.size()
                + " regular results. No tap was sent."
            : "Could not verify the YouTube search results. No tap was sent.";
  }

  public static String attempt(String raw, AtomicBoolean stop, AgentCallback cb) {
    String term = query(raw);
    if (term == null
        && !(Policy.PLAY.matcher(raw.trim()).matches()
            || Policy.OPEN.matcher(raw.trim()).matches() && Guard.YT.matcher(raw).find()))
      return null;
    Video v = new Video();
    v.cb = cb;
    v.stop = stop;
    try {
      String result = v.run(raw, term);
      if (!stop.get() && result.endsWith("No tap was sent.") && Flow.state().callback != null) {
        v.log("Search stopped · no verified video target");
      }
      return result;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return "Task cancelled.";
    } catch (Exception e) {
      return "YouTube task stopped at step " + v.step + " (" + e.getClass().getSimpleName() + ").";
    }
  }
}
