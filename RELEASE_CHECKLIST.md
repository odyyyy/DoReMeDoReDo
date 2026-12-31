# Release Checklist

Use the pre-publish steps for every release. Earlier measurements are retained for comparison.

## Build configuration

| Setting | Value |
| --- | --- |
| `applicationId` | `io.github.odyyyy.doremedoredo` |
| `versionCode` / `versionName` | `3` / `1.0.0` |
| `minSdk` | 26 (Android 8.0) |
| `targetSdk` / `compileSdk` | 37 |
| Release optimization | Enabled through the AGP 9 `optimization` block; R8 + resource shrinking |
| Custom keep rules | None. Hilt, Room, Media3, Coil, and AndroidX ship consumer rules. |
| Signing | Local production key configured in `.signing/production.properties` |

## Signing 1.0.0

This ID installs separately from the original 0.0.1 and 0.0.2 package. It does not inherit library access, preferences or playback state. Keep the Kotlin namespace unchanged.

Gradle ignores the old root `keystore.properties`. Without the new file, release builds are unsigned. Never publish an unsigned build or a build signed with the old test key.

Create the following local file in the Git-ignored `.signing` directory. Resolve the keystore path from the project root. Keep an encrypted backup of the keystore and a separate secure copy of its credentials outside this checkout.

```properties
storeFile=.signing/production.p12
storePassword=...
keyAlias=doremedoredo
keyPassword=...
```

For direct distribution, record the first production certificate SHA-256 fingerprint and compare it on every update. Verify the signed APK with `apksigner verify --verbose --print-certs` and the AAB with `jarsigner -verify`. Preserve the R8 mapping for each published build.

## Build commands

```powershell
./gradlew testDebugUnitTest
./gradlew connectedDebugAndroidTest
./gradlew assembleDebug
./gradlew lintRelease assembleRelease bundleRelease
```

`assembleRelease` and `bundleRelease` also run `lintVitalRelease` and R8.

## Previous verification (2026-12-29, before the package change)

- JVM suite passed with 162 tests, zero skipped and zero failed. Debug Android test APK, R8 release APK and AAB assembled. Verified the APK signature (v2), R8 mapping output and packaged permissions. Signing identity for distribution still requires release-owner verification.
- The final API 37 run passed all 133 instrumented tests, including all four Room migration cases, short-window layouts and queue accessibility semantics. Both folder access tests passed ten further runs. The position-write and revalidation scenario took 380–412 ms across those ten runs. Early runs exposed shared Media3 state in the test fixture and an artwork refresh race when Media3 republished an equivalent queue. Both fixes were included in the final run.
- API 26 passed 131 instrumented tests, including all four migration cases. The two scoped MediaStore fixture cases run on API 29 and above. Both folder access tests passed ten further runs. The position-write and revalidation scenario completed in 444–717 ms across those ten runs. The 10,000-row Room query took 139 ms, search with sorting 28 ms, and album grouping 50 ms.
- The minified APK was installed on clean, disposable API 26 and 37 emulators. Each run used 10 cold starts and 10 returns from Home with the same process ID. Cold times are am start TotalTime and return times are WaitTime. All 40 launches returned successfully.

| API | Cold median / p95 | Return median / p95 |
| --- | --- | --- |
| 26 | 1,522 / 1,689 ms | 251 / 591 ms |
| 37 | 1,891 / 2,826 ms | 168 / 559 ms |

The startup series covers clean storage and the folder selection screen. The emulators reported 14/14 and 15/16 missed frame deadlines respectively in the final process. These samples cover very few frames under constrained host resources. Profile loaded-library scrolling, transitions and import separately. API 37 measured 83–88 ms for the 10,000-row Room query and 20–45 ms for search with sorting across two instrumented runs.
- Final JVM diagnostic medians in milliseconds for search plus sort and album index construction were 3.138 / 5.287 at 5,000 rows and 2.049 / 7.822 at 10,000 rows. The earlier 10,000-row run measured 4.279 / 18.290. Warm-up and host load affect these numbers. Keep the existing tab retention policy pending Android traces.
- The [OSV batch API](https://google.github.io/osv.dev/post-v1-querybatch/) returned one match for 204 unique Maven coordinates in releaseRuntimeClasspath. Constrained transitive Guava from 33.3.1-android to [33.7.2-android](https://github.com/advisories/GHSA-xxph-c9ww-hj94). Confirmed resolution and repeated the query with zero matches for 204 coordinates. Recheck before publishing. Build plugins and test dependencies are outside this scan.

### Release lint decisions (0 errors, 20 warnings)

- 17 version notices. Schedule AGP, Kotlin Compose and Hilt (plugin, runtime, compiler) together with KSP compatibility checks. Validate Core, Activity, Lifecycle (three artifacts) and Compose BOM with navigation and UI tests. Check Coil with the artwork fixtures, serialization with persisted data, Media3 session and ExoPlayer together with background playback, and AndroidX JUnit with both emulator suites. Keep Guava at the patched minimum until the next dependency review.
- Keep the exported playback service for system and external Media3 clients. Verify controller authorization for privileged queue edits after each Media3 update. Keep the API 33 back opt-out while the current navigation transitions depend on it. Earlier platforms ignore the attribute. Defer the cosmetic mipmap-anydpi-v26 directory rename until the next launcher asset change.
- Removed the duplicate activity label, three unused colors and float boxing. Corrected two optional modifier positions and URI conversion. No lint checks were disabled.

### Manifest review

The APK declares foreground service, media playback foreground service and wake lock permissions from the app. Media3 ExoPlayer contributes ACCESS_NETWORK_STATE. The AndroidX dynamic receiver permission is signature-protected. No INTERNET or broad media read permission appeared. The merged manifest also includes the Bluetooth validation activity protected by BLUETOOTH_PRIVILEGED and the profile installer receiver protected by DUMP. Recheck the merger report and packaged APK after dependency changes.

### Release import on API 37

The release APK indexed all 1,000 tracks from the synthetic WAV, CUE and shared-artwork fixture through the system folder picker. An unchanged scan reported zero additions, updates and removals. During the first 15.3 seconds after granting access, 16 samples showed 25.9–30.5 MiB PSS. These samples cover the beginning of import. They leave the full import peak and heap after garbage collection unmeasured.

The 5,000-track WAV and CUE fixture also imported in full. An unchanged scan reported zero additions, updates and removals. During and after the first import, 48 process samples reached 47.8 MiB PSS. The large fixture did not include cover art. Search for Split returned two tracks. Tracks retained the search and Duration sort after switching to Albums and back. The queue displayed 5,000 items during playback. After process restart, the last track was restored paused and the library remained accessible.

| API 37 fixture | Cold median / p95 | Return median / p95 |
| --- | --- | --- |
| 5,000 tracks, no saved playback | 440 / 994 ms | 33 / 109 ms |
| 5,000 tracks, saved paused item | 577 / 1,140 ms | 107 / 178 ms |

Each populated series ran ten cold starts and ten Home returns. Return PID stayed stable. The populated runs used the host GPU and 2 GiB emulator RAM. Keep these results with their environment. The earlier empty-library runs used a different emulator configuration. These timings come from Activity Manager. Timing the first interactive track row and collecting scheduling and frame traces remain open.

### Android acceptance protocol

Use the same minified APK and ART compilation mode per API. Record build ID, API, emulator profile, font scale, library size and saved session. Use a separate fixture for each run. Do not clear the user's library.

1. Prepare empty, 5,000 and 10,000 row fixtures, each with and without a previously saved paused session. For an empty database with a saved session, use a stale queue fixture. Verify playback never starts on launch.
2. On API 26 and 37 capture ten cold launches per fixture with `adb shell am start -S -W -n io.github.odyyyy.doremedoredo/com.example.musicplayer.MainActivity`. For ten warm returns use Home and launch without `-S`. Check the PID is unchanged on warm return. Record Android startup times separately from the first usable row or empty state.
3. In a system trace enable app tracing for `io.github.odyyyy.doremedoredo`. Compare the first Tracks visit with Tracks after visiting Albums, then repeat with Albums visible. Record from launch to the end of `Library.firstRowsDraw`. For empty results time the visible empty message separately. Compare `Library.snapshot` and `Library.albumIndex` counts and durations during a rescan with one changed track.
4. Type `Song 4`, record the last `Library.searchInput` to `Library.tracksReady` and `Library.firstRowsDraw` or `Library.albumsReady` and the visible album frame. Report the 300 ms debounce separately. Clear the query and verify no debounce. Record album open, queue open and Back from input to first usable frame. Verify sort, query, first visible URI and offset after return. Record median, p95 and failures by fixture.
5. For a repeatable CPU comparison run `TracksUiStateTest.largeLibrarySearchAndAlbumIndexCosts` and read the two output lines from the JUnit XML. Each sample excludes fixture creation and debounce. Discard one warm-up, then take ten samples. These are JVM costs only.
6. Run `SetSelectedFolderUseCaseTest` ten times per API. Preserve the five-second deadline and collect the last `FolderAccessTest` log stage on failure. Run `AppDatabaseMigrationTest` including 7→8 and 8→9 on both APIs, then install the minified APK over an older build with the same signing key and verify the library, CUE offsets and playback.
7. Run `ShortWindowTest` and `QueueOpeningTest`. At 320 dp height and 2× font size check settings, revoked access, retry, transport and queue controls. With TalkBack check first, middle and last queue rows, then enable shuffle and verify both reorder actions disappear.

## Historical automated verification (2026-11-08)

These numbers apply only to the earlier build.

| Check | Environment | Result |
| --- | --- | --- |
| JVM unit tests | JDK, `testDebugUnitTest` | **104 tests / 18 suites, 0 failures** |
| Instrumented suite | API 26 emulator (Android 8.0) | **77 tests, 0 failures** |
| Instrumented suite | API 37 emulator (Android 17) | **77 tests, 0 failures** |
| Room migration test | API 26 and API 37, `AppDatabaseMigrationTest` | 1→4 and 2→4 pass; legacy row and artwork survive |
| Large-library budget | API 26, 10,000 tracks | query 250 ms, mapping 5 ms, sort 3 ms, search 35 ms, group 29 ms |
| Large-library budget | API 37, 10,000 tracks | query 362 ms, mapping 36 ms, sort 13 ms, search 213 ms, group 35 ms |
| Debug build | `assembleDebug assembleDebugAndroidTest` | Success |
| Release build | `assembleRelease bundleRelease` | Success, including `lintVitalRelease` and R8 |
| Release APK | `app/build/outputs/apk/release/app-release.apk` | 3.94 MB, signed |
| Release AAB | `app/build/outputs/bundle/release/app-release.aab` | 7.21 MB, signed |
| Clean release install | API 26 emulator | Installs, cold-launches, first-run UI visible |
| Clean release install | API 37 emulator | Installs, cold-launches, first-run UI visible |

The release APK signature was verified with `apksigner`; the local test
certificate is `CN=MusicPlayer Local Release`.

## Historical manual smoke matrix (2026-11-08)

Dataset: 368 indexed tracks in 413 scanned files (365 MP3, 3 WAV), 26 albums,
including nested folders, untagged files, UTF-16 tags, unsupported files,
empty folders, and corrupt/truncated audio.

- [x] First launch with no folder selected.
- [x] SAF folder selection and persisted access.
- [x] Initial scan completes and shows 368 tracks.
- [x] Unchanged rescan keeps 368 tracks and does not duplicate rows.
- [x] Missing/renamed folder: rescan reports `Last scan failed: Selected folder
      does not exist or is not a directory.`, keeps the existing 368 rows, and
      recovers cleanly after the folder is restored.
- [x] Search filters to `60 of 368 tracks`.
- [x] Sorting by title, artist, album, duration, date added, and shuffle.
- [x] Album grid (26 albums) and album detail (15 tracks in disc/track order).
- [x] Playback from the Tracks list builds a 368-item queue.
- [x] Shuffle, repeat, seek, previous/next, and track transitions.
- [x] Queue screen reorder/remove controls and 368-item badge.
- [x] Mini player, Now Playing artwork/metadata/controls.
- [x] MediaSession and media notification with three actions.
- [x] Background playback with the app in the background.
- [x] Release build installs and launches on API 26 and API 37.

## Pre-publish steps

1. Confirm the application ID, release version, increasing version code and production signing key.
2. Run the build commands above from a clean checkout.
3. Verify the release signature with `apksigner verify --print-certs`.
4. Install the release APK on at least one clean API 26 device and one current
   device; run the smoke matrix.
5. Re-test the low-FPS scenario on physical hardware (see limitations).
6. Upload the AAB with a store listing; store assets are out of Task 20 scope.

## Known limitations

- **Real-device scroll FPS is not measured.** The available emulators use
  SwiftShader software rendering, whose baseline jank makes frame statistics
  non-representative (Settings itself measured ~38% janky frames). The list
  work was moved off the main thread, per-row artwork placeholder overdraw was
  removed, and the 10,000-track budget test passes, but the 300+ track fast
  scroll should still be spot-checked on physical hardware before release.
- **SAF grant revocation was not triggered through adb.** The unavailable
  folder path was tested instead. The app checks the persisted read grant and
  folder readability and keeps indexed rows when access fails; manually
  revoking the grant in system settings remains a device-level check.
- **Corrupt/unsupported audio is still indexed** with fallback metadata so the
  user can see the file. Playback of such a file is expected to fail through
  the normal playback error path rather than crash; this was not exhaustively
  tested for every corrupt-file shape.
- **Third-party document providers are not covered.** The SAF tests use the
  AOSP `DocumentsUI`/external-storage provider. Providers with unusual
  traversal or metadata behavior may differ.
- **The manual dataset has 368 tracks**, not 5,000–10,000. The large-library
  target is covered by the synthetic 10,000-row database performance test.
- Earlier verification used a local test key. Its results do not verify the production certificate.
- **No crash reporting, analytics, or telemetry** is configured; this is
  intentional and out of scope.
- **No automated test covers actual headphone-disconnect hardware events**;
  playback interruption behavior is covered by instrumented audio-focus tests.
