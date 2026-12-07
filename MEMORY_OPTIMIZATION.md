# Memory Optimization Backlog

## Goal

Reduce heap use in large directory synchronization jobs and prevent out-of-memory
errors without relying only on larger `-Xmx` values.

The native packages currently set `-Xmx1g`. A 1 GB heap is useful as a
baseline, but memory should scale with actual retained application data rather
than simply increasing the cap.

## Current findings

### Traversal memory

The small-tree optimization for `ABMirror` and `BAMirror` retains a relative-path
index. Large mirror trees use streaming traversal:

- The index is enabled below 3,000 directory/file entries.
- At or above the threshold, mirror modes do not retain the complete index.
- This is implemented in `src/main/java/job/Job.java`.

Mirror strategy selection performs a bounded pre-scan before the actual analysis.
The cap is 3,000 combined entries, down from 10,000, and the GUI now shows
indeterminate preparation progress followed by entry-count progress during this
pre-scan. This reduces repeated filesystem metadata work before analysis begins
and avoids leaving the user with a zero-progress display during the probe.

The traversal-index work is already addressing directory enumeration memory. It
should not be expanded without new profiling and controlled benchmarks.

The paired-path conversion cache is bounded to 10,000 entries. Streaming
traversal bypasses the cache because it normally maps each visited path once;
this avoids retaining per-file cache entries for large monthly backups. The
bounded cache remains for the indexed mirror path, preserving some reuse for
small trees without unbounded growth.

### Operation queue retention

Each changed or deleted operation is retained as a `SyncPair` in the global
`SyncQ`. A benchmark retained 129,948 queue entries for a 100,000-file source
and 100,000-file target scenario.

The queue is the primary scaling concern for jobs containing many differing
entries. Each pair currently retains:

- Two `File` objects.
- Two dates and two sizes.
- Existence flags and status; redundant per-side directory flags have been
  removed because they were never read after construction.
- A status and job reference; icons are resolved on demand and shared through a
  bounded cache.
- A compact integer index for each active filtered view or sync selection.

Relevant implementation:

- `src/main/java/sync/SyncPair.java`
- `src/main/java/sync/SyncQ.java`
- `src/main/java/sync/Sync.java`

### In-memory message history

A live class histogram taken after the 100,000-file benchmark found 298,231
`Message` instances (11.9 MB shallow size) and 298,233 `Date` instances (7.2 MB).
The global `MessageQ` kept every displayed message in an unbounded `ArrayList`,
including per-entry excessive diagnostics. This is separate from the operation
queue and adds substantial retained memory on large scans.

Status: capped the in-memory UI history at the latest 50,000 messages in a
circular buffer. Filtering remains index-based and bounded. `Log.print()` writes
enabled messages to configured log files before adding them to the UI queue, so
the UI cap does not truncate persisted logs.

### Queue is reset between analyses

`Sync.analyze()` creates a new `SyncQ` before each analysis run. This makes a
simple cross-run accumulation leak unlikely, but stale references should still
be checked in heap dumps because UI models and filter queues can retain the
previous or current queue.

## Optimization priorities

### 1. Lazily resolve SyncPair icons

`SyncPair` currently calls `FileSystemView.getSystemIcon()` while constructing
every operation.

Work:

- Remove the eager icon lookup from the pair constructor: completed.
- Resolve icons lazily only when rendered: completed.
- Prefer a small shared icon cache over one icon reference per pair: completed
  with a bounded cache of 128 extension/directory entries.
- Consider rendering generic file/directory icons instead of unique system
  icons for large queues if behavior permits.

Verification:

- Confirm queue construction heap and icon allocation decrease.
- Confirm UI icons remain correct in table and tree views.

### 2. Remove unnecessary job references

Determine whether every `SyncPair` needs to retain its complete `Job` reference.
Some operations may be able to retain only the immutable synchronization data
used by execution.

Work:

- Measure how often and where `SyncPair.getJob()` is required.
- Replace the job reference with smaller fields only if removal is safe.
- Check whether cloned jobs preserve required behavior.

Verification:

- Run sync, copy, delete, conflict, and post-analysis tests.
- Confirm no scheduler or GUI path depends on the pair job reference.

Status: assessed—keep the job reference. It is used by synchronization,
deletion, timestamp, copy options, GUI job editing, and filter operations, so
removing it would require broad API duplication without clear heap savings.

### 3. Avoid duplicated filtered queue lists

`SyncQ` can create separate view-filtered and sync-filtered lists containing
references to the same `SyncPair` objects.

Work:

- Keep the base queue as the source of truth.
- Measure the frequency and benefit of materialized filter lists.
- If retained lists remain useful, lazily create and cache them and release them
  when filters or the base queue change.
- Prefer iterator/index-based views when the benchmark shows no material benefit.

Verification:

- Test filter changes, row selection, synchronization of filtered operations,
  and queue additions/removals.
- Include UI filtering workloads in benchmarks.

Status: completed—view and sync filtered queues use compact `int[]` index maps
instead of retaining duplicate `SyncPair` reference lists. This keeps filtered
lookup constant-time while avoiding duplicate strong references to every pair.
The maps release their arrays immediately when the queue or filter changes.

### 4. Compact queue representations

If heap profiling confirms that `SyncPair` objects remain the main retention,
evaluate more compact operation storage.

Potential work:

- Store only one path representation when source/destination exists in a pair.
- Remove redundant flags derivable from status.
- Use interned/shared enum/status/job data where appropriate.
- Measure array, primitive, or compact record storage against `ArrayList` and
  object overhead.

Verification:

- Avoid premature storage changes that add synchronization or UI complexity.
- Preserve behavior and benchmark at 10,000, 50,000, and 100,000 entries.

## Heap limit strategy

The 512 MB legacy setting should be treated as historical behavior, not the
current packaged baseline.

- Keep the current native 1 GB maximum as a mitigation.
- Consider 2 GB only if heap profiling demonstrates that operation retention
  approaches or exceeds the 1 GB heap for supported workloads.
- Prefer code reductions in retained queue size before raising the heap further.
- Do not set an unlimited or machine-dependent value in packaging.

## Repeated monthly backup runs

The application still needs to enumerate both directory trees on each run to
find new files and deletions. A persistent cache or directory-timestamp-only
shortcut is not safe as a correctness boundary: changing a file's contents does
not necessarily change its parent directory timestamp, and deletions must also
be discovered. Filesystem watcher events cannot reliably cover a month when the
application is not running.

The safe filesystem improvement is to reuse `BasicFileAttributes` supplied by
`walkFileTree` during large-tree streaming analysis instead of issuing separate
metadata lookups for the visited entry. The paired entry still needs metadata
read from the filesystem. This reduces redundant metadata I/O without retaining
a second tree-sized cache or risking stale monthly results.

Status: implemented for streaming traversal. Symlinks that are not followed are
re-read using the same follow behavior as the existing comparison code, so
attribute reuse does not change symlink comparison semantics.

### Paired-path cache

Status: bounded to 10,000 least-recently-used entries. This retains the
small indexed-mirror cache optimization while preventing auxiliary path storage
from growing with arbitrarily large trees. Streaming scans do not populate it.
The capacity test maps 10,001 paths and verifies the cache remains at 10,000.

Validation: the 10,000-file streaming benchmark completed with a queue of
12,998 operations and a 1,418 ms three-run average (1,095 ms minimum). This
confirms the streaming analysis result shape; peak heap was not measured, so
the memory reduction from compact filter indexes still needs heap profiling.

### Persistent manifest investigation

The current comparison already reads file attributes and, in the default
`CompareFileSizesDates` mode, skips matching files when size and modification
time match. A manifest containing only those attributes would not avoid
directory enumeration, and validating the attributes still requires filesystem
metadata reads. It is therefore unlikely to materially speed up the common
monthly run by itself. Loading a tree-sized manifest into a `HashMap` would also
work against the large-tree streaming and memory goals.

To skip enumeration safely, the application would need a reliable change
journal or snapshot source, not just cached attributes or directory timestamps.
An OS-specific journal could be an optional accelerator, but must fall back to a
full scan when unavailable, out of retention, or reporting lost events. The
current Java `WatchService` is not suitable as a durable journal: it is not
active while the application is closed, and its overflow event is currently
ignored.

If profiling justifies implementation, first benchmark time spent enumerating,
reading attributes, comparing contents, and creating sync operations on the
actual backup workload. A safe prototype should:

- Keep the existing full-scan path as the correctness fallback.
- Use a disk-backed index rather than loading all paths into heap.
- Key state by normalized source/destination roots and all comparison-affecting
  job options (including filters and symlink behavior); invalidate on mismatch.
- Treat the manifest as a cache, not authority. Preserve the existing
  compare-mode semantics, and do not reuse cached hashes to skip content
  comparisons when correctness requires rereading file contents.
- Publish state atomically only after a completed scan/sync; discard or recover
  incomplete state after cancellation, I/O errors, or process failure.

No persistent manifest is implemented. Recommendation: do not add a generic
metadata manifest until profiling shows a meaningful bottleneck; investigate a
platform-specific change-journal accelerator separately if avoiding full
enumeration is a requirement.

Each analyzed job now writes one compact `Analysis summary` line at minimal log
level. It records total time, mirror-strategy preparation time, traversal time,
pair-evaluation time, actual attribute-read and content-comparison counts and
durations, queued-operation count and insertion time, and visited file and
directory counts. Timings for traversal, pair evaluation, attribute reads, and
content comparisons overlap; treat them as diagnostic intervals, not additive
components. This provides a low-volume baseline from real monthly runs without
adding per-file logging.

Each synchronization now also writes one `Synchronization summary` line with
the initial queue size, processed entries, file-copy call count and time,
recursive-delete call count and time, and total synchronization time. Comparing
copy/delete time with total time will show whether the delay is filesystem I/O
or queue/log/UI overhead. Successful per-file copy and delete messages are
suppressed; errors, warnings, and folder-level messages remain. This reduces
synchronous log flushes without retaining per-folder counters.

Directory analysis and routine directory-creation messages are controlled by
the default-off `Log directory analysis and sync details` option under Settings
> Log. Enable it only when diagnosing directory-level behavior; it may add
logging overhead during large traversals.

For direct JAR launches, 1 GB can be tested with:

```text
java -Xmx1G -jar dirsyncpro.jar
```

## Profiling plan

Before making invasive changes, capture evidence from the failing workload:

1. Reproduce the out-of-memory failure on a known directory set.
2. Enable a Java heap dump at out-of-memory:

   ```text
   -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/path/to/dumps
   ```

3. If supported, record GC behavior:

   ```text
   -Xlog:gc*:file=/path/to/gc.log:time,uptime,level,tags
   ```

4. In the heap dump, rank live retention for:
   - `SyncPair`
   - `SyncQ`
   - `File`
   - `Icon` implementations
   - `ArrayList`
   - filtered queue lists
   - traversal index maps
   - cloned `Job` instances

5. Confirm whether heap growth occurs during one analysis or accumulates across
   repeated analyses.

## Validation

Each optimization should be changed independently and measured with:

- The existing Maven test suite.
- The benchmark scenarios in `BENCHMARKING.md`.
- 10,000, 50,000, and 100,000-entry datasets.
- Peak heap measurements where possible.
- Queue size and runtime before/after comparisons.
- A small correctness test and an actual large synchronization job.

Do not mark an optimization complete solely because runtime improves. It must
also reduce retained heap or demonstrably prevent memory scaling without
introducing regressions.
