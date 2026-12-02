package dirsyncpro.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import dirsyncpro.Const.IconKey;
import dirsyncpro.Const.LogLevel;
import org.junit.jupiter.api.Test;

class MessageQTest {

  @Test
  void retainsLatestMessagesAndKeepsFilteredViewConsistentAfterEviction() {
    MessageQ queue = new MessageQ();
    Message info = new Message("info", IconKey.Info, LogLevel.Excessive);
    Message warning = new Message("warning", IconKey.Warning, LogLevel.Excessive);

    for (int i = 0; i < 50_000; i++) {
      queue.add(i % 2 == 0 ? info : warning);
    }

    assertEquals(50_000, queue.viewSize());
    assertSame(info, queue.getFilteredView(0));
    assertSame(warning, queue.getFilteredView(49_999));

    queue.setMessagesQViewFilterMode(IconKey.Warning, false);
    queue.viewFilter();
    assertEquals(25_000, queue.viewSize());

    Message newest = new Message("newest", IconKey.Info, LogLevel.Excessive);
    queue.add(newest);

    assertEquals(25_000, queue.viewSize());
    assertSame(info, queue.getFilteredView(0));
    assertSame(newest, queue.getFilteredView(24_999));

    Message newestWarning = new Message("newest warning", IconKey.Warning, LogLevel.Excessive);
    queue.add(newestWarning);

    assertEquals(25_000, queue.viewSize());
    assertSame(info, queue.getFilteredView(0));
    assertSame(newest, queue.getFilteredView(24_999));

    queue.add(newestWarning);

    assertEquals(24_999, queue.viewSize());
    assertSame(info, queue.getFilteredView(0));
    assertSame(newest, queue.getFilteredView(24_998));

    queue.setMessagesQViewFilterMode(IconKey.Warning, true);
    queue.viewFilter();

    assertEquals(50_000, queue.viewSize());
    assertSame(warning, queue.getFilteredView(0));
    assertSame(newestWarning, queue.getFilteredView(49_999));
  }
}
