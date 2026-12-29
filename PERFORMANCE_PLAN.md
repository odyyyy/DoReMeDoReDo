# Music player performance plan

Use the [audit](PERFORMANCE_AUDIT.md) for evidence and line references. IDs below are audit IDs. Priority reflects user impact, effort and risk. Estimates include focused regression tests. **S** ≈ half to one day, **M** ≈ two to three days. **Independent** means no code prerequisite after baseline.

**Delivery order.** Start with independent quick wins P01 and P04. Protect the index with P05 before changing import memory handling in P02. P03 and P07 are the next small wins. Ship and compare one change at a time. Stop when a change fails its acceptance check or makes a protected journey consistently worse.

## Baseline before edits

1. **Freeze the comparison.** Record revision and local diff, build variant, OS, compilation state, provider, library manifest and thermal state. Use the same optimized release-equivalent build settings for A/B. Start with a current Android environment and repeat the critical cases on a constrained API 26 configuration. Use disposable libraries and isolate clean imports from warm rescans.
2. **Establish correctness.** Run `gradlew.bat :app:testDebugUnitTest` and `gradlew.bat :app:connectedDebugAndroidTest`. Record failures and skips separately. Retain the output from [LargeLibraryPerformanceTest] as a smoke check. It uses a fresh file-backed Room database per test and 10,000 synthetic rows without covers. Its queue conversion loop explicitly models the old 500-item dispatcher cutoff. Use [ScanCoordinatorTest], [PlayerControllerInstrumentedTest] (including `progressPollingFollowsObserversWhilePlaybackContinues`) and [PlaybackInterruptionsInstrumentedTest] for regression coverage. Exercise production queue conversion through the app for timing.
3. **Record only the relevant journeys.** Use Android Studio System Trace or Perfetto for scheduling, Binder, storage and frame timing. Use the Memory Profiler in separate matched diagnostic runs. No Macrobenchmark module was found. Add one later only if repeated startup or scrolling comparisons justify it.

| Journey | Repeatable starting point | Record before and after |
|---|---|---|
| Open and browse | Empty and file-backed 10k library. Ten cold process starts and ten warm returns, same fling, search and Back sequence | First draw, first tappable row, search-to-result including debounce, missed frames and longest Main stalls |
| Import | Three clean imports and unchanged rescans at 1k then 10k, shared versus unique covers. Include delayed and failing subfolders | Picker-to-loading, total time through Room commit and visible rows, provider calls, peak Java/native memory, GC pauses and post-GC retained objects. Stop on memory pressure |
| Playback | Same local files and output route. Album and 10k queue, shuffle, next, seek, restore during selection, playback during import | Tap to first audio where observable, seek recovery, gaps, underruns, Main time and queue allocations. Label player-ready as a proxy if audio output timing is unavailable |
| Background | Matched 10-minute screen-off playback and paused runs, fixed volume and route | Process CPU, permission IPC, effect calls, position ticks and saves. Compare energy only with reliable counters |

Keep traces and raw values. Compare medians and ranges, repeat noisy differences and require gains beyond run-to-run variation for performance-only changes. For reliability fixes require deterministic failure injection and recovery. Preserve audio quality, focus, notification controls, queue order and UI state. These are proposed checks, not measured results.

## P0 · Critical reliability and responsiveness

**P01 implemented · runtime validation pending (2026-12-22).** SetSelectedFolderUseCase runs name lookup, grant, save and verification on the injected IO dispatcher. A mutex orders picks and clears within the use case. Added an Android regression test for resolver threading and inaccessible-folder fallback.

Debug assembly, unit tests and Android test assembly passed. Lint failed on an unrelated session result code in PlaybackService.kt:392 (1 error, 27 warnings, 1 hint). No connected target was available. Run the new test, trace slow-provider loading and repeated picks, and verify persisted access after reopening before claiming a measured gain.

**P04 implemented.** The service registers persistence listeners before loading saved playback. Restore checks for an empty, unchanged playlist after each lookup, so a newer queue or a playlist cleared during startup takes precedence. The new Android tests cover both races, paused restore and missing-track cleanup.

Debug assembly, unit tests and Android test assembly passed. Lint still reports the existing WrongConstant error for the unsupported session command result in PlaybackService.kt. No connected Android target was available for instrumentation or tracing. Runtime validation still needs to confirm that the selected queue prepares and persists during an intentionally delayed lookup.

**P05 implemented and tested.** Incomplete SAF discovery now returns Failure for nested query errors, missing cursors, provider loading or error flags, unidentifiable documents, and the depth cutoff. The ID-only fallback uses direct queries so provider failures remain visible. Unreadable CUE sheets also abort discovery because they can define indexed track IDs. Optional metadata handling remains in the existing pipeline.

Debug assembly, unit tests and Android test assembly passed. On the API 37 emulator, all 30 focused Android tests passed across ScanCoordinatorTest, SetSelectedFolderUseCaseTest and RestoreLastPlaybackStateTest. The scan tests confirmed that incomplete attempts leave rows, artwork and the completion marker intact, and that a complete retry removes the missing row without re-reading unchanged metadata. Lint still reports the existing WrongConstant error in PlaybackService.kt. Provider-specific behavior and performance on large libraries have not been profiled.

**P02 implemented and tested.** The metadata extractor sends batches of up to 16 results, ordered by source URI, and keeps one bounded artwork cache for the scan. CUE siblings retain their full offset context across batch boundaries. The coordinator stores both artwork variants per batch, releases the byte arrays, and defers Room writes and deletion until extraction finishes. Cancelled imports can leave reusable artwork files for the next successful scan to clean up.

Debug and Android test builds and unit tests passed. All 31 focused scanner and metadata tests passed on the API 37 emulator, including CUE durations across a batch boundary and cancellation before reconciliation. Lint still reports the existing WrongConstant error in PlaybackService.kt. The result count and cache size are bounded in code. The planned 1k and 10k unique-cover heap and GC comparisons have yet to run.

| ID and affected files | Change and benefit | Dependency · effort · regression risk | Acceptance and validation |
|---|---|---|---|
| **P01** [SetSelectedFolderUseCase] [FolderRepositoryImpl] | Run name lookup, grant and verification on IO. Keep the picker responsive. | Independent · S · Low, permission fallback | Slow and denied provider tests show no synchronous picker-related provider calls on Main. Loading draws while waiting. Reopen verifies persistence. |
| **P04** [PlaybackService] | Recheck queue ownership after the suspended lookup before restoring or clearing saved state. Always attach save listeners. Prevent interrupted starts. | Independent · S · Low, resume behavior | Delay lookup, select B while restoring A. Only B prepares and persists. Normal restart restores A paused. Test missing tracks and explicit clear. |
| **P05** [MusicScanner] [ScanResult] [ScanCoordinator] | Treat incomplete enumeration as a failed scan before reconciliation. Preserve harmless tag warnings. Avoid index loss and reimport. | Independent · M · Medium, false failures | Inject nested listing failure and depth cutoff. No deletes, cover cleanup or completion marker. Complete retry removes only genuinely absent files. Check corrupt metadata separately. |
| **P02** [ScanCoordinator] [MetadataExtractor] [MetadataExtraction] | Extract bounded batches grouped by base URI. Store covers promptly, release batch arrays and identity keys, retain lightweight rows for one final reconciliation. Reduce peak heap and GC. | After P05 for safe rollout · M · Medium, CUE grouping and deduplication | Compare 1k vs 10k unique covers. Live encoded arrays stay bounded by batch and cache rather than total imports. Verify lower peak, identical cover hashes, CUE bounds, unchanged rescan and safe cancellation. |

## P1 · High impact with limited change

**P03 implemented.** Folder preference keys are distinct before the IO access check. The activity explicitly rechecks on resume, the picker rechecks even when it stores the same folder, and a failed scan requests revalidation. Playback settings and scan markers are deduplicated before delivery to consumers. Position persistence retains its existing cadence.

**P07 implemented.** Completed scans publish counts, traversal duration, warnings and persistence counts. Settings keeps the same counts, including the previous same-folder summary while rescanning. The completed state no longer references discovered files.

**P09 implemented.** One controller ticker samples every 500 ms while playback advances and at least one lifecycle-bound progress subscription is active. Now Playing and the Mini Player share the progress stream, with its existing five-second sharing timeout. A new subscription samples the connected player immediately. Player callbacks and service persistence continue independently.

**P06 implemented.** The post-scan refresh reads only queued media IDs and artwork columns in batches of up to 900. Duplicate IDs share a lookup, and missing rows clear stale covers. ID collection and map construction run on Default. A newer scan supersedes the older refresh, and a queue change in flight invalidates the lookup and triggers a retry for the latest queue. Refresh updates the display projection without mutating the Media3 playlist.

**Validation (2026-12-27).** The clean starting revision was `f6cc5e3`. Code inspection confirmed the four P0 fixes. Debug app and Android test assemblies, all 152 unit tests and the connected Android suite on the API 37 emulator passed. A focused rerun passed 45 of 47 tests, including all new regressions. The existing unreadable-track recovery and shuffle/repeat tests failed in that run and both passed when rerun in isolation. Regression coverage includes position-only writes and explicit folder revalidation, scan summary counts, batched and removed artwork, a changed queue with duplicate IDs, and stopping and resuming progress polling during playback. `lintDebug` reported the existing `WrongConstant` error in PlaybackService.kt:375 for the unsupported session command. Matched release traces are still needed to quantify provider IPC, retained heap, background CPU and large-queue refresh cost. API 26 timing and provider-specific revocation and regrant were not measured.

| ID and affected files | Change and benefit | Dependency · effort · regression risk | Acceptance and validation |
|---|---|---|---|
| **P03** [FolderRepositoryImpl] [SettingsRepositoryImpl] [ScanStatusRepositoryImpl] [LibraryViewModel] [MainActivity] | Deduplicate folder keys before permission checks and distinct settings before consumers. Revalidate on resume, regrant and access failure. Reduce background IPC and effect updates. | Independent, coordinate with P01 · S–M · Medium, stale grants | Position-only saves trigger zero permission probes or gain reapplications. Count calls during playback. Verify revocation, same-folder regrant, gain changes and five-second saves. |
| **P07** [ScanCoordinator] [ScanState] [LibraryUiState] [LibraryViewModel] [SettingsScreen] | Publish counts, timing and diagnostics after persistence. Release discovery objects to reduce steady heap. | Independent · S · Low, displayed counts | Post-GC heap shows no discovery list retained by completed state. Check Settings counts during rescan and after folder switch. |
| **P09** [PlayerController] [PlayerViewModel] [MiniPlayerHost] [NowPlayingScreen] | Drive the ticker from active progress observers and playing state. Sample immediately on return. Leave service saves and listener events running. Reduce hidden CPU work. | Independent · M · Medium, stale progress | No periodic ticks after the last progress collector stops and sharing timeout expires. One 500 ms ticker when visible. Verify return, seek, background controls and CPU against baseline. |
| **P06** [LibraryViewModel] [PlayerController] [TrackDao] [TrackRepository] [TrackRepositoryImpl] | Read only queued IDs and cover columns in bounded groups. Build overrides off Main, validate queue identity and replace stale entries. Avoid a full-library refresh after scans. | Independent · M · Medium, stale covers | One queued item reads only its matching row. Compare Main time and retained overrides at 1 and 10k items. Test removals, repaired covers, duplicate IDs, CUE and a queue change mid-refresh. |

## P2 · Targeted follow-ups

Prioritize by observed workload after P0 and P1. Skip a task if its scenario is absent.

| ID and affected files | Change and benefit | Dependency · effort · regression risk | Acceptance and validation |
|---|---|---|---|
| **P17 · Implemented** [MusicScanner] [ScanCoordinator] [LibraryViewModel] | Cancel superseded scans, signal provider queries and check traversal, cursor and CUE reads. Serialize replacement work and skip active same-folder requests. | P05 · M · Medium, stale commit | API 37 tests verified cursor closure, one delayed scan replaced by one successful scan, one marker and the final index. Measure cancellation latency with slow providers that ignore cancellation. |
| **P12 · Implemented** [MetadataExtractor] [ScanCoordinator] | Share source tags and artwork across bounded batches. Sort offsets once and include splits without textual tags on rescan. | P02 grouping · M · Medium, split timing | API 37 verified one retriever for 17 splits, batch bounds, changed offsets, reversed input, titles and first/last durations. Measure CUE-heavy rescan CPU. |
| **P11 · Implemented** [GetAlbumDetailUseCase] [GetTracksUseCase] [TrackDao] [TrackRepository] [TrackRepositoryImpl] [AlbumViewModel] | Restrict fallback candidates to missing IDs, keep Kotlin grouping and move row projection to Default. Shorten untagged album opens. | Independent · M · Low–medium, grouping | Unit tests and API 37 DAO tests passed for fallback candidates, normalization and ordering. Row preparation runs on Default. Timed album opens for large libraries remain pending. |
| **P08 · Implemented** [PlayerController] [PlaybackQueue] | The full refresh and successful shuffle callback both projected every slot. The callback now remaps cached entries by playlist index. Timeline and artwork updates still rebuild from Media3. | Independent · M · Medium, duplicate identity | A 10k duplicate-slot unit test verified reference reuse and current index through two orders. API 37 playback tests passed. Measure edit frames and allocations on large shuffled queues. |

**P2 validation · 2026-12-28.** Both debug APKs assembled. All 154 unit tests and 57 API 37 tests across ScanCoordinatorTest, MetadataExtractorInstrumentedTest, TrackDaoTest and PlayerControllerInstrumentedTest passed. P11 was already implemented and rechecked. Debug lint still reports the existing WrongConstant in PlaybackService.kt at line 375. No matched release traces were collected. P08 was confirmed by following the two projection calls in code. The tests verify work avoided, without establishing wall-time gains.

## P3 · Measured follow-ups

**2026-12-28 · API 37 debug emulator.** These are focused measurements on synthetic inputs. They do not establish end-to-end release performance.

| Task and files | Evidence and implementation | Validation and remaining work |
|---|---|---|
| **P10 · Implemented** [TrackEntity] [AppDatabase] [TrackDao] [LargeLibraryPerformanceTest] | A file-backed 10k shuffled library used a temporary B-tree for title order. Room v8 matches the index to NOCASE. The 7→8 upgrade rebuilds only the index to preserve rowids. Keep explicit NOCASE queries because upgraded tables retain their original column default. | Fresh and migrated plans use the index. Duplicate and mixed-script order matched. Two comparisons with five reads per leg (NOCASE, BINARY, BINARY, NOCASE) gave median indexed vs original times of 88 vs 149.5 ms and 188.5 vs 189.5 ms. Import times varied from 320 to 1,052 ms. Verify release import cost and first tappable row before claiming a speedup. |
| **P13 · Implemented** [MetadataExtractor] [ArtworkVariantCache] | Six distinct thumbnail outputs for 16 files with identical 1024px artwork fell to one. Concurrent misses share a decode by key within the scan. Unrelated keys proceed independently and failed reads can retry. | Shared embedded artwork, corrupt-to-folder fallback, retry and independent-key tests passed. Measure native peak, provider opens and sustained throughput during playback. |
| **P14 · Implemented** [AppNavigation] [PlayingEqualizer] | A controlled Compose clock recorded 20 phase updates per 320 ms even when hidden. The Tracks equalizer now observes the selected tab and host visibility through transitions. No evidence warranted changing search subscriptions. | Visible, switched, covered and revealed counts changed from 20/20/20/20 to 20/0/0/20. Retained layout checks passed. Measure Back frame deadlines in release. |
| **P15 · Already implemented** [LibraryViewModel] [ScanCoordinator] [FileArtworkStore] | Startup already waits for ready track rows. One directory inventory checks references, with per-file fallback when listing fails. No additional scheduling change. | Empty, intact, missing and regenerated artwork tests passed. Startup storage contention and time to repaired image remain unmeasured. |
| **P16 · Implemented** [PlayerController] [TrackMediaItem] | Isolated conversion using the old cutoff took median 18.3 and 22.3 ms on Main at 499 and 500 tracks in the first run. Results varied with warm-up. Above 100 tracks both selection and shuffle now use the existing cancellable Default path. | Compared 100, 250, 499, 500, 501 and 10k tracks. Rapid 500→101 replacement, selection order, shuffle and playback tests passed. Measure release input latency and tap-to-audio. |

Both debug APKs assembled. All 155 unit tests and 77 focused API 37 tests passed. Debug lint still reports the pre-existing WrongConstant in PlaybackService.kt at line 375. No API 26 or release trace comparison was performed.

**Keep out of scope** blanket cache changes, reduced image quality, buffer or wake-lock tuning, slower persistence, new paging infrastructure and navigation rewrites. Revisit only with a reproducible bottleneck and a separate regression check.

[AlbumViewModel]: app/src/main/java/com/example/musicplayer/presentation/album/AlbumViewModel.kt
[AppDatabase]: app/src/main/java/com/example/musicplayer/data/database/AppDatabase.kt
[AppNavigation]: app/src/main/java/com/example/musicplayer/navigation/AppNavigation.kt
[ArtworkVariantCache]: app/src/main/java/com/example/musicplayer/data/scanner/ArtworkVariantCache.kt
[FileArtworkStore]: app/src/main/java/com/example/musicplayer/data/artwork/FileArtworkStore.kt
[FolderRepositoryImpl]: app/src/main/java/com/example/musicplayer/data/repository/FolderRepositoryImpl.kt
[GetAlbumDetailUseCase]: app/src/main/java/com/example/musicplayer/domain/usecase/GetAlbumDetailUseCase.kt
[GetTracksUseCase]: app/src/main/java/com/example/musicplayer/domain/usecase/GetTracksUseCase.kt
[LargeLibraryPerformanceTest]: app/src/androidTest/java/com/example/musicplayer/data/database/LargeLibraryPerformanceTest.kt
[LibraryUiState]: app/src/main/java/com/example/musicplayer/presentation/library/LibraryUiState.kt
[LibraryViewModel]: app/src/main/java/com/example/musicplayer/presentation/library/LibraryViewModel.kt
[MainActivity]: app/src/main/java/com/example/musicplayer/MainActivity.kt
[MetadataExtraction]: app/src/main/java/com/example/musicplayer/data/scanner/MetadataExtraction.kt
[MetadataExtractor]: app/src/main/java/com/example/musicplayer/data/scanner/MetadataExtractor.kt
[MiniPlayerHost]: app/src/main/java/com/example/musicplayer/presentation/player/MiniPlayerHost.kt
[MusicScanner]: app/src/main/java/com/example/musicplayer/data/scanner/MusicScanner.kt
[NowPlayingScreen]: app/src/main/java/com/example/musicplayer/presentation/player/NowPlayingScreen.kt
[PlaybackInterruptionsInstrumentedTest]: app/src/androidTest/java/com/example/musicplayer/player/PlaybackInterruptionsInstrumentedTest.kt
[PlaybackQueue]: app/src/main/java/com/example/musicplayer/player/PlaybackQueue.kt
[PlaybackService]: app/src/main/java/com/example/musicplayer/player/PlaybackService.kt
[PlayerController]: app/src/main/java/com/example/musicplayer/player/PlayerController.kt
[PlayerControllerInstrumentedTest]: app/src/androidTest/java/com/example/musicplayer/player/PlayerControllerInstrumentedTest.kt
[PlayerViewModel]: app/src/main/java/com/example/musicplayer/presentation/player/PlayerViewModel.kt
[PlayingEqualizer]: app/src/main/java/com/example/musicplayer/presentation/components/PlayingEqualizer.kt
[ScanCoordinator]: app/src/main/java/com/example/musicplayer/data/scanner/ScanCoordinator.kt
[ScanCoordinatorTest]: app/src/androidTest/java/com/example/musicplayer/data/scanner/ScanCoordinatorTest.kt
[ScanResult]: app/src/main/java/com/example/musicplayer/data/scanner/ScanResult.kt
[ScanState]: app/src/main/java/com/example/musicplayer/data/scanner/ScanState.kt
[ScanStatusRepositoryImpl]: app/src/main/java/com/example/musicplayer/data/repository/ScanStatusRepositoryImpl.kt
[SetSelectedFolderUseCase]: app/src/main/java/com/example/musicplayer/domain/usecase/SetSelectedFolderUseCase.kt
[SettingsRepositoryImpl]: app/src/main/java/com/example/musicplayer/data/repository/SettingsRepositoryImpl.kt
[SettingsScreen]: app/src/main/java/com/example/musicplayer/presentation/settings/SettingsScreen.kt
[TrackDao]: app/src/main/java/com/example/musicplayer/data/database/TrackDao.kt
[TrackEntity]: app/src/main/java/com/example/musicplayer/data/database/TrackEntity.kt
[TrackMediaItem]: app/src/main/java/com/example/musicplayer/player/TrackMediaItem.kt
[TrackRepository]: app/src/main/java/com/example/musicplayer/data/repository/TrackRepository.kt
[TrackRepositoryImpl]: app/src/main/java/com/example/musicplayer/data/repository/TrackRepositoryImpl.kt
[TrackRow]: app/src/main/java/com/example/musicplayer/presentation/components/TrackRow.kt
[TracksUiState]: app/src/main/java/com/example/musicplayer/presentation/library/TracksUiState.kt

## Remaining performance work · 2026-12-28

**All 17 audit items have implementation evidence. Runtime acceptance is still open.** This review compared the [audit](PERFORMANCE_AUDIT.md), current source, test coverage and [recorded results](TASKS.md#task-51--p3-performance-follow-ups). The latest entry reports 155 unit tests and 77 focused API 37 tests passing. The [November API 26 results](RELEASE_CHECKLIST.md#automated-verification-performed) predate these changes. No matched release traces or heap comparisons were found. No new tests or benchmarks ran during this review.

### First · Establish a comparable baseline

- [ ] **Confirm stable regression results.** Ran the full unit suite and full API 37 and API 26 connected suites, plus grouped and isolated repeats for the API 37 playback failures. The API 26 fixture failures and API 37 intermittency remain open. Track the existing [PlaybackService] `WrongConstant` lint error separately.
- [ ] **Prepare matched builds and inputs.** Identify the revision immediately before each change and its candidate. The recorded P1 starting point already includes P0. If an earlier build cannot be reproduced, report absolute measurements and leave the improvement unconfirmed. Keep optimization, compilation state, provider, corpus, cache state, thermal conditions and audio route consistent. Use optimized, non-debuggable builds for timing and separate matched runs for memory diagnostics. Start on API 37 and repeat critical journeys on API 26.
- [x] **Verify the current test references.** [LargeLibraryPerformanceTest] uses file-backed Room and models the old 500-item cutoff for conversion. [PlayerControllerInstrumentedTest] covers production queue replacement and contains `progressPollingFollowsObserversWhilePlaybackContinues`. Release timing of the production queue path is still open.

#### Regression and debug smoke results · 2026-12-28

The tested candidate includes the pre-existing uncommitted changes under `app/` and the untracked Room v8 schema. Commands ran on Windows 11 Pro (10.0.22631) on an Intel Core i5-12450H using Gradle 9.6.0, a Java 23.0.1 launcher and the project's Java 25 daemon criteria. The exported `app/` diff had Git blob ID `05a0ed185efd289a486dfdefbf21f58e74e761d1`. The Room v8 schema SHA-256 was `00cffba0b0413494af6b4210980124bb2c87545da5c99a578cd852cee23db1bd`. The suite uses AndroidJUnitRunner on debug APKs with Room schema assets and no test orchestrator configured. The source inventory contains 120 instrumented `@Test` methods with no explicit `@Ignore`, SDK suppression or JUnit assumption found.

| Run | Observed result |
|---|---|
| `:app:testDebugUnitTest --rerun-tasks` | 155 passed across 25 suites, 0 failures, 0 skips. |
| Full `:app:connectedDebugAndroidTest`, API 37 | Both Gradle runs passed. The second run's AndroidJUnitRunner summary recorded 120 passed, 0 failures, 0 skipped. |
| Full `:app:connectedDebugAndroidTest`, API 26 | 118 passed, 2 failed, 0 skipped. The MediaStore fixture failed before playback in `contentUriCueAlbum_boundsAndAdvancesTheFirstSplit` and `contentUriTrack_startsPlayback`. The shared helper calls `insert` on `content://media/external_primary/audio/media`, which Android 8 rejected as an unknown URI. Both failures reproduced in a focused rerun. |

**Debug lint.** `:app:lintDebug` failed separately with the existing `WrongConstant` at [PlaybackService.kt:375][PlaybackService] for `SessionResult.RESULT_ERROR_NOT_SUPPORTED`. Lint reported 1 error, 28 warnings and 1 hint. Release lint-vital passed.

API 37 used the x86_64 Google Play image `CE2A.260420.051.A2/16418371`, 6 configured cores, 2,048 MB configured RAM, automatic graphics mode and 1080 × 2400 at density 420. The emulator started without loading a snapshot. The isolated API 26 AVD used the x86_64 Google APIs image `OSR1.180418.026/6741039`, two cores, 1,536 MB configured RAM, SwiftShader, and 1080 × 1920 at density 420. The runner reported that Android 8 could not provide its additional test-output directory. Thermal state and compilation filter were not captured for either debug suite.

| 10,000-row debug smoke check | API 37 | API 26 |
|---|---|---|
| Query / domain mapping / sorting / search with sort / grouping, one sample (ms) | 118 / 20 / 35 / 72 / 90 | 230 / 1 / 18 / 45 / 65 |
| NOCASE-labeled query, 10 samples, median (range), ms | 140 (99–264) | 229 (213–326) |
| BINARY-labeled query, 10 samples, median (range), ms | 207 (126–270) | 250.5 (242–271) |
| Old-cutoff queue conversion at 499 / 500 / 501 / 10,000 items, five samples each, median (range), ms | 23.468 (16.101–48.183) / 16.289 (11.327–25.275) / 25.739 (14.654–35.222) / 363.995 (300.714–410.508) | 9.726 (3.601–11.893) / 4.864 (2.156–12.893) / 2.660 (1.883–6.385) / 121.551 (77.686–134.759) |

The fresh-schema assertion passed on both APIs. The API 37 planner consistently used `index_tracks_title` for NOCASE and a temporary B-tree for BINARY. On API 26, the repeated DDL experiment reported index use for the first NOCASE and BINARY legs, and a temporary sort for the second BINARY and NOCASE legs. SQL statement reuse is a possible contributor. Use separate database connections or files per collation to verify the API 26 plans before interpreting the labeled timing comparison. The samples ran within one debug process per API with varying cache and JIT state. The conversion test measures mapping at the historical cutoff. The files, current production dispatcher, audio pipeline and UI are outside that measurement. The audit's in-memory description and old line offsets document the previous code. The current [LargeLibraryPerformanceTest] uses file-backed Room, and its 3,000 ms checks are assertion thresholds.

A separate API 37 attempt to obtain counts via standalone `am instrument` ended with `Process crashed` before a test summary. This attempt supplied no pass or skip counts.

The regressions and smoke timings are retained in the Android Studio terminal logs for the baseline runs. The latest connected report is under `app/build/reports/androidTests/connected/debug/` and is replaced on rerun.

The API 37 focused rerun used the same debug APKs, one instrumentation invocation for the three cases together and one separate invocation per case, repeated three times. App data was retained between invocations.

| Playback case | Grouped passes | Isolated passes | Failure evidence |
|---|---:|---:|---|
| `nextAfterUnreadableTrack_recoversAndPlaysTheNextItem` | 2/3 | 3/3 | One 10-second timeout. The missing file produced the expected ENOENT. Its state showed shuffle enabled, repeat off, current index 1 of 2 and `hasNext=false`. |
| `shuffleAndRepeatModes_areAppliedAndPublished` | 2/3 | 1/3 | Three failures at line 357. The current media ID after appending differed from the snapshot taken before append. |
| `playPauseSeek_andUnreadableUriIsReportedWithoutCrashing` | 3/3 | 3/3 | No failure observed. |

The grouped failures occurred in repetition 2, with shuffle/repeat running before unreadable-track recovery. The recovery case assumes a next item in playlist order, while its failed state explains why Next had no successor in shuffle order. The shuffle/repeat case waits for a displayed index change after seeking, then compares current media IDs around an append. A displayed index can change when a shuffle projection arrives. The evidence leaves command/projection timing and playback-mode carryover open as contributors. Follow-up should pin the initial modes, wait for the intended media ID transition and compare clean versus retained app state. The baseline preserves the test code and records these failures.

#### Build and revision controls

| Audit changes | Historical comparison candidate | Attribution limits |
|---|---|---|
| P01, P02, P04, P05 | `a18d923 → 6541299` | `a18d923` is the immediate parent. `6541299` combines folder IO, batched extraction, traversal and playback restore changes with navigation work. |
| P11 | `fb582c3 → f6cc5e3` | Album preparation, queue UI and navigation changes share the commit. |
| P03, P06, P07, P09, P15 | `f6cc5e3 → e21a168` | The P1 starting point already includes P0. The candidate combines the P1 changes with cold-start work. |
| P08, P10, P12, P13, P14, P16, P17 | `e21a168` → observed working tree | The candidate includes the local app/test diff and Room schema v8. Individual immediate predecessors for these local changes are unverified. |

Use the committed pairs for grouped comparisons. Isolate a change in a separate build before claiming a per-ID effect. Keep an absolute series if the exact historical comparison cannot be built.
- Freeze source in isolated checkouts and retain the commit ID, binary diff and untracked schema, Gradle/JDK versions, APK digest, signing identity and merged manifest. Build each with `gradlew.bat :app:assembleRelease`. The current release build enables optimization and resource shrinking and defaults to non-debuggable. Use identical signing and build settings where feasible, and confirm the installed APK flags before timing. Use the same install-and-compilation policy across the pair. For a fixed fully compiled comparison, run `adb shell cmd package compile -f -m speed com.example.musicplayer` on both APKs after installing and record the result. Record the compilation filter and whether profiles were installed. A force-stop resets process state, while filesystem pages may still be cached. Use the same reboot and warm-up schedule across builds. If either side cannot build, record absolute values and leave the improvement open.
- Start with the same API 37 image and repeat on the constrained API 26 image. Record image fingerprint, ABI, renderer, emulator CPU/RAM, display/refresh rate, host load, thermal state, provider authority and audio route. Run one emulator at a time for measurements and alternate build order. Use the same OS, source files, corpus hashes and cache policy within each comparison. Use System Trace or Perfetto for elapsed-time work and matched separate profiler runs for memory. If profileability flags or instrumentation change for diagnostics, apply the same changes to both builds and keep those data out of release timing.

**Build verification.** `:app:assembleRelease` passed, including R8, resource optimization and lint-vital. APK badging confirmed minimum API 26, target API 37 and a non-debuggable manifest. `apksigner verify` passed. The APK SHA-256 was `a8e40262d696bf086c153b1f1636a35347fdf273bd65fdd447338565420ca962`. The output metadata reports dex-metadata profiles for API 28–30 and 31+. Keep profile installation consistent across each A/B pair. Historical APK builds and matched release runtime samples remain open.

#### Corpus and run procedure

Generated and verified six host-side fixtures under `build/perf-fixture-20261228-220050/`, with CSV manifests for the populated cases. The empty control contained zero files. The 500-track fixture variants each contained 499 WAV files and one CUE sheet. The shared variant had 25 PNG files with one content hash and the unique variant had 499 PNG files with 499 distinct hashes. The 1k shared fixture had 999 WAV files, one CUE sheet and 50 PNGs with one content hash. The 5k and 10k plain fixtures had 4,999 and 9,999 WAV files respectively, plus one two-split CUE sheet each. Android import counts, provider behavior and release journeys have yet to be verified with these files.

- Generate separate empty, 500-, 1,000-, 5,000- and 10,000-track inputs with [New-PerformanceCorpus.ps1](New-PerformanceCorpus.ps1), for example `powershell -NoProfile -ExecutionPolicy RemoteSigned -File .\New-PerformanceCorpus.ps1 -Destination .\build\perf-500 -TrackCount 500 -Artwork Shared`. Save the returned file paths, sizes, UTC timestamps and SHA-256 hashes with each run. The fixtures have deterministic PCM WAV data, nested paths, mixed-script filenames, mostly untagged files, a tagged two-split CUE source and optional shared or unique solid-color folder PNGs. The PNGs are small on disk, so use additional varied images for encoded-artwork memory workloads. Preserve timestamps when copying to the target, and confirm the library count after indexing.
- Use the stock external-storage DocumentsProvider for the standard run, one selected test folder at a time. Exercise delayed/failing queries and zero timestamps separately with a controlled provider. Extend the corpus with authorized local tagged compressed sources, duplicate tags, embedded or corrupt artwork and long paths for those comparisons. List the exact additions and hashes. Use a fixed audible local source and output capture for first-audio or seek-to-audio measurements. The silent WAV fixtures can establish player-ready timing.
- Start clean imports from disposable app state and an unindexed folder. Run an unchanged rescan immediately afterward, then a scripted change/delete/retry on a separate fixture copy. Time picker return, first loading frame, discovery, Room commit and first usable row separately. Capture three imports and three unchanged rescans per selected corpus.
- On a populated copy, run ten force-stopped launches, ten warm activity recreations and ten hot returns per build for the empty and 10k cases. Record first draw and first usable rows separately. Use the same scroll/fling sequence, search term, delay and Back navigation. Report search both from text entry and after the intentional 300 ms debounce. For queue tests, verify item order as well as input-to-player-ready and, when observable, audible output. Background samples should use matched 10-minute screen-on/off and paused/playing runs at fixed volume and route.
- Retain raw test XML, logs, traces and per-run CSV rows with revision, build, image, corpus, cache and compilation state, scenario, repetition, phase, value and unit. Report sample count, median, range and tail where supported. Identify debug timings and emulator-only observations explicitly.

### Priority 1 · Protect indexed music and playback

- [ ] **P01, P03, P05, P17 — Folder access and scan replacement.** Delay and deny provider calls, pick folders A → B → C rapidly, revoke access, regrant the same folder and reopen. Trace picker return through the first loading frame. Verify no picker-related provider calls on Main and that the final grant survives restart. Inject incomplete nested listings, depth cutoff and cancellation mid-cursor with providers that honor or ignore cancellation. Count calls after cancellation and time until the latest scan starts. Failed traversal must preserve rows, covers and the completion marker. Only the latest successful scan may reconcile. Verify a complete retry removes genuine deletions and skips unchanged eligible files.
- [ ] **P04, P16 — Restore and rapid selection.** Delay saved-state and track lookups separately. Select B while restoring A, then repeat with an explicit clear. Verify through the service that only B prepares, its position persists across restart and a cleared queue stays empty. Check missing-track cleanup and normal paused restore without autoplay. Repeat rapid selections before controller connection and during queue conversion. Check for obsolete preparations as well as the final queue. Measure first play after deferred preparation.
- [ ] **P02, P07, P12, P13 — Import memory and recovery.** Run three clean imports and unchanged rescans per case at 1k then 10k tracks. Vary unique covers, shared embedded and folder art, corrupt images, missing timestamps and CUE offsets across batches. Stop on memory pressure. Record provider opens, retriever and decode counts, Java/native peaks, GC pauses and throughput through visible rows. Compare post-GC heaps after completion and during the next scan. Encoded arrays should stay bounded by active work and cache, with no discovery list retained by completed state. Check both cover hashes, Settings counts after a folder switch, one source read per CUE group, split playback boundaries, cancellation and retry. Include a bulk deletion rescan and verify the resulting index.

#### Priority 1 verification record

- **P01, P03, P05, P17.** The focused API 37 debug run passed 56 of 57 tests. The one failure was the five-second timeout in `positionWritesDoNotProbeFolderAndExplicitRefreshDoes`. Both folder access tests passed on API 26. The API 37 scanner tests passed for failed nested listing, depth cutoff, cancellation, preserving indexed rows and artwork, and a complete retry. On optimized release (API 37, `speed` compilation), the stock provider's persisted read grant survived force-stop and reopen, and Tracks displayed 1,000 indexed rows. The [25-second Perfetto capture](build/priority1-release-1000.perfetto-trace) shows a 7.6 ms activity result callback, then the first app frame started 15.8 ms after callback entry and occupied 598.7 ms. The frame's content was not labeled in the trace. All 14 attributed synchronous app Main-thread Binder transactions in the capture were to SurfaceFlinger (11) or system_server (3). The capture used the stock provider and the emulator showed system-wide stalls. Slow-provider loading, real revoke/regrant, A → B → C and timings for both cancellation behaviors remain open.
- **P04, P16.** The API 37 focused run passed the restore and connected queue replacement tests. A new API 26 regression test reproduced the pre-connection queue race: the controller published A before B. Queue selection now discards obsolete pending replacements when a newer selection starts, including when its conversion runs in the background. After the fix, the same test published only B and all eight focused API 26 tests passed, including rapid queue conversion, restore and folder checks. The service-level delayed saved-state and persistence journey, preparation counts at the service, and release first-play timing remain open.
- **P02, P07, P12, P13.** One clean release import of the 1,000-track shared-folder-art corpus displayed 1,000 rows. Settings reported 1,105 scanned entries and 1,000 additions. An unchanged rescan kept 1,000 rows with zero additions and removals and two updates from the existing CUE reread policy. During import, two `dumpsys meminfo` samples showed Java Heap PSS 3,832–7,452 KiB, Native Heap PSS 9,848–10,100 KiB, and total PSS 40,895–45,774 KiB. After rows appeared, a sample showed 6,920 KiB Java Heap PSS, 42,052 KiB Native Heap PSS, and 77,092 KiB total PSS. These are point samples. ART logged a young GC with pauses of 96.149 ms and 11.204 ms during the trace. API 37 debug tests covered shared and corrupt artwork fallback, two artwork variants, bounded batches, CUE extraction across batches, CUE playback boundaries, cancellation and retry. The 10k staging transfer was stopped when host available memory fell to about 523 MiB of 15.7 GiB. Three-run comparisons, the 10k import, full artwork matrix and hashes, provider and retriever counts, peak and post-GC object retention, folder-switch counts and bulk deletion remain open.

## Priority 2 · Measure playback and queue costs

- [ ] **P03, P09 — Background work.** Compare matched 10-minute playing and paused runs with screen on and off. Record CPU, Binder calls, gain updates, periodic ticks, save-loop wakeups and writes. Position-only saves should cause zero permission probes or gain changes. Verify one 500 ms ticker during visible playback, none after the last observer's five-second timeout, an immediate sample on return and continued five-second saves while advancing. Check normalization changes, seek, track transitions, notification controls, audio focus and route changes. Report energy only with reliable counters.
- [ ] **P06, P08 — Queue artwork and shuffle.** Use 1, 500 and 10k entries, including duplicates and CUE IDs. Rescan with repaired and removed covers, edit the queue mid-query, reshuffle, move duplicates, skip and disconnect. Count rows read, refresh reasons, full projections, Main allocations, missed frames and retained overrides. Verify reads cover only distinct queued IDs in batches of at most 900, stale results are discarded, disconnect releases overrides and shuffle replies reuse entries. Compare displayed order and current occurrence with Media3 after each edit.
- [ ] **P16, P12, P13 — Input and audio latency.** Test 100/101, 250, 499/500/501 and 10k entries from albums, sorted or filtered Tracks and shuffle. Separate conversion, controller handoff, queue projection, provider open and decoder startup. Compare input stalls, tap-to-audio, seek-to-output, switch gaps and underruns with and without scanning, including compressed and clipped audio. Label player-ready timing as a proxy when output cannot be observed. Confirm the selected track and complete queue order survive rapid replacement.

### Priority 3 · Verify startup and browsing gains

- [ ] **P10, P15 — First usable library.** Use empty, 500, 5k and 10k libraries. For empty and 10k cases record ten cold starts and ten warm returns per build, separating activity recreation from hot return. Compare fresh v8 and migrated v7 → v8 databases with shuffled inserts, duplicate and mixed-script titles and long URIs. Save query plans, import cost, read, mapping and row preparation times, first draw and first tappable row. Verify identical ordering. Repeat with intact, missing and empty artwork stores. Count storage operations and provider traversals, and time the first repaired image. The mixed debug timings leave the end-to-end benefit unresolved.
- [ ] **P11, P14 — Albums, search and Back.** Compare direct and grid album opens on tagged, mixed and mostly untagged libraries. Count loaded rows and time to first usable track, checking grouping, artwork, order and tap-to-queue. With the playing row visible, visit Albums, Settings and Now Playing, then return. Record hidden animation callbacks, layout passes, search CPU, missed deadlines on the first returning frame and scroll restoration. Measure search from input and after the 300 ms debounce. Repeat a reverse fling and inspect artwork cache misses and texture uploads. Change hidden search subscriptions only if traces show material cost.

### When to close an item

Attach the revisions, environment, sample count, raw results and trace references to each audit ID. Report medians, ranges, tail latency where supported and missed frames. Repeat noisy comparisons. Close reliability checks after repeatable failure and recovery tests. Claim a speedup only when it exceeds run-to-run variation without degrading playback, library integrity or navigation. Keep inconclusive results open and investigate any regression before further tuning.
