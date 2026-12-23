package dive;

import static org.junit.Assert.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;

/** Pure routing and recovery checks. No Android clicks, network or real contacts. */
public class AndDiveTest {
  @Test
  public void autoSendKeepsQuotedBodyAndDeduplicates() {
    Batch b = Batch.parse("AuTo SeNd \"A, B to C\" to all Alex, Priya, ALEX on Telegram");
    assertFalse(b.invalid);
    assertTrue(b.auto);
    assertEquals("Telegram", b.app);
    assertEquals("A, B to C", b.msg);
    assertEquals(2, b.people.size());
    for (Batch.Person p : b.people.values()) assertTrue(p.all);
  }

  @Test
  public void mixedRecipients() {
    Batch b = Batch.parse("send hello to Alex, all Sam on WhatsApp");
    assertFalse(b.auto);
    assertFalse(b.people.get("alex").all);
    assertTrue(b.people.get("sam").all);
  }

  @Test
  public void rejectAmbiguousBatch() {
    assertTrue(Batch.parse("auto send hello to Alex,,Sam on WhatsApp").invalid);
    assertTrue(Batch.parse("open Telegram and auto send hello to Sam on WhatsApp").invalid);
  }

  @Test
  public void explicitSingleRecipientUsesNormalFlow() {
    assertNull(Batch.parse("send hello to Alex on Telegram"));
    assertNotNull(ChatAction.parse("send hello to Alex on Telegram"));
  }

  @Test
  public void matchOnlyStableRows() {
    Batch.Roster roster = new Batch.Roster();
    assertEquals(2, roster.choose(Arrays.asList("duplicate", "duplicate", "first", "second")));
    assertTrue(roster.next());
    assertEquals(-1, roster.choose(Arrays.asList("first", "other")));
  }

  @Test
  public void distinguishInstructionsFromQuestions() {
    assertTrue(Policy.question("why couldn't you open YouTube?"));
    assertNull(Policy.chatHelp("hi"));
    assertNotNull(Policy.chatHelp("open WhatsApp"));
    assertEquals("find_and_tap", Policy.alias("find_tap"));
  }

  @Test
  public void rankVideos() {
    String s = "Open YouTube and search for Kamal hits and play the third video";
    assertEquals("Kamal hits", Video.query(s));
    assertEquals(3, Video.rank(s));
    assertFalse(Video.candidate("Sponsored Kamal hits 4:22 100 views"));
  }

  @Test
  public void adaptiveGpuBudget() {
    assertEquals(4096, Manager.gpuBudget(0));
    assertEquals(8192, Manager.gpuBudget(2));
    assertTrue(Manager.cold(0, 3500000000L, false));
    assertFalse(Manager.cold(0, 3500000000L, true));
    assertTrue(Manager.pinnedGpu("gemma-%34-E4B-it.litertlm"));
    assertTrue(Manager.pinnedGpu("gemma-%34-E2B-it.litertlm"));
  }

  @Test
  public void contextFailureIsNotGpuFailure() {
    Exception e = new Exception("inference", new Exception("Input token ids are too long"));
    assertTrue(Recovery.context(e));
    assertFalse(Recovery.gpu(e));
    assertFalse(
        Recovery.gpu(new Exception("Weights section offset is only supported for GPU backend")));
  }

  @Test
  public void repeatedActionsStop() {
    Flow.start(new AtomicBoolean());
    try {
      Flow f = Flow.state();
      assertNull(Policy.budget(f, "tap", Collections.emptyMap()));
      assertNull(Policy.budget(f, "tap", Collections.emptyMap()));
      assertNotNull(Policy.budget(f, "tap", Collections.emptyMap()));
    } finally {
      Flow.clear();
    }
  }

  @Test
  public void wakeLockExpires() {
    assertEquals(90000L, Power.remaining(0));
    assertEquals(1L, Power.remaining(1800000L - 1));
    assertEquals(0L, Power.remaining(1800000L));
  }

  @Test
  public void localToolAliases() {
    assertEquals("open_app", Policy.alias("open_app_app"));
    assertEquals("get_screen_info", Policy.alias("get_screen_screen_info"));
    assertEquals("unknown", Policy.alias("unknown"));
  }

  @Test
  public void backgroundReleaseIsScoped() {
    assertTrue(Manager.due(true, false, false, true, 0, 0));
    assertTrue(Manager.due(false, true, false, true, 0, 0));
    assertTrue(Manager.due(false, false, true, true, 0, 0));
    assertFalse(Manager.due(false, false, false, true, 1, 120000L));
    assertFalse(Manager.due(false, false, false, false, 1, 59000L));
    assertTrue(Manager.due(false, false, false, false, 1, 60000L));
  }

  @Test
  public void statusColorsDistinguishFailures() {
    assertNotEquals(Flow.ink("Failed", 0), Flow.ink("Updated", 0));
    assertNotEquals(Flow.ink("Unchanged", 0), Flow.ink("Updated", 0));
  }

  @Test
  public void modelLabelsAreReadable() {
    assertEquals("Gemma 4 E2B", Policy.model("gemma-%34-E2B-it"));
    assertEquals("Gemma 4 E4B", Policy.model("gemma-4-E4B-it"));
  }
}
