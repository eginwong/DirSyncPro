package dirsyncpro.xml;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dirsyncpro.Const;
import dirsyncpro.DirSyncPro;
import dirsyncpro.sync.Sync;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class XmlReaderTest {

  @TempDir Path tempDir;

  @BeforeEach
  void setUp() throws Exception {
    Path homeDir = Files.createDirectories(tempDir.resolve("home"));
    System.setProperty("dirsyncpro.home", homeDir.toString());
    DirSyncPro.loadProperties();
    DirSyncPro.setUpLogFile(false);
    DirSyncPro.setSync(new Sync());
  }

  @Test
  void readsDisplayNamesWrittenByOlderConfigVersions() throws Exception {
    Path config = tempDir.resolve("legacy.dsc");
    Files.writeString(
        config,
        """
        <!DOCTYPE dirsyncpro [
          <!ELEMENT dirsyncpro ANY>
        ]>
        <dirsyncpro logfile="">
          <meta program="1.50"/>
          <job name="legacy"
               syncMode="Mirror A -&gt; B (incremental)"
               symLinkMode="Skip symbolic links"/>
        </dirsyncpro>
        """);

    XmlReader reader = new XmlReader(config.toString());

    assertEquals(1, reader.getJobs().size());
    assertEquals(Const.SyncMode.ABMirror, reader.getJobs().get(0).getSyncMode());
    assertEquals(Const.SymLinkMode.SkipSymLinks, reader.getJobs().get(0).getSymLinkMode());
  }
}
