package dirsyncpro.tools;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.management.MBeanServer;
import javax.management.ObjectName;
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

  @Test
  void enablesGcLoggingBesideTheStartupLog() throws Exception {
    Path startupLog = tempDir.resolve("user logs/startup.log");
    StartupDiagnostics.enableGcLogging(startupLog);
    try {
      System.gc();
    } finally {
      MBeanServer server = ManagementFactory.getPlatformMBeanServer();
      server.invoke(
          new ObjectName("com.sun.management:type=DiagnosticCommand"),
          "vmLog",
          new Object[] {new String[] {"disable=true"}},
          new String[] {"[Ljava.lang.String;"});
    }

    Path gcLog = startupLog.resolveSibling("gc.log");
    assertTrue(Files.exists(gcLog));
    assertTrue(Files.readString(gcLog).contains("[gc"));
  }
}
