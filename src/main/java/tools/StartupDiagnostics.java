package dirsyncpro.tools;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Captures console output and errors from application startup in a user-writable file. */
public final class StartupDiagnostics {

  private StartupDiagnostics() {}

  public static void initialize() throws IOException {
    PrintStream originalErr = System.err;
    IOException failure = null;

    for (Path logFile : getCandidateLogFiles()) {
      try {
        install(logFile);
        return;
      } catch (IOException e) {
        originalErr.println("Could not open DirSync Pro startup log at " + logFile + ": " + e);
        if (failure == null) {
          failure = e;
        } else {
          failure.addSuppressed(e);
        }
      }
    }

    throw new IOException("Unable to create a DirSync Pro startup log file.", failure);
  }

  static PrintStream install(Path logFile) throws IOException {
    Files.createDirectories(logFile.getParent());
    OutputStream output =
        Files.newOutputStream(
            logFile,
            java.nio.file.StandardOpenOption.CREATE,
            java.nio.file.StandardOpenOption.APPEND);
    PrintStream log = new PrintStream(output, true, StandardCharsets.UTF_8);
    try {
      log.println();
      log.println("=== DirSync Pro startup: " + Instant.now() + " ===");
      log.println("Java: " + System.getProperty("java.version"));
      log.println("OS: " + System.getProperty("os.name") + " " + System.getProperty("os.version"));
      log.println("Log file: " + logFile.toAbsolutePath());
      System.setOut(log);
      System.setErr(log);
      return log;
    } catch (RuntimeException | Error e) {
      log.close();
      throw e;
    }
  }

  private static List<Path> getCandidateLogFiles() {
    List<Path> candidates = new ArrayList<>();
    String localAppData = System.getenv("LOCALAPPDATA");
    if (localAppData != null && !localAppData.isBlank()) {
      candidates.add(Path.of(localAppData, "DirSyncPro", "logs", "startup.log"));
    }

    String userHome = System.getProperty("user.home");
    if (userHome != null && !userHome.isBlank()) {
      candidates.add(Path.of(userHome, ".DirSyncPro", "logs", "startup.log"));
    }

    String tempDirectory = System.getProperty("java.io.tmpdir");
    if (tempDirectory != null && !tempDirectory.isBlank()) {
      candidates.add(Path.of(tempDirectory, "DirSyncPro", "logs", "startup.log"));
    }
    return candidates;
  }
}
