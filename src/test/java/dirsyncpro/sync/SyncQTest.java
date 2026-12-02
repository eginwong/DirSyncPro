package dirsyncpro.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import dirsyncpro.Const;
import dirsyncpro.Const.CopyMode;
import dirsyncpro.job.Job;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SyncQTest {

  @Test
  void compactFilterIndexesPreserveOrderAndRefreshAfterStatusChanges(@TempDir Path tempDir)
      throws Exception {
    Path newFile = Files.writeString(tempDir.resolve("new.txt"), "new");
    Path modifiedFile = Files.writeString(tempDir.resolve("modified.txt"), "modified");
    Job job = new Job(true);

    SyncPair firstPair = createPair(newFile, Const.SyncPairStatus.FileAIsNew, job);
    SyncPair visiblePair = createPair(modifiedFile, Const.SyncPairStatus.FileAIsModified, job);
    SyncPair lastPair = createPair(newFile, Const.SyncPairStatus.FileAIsNew, job);

    SyncQ queue = new SyncQ();
    queue.add(firstPair);
    queue.add(visiblePair);
    queue.add(lastPair);
    queue.setSyncQViewFilterMode(CopyMode.New, false);
    queue.setSyncQViewFilterMode(CopyMode.Modified, true);
    queue.setSyncQSyncFilterMode(CopyMode.New, false);
    queue.setSyncQSyncFilterMode(CopyMode.Modified, true);
    queue.viewFilter();
    queue.syncFilter();

    assertEquals(1, queue.size());
    assertSame(visiblePair, queue.get(0));
    assertEquals(1, queue.viewSize());
    assertSame(visiblePair, queue.getFilteredView(0));

    queue.setSyncQSyncFilterMode(CopyMode.Modified, false);
    queue.syncFilter();
    assertEquals(0, queue.viewSize());

    queue.setSyncQSyncFilterMode(CopyMode.Modified, true);
    queue.syncFilter();
    queue.change(visiblePair, Const.SyncPairStatus.FileAIsNew);

    assertEquals(0, queue.size());
    assertEquals(0, queue.viewSize());

    queue.setSyncQViewFilterMode(CopyMode.New, true);
    queue.viewFilter();
    assertEquals(0, queue.viewSize());

    queue.initSyncQSyncFilter();
    assertEquals(3, queue.viewSize());
  }

  @Test
  void filteredQueueReflectsAddsAndDeletes(@TempDir Path tempDir) throws Exception {
    Path sourceFile = Files.writeString(tempDir.resolve("source.txt"), "source");
    Path missingTarget = tempDir.resolve("target.txt");

    Job job = new Job(true);
    SyncPair pair =
        new SyncPair(
            sourceFile.toFile(),
            missingTarget.toFile(),
            true,
            false,
            false,
            false,
            sourceFile.toFile().lastModified(),
            0L,
            Files.size(sourceFile),
            0L,
            Const.SyncPairStatus.FileAIsNew,
            true,
            job);

    SyncQ queue = new SyncQ();
    queue.setSyncQSyncFilterMode(CopyMode.DeleteFiles, false);
    queue.syncFilter();
    queue.add(pair);
    assertEquals(1, queue.size());

    queue.delete(pair);
    assertEquals(0, queue.size());
  }

  @Test
  void statusChangeMovesPairBetweenFilterCategories(@TempDir Path tempDir) throws Exception {
    Path sourceFile = Files.writeString(tempDir.resolve("source.txt"), "source");
    Path targetFile = Files.writeString(tempDir.resolve("target.txt"), "target");

    Job job = new Job(true);
    SyncPair pair =
        new SyncPair(
            sourceFile.toFile(),
            targetFile.toFile(),
            true,
            true,
            false,
            false,
            sourceFile.toFile().lastModified(),
            targetFile.toFile().lastModified(),
            Files.size(sourceFile),
            Files.size(targetFile),
            Const.SyncPairStatus.FileAIsNew,
            true,
            job);

    SyncQ queue = new SyncQ();
    queue.add(pair);
    queue.setSyncQSyncFilterMode(CopyMode.New, true);
    queue.setSyncQSyncFilterMode(CopyMode.Modified, false);
    queue.syncFilter();
    assertEquals(1, queue.size());

    queue.change(pair, Const.SyncPairStatus.FileAIsModified);
    queue.syncFilter();
    assertEquals(0, queue.size());

    queue.setSyncQSyncFilterMode(CopyMode.New, false);
    queue.setSyncQSyncFilterMode(CopyMode.Modified, true);
    queue.syncFilter();
    assertEquals(1, queue.size());
  }

  @Test
  void filteredViewReflectsQueueMutation(@TempDir Path tempDir) throws Exception {
    Path sourceFile = Files.writeString(tempDir.resolve("source.txt"), "source");
    Path missingTarget = tempDir.resolve("target.txt");

    Job job = new Job(true);
    SyncPair pair =
        new SyncPair(
            sourceFile.toFile(),
            missingTarget.toFile(),
            true,
            false,
            false,
            false,
            sourceFile.toFile().lastModified(),
            0L,
            Files.size(sourceFile),
            0L,
            Const.SyncPairStatus.FileAIsNew,
            true,
            job);

    SyncQ queue = new SyncQ();
    queue.setSyncQViewFilterMode(CopyMode.DeleteFiles, false);
    queue.viewFilter();
    queue.add(pair);
    assertEquals(1, queue.viewSize());

    queue.delete(pair);
    assertEquals(0, queue.viewSize());
  }

  private static SyncPair createPair(Path file, Const.SyncPairStatus status, Job job)
      throws Exception {
    return new SyncPair(
        file.toFile(),
        file.resolveSibling("missing-" + file.getFileName()).toFile(),
        true,
        false,
        false,
        false,
        file.toFile().lastModified(),
        0L,
        Files.size(file),
        0L,
        status,
        true,
        job);
  }
}
