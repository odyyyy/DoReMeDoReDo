# Music player performance plan

Use the [audit](PERFORMANCE_AUDIT.md) for evidence and line references. IDs below are audit IDs. Priority reflects user impact, effort and risk. Estimates include focused regression tests. **S** ≈ half to one day, **M** ≈ two to three days. **Independent** means no code prerequisite after baseline.

**Delivery order.** Start with independent quick wins P01 and P04. Protect the index with P05 before changing import memory handling in P02. P03 and P07 are the next small wins. Ship and compare one change at a time. Stop when a change fails its acceptance check or makes a protected journey consistently worse.

## Baseline before edits

1. **Freeze the comparison.** Record revision and local diff, build variant, OS, compilation state, provider, library manifest and thermal state. Use the same optimized release-equivalent build settings for A/B. Start with a current Android environment and repeat the critical cases on a constrained API 26 configuration. Use disposable libraries and isolate clean imports from warm rescans.
2. **Establish correctness.** Run `gradlew.bat :app:testDebugUnitTest` and `gradlew.bat :app:connectedDebugAndroidTest`. Record failures and skips separately. Retain the output from [LargeLibraryPerformanceTest] as a smoke check only. It uses in-memory Room and 10,000 synthetic rows without covers. Use [ScanCoordinatorTest], [PlayerControllerInstrumentedTest], [PlaybackInterruptionsInstrumentedTest] and [PositionTickTest] for regression coverage.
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
| **P17** [MusicScanner] [ScanCoordinator] [LibraryViewModel] | Check cancellation between directories and cursor batches, propagate cancellation to supported queries and run the newest folder selection after the old scan exits. Avoid wasted reads. | P05 · M · Medium, stale commit | Delay provider A and select B. A stops at the next checkpoint without destructive work. B completes once. Count provider calls and verify final index. |
| **P12** [MetadataExtractor] [ScanCoordinator] | Reuse raw metadata and artwork per CUE source and sort all siblings once. Reduce repeated opens. | P02 grouping · M · Medium, split timing | Count one retriever open per affected source. Edit sidecar offsets and compare tags, first/last boundaries and playback transitions. |
| **P11 · Implemented** [GetAlbumDetailUseCase] [GetTracksUseCase] [TrackDao] [TrackRepository] [TrackRepositoryImpl] [AlbumViewModel] | Restrict fallback candidates to missing IDs, keep Kotlin grouping and move row projection to Default. Shorten untagged album opens. | Independent · M · Low–medium, grouping | Unit tests and API 37 DAO tests passed for fallback candidates, normalization and ordering. Row preparation runs on Default. Timed album opens for large libraries remain pending. |
| **P08** [PlayerController] [PlaybackQueue] | If traces show duplicate projections, reuse unchanged display items when shuffle order arrives. Keep player reads on its looper. Reduce queue edit stalls. | Independent, remeasure after P06 · M · Medium, duplicate identity | Trace 10k shuffled edits. Order-only replies create no new track projections. Check allocations, frames, duplicate moves, metadata updates and current index. |

## P3 · Do not implement without profiling

Each task is independent unless specified. The evidence column is a prerequisite. Leave the existing behavior in place if the signal is absent.

| ID and affected files | Evidence required → smallest experiment and benefit | Effort · risk | Acceptance and validation |
|---|---|---|---|
| **P10** [TrackDao] [TrackEntity] [AppDatabase] [TracksUiState] | File-backed query plan **and** timings implicate sorting or mapping → test matching title collation or a narrower projection separately for faster first content. | M · Medium, migration and ordering | Earlier tappable rows with unchanged mixed-script and duplicate ordering. Run migration tests and compare import cost. |
| **P13** [MetadataExtractor] [ArtworkVariantCache] | After P02, concurrent duplicate decodes remain frequent → share in-flight work per art key to reduce bitmap peaks. | M · Medium, failed requests | One simultaneous decode per key. Compare native peak and throughput. Corrupt covers still fall back and retry. |
| **P14** [AppNavigation] [PlayingEqualizer] [TrackRow] [LibraryViewModel] | Trace shows hidden frame callbacks or expensive hidden search → gate only the proven work to reduce idle CPU. | S–M · Low–medium, Back latency | Hidden work stops. Compare tab and Back frames, scroll position, query and visible animation. |
| **P15** [LibraryViewModel] [ScanCoordinator] [FileArtworkStore] | Storage trace ties cover verification to slower first rows → defer verification until usable content or compare one inventory pass. | M · Medium, missed repairs | First row improves. Intact, empty and missing-cover stores still converge automatically. Count file checks and repairs. |
| **P16** [PlayerController] [TrackMediaItem] | Trace isolates inline conversion stalls at 499/500 versus 501 tracks → lower the synchronous cutoff to protect input latency. | S · Low, command ordering | Compare Main time and tap-to-audio across cutoff and 10k. Latest rapid selection wins with exact filtered queue. |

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
[PositionTickTest]: app/src/test/java/com/example/musicplayer/player/PositionTickTest.kt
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
