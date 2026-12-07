package dirsyncpro.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dirsyncpro.Const;
import dirsyncpro.DirSyncPro;
import dirsyncpro.sync.Sync;
import dirsyncpro.sync.SyncPair;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Date;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JobAnalyzeTest {

  @TempDir Path tempDir;

  @BeforeEach
  void setUp() throws Exception {
    Path homeDir = tempDir.resolve("home");
    Files.createDirectories(homeDir);
    System.setProperty("dirsyncpro.home", homeDir.toString());
    DirSyncPro.loadProperties();
    DirSyncPro.setUpLogFile(false);

    Sync sync = new Sync();
    Field syncDateField = Sync.class.getDeclaredField("syncDate");
    syncDateField.setAccessible(true);
    syncDateField.set(sync, new Date());
    DirSyncPro.setSync(sync);
  }

  @Test
  void mirrorModeDetectsNestedNewFilesDuringRecursiveScan() throws Exception {
    Path sourceRoot = tempDir.resolve("source");
    Path targetRoot = tempDir.resolve("target");
    Files.createDirectories(sourceRoot);
    Files.createDirectories(targetRoot);

    Path nestedSourceDir = Files.createDirectories(sourceRoot.resolve("nested"));
    Path sourceFile = Files.createFile(nestedSourceDir.resolve("alpha.txt"));
    Files.writeString(sourceFile, "new content");

    Job job = new Job(true);
    job.setName("nested-new-file");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.ABMirror);

    job.analyze();

    assertEquals(2, DirSyncPro.getSync().getSyncQ().size());
    boolean sawDirNew = false;
    boolean sawFileNew = false;
    for (int i = 0; i < DirSyncPro.getSync().getSyncQ().size(); i++) {
      SyncPair pair = DirSyncPro.getSync().getSyncQ().get(i);
      if (pair.getSyncPairStatus() == Const.SyncPairStatus.DirAIsNew) {
        sawDirNew = true;
      }

      if (pair.getSyncPairStatus() == Const.SyncPairStatus.FileAIsNew
          && pair.getFileA().equals(sourceFile.toFile())) {
        sawFileNew = true;
      }
    }
    assertEquals(true, sawDirNew);
    assertEquals(true, sawFileNew);
  }

  @Test
  void skipSymbolicLinksFiltersThemDuringAnalysis() throws Exception {
    Path sourceRoot = Files.createDirectories(tempDir.resolve("source"));
    Path targetRoot = Files.createDirectories(tempDir.resolve("target"));
    Path linkTarget = Files.writeString(tempDir.resolve("link-target.txt"), "linked content");
    Files.createSymbolicLink(sourceRoot.resolve("linked.txt"), linkTarget);

    Job job = new Job(true);
    job.setName("skip-symbolic-links");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.ABMirror);
    job.setSymLinkMode(Const.SymLinkMode.SkipSymLinks);

    job.analyze();

    assertEquals(0, DirSyncPro.getSync().getSyncQ().size());
  }

  @Test
  void analysisLogsOneDirectorySummaryAndNoFileDetailsAtExcessiveLevel() throws Exception {
    Path sourceRoot = Files.createDirectories(tempDir.resolve("source"));
    Path targetRoot = Files.createDirectories(tempDir.resolve("target"));
    Path sourceDir = Files.createDirectories(sourceRoot.resolve("nested"));
    Files.createDirectories(targetRoot.resolve("nested"));
    for (int i = 0; i < 5; i++) {
      Files.writeString(sourceDir.resolve("file-" + i + ".txt"), "new");
    }

    Sync sync = DirSyncPro.getSync();
    sync.setLogLevel(Const.LogLevel.Excessive);
    sync.getLog().cleanMessages();
    DirSyncPro.setDirectoryDebugLoggingEnabled(true);
    Job job = new Job(true);
    job.setName("directory-analysis-logging");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.ABMirror);
    job.setCopyNew(true);

    job.analyze();

    int directoryAnalysisMessages = 0;
    int analysisSummaryMessages = 0;
    for (int i = 0; i < sync.getLog().getMessages().viewSize(); i++) {
      String message = sync.getLog().getMessages().getFilteredView(i).toString();
      if (message.startsWith("Analysis summary:")) {
        analysisSummaryMessages++;
        assertTrue(message.contains("traversal="));
        assertTrue(message.contains("attributeReads="));
        assertTrue(message.contains("contentComparisons="));
        assertTrue(message.contains("queuedOperations=5/"));
      }
      if (message.startsWith("Comparison analysis, comparing directory:")) {
        directoryAnalysisMessages++;
        assertTrue(message.contains(sourceDir.toString()));
      }
      assertFalse(message.contains("Comparison analysis, comparing: " + sourceDir));
      for (int fileIndex = 0; fileIndex < 5; fileIndex++) {
        assertFalse(message.contains("file-" + fileIndex + ".txt"));
      }
    }
    assertEquals(1, directoryAnalysisMessages);
    assertEquals(1, analysisSummaryMessages);
    assertEquals(5, sync.getSyncQ().size());
  }

  @Test
  void directoryDebugLoggingIsOffByDefault() throws Exception {
    assertFalse(DirSyncPro.isDirectoryDebugLoggingEnabled());
    Path sourceRoot = Files.createDirectories(tempDir.resolve("source"));
    Path targetRoot = Files.createDirectories(tempDir.resolve("target"));
    Files.createDirectories(sourceRoot.resolve("nested"));

    Job job = new Job(true);
    job.setName("directory-debug-disabled");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.ABMirror);

    job.analyze();

    for (int i = 0; i < DirSyncPro.getSync().getLog().getMessages().viewSize(); i++) {
      String message = DirSyncPro.getSync().getLog().getMessages().getFilteredView(i).toString();
      assertFalse(message.startsWith("Comparison analysis, comparing directory:"));
      assertFalse(message.startsWith("Deletion analysis, checking directory:"));
    }
  }

  @Test
  void synchronizationLogsTimingAndCopiesQueuedFiles() throws Exception {
    Path sourceRoot = Files.createDirectories(tempDir.resolve("source"));
    Path targetRoot = Files.createDirectories(tempDir.resolve("target"));
    Path sourceFile = Files.writeString(sourceRoot.resolve("new.txt"), "new content");

    Sync sync = DirSyncPro.getSync();
    Job job = new Job(true);
    job.setName("sync-timing");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.ABMirror);
    job.setCopyNew(true);
    sync.getJobs().clear();
    sync.getJobs().add(job);

    sync.synchronize();

    assertEquals("new content", Files.readString(targetRoot.resolve(sourceFile.getFileName())));
    boolean foundSummary = false;
    for (int i = 0; i < sync.getLog().getMessages().viewSize(); i++) {
      String message = sync.getLog().getMessages().getFilteredView(i).toString();
      assertFalse(message.startsWith("Copied:"));
      assertFalse(message.startsWith("Deleted:"));
      if (message.startsWith("Synchronization summary:")) {
        foundSummary = true;
        assertTrue(message.contains("queue=1"));
        assertTrue(message.contains("copyCalls=1/"));
        assertTrue(message.contains("deleteCalls=0/"));
        assertTrue(message.contains("total="));
      }
    }
    assertTrue(foundSummary);
  }

  @Test
  void directoryDebugLoggingCanBeEnabledForSync() throws Exception {
    Path sourceRoot = Files.createDirectories(tempDir.resolve("source"));
    Path targetRoot = tempDir.resolve("target");
    Path nestedSource = Files.createDirectories(sourceRoot.resolve("nested"));
    Files.writeString(nestedSource.resolve("new.txt"), "new content");

    Sync sync = DirSyncPro.getSync();
    Job job = new Job(true);
    job.setName("directory-debug-enabled");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.ABMirror);
    job.setCopyNew(true);
    sync.getJobs().clear();
    sync.getJobs().add(job);
    DirSyncPro.setDirectoryDebugLoggingEnabled(true);

    try {
      sync.synchronize();
    } finally {
      DirSyncPro.setDirectoryDebugLoggingEnabled(false);
    }

    boolean foundAnalysisDirectory = false;
    boolean foundCreatedDirectory = false;
    for (int i = 0; i < sync.getLog().getMessages().viewSize(); i++) {
      String message = sync.getLog().getMessages().getFilteredView(i).toString();
      foundAnalysisDirectory |= message.startsWith("Comparison analysis, comparing directory:");
      foundCreatedDirectory |= message.startsWith("Created dir:") && message.contains("nested");
    }
    assertTrue(foundAnalysisDirectory);
    assertTrue(foundCreatedDirectory);
    assertTrue(Files.exists(targetRoot.resolve("nested/new.txt")));
  }

  @Test
  void pairedPathCacheRemainsBoundedForLargeTrees() throws Exception {
    Job job = new Job(true);
    Method resolvePairedPath =
        Job.class.getDeclaredMethod("resolvePairedPathCached", Path.class, Path.class, Path.class);
    resolvePairedPath.setAccessible(true);

    Path sourceRoot = tempDir.resolve("source").toAbsolutePath();
    Path destinationRoot = tempDir.resolve("destination").toAbsolutePath();
    for (int i = 0; i <= Job.PAIRED_PATH_CACHE_MAX_ENTRIES; i++) {
      Path sourceFile = sourceRoot.resolve("file-" + i + ".dat");
      Path resolved = (Path) resolvePairedPath.invoke(job, sourceFile, sourceRoot, destinationRoot);
      assertEquals(destinationRoot.resolve(sourceFile.getFileName()), resolved);
    }

    Field cacheField = Job.class.getDeclaredField("pairedPathCache");
    cacheField.setAccessible(true);
    Map<?, ?> cache = (Map<?, ?>) cacheField.get(job);
    assertEquals(Job.PAIRED_PATH_CACHE_MAX_ENTRIES, cache.size());
  }

  @Test
  void mirrorStrategyProbeStopsAtItsEntryLimit() throws Exception {
    Path sourceRoot = Files.createDirectories(tempDir.resolve("source"));
    Path targetRoot = Files.createDirectories(tempDir.resolve("target"));
    Method mirrorUsesTreeIndex =
        Job.class.getDeclaredMethod("mirrorUsesTreeIndex", Path.class, Path.class);
    mirrorUsesTreeIndex.setAccessible(true);

    assertTrue((boolean) mirrorUsesTreeIndex.invoke(new Job(true), sourceRoot, targetRoot));

    for (int i = 0; i < Job.MIRROR_INDEX_MAX_ENTRIES; i++) {
      Files.createFile(sourceRoot.resolve("file-" + i));
    }

    assertFalse((boolean) mirrorUsesTreeIndex.invoke(new Job(true), sourceRoot, targetRoot));
  }

  @Test
  void mirrorStrategyProbeStopsImmediatelyWhenAnalysisIsCancelled() throws Exception {
    Path sourceRoot = Files.createDirectories(tempDir.resolve("source"));
    for (int i = 0; i < Job.MIRROR_INDEX_MAX_ENTRIES; i++) {
      Files.createFile(sourceRoot.resolve("file-" + i));
    }

    Sync sync = DirSyncPro.getSync();
    sync.setState(Sync.STOPPING);
    Method countEntriesBeforeLimit =
        Job.class.getDeclaredMethod("countEntriesBeforeLimit", Path.class, int[].class);
    countEntriesBeforeLimit.setAccessible(true);
    int[] counted = {0};

    countEntriesBeforeLimit.invoke(new Job(true), sourceRoot, counted);

    assertEquals(0, counted[0]);
  }

  @Test
  void mirrorModeDetectsModifiedFilesByTimestamp() throws Exception {
    Path sourceRoot = tempDir.resolve("source");
    Path targetRoot = tempDir.resolve("target");
    Files.createDirectories(sourceRoot);
    Files.createDirectories(targetRoot);

    Path sourceFile = Files.createFile(sourceRoot.resolve("alpha.txt"));
    Path targetFile = Files.createFile(targetRoot.resolve("alpha.txt"));
    Files.writeString(sourceFile, "newer content");
    Files.writeString(targetFile, "older content");

    long sourceTime = System.currentTimeMillis();
    long targetTime = sourceTime - 10_000L;
    Files.setLastModifiedTime(sourceFile, FileTime.fromMillis(sourceTime));
    Files.setLastModifiedTime(targetFile, FileTime.fromMillis(targetTime));

    Job job = new Job(true);
    job.setName("modified-file");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.ABMirror);

    job.analyze();

    assertEquals(1, DirSyncPro.getSync().getSyncQ().size());
    SyncPair pair = DirSyncPro.getSync().getSyncQ().get(0);
    assertEquals(Const.SyncPairStatus.FileAIsModified, pair.getSyncPairStatus());
    assertEquals(sourceFile.toFile(), pair.getFileA());
    assertEquals(targetFile.toFile(), pair.getFileB());
  }

  @Test
  void mirrorModeDetectsRedundantFilesPresentOnlyInDestination() throws Exception {
    Path sourceRoot = tempDir.resolve("source");
    Path targetRoot = tempDir.resolve("target");
    Files.createDirectories(sourceRoot);
    Files.createDirectories(targetRoot);

    Path orphanFile = Files.createFile(targetRoot.resolve("orphan.txt"));
    Files.writeString(orphanFile, "obsolete content");

    Job job = new Job(true);
    job.setName("redundant-file");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.ABMirror);

    job.analyze();

    assertEquals(1, DirSyncPro.getSync().getSyncQ().size());
    SyncPair pair = DirSyncPro.getSync().getSyncQ().get(0);
    assertEquals(Const.SyncPairStatus.FileBIsRedundant, pair.getSyncPairStatus());
    assertEquals(orphanFile.toFile(), pair.getFileB());
  }

  @Test
  void mirrorModeHandlesMixedNestedChangesInOneAnalysis() throws Exception {
    Path sourceRoot = tempDir.resolve("source");
    Path targetRoot = tempDir.resolve("target");
    Files.createDirectories(sourceRoot.resolve("shared-nested"));
    Files.createDirectories(targetRoot.resolve("shared-nested"));

    Path newFile = Files.writeString(sourceRoot.resolve("new.txt"), "new");
    Path modifiedSource =
        Files.writeString(
            sourceRoot.resolve("shared-nested").resolve("modified.txt"), "new content");
    Path modifiedTarget =
        Files.writeString(
            targetRoot.resolve("shared-nested").resolve("modified.txt"), "old content");
    Path orphanFile = Files.writeString(targetRoot.resolve("orphan.txt"), "obsolete");

    Files.setLastModifiedTime(modifiedSource, FileTime.fromMillis(System.currentTimeMillis()));
    Files.setLastModifiedTime(
        modifiedTarget, FileTime.fromMillis(System.currentTimeMillis() - 10_000L));

    Job job = new Job(true);
    job.setName("mixed-mirror");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.ABMirror);

    job.analyze();

    assertEquals(3, DirSyncPro.getSync().getSyncQ().size());
    boolean sawNew = false;
    boolean sawModified = false;
    boolean sawOrphan = false;
    for (int i = 0; i < DirSyncPro.getSync().getSyncQ().size(); i++) {
      SyncPair pair = DirSyncPro.getSync().getSyncQ().get(i);
      if (pair.getFileA().equals(newFile.toFile())
          && pair.getSyncPairStatus() == Const.SyncPairStatus.FileAIsNew) {
        sawNew = true;
      }
      if (pair.getFileA().equals(modifiedSource.toFile())
          && pair.getFileB().equals(modifiedTarget.toFile())
          && pair.getSyncPairStatus() == Const.SyncPairStatus.FileAIsModified) {
        sawModified = true;
      }
      if (pair.getFileB().equals(orphanFile.toFile())
          && pair.getSyncPairStatus() == Const.SyncPairStatus.FileBIsRedundant) {
        sawOrphan = true;
      }
    }
    assertEquals(true, sawNew);
    assertEquals(true, sawModified);
    assertEquals(true, sawOrphan);
  }

  @Test
  void reverseMirrorDetectsFilesAndDeletesThemFromSource() throws Exception {
    Path sourceRoot = tempDir.resolve("source");
    Path targetRoot = tempDir.resolve("target");
    Files.createDirectories(sourceRoot);
    Files.createDirectories(targetRoot);

    Path newInTarget = Files.writeString(targetRoot.resolve("new.txt"), "new from B");
    Path obsoleteInSource = Files.writeString(sourceRoot.resolve("obsolete.txt"), "obsolete in A");

    Job job = new Job(true);
    job.setName("reverse-mirror");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.BAMirror);

    job.analyze();

    assertEquals(2, DirSyncPro.getSync().getSyncQ().size());
    boolean sawNew = false;
    boolean sawRedundant = false;
    for (int i = 0; i < DirSyncPro.getSync().getSyncQ().size(); i++) {
      SyncPair pair = DirSyncPro.getSync().getSyncQ().get(i);
      if (pair.getFileB().equals(newInTarget.toFile())
          && pair.getSyncPairStatus() == Const.SyncPairStatus.FileBIsNew) {
        sawNew = true;
      }
      if (pair.getFileA().equals(obsoleteInSource.toFile())
          && pair.getSyncPairStatus() == Const.SyncPairStatus.FileAIsRedundant) {
        sawRedundant = true;
      }
    }
    assertEquals(true, sawNew);
    assertEquals(true, sawRedundant);
  }

  @Test
  void recursiveJobAnalysisVisitsNestedDirectoriesAndSkipsTheRootFolders() throws Exception {
    Path sourceRoot = tempDir.resolve("source");
    Path targetRoot = tempDir.resolve("target");
    Files.createDirectories(sourceRoot);
    Files.createDirectories(targetRoot);

    Path childDir = Files.createDirectories(sourceRoot.resolve("nested").resolve("child"));
    Files.createFile(childDir.resolve("leaf.txt"));

    Job job = new Job(true);
    job.setName("recursive-visit");
    job.setSrc(sourceRoot.toString());
    job.setDst(targetRoot.toString());
    job.setSyncMode(Const.SyncMode.ABMirror);

    job.analyze();

    assertEquals(3, DirSyncPro.getSync().getSyncQ().size());
    boolean sawNestedDir = false;
    boolean sawChildDir = false;
    boolean sawLeafFile = false;
    for (int i = 0; i < DirSyncPro.getSync().getSyncQ().size(); i++) {
      SyncPair pair = DirSyncPro.getSync().getSyncQ().get(i);
      if (pair.getSyncPairStatus() == Const.SyncPairStatus.DirAIsNew
          && pair.getFileA().equals(sourceRoot.resolve("nested").toFile())) {
        sawNestedDir = true;
      }
      if (pair.getSyncPairStatus() == Const.SyncPairStatus.DirAIsNew
          && pair.getFileA().equals(sourceRoot.resolve("nested").resolve("child").toFile())) {
        sawChildDir = true;
      }
      if (pair.getSyncPairStatus() == Const.SyncPairStatus.FileAIsNew
          && pair.getFileA()
              .equals(sourceRoot.resolve("nested").resolve("child").resolve("leaf.txt").toFile())) {
        sawLeafFile = true;
      }
    }
    assertEquals(true, sawNestedDir);
    assertEquals(true, sawChildDir);
    assertEquals(true, sawLeafFile);
  }
}
