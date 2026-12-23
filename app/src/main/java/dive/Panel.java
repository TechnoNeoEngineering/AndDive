package dive;

import android.app.*;
import android.content.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.*;

public final class Panel {
  static WeakReference<Activity> screen = new WeakReference<>(null);

  public static void attach(Activity a) {
    screen = new WeakReference<>(a);
  }

  public static String label(String path) {
    if (path == null || path.isEmpty()) return "● Local task · No model selected";
    String n =
        new java.io.File(path)
            .getName()
            .replace("%34", "4")
            .replace(".litertlm", "")
            .replace("-it", "")
            .replace('-', ' ');
    return "● Local task · " + n.replace("gemma ", "Gemma ");
  }

  public static long tint(long bg, boolean selected) {
    int c = (int) (bg >>> 32);
    boolean dark = (((c >>> 16) & 255) * 3 + ((c >>> 8) & 255) * 6 + (c & 255)) < 1300;
    return ((long) (selected ? (dark ? 0xffffdc76 : 0xff754500) : (dark ? 0xff69f3ff : 0xff005b70)))
        << 32;
  }

  public static long cyan(long bg) {
    return tint(bg, false);
  }

  public static long gold(long bg) {
    return tint(bg, true);
  }
}
