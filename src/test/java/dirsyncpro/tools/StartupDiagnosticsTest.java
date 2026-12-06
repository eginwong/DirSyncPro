package dirsyncpro.tools;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StartupDiagnosticsTest {

  @TempDir Path tempDir;

  @Test
  void capturesStandardOutputAndErrorsInTheStartupLog() throws Exception {
    Path logFile = tempDir.resolve("logs/startup.log");
    PrintStream originalOut = System.out;
    PrintStream originalErr = System.err;

    try (PrintStream log = StartupDiagnostics.install(logFile)) {
      System.out.println("startup output marker");
      System.err.println("startup error marker");
      log.flush();
    } finally {
      System.setOut(originalOut);
      System.setErr(originalErr);
    }

    String contents = Files.readString(logFile);
    assertTrue(contents.contains("=== DirSync Pro startup:"));
    assertTrue(contents.contains("startup output marker"));
    assertTrue(contents.contains("startup error marker"));
  }
}
