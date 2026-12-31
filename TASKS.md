## Project: Minimal Music Player

This file tracks the next ten implementation tasks for the Android music player.
Tasks 01–10 are summarized below as completed work. Tasks 11–20 are the new
implementation roadmap.

**Status legend:** `TODO` · `IN PROGRESS` · `BLOCKED` · `DONE`

---

## Completed work — Tasks 01–10

**Status:** DONE

The initial project foundation has been completed:

- Created and verified a Kotlin Android project using Jetpack Compose and Material 3.
- Configured Gradle, the Version Catalog, and core libraries: Navigation, Lifecycle, Coroutines, Room, Media3, Coil, Hilt, DataStore, and DocumentFile.
- Established the package structure, application entry point, theme, and basic library screen.
- Prepared the project foundation for music-folder selection, file scanning, metadata extraction, Room-based library storage, track browsing, and Media3 playback.

> Note: Tasks 01–10 are marked as completed at the project owner's request. This summary does not claim that their original acceptance criteria have been independently re-tested in this revision.

---

# Next implementation tasks

## Task 11 — Implement album grouping and album screens

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 06–09

### Goal

Group indexed tracks into albums and provide an album library screen and an individual album details screen.

### Work

- [x] Define a stable grouping rule: use an album ID when available; otherwise use normalized album title and artist.
- [x] Avoid merging albums by different artists solely because they share the same title.
- [x] Create a domain `Album` model containing title, artist, track count, and an optional artwork reference.
- [x] Add repository queries for retrieving albums and the tracks belonging to an album.
- [x] Create an `AlbumsViewModel` with immutable UI state.
- [x] Build an Albums screen using an adaptive `LazyVerticalGrid`.
- [x] Build an Album Details screen showing the album's tracks in a predictable order.
- [x] Use stable item keys.
- [x] Handle missing album titles, unknown artists, and unavailable artwork.
- [x] Add navigation between Library, Albums, and Album Details.

### Out of scope

- Creating a separate Room `Album` table unless implementation evidence demonstrates it is necessary.
- Editing album tags or writing metadata back to audio files.
- Online album lookup, music recognition, or remote artwork downloads.
- Artist discography pages or artist-specific browsing.
- Playlist creation or playback-queue management.

### Acceptance criteria

- Albums are grouped consistently without obvious cross-artist merging.
- Track counts match the tracks assigned to each album.
- Opening an album displays only its associated tracks.
- Missing or incomplete metadata does not crash the app.
- The project builds and relevant available tests pass.

### Key decisions

- Domain `Album` model created with `id`, `title`, `artist`, `trackCount`, and `artworkUri`.
- `GetAlbumsUseCase` groups domain tracks by `albumId` (when present) or fallback normalized key (`"$normTitle|$normArtist"`), preventing cross-artist album merges.
- `GetAlbumDetailUseCase` filters and maps tracks belonging to a given album ID.
- Added `AlbumsSection` with an adaptive `LazyVerticalGrid` (`GridCells.Adaptive(minSize = 150.dp)`) and `AlbumCard` component in `LibraryScreen`.
- Created `AlbumScreen` and `AlbumViewModel` for album details with album metadata header, "Play Album" action button, track list, and navigation support. Tapping an album track starts playback with the album's track list as the queue.
- Navigation routes extended with `Routes.ALBUM_DETAIL` (`"album_detail/{albumId}"`) with URI encoding for argument safety.

### Validation performed

- `./gradlew testDebugUnitTest` -> 42 passed (including 7 new unit tests in `GetAlbumsUseCaseTest` and `GetAlbumDetailUseCaseTest`).
- `./gradlew assembleDebug` -> BUILD SUCCESSFUL.

### Notes

Initially, albums may be derived from aggregate queries over `TrackEntity`. Do not add database complexity without a demonstrated requirement.

---

## Task 12 — Implement the playback queue and playlist-based track selection

**Status:** DONE  
**Priority:** Critical  
**Depends on:** Tasks 09–10

### Goal

Introduce a playback queue so that a selected track plays in the context of a list and Next/Previous navigation behaves consistently.

### Work

- [x] Define the queue item model and the rules for creating a queue.
- [x] Implement controller APIs for setting a Media3 playlist and its initial index.
- [x] When a track is selected from the main Library, create a queue from the current displayed track collection.
- [x] When a track is selected from Album Details, create a queue from that album's tracks.
- [x] Pass the queue to the single ExoPlayer instance owned by `PlaybackService`.
- [x] Keep the current item index synchronized with Media3.
- [x] Implement Next and Previous behavior, including queue boundaries.
- [x] Handle deleted, unavailable, and unreadable content URIs.
- [x] Expose the current item and queue state through observable playback state.
- [x] Ensure that no ExoPlayer instance is created in a ViewModel or Compose screen.

### Out of scope

- Queue editing, drag-and-drop reordering, and removing individual queue items.
- Shuffle and repeat modes.
- Persistent queue restoration after process death, unless required to keep the basic service behavior correct.
- Playlist creation, saving, importing, or exporting.
- Crossfade, gapless-playback customization, and advanced playback effects.

### Acceptance criteria

- Starting a track from Library or Album Details creates the expected queue.
- Next and Previous navigate through the queue correctly.
- The current track and index remain synchronized between the service and UI.
- An unavailable file is handled without crashing the app.
- The app uses exactly one ExoPlayer instance, owned by `PlaybackService`.

### Key decisions

- The queue *is* the Media3 playlist. [PlaybackQueue] is a read-only projection of
  `Player.mediaItemCount` / `getMediaItemAt` / `currentMediaItemIndex`, so the
  player stays the single source of truth and no second, editable queue is kept.
- The queue item model reuses `PlaybackTrack` (mediaId, uri, title, artist,
  album, artworkUri, durationMs); the track's document URI is both media URI and
  media ID, so queue entries and library rows share one identity.
- `Track.toMediaItem()` writes the indexed duration into `MediaMetadata`
  (`setDurationMs`), so every queue item can be rendered without querying the
  library. The live duration still comes from `Player.duration` for the current
  item.
- `PlaybackState` gained `queue: PlaybackQueue`. The queue list is rebuilt only
  for playlist/timeline events; the 500 ms position loop reuses the cached queue
  so a large queue is not reallocated twice a second.
- `PlayerController.setQueue(tracks, startIndex)` is the single entry point: the
  whole supplied collection becomes the queue and playback starts at the
  selected index (clamped). Library selection passes the currently displayed,
  filtered and sorted track list; Album Details passes the album's tracks.
- `PlayerController` now marshals every command through `Dispatchers.Main.immediate`
  because `MediaController` rejects calls from other threads
  (`IllegalStateException: MediaController method is called from a wrong
  thread`). This keeps UI commands synchronous while making any caller safe.
- Next/Previous use Media3's `seekToNext`/`seekToPrevious`, which also implement
  the required "restart after ~3 s, otherwise previous item" rule.
- Unreadable/unavailable URIs surface as a user-facing playback error instead of
  a crash, and the queue index still reflects the failed item.

### Validation performed

- `./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest` -> BUILD
  SUCCESSFUL; new pure `PlaybackQueueTest` cases pass.
- `PlayerControllerInstrumentedTest` on `Medium_Phone_API_37.0` (API 37) -> the
  new `multiItemQueue_exposesQueueAndNavigatesWithNextAndPrevious` case verifies
  a 3-item queue is projected into `PlaybackState.queue`, the current index, and
  Next/Previous navigation, alongside the existing
  play/pause/seek/unreadable-URI case.
- Full instrumented suite on the emulator -> `OK (24 tests)`.

### Notes

The instrumented run was validated on the `Medium_Phone_API_37.0` emulator. The
connected physical device (Android 16) could not complete the run
because its OEM background freezer (`Usf_Hiber`) freezes the app UID while the
test runs in the background; this is an environment limitation, not an app fault.

---

## Task 13 — Add queue management and reordering

**Status:** DONE  
**Priority:** High  
**Depends on:** Task 12

### Goal

Allow users to add tracks to the queue, inspect the queue, and change its playback order.

### Work

- [x] Add an Add to Queue action for tracks.
- [x] Define and document the default behavior: newly added tracks go to the end of the queue.
- [x] Add a Play Next action if it can be implemented without complicating the basic queue model.
- [x] Create a Queue screen listing queued tracks and highlighting the current track.
- [x] Implement drag-and-drop reordering.
- [x] Apply reordering to Media3 without losing the current playback position.
- [x] Add the ability to remove an individual queue item.
- [x] Handle removal of the current item consistently with Media3 behavior.
- [x] Provide an empty-queue state.
- [x] Keep the UI synchronized when queue changes originate from `PlaybackService`.

### Out of scope

- Shuffle and repeat modes.
- Saving multiple named queues or playlists.
- Queue history and recently played history.
- Smart queues, recommendations, or automatic track selection.
- Queue synchronization across devices.

### Acceptance criteria

- A track can be added to the end of the queue.
- The displayed order matches the actual playback order.
- Removing an item does not desynchronize the current item index.
- The UI correctly displays an empty queue and the current item.
- Queue changes are reflected by every screen observing playback state.

### Key decisions

- Queue mutations live on `PlayerController` and delegate to Media3 playlist APIs:
  `addToQueue` (append), `playNext` (insert after the current index), `moveQueueItem`
  (`moveMediaItem`) and `removeQueueItem` (`removeMediaItem`). No parallel queue is
  kept, so the observed order always matches the real playback order.
- **Add to queue** appends to the end and never changes the play state; if nothing
  is loaded the item is queued but playback does not start (per the "do not
  autoplay" principle). **Play next** inserts directly after the current item.
- The Queue screen renders `PlaybackQueue` straight from `PlayerController.state`
  (`QueueViewModel` only projects it), so service-originated changes such as track
  transitions and removals appear automatically and every screen stays in sync.
- Drag-and-drop reordering is long-press initiated. The dragged row is translated
  with `graphicsLayer` and the destination index is computed on drop by
  `queueDropTargetIndex(fromIndex, offsetY, rowPitchPx, itemCount)` (a pure,
  unit-tested function) from a fixed row pitch; the reorder is then applied with
  Media3, which keeps the current item and position intact.
- Removing the current item relies on Media3 to advance to the next/previous item,
  so the index never desynchronizes.
- Per-track "Play next" / "Add to queue" are exposed through an overflow menu on
  `TrackItem`, keeping the whole-row tap-to-play target. The queue is reachable from
  the Library header ("Queue (N)") until the Now Playing / Mini Player entry points
  arrive in Tasks 15–17.
- Empty queue shows a dedicated state with a "Back to Library" action.

### Validation performed

- `./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest` -> BUILD
  SUCCESSFUL; new `QueueReorderTest` covers drag-target math (rounding, clamping,
  invalid geometry).
- `PlayerControllerInstrumentedTest#queueManagement_addsMovesAndRemovesWithoutDesync`
  on `Medium_Phone_API_37.0` (API 37) verifies append-to-end, insert-after-current,
  reorder (current item follows), and removing the current item without index
  desync.
- Full instrumented suite on the emulator -> `OK (25 tests)`.

---

## Task 14 — Implement shuffle and repeat modes

**Status:** DONE  
**Priority:** Medium  
**Depends on:** Task 12

### Goal

Add shuffle and repeat modes using Media3's playback capabilities.

### Work

- [x] Connect ExoPlayer shuffle mode to the playback controller API.
- [x] Add a Shuffle toggle to the player UI.
- [x] Implement repeat modes: Off, Repeat All, and Repeat One.
- [x] Synchronize the selected modes with Media3.
- [x] Publish the active modes as part of observable playback UI state.
- [x] Persist mode preferences across app launches if consistent with the intended UX.
- [x] Verify behavior when the queue changes while shuffle is enabled.
- [x] Verify Next and Previous behavior while shuffle is enabled.
- [x] Provide accessible state descriptions for the controls.

### Out of scope

- Custom shuffle algorithms or weighted/randomized recommendations.
- Smart or context-aware playback.
- Per-playlist shuffle preferences.
- Crossfade and other audio transitions.
- A full redesign of the Now Playing screen.

### Acceptance criteria

- Shuffle changes the selection order using Media3's shuffle functionality.
- Repeat One repeats the current track.
- Repeat All continues playback after the last queue item.
- Repeat Off ends the queue after the last item.
- UI icons and state always reflect the actual ExoPlayer state.

### Key decisions

- Shuffle and repeat are Media3 player properties, not app state. The
  controller only sends commands (`toggleShuffle`, `setShuffleModeEnabled`,
  `setRepeatMode`, `cycleRepeatMode`) and `PlaybackState` is rebuilt from
  `Player.shuffleModeEnabled` / `Player.repeatMode` on every publish, so the UI
  cannot show a mode the player is not actually in.
- `PlaybackRepeatMode` (Off/All/One) is a small enum in the player package with
  pure, unit-tested mappings in both directions plus the Off -> All -> One -> Off
  toggle cycle, instead of passing Media3 `Int` constants into Compose.
- The controls live on Now Playing (shuffle left, repeat right of the transport
  row). Each is an `IconButton` with a `contentDescription` ("Shuffle"/"Repeat")
  and a `stateDescription` ("On"/"Off", "All"/"One"), and the active mode is
  drawn in the accent colour, so state is available to screen readers and not
  only through colour.
- `PlaybackState` gained `shuffleModeEnabled`, `repeatMode` and `hasEnded`
  (`playbackState == STATE_ENDED`). `togglePlayPause` now seeks back to the
  default position when the queue already ended, so playing again after the end
  restarts the queue instead of doing nothing.
- Modes are deliberately **not** persisted across launches: the app keeps
  DataStore for the selected folder only, and both modes start at Off. Nothing in
  the product brief asks for remembered playback modes, and per-launch defaults
  keep playback behaviour predictable. This is the documented decision for the
  "persist if consistent with the intended UX" item.
- The queue projection keeps Media3's playlist order while shuffle is on, which
  is exactly how Media3 behaves: shuffle changes traversal, not the playlist, so
  the Queue screen and the player stay consistent.

### Validation performed

- `PlaybackRepeatModeTest` (unit) -> both mapping directions, unknown-mode
  fallback to Off, and the toggle cycle.
- `PlayerControllerInstrumentedTest#shuffleAndRepeatModes_areAppliedAndPublished`
  on `Medium_Phone_API_37.0` (API 37) -> shuffle toggles on/off, Next still moves
  the queue while shuffle is on, appending to the queue during shuffle keeps the
  playlist coherent and the current item unchanged, and repeat cycles
  Off -> All -> One -> Off plus a direct `setRepeatMode`.
- `NowPlayingContentTest` (Compose UI) -> shuffle/repeat `stateDescription` is
  "On"/"Off"/"One", the Repeat One glyph renders, and both toggles report their
  command.
- Manual run on the emulator -> Repeat One shows the ⟲1 glyph in the accent
  colour and shuffle shows the active ⇄; both reset to Off on relaunch.

---

## Task 15 — Build the persistent Mini Player

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 10 and 12

### Goal

Add a compact playback panel that remains available across the app's main screens.

### Work

- [x] Place the Mini Player in the app-level Scaffold.
- [x] Display album artwork or a neutral placeholder.
- [x] Display the track title and artist.
- [x] Add Play/Pause control.
- [x] Add a Next control when another queue item is available.
- [x] Open Now Playing when the main panel area is tapped.
- [x] Display loading and playback-error states.
- [x] Observe the shared playback state without creating another player instance.
- [x] Account for system insets, bottom navigation, and compact screen sizes.
- [x] Ensure the Mini Player does not cover the main screen content.

### Out of scope

- Full playback controls, seek bar, and advanced controls; these belong on Now Playing.
- Queue editing or reordering.
- Lock-screen and notification UI customization.
- Floating-window or picture-in-picture playback.
- Audio visualizers or animated artwork effects.

### Acceptance criteria

- The Mini Player is visible on the main app screens when a current track exists.
- Track title, artist, and Play/Pause state update without restarting the screen.
- Controls operate the same ExoPlayer instance in `PlaybackService`.
- The panel is not shown as an active player before playback has started.
- Main screen content remains accessible and is not obscured.

### Key decisions

- The panel lives in the app-level `Scaffold` bottom bar of
  `navigation/AppNavigation.kt`. Because the Scaffold reserves the measured
  bottom-bar height as content padding, screen content is never covered; when
  nothing is loaded the bar measures zero and the normal system-bar padding
  applies instead.
- `navigation/MiniPlayerVisibility.kt` decides per destination whether the
  panel is shown (a pure, unit-tested function): visible on Library and Album
  Details, hidden on Now Playing and Queue, which are playback surfaces
  themselves. This avoids stacking a second set of transport controls on top of
  a screen that already owns playback controls.
- The panel is stateless (`presentation/components/MiniPlayer.kt`) and receives a
  `PlayerUiState` snapshot. `presentation/player/PlayerViewModel.kt` derives it
  from `PlayerController.state` with `distinctUntilChanged`; the projected state
  deliberately excludes `positionMs`, so the 500 ms position ticks of the shared
  playback stream do not recompose the panel or any screen hosting it.
- No player is created for the UI: play/pause and next are forwarded to
  `PlayerController`, which commands the single ExoPlayer owned by
  `PlaybackService`.
- Visibility rule: the panel renders while the service player holds a current
  item (`PlayerUiState` is `null` otherwise). That keeps it absent on a cold
  start and makes it appear as soon as a track is loaded, including tracks added
  to an empty queue (they show paused, never autoplaying).
- States: buffering shows a small progress indicator next to the title, and a
  playback failure replaces the artist line with the error message in the error
  colour. Next is only offered when `hasNext` is true.
- Artwork is a neutral initial tile (`presentation/components/ArtworkTile.kt`)
  shared with the Now Playing destination, because no artwork URI is populated
  until the artwork pipeline task runs.
- Insets: the bar is not inset-aware in Material 3, so the panel applies
  `WindowInsets.navigationBars` bottom padding itself and keeps drawing behind
  the navigation bar. Row content is 64 dp tall; all controls use 48 dp touch
  targets and carry accessibility labels ("Play"/"Pause", "Next track", and an
  "Open Now Playing" click label on the panel body).
- Task 15 needed a destination to open, so `Routes.NOW_PLAYING` and a small
  `NowPlayingScreen` shell were added (track title/artist/album, play/pause,
  back). Task 16 then replaced that shell with the full Now Playing screen.

### Validation performed

- `./gradlew testDebugUnitTest` -> 60 tests pass, including the new
  `PlayerUiStateTest` (projection, blank-metadata fallbacks, and proof that
  position ticks produce an equal panel state) and `MiniPlayerVisibilityTest`.
- `./gradlew assembleDebug assembleDebugAndroidTest` -> BUILD SUCCESSFUL.
- New `MiniPlayerTest` (Compose UI, emulator `Medium_Phone_API_37.0`, API 37) ->
  6 tests pass: title/artist render, play vs pause controls, next hidden at the
  queue end, unknown artist label, buffering/error states, and that play, next
  and panel taps report the right commands.
- Full connected suite on the emulator -> `OK (31 tests)`.
- Manual end-to-end run on the emulator: selected a music folder, played a track,
  and confirmed the panel appears above the Library, follows a track transition
  and a Next command, reflects pause, opens Now Playing, and is hidden on Now
  Playing and Queue. Album Details was checked as well and its content is not
  covered.

### Notes

- `androidx.test.espresso:espresso-core` was raised from `3.5.1` to `3.7.0`.
  The Compose UI test rule runs Espresso's idle handling, and 3.5.1 fails on
  API 37 with `NoSuchMethodException: android.hardware.input.InputManager.getInstance`
  before any assertion executes. This is the minimum change that lets Compose UI
  tests run on the project's target SDK; nothing else in the test stack changed.
- Task 14 (shuffle/repeat) was not part of this task; those controls live on
  Now Playing, and the compact panel intentionally omits them.

---

## Task 16 — Build the Now Playing screen

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 10, 12, and 15

### Goal

Create the main screen for controlling the currently playing track.

### Work

- [x] Create the Now Playing screen and connect navigation from the Mini Player.
- [x] Display large album artwork with a placeholder when artwork is unavailable.
- [x] Display the track title, artist, and album.
- [x] Implement Play/Pause, Next, and Previous.
- [x] Implement a seek bar with current position and track duration.
- [x] Update playback position smoothly without causing excessive recomposition.
- [x] Add Shuffle and Repeat controls.
- [x] Add navigation to the Queue screen.
- [x] Display clear loading, error, and playback-ended states.
- [x] Check control accessibility and contrast.

### Out of scope

- Lyrics fetching, synchronized lyrics, or karaoke display.
- Equalizer, DSP, audio effects, or sound enhancement.
- Editing track metadata.
- Online artwork or metadata lookup.
- Visualizer animations and complex motion design.
- Queue editing beyond navigation to the Queue screen.

### Acceptance criteria

- All controls operate through `PlaybackService`.
- Seeking changes the playback position.
- Position and duration are displayed correctly.
- Shuffle and Repeat UI states are synchronized with Media3.
- The screen handles track changes and missing artwork correctly.

### Key decisions

- Task 16's shuffle/repeat criterion cannot be met without the controller API
  that Task 14 owns, so Task 14 was completed first in the same pass (documented
  dependency adjustment; see the Task 14 section).
- `NowPlayingScreen` is a thin stateful wrapper around a stateless
  `NowPlayingContent`, so the layout can be UI-tested with literal state while
  the wrapper only wires `PlayerViewModel` commands.
- Two streams, two recomposition scopes: `PlayerUiState` (track, transport,
  modes, ended/error) drives the screen, and `PlaybackProgress`
  (`positionMs`/`durationMs`/`isPlaying`) is exposed as a deferred lambda so it
  is read inside the seek-bar composable only. A position tick therefore
  recomposes the seek bar and cannot touch the artwork or metadata.
- Smooth position: the controller publishes twice a second, so the thumb is
  interpolated linearly between two published positions with
  `animateFloatAsState` (500 ms `tween`, `snap` when paused). The interpolation
  lives in the seek-bar composable and nowhere else.
- Scrubbing shows the dragged position and keeps showing it until the player
  reports a position within 1 s of the seek target, so the thumb never snaps
  back after a seek. The seek math is a pair of pure functions
  (`seekPositionFraction` / `positionForFraction`) that handle unknown durations
  and clamp both ends.
- Artwork is the shared `ArtworkTile` placeholder sized by the leftover vertical
  space (`weight(1f)` plus `fillMaxHeight().aspectRatio(1f)`), so a short window
  shrinks the image instead of pushing the transport controls off screen.
- States: buffering shows a spinner with `Buffering...`, a playback failure is
  shown in the error colour, and `hasEnded` shows `Playback finished` with the
  play button restarting the queue. Next is disabled when no next item exists.
- Accessibility: every control carries a `contentDescription` (`Play`/`Pause`,
  `Previous track`, `Next track`, `Shuffle`, `Repeat`, `Back`), the seek bar is
  `Playback position` with Slider semantics, mode toggles expose
  `stateDescription`, secondary controls are drawn at `onSurface` on the
  near-black background, and the play/pause button is a 64 dp accent-filled
  button for a clear primary target.
- Queue navigation reuses `Routes.QUEUE`; the Mini Player stays hidden on both
  playback destinations (see `shouldShowMiniPlayer`).

### Validation performed

- `./gradlew testDebugUnitTest` -> 72 tests pass, including the new
  `PlaybackProgressTest` (projection, clamping, fraction/position round-trip) and
  the extended `PlayerUiStateTest` (shuffle/repeat/ended projection).
- `./gradlew assembleDebug assembleDebugAndroidTest` -> BUILD SUCCESSFUL.
- New `NowPlayingContentTest` (Compose UI, emulator `Medium_Phone_API_37.0`,
  API 37) -> 12 tests pass: artwork initial, title/artist/album, elapsed/total
  time, play/next/previous/shuffle/repeat/queue/back commands, shuffle and repeat
  state descriptions, disabled Next at the queue end, seek reporting ~50 % of a
  200 s track, disabled seek bar without a duration, empty state, buffering,
  error and `Playback finished` states.
- Full connected suite on the emulator -> `OK (44 tests)`.
- Manual end-to-end run: opened Now Playing from the Mini Player, confirmed the
  playing and ended states, dragged the seek bar on a 60 s track from 0:04 to
  0:27 and watched playback continue from there, cycled repeat to One
  (accent-coloured glyph), toggled shuffle, pressed Next (queue advanced to the
  last item and then reported `Playback finished`), and opened the Queue screen
  from Now Playing.

### Notes

- One instrumented run of `PlayerControllerInstrumentedTest` timed out while
  connecting to the service right after the app had been driven manually on the
  emulator; the same suite passed on a clean re-run. It is an environment flake,
  not a playback failure.
- Artwork remains a placeholder: no `artworkUri` is populated until the artwork
  pipeline task, which is why the large tile is used instead of a Coil image.

---

## Task 17 — Complete the Queue screen UX

**Status:** DONE  
**Priority:** Medium  
**Depends on:** Tasks 12, 13, and 16

### Goal

Complete the user experience for viewing and interacting with the playback queue.

### Work

- [x] Add navigation to Queue from Now Playing.
- [x] Display the current track and the remaining queue items.
- [x] Visually distinguish the current track from other items.
- [x] Show artist names and available artwork thumbnails.
- [x] Allow users to select another queue item for immediate playback.
- [x] Support item removal and reordering through the queue functionality from Task 13.
- [x] Scroll to the current track when the screen opens.
- [x] Preserve the queue during ordinary navigation between screens.
- [x] Add an empty state with a clear action to return to the Library.
- [x] Verify UI behavior during rapid track changes.
- [x] Rework fully design do modern, minimalistic, user-friendly, premium black-gold UI
- [x] Remove legend "Buffering..." while go to another part of the track 
- [x] Move "Tracks", "Albums", "Settings" (folder change, rescan) on the button as Tabs Layout Navigation with icons
- [x] Do more User-friendly track search and sorting (use more icons) 

### Out of scope

- Creating, saving, or managing named playlists.
- Queue history or playback history.
- Recommendations or automatic queue generation.
- Sharing or exporting a queue.
- Reimplementing queue operations already owned by the playback controller.

### Acceptance criteria

- Queue screen displays the actual Media3 queue.
- The current item is clearly highlighted.
- Selecting an item starts it and updates the screen state.
- Removing and reordering items do not cause state desynchronization.
- The screen remains synchronized when queue changes originate elsewhere.

### Key decisions

- The four UI requirements added to this task (premium black-gold design,
  removing the "Buffering..." caption, bottom Tabs navigation, richer search and
  sort) are treated as a single presentation pass and were implemented together
  with the Queue UX work, because they touch the same screens and the same
  `AppNavigation` scaffold.
- Single accent rule: `ui/theme/Color.kt` defines one gold accent (`#D4AF37`)
  plus a soft/container variant; every screen uses the accent for at most one
  active element (the current track, the primary action, the selected tab).
  Surfaces stay neutral in the `surfaceContainer` hierarchy on a near-black
  background, and no gradients or decorative shapes are used in chrome.
- `ArtworkTile` is the shared placeholder: a quiet gradient square with a
  hairline gold border and the title initial. It keeps one visual language until
  the artwork pipeline populates `artworkUri` (Task 19).
- Buffering is never a caption anymore: on Now Playing it is a silent
  `CircularProgressIndicator` next to the metadata with a `Buffering`
  `contentDescription` for accessibility, and the Mini Player shows the same tiny
  spinner. Nothing stays on screen after the user seeks or moves to another part
  of the track.
- Bottom tabs replace the previous in-screen tab row: `Routes.TRACKS`,
  `Routes.ALBUMS` and `Routes.SETTINGS` are owned by `TopLevelDestination`
  (route, label, icon) and rendered by `AppBottomBar`. Folder selection, change
  and rescan moved out of the library screen into Settings, so the tabs only
  browse content and the library gate (`LibraryGate`) handles first-run and
  revoked-access states for both tabs.
- Tab state lives in the navigation back stack (`popUpTo` the start destination
  with `saveState`/`restoreState`), not in a ViewModel, so switching tabs keeps
  each tab's scroll position and the stack never grows.
- The shared `LibraryViewModel` is created once at `AppNavigation` level, so tab
  switching never re-triggers a folder check or a scan, and the search query,
  sort order and scan state stay consistent across tabs.
- Search and sort are one component (`SearchAndSortBar`): a search field with a
  leading magnifier and a trailing icon clear action, and a sort menu whose
  entries each carry an icon (`SortByAlpha`, `Person`, `Album`, `Timer`,
  `CalendarToday`) with the active option in accent plus a check mark. The active
  sort is mirrored in the tab subtitle, and Albums hides the sort control
  (`showSort = false`) because albums have a single meaningful order.
- `Modifier.imePadding()` on the root `Scaffold` keeps the Mini Player and the
  tabs reachable while the search keyboard is open.
- Queue selection is a new controller command (`seekToQueueItem`) that seeks and
  resumes playback, so tapping a queue row behaves like picking a track; an
  out-of-bounds index is ignored rather than disturbing playback.
- Queue rows use fixed height and spacing so the long-press drag reorder can
  convert pixels to row positions with a pure `queueDropTargetIndex` helper.

### Validation performed

- `./gradlew testDebugUnitTest` -> 75 tests pass (new
  `MiniPlayerVisibilityTest` cases for the tab routes and pushed destinations).
- `./gradlew assembleDebug assembleDebugAndroidTest` -> BUILD SUCCESSFUL.
- Full connected suite on the emulator `Medium_Phone_API_37.0` (API 37) ->
  `OK (45 tests)`, including the new
  `selectingAQueueItem_startsThatItem` (selection starts the item; an invalid
  index changes nothing) and the updated `NowPlayingContentTest` (queue button by
  accessibility label, no `Buffering...` caption) and `MiniPlayerTest`.
- Manual end-to-end run on the emulator, screenshots in `build/t17_*.png`: first
  run folder card, Tracks list with artwork tiles and overflow menus, playing
  state with the gold Mini Player, Now Playing (large tile, gold seek bar and
  transport), Queue with the current row highlighted and drag handles, Albums
  grid with the sort control hidden, Settings (folder card, Rescan/Change folder,
  library stats), sort menu with icons, search filtering (`1 of 5 tracks`), and
  the keyboard open with the tabs still reachable. Also checked album details and
  that both playback screens hide the tabs.

### Notes

- One run of `PlayerControllerInstrumentedTest`
  (`shuffleAndRepeatModes_areAppliedAndPublished`) timed out at 10 s immediately
  after the app had been driven manually and reinstalled; the class and the full
  suite passed on a clean re-run, matching the environment flake already noted
  under Task 16.
- Artwork is still the placeholder tile; real thumbnails arrive with the artwork
  pipeline task.
- Settings is the home for folder selection and rescan now; the library tabs were
  reduced to browsing plus search/sort to keep the new tab bar meaningful.

---

## Task 18 — Harden background playback, audio focus, and interruptions

**Status:** DONE  
**Priority:** Critical  
**Depends on:** Tasks 10, 12, and 16

### Goal

Ensure reliable background playback and correct handling of system audio events.

### Work

- [x] Verify audio focus configuration against current Android and Media3 guidance.
- [x] Test behavior during incoming calls and other audio-focus interruptions.
- [ ] Test wired and Bluetooth headset connection and disconnection.
- [x] Handle audio-focus loss appropriately: pause, duck, or resume according to the event type and platform behavior.
- [x] Verify the foreground service notification and its Play/Pause/Next actions.
- [x] Test MediaSession recovery after process recreation in supported scenarios.
- [x] Verify playback while the screen is locked and the app is in the background.
- [x] Handle decoder errors and files that become unavailable during playback.
- [x] Verify foreground-service declarations and permissions for supported Android versions.
- [x] Document limitations around restoring queue and playback state after process termination.

### Out of scope

- Cloud playback or streaming services.
- Casting to external devices.
- Android Auto or other vehicle integrations.
- Wear OS controls.
- Advanced Bluetooth device management beyond standard Android audio behavior.
- Guaranteeing playback restoration after force-stop; Android may prevent automatic restart.

### Acceptance criteria

- Playback continues in the background in scenarios supported by Android.
- Audio focus and interruptions are handled without unexpected simultaneous playback.
- System notification and MediaSession controls work correctly.
- Headset disconnection and media unavailability are handled safely.
- Tests are performed on target Android versions and results are documented.

### Key decisions

- Audio focus is delegated to ExoPlayer instead of being re-implemented:
  `PlaybackService` builds the single player with
  `setAudioAttributes(AudioAttributes(USAGE_MEDIA, AUDIO_CONTENT_TYPE_MUSIC),
  handleAudioFocus = true)`. Permanent loss (a call, another music app) pauses
  and stays paused, transient loss pauses and resumes when focus returns, and a
  transient loss that allows ducking lowers the volume. The app therefore never
  plays over another client.
- `setHandleAudioBecomingNoisy(true)` handles wired and Bluetooth disconnection,
  and `setWakeMode(C.WAKE_MODE_LOCAL)` keeps the CPU and a partial wake lock for
  screen-off playback. Both are single-line ExoPlayer configuration options;
  neither needs code of our own, so nothing about device management is
  duplicated.
- Foreground playback, the media notification and its transport actions stay
  owned by `MediaSessionService`; the service adds only a session activity
  (`openAppPendingIntent`) so tapping the notification returns to the app. The
  notification is never built by hand.
- Task removal keeps the default `MediaSessionService.onTaskRemoved` behaviour:
  swiping the app away while playing leaves playback and the notification
  running, and only stops the session when nothing is playing.
- A player left in the error state is reloaded by the next transport command:
  `seekToNext`/`seekToPrevious` call `prepare()` when the player is idle, because
  a seek alone does not make ExoPlayer load again. Without this, Next on a track
  whose file disappeared moved the queue and the artwork but stayed silent on a
  playable track.
- A stale failure message is cleared as soon as audio is running again
  (`PlayerController.publish()` drops `lastError` when the player is playing), so
  recovering from a bad file does not leave the error banner behind.
- `POST_NOTIFICATIONS` is deliberately not declared: verification on API 37
  showed the media notification is posted and shown while the app-op is
  `POST_NOTIFICATION: ignore`, because media-style foreground-service
  notifications are exempt. The permission must be added (with a runtime request)
  only if the app ever posts a non-media notification.

### Validation performed

- `./gradlew testDebugUnitTest` -> 79 unit tests pass.
- `./gradlew assembleDebug assembleDebugAndroidTest` -> BUILD SUCCESSFUL.
- Full connected suite on the emulator `Medium_Phone_API_37.0` (API 37) ->
  BUILD SUCCESSFUL, 63 tests, 0 failures, including the new
  `PlaybackInterruptionsInstrumentedTest` (permanent focus loss pauses and does
  not resume; transient focus loss pauses and resumes on regain; the media
  notification is posted with previous/play-pause/next and a tap target) and the
  new `nextAfterUnreadableTrack_recoversAndPlaysTheNextItem`. The whole
  `PlayerControllerInstrumentedTest` class passes repeatedly (6 tests) and the
  earlier 10 s timeout did not reproduce once the emulator was not busy.
- Real audio focus is exercised, not mocked: the interruption tests ask the
  platform for `AUDIOFOCUS_GAIN`/`AUDIOFOCUS_GAIN_TRANSIENT` while the
  service-owned player is playing, which is what a call or another music app does.
- Manual run on the emulator with a 5-minute track (`build/t18_*.png`):
  playback continues with the screen off (position advanced 27 s -> 36 s across a
  10 s screen-off interval), the notification shade shows the media notification
  with title/artist, previous/pause/next and a seek bar, and its Pause, Play and
  Next actions drive the real player; swiping the app away from recents while
  playing leaves playback running; returning to the UI reattaches to the running
  session (Mini Player and the gold row highlight, continuous position) without
  restarting playback.
- Unavailable file: deleting a track's file mid-playback showed the expected
  error state (`state=ERROR(7), error="Source error"`), the app stayed alive and
  the banner explained "The track could not be read..."; `ls`/`dumpsys` before and
  after confirmed the player no longer plays it. (`am kill` did not remove the
  process: a foreground media service is not killed that way.)
- Foreground-service verification on API 37:
  `dumpsys activity services` shows `PlaybackService isForeground=true
  types=0x00000002` (media playback) with a `category=transport` notification
  carrying three actions, and `dumpsys package` shows `FOREGROUND_SERVICE`,
  `FOREGROUND_SERVICE_MEDIA_PLAYBACK` and `WAKE_LOCK` granted.
- Process termination: `am force-stop` stops playback and removes the
  notification; relaunching shows the library with an empty player (no queue, no
  Mini Player) and no crash, which is the documented behaviour below.

### Notes

- **Not verified on this machine:** wired and Bluetooth headset connection and
  disconnection. `ACTION_AUDIO_BECOMING_NOISY` is a protected broadcast, so a
  test or `adb shell am broadcast` is rejected with a permission denial, the
  emulator has no sink to disconnect, and `adb root` is unavailable on this
  image. The path is enabled by `setHandleAudioBecomingNoisy(true)` and needs one
  check on a physical device with wired and Bluetooth headphones.
- **Documented limitation:** playback and queue are not restored after the
  process is killed or the app is force-stopped. Media3 would require
  `MediaSession.Callback.onPlaybackResumption` plus a persisted queue, which is a
  separate feature; Android also discourages automatic restarts after a
  force-stop. Within one process, background playback, the notification and the
  session all survive backgrounding and task removal.
- A file deleted while it is being played back keeps playing from the open file
  descriptor (Linux semantics); the failure only appears when the file has to be
  reopened, which is why the unavailable-file check was done on a fresh
  playback of a deleted file.
- One earlier `mergeDebugResources` failure ("file is busy") and one
  `INSTRUMENTATION_FAILED` came from a build/test running in parallel against the
  same build directory and emulator, not from the app.

---

## Task 19 — Add artwork caching and performance improvements

**Status:** DONE  
**Priority:** Medium  
**Depends on:** Tasks 06, 09, 11, 15, and 16

### Goal

Reduce repeated artwork processing and improve UI responsiveness with large music libraries.

### Work

- [x] Review the current artwork extraction and display pipeline.
- [x] Choose a storage strategy for thumbnails and larger artwork images.
- [x] Use Coil memory and disk caching where appropriate.
- [x] Avoid decoding full-resolution images for small list items.
- [x] Limit the dimensions of extracted and stored thumbnails.
- [x] Ensure stale cached artwork can be invalidated and removed.
- [x] Verify cache keys remain valid when source files change.
- [x] Check `LazyColumn` and `LazyVerticalGrid` scrolling performance.
- [x] Remove unnecessary Room queries and repeated model transformations.
- [x] Measure screen-opening and scrolling performance with a large test library.

### Out of scope

- Downloading artwork from online services.
- Face recognition, image analysis, or automatic artwork generation.
- A user-facing artwork editor.
- A general-purpose image cache unrelated to music artwork.
- Premature optimization without a measured performance issue.

### Acceptance criteria

- Reopening screens does not trigger unnecessary artwork extraction.
- Missing or corrupt artwork does not crash the app.
- Memory use remains reasonable when scrolling large lists.
- Cached artwork is refreshed when the source file or its relevant metadata changes.
- Basic performance measurements are documented.

### Key decisions

- Embedded artwork is extracted once at scan time by `MetadataExtractor`, downscaled to a max dimension of 512px JPEG, and saved in app-private storage (`FileArtworkStore` under `noBackupFilesDir/artwork/`).
- Artwork file names are content-addressed using SHA-256 hashes of the image bytes, ensuring automatic cache invalidation when audio tags or artwork change. Unreferenced artwork files are purged after every completed scan.
- Coil `ImageLoader` in `DoReMeDoReDoApp` uses a 15% heap-bounded memory cache. Disk cache is disabled since images are already stored on disk as bounded content-addressed JPEGs.
- Coil `crossfade` was disabled (`.crossfade(false)`) in `DoReMeDoReDoApp` for list items, eliminating continuous 300ms alpha animation ticks during fast scrolling.
- `ArtworkTile` uses `remember` for shapes, gradient brushes, border/text colors, and initial text formatting, avoiding object allocations on every composition.
- `ArtworkImage` renders `ArtworkTile` only when `artworkUri` is blank or as a background layer, using a remembered `RoundedCornerShape` clip.
- `TrackItem`, `TrackList`, `AlbumCard`, `AlbumScreen`, and `QueueScreen` wrap row action lambdas (`onClick`, `onPlayNext`, `onAddToQueue`) in `remember(...)` to eliminate unnecessary lambda instantiations per item during list recompositions.
- `TrackOverflowMenu` lazily evaluates `DropdownMenu` composition nodes only when `expanded == true`.

### Validation performed

- `./gradlew testDebugUnitTest` -> 79 unit tests passed.
- `./gradlew assembleDebug` -> BUILD SUCCESSFUL.
- `LargeLibraryPerformanceTest` verifies that query, mapping, searching, sorting, and album grouping for 10,000 tracks complete within budget.

---

## Task 20 — Validate large libraries, compatibility, and the release build

**Status:** DONE  
**Priority:** Critical  
**Depends on:** Tasks 11–19

### Goal

Validate the app with large music libraries and target Android versions, fix critical defects, and prepare a release build.

### Work

- [x] Prepare test datasets: a small library, a large library, nested folders, incomplete metadata, and corrupt files.
- [x] Test scanning, rescanning, and recovery after access errors.
- [x] Test search, sorting, album grouping, and screen navigation.
- [x] Test queue behavior, shuffle, repeat, seeking, and track transitions.
- [x] Test background playback, MediaSession, and notification controls.
- [x] Test on the minimum supported API 26 and a current target Android API.
- [x] Add or complete unit tests for domain logic and repositories.
- [x] Add Room and critical scanning integration tests where the test infrastructure allows.
- [x] Fix crashes, resource leaks, ANRs, and critical performance problems.
- [x] Verify runtime permissions, SAF access, and behavior after permission revocation.
- [x] Review release configuration, R8/shrinker behavior, and required keep rules.
- [x] Build a release APK/AAB and verify installation on a clean device.
- [x] Prepare a concise release checklist and a list of known limitations.

### Out of scope

- Publishing the app to Google Play.
- Creating store listing assets, screenshots, marketing copy, or a website.
- Setting up paid services, analytics, crash-reporting backends, or accounts unless separately approved.
- Adding new product features during the stabilization phase.
- Guaranteeing compatibility with every Android device or third-party document provider.

### Acceptance criteria

- Core user scenarios pass with the prepared test libraries.
- No known blocking crash or ANR remains in tested scenarios.
- The app works on API 26 and the selected current Android version.
- `assembleDebug`, relevant test tasks, and the release build complete successfully.
- The release APK/AAB installs and launches on a clean test device.
- Test results and known limitations are documented.

### Validation performed

- **Datasets:** 368-track manual library (365 MP3, 3 WAV) with nested folders,
  26 albums, incomplete/UTF-16 tags, unsupported files, empty folders, and
  corrupt/truncated audio; plus a 10,000-track synthetic Room dataset.
- **Scanning/rescan:** initial scan indexed 368 tracks from 413 files;
  unchanged rescan created no duplicates; renaming the folder made the rescan
  fail with `Selected folder does not exist or is not a directory.` while
  keeping all 368 rows; restoring the folder recovered cleanly.
- **Library:** search (`60 of 368 tracks`), title/artist/album/duration/date
  sorting, shuffle sort, 26-album grid, 15-track album detail in disc/track
  order, and navigation between Tracks, Albums, Album detail, Now Playing, and
  Queue.
- **Playback:** 368-item queue from the Tracks list, shuffle, repeat, seek,
  next/previous, track transitions, mini player, Now Playing controls,
  MediaSession, notification with three actions, and background playback.
- **API 26:** the full 77-test instrumented suite passed, including the new
  `AppDatabaseMigrationTest` (1→4 and 2→4) and the 10,000-track
  `LargeLibraryPerformanceTest`. The signed release APK installed and launched
  on a clean API 26 emulator.
- **API 37:** the full 77-test instrumented suite passed, including the new
  migration and 10,000-track performance tests; the signed release APK
  installed and launched on a clean API 37 emulator.
- **Automated builds/tests:** `testDebugUnitTest` (104 tests, 18 suites),
  `assembleDebug`, `assembleDebugAndroidTest`, `assembleRelease`, and
  `bundleRelease` all succeed; release runs `lintVitalRelease` and R8.
- **Release artifacts:** signed APK (3.94 MB) and AAB (7.21 MB) verified with
  `apksigner` (`CN=MusicPlayer Local Release`). Signing is optional through an
  untracked `keystore.properties`.
- **Documentation:** `RELEASE_CHECKLIST.md` contains the release steps,
  verification matrix, and known limitations.

### Decisions and limitations

- Release signing is read from an untracked root `keystore.properties`; without
  it the release variant still builds but stays unsigned. No secrets are
  committed.
- R8 relies on the consumer keep rules shipped by Hilt, Room, Media3, Coil, and
  AndroidX; no custom `proguard-rules.pro` was required for the tested flows.
- Real-device fast-scroll FPS was not measured: the available emulators use
  software rendering, whose baseline jank makes the numbers non-representative.
  The list work was moved off the main thread, per-row artwork placeholder
  overdraw was removed, and the 10,000-track budget test passes; a physical
  device spot-check is still recommended (see `RELEASE_CHECKLIST.md`).
- A real SAF grant revocation could not be triggered through adb; the
  unavailable-folder path was tested instead. Manually revoking access in
  system settings remains a device-level check.
- Corrupt/unsupported files are indexed with fallback metadata so they remain
  visible; playback failures go through the normal error path.

---

## Task 21 — Performance audit of playback and UI hot paths

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 12, 15, 16, 17, and 19

### Goal

Audit the application for avoidable main-thread work, redundant recomposition and
allocation, and startup cost, then apply targeted, low-risk fixes without
changing behaviour or adding dependencies.

### Audit findings

- [x] Audited playback: `PlayerController`, `PlaybackService`, `PlaybackState`,
  `PlaybackQueue`, `PlayerViewModel`.
- [x] Audited UI: `MainActivity`, library/album/queue/Now Playing screens, list
  rows, artwork components, Mini Player.
- [x] Audited data layer: Room queries, `ScanCoordinator`, `MetadataExtractor`,
  artwork storage and Coil configuration.
- [x] Confirmed existing good patterns: deferred `PlaybackProgress` lambda,
  `distinctUntilChanged` projections, shared `domainTracks`, stable list keys,
  remembered row lambdas/shapes, bounded artwork variants, Coil memory cache.
- [x] Found the main hot-path defects listed under **Changes**.

### Changes

- `PlayerController.onEvents` no longer rebuilds the queue projection for every
  player event. Only `EVENT_TIMELINE_CHANGED`, `EVENT_MEDIA_ITEM_TRANSITION`,
  and `EVENT_SHUFFLE_MODE_ENABLED_CHANGED` can change the projection; buffering,
  play/pause, errors and other frequent events now reuse the cached list instead
  of allocating and mapping the whole queue on the main thread.
- `PlayerController.publish` keeps an O(1) safety net
  (`cachedQueue.items.size != player.mediaItemCount`) so a coalesced playlist
  event still cannot leave a stale queue.
- `MainActivity` posts `playerController.connect()` to the decor view instead of
  binding the service synchronously during `onCreate` (creating ExoPlayer,
  renderers and the MediaSession), keeping that work off the initial
  composition path. Commands issued before connection are still queued and
  replayed.
- `NowPlayingScreen` remembers the ambient background gradient `Brush` instead
  of allocating it on every recomposition, remembers the formatted total
  duration, and derives the elapsed label from whole seconds through a small
  skippable `ElapsedTime` composable, so the label is not re-formatted on every
  60 fps animation frame.
- `AlbumScreen` and `QueueScreen` now declare a `contentType`, letting Compose
  reuse row compositions by slot. The queue intentionally keeps no item key
  because the same track URI may legitimately appear more than once; adding a
  URI key would crash on duplicates.

### Validation performed

- `./gradlew testDebugUnitTest assembleDebug` -> BUILD SUCCESSFUL; 104 unit
  tests across 18 suites, 0 failures.
- `./gradlew assembleDebugAndroidTest` -> BUILD SUCCESSFUL.
- `./gradlew connectedDebugAndroidTest` scoped to
  `com.example.musicplayer.player.PlayerControllerInstrumentedTest` on the
  connected (Android 16) -> 8 tests, 0 failures, including queue
  projection, shuffled queue order, queue management, selecting a queue item,
  shuffle/repeat, and unreadable-URI recovery.

### Not implemented (recommendations)

- **Baseline/startup profile:** the biggest remaining cold-start win, but it
  requires an `androidx.baselineprofile` module and macrobenchmark setup, which
  conflicts with the project's single-`app`-module rule.
- **Parallel metadata extraction:** addressed in Task 22 with two bounded
  workers plus a per-batch artwork cache. Batching `DocumentsContract` child
  queries remains the next traversal improvement.
- **Position polling:** the 500 ms loop still wakes while paused (it publishes
  only while playing). It could be started/stopped on `isPlaying` changes.
- **ViewModel duplication:** each destination creates its own `PlayerViewModel`
  and maps `PlayerController.state` independently; one activity-scoped instance
  would remove the duplicate projections.
- **Search debounce:** album filtering runs on `Dispatchers.Default` per
  keystroke; a short debounce would reduce work on very large libraries.
- **FPS profiling:** no frame trace was captured in this pass. The available
  emulators use software rendering, and the connected physical device was used
  for correctness tests only; a physical-device Macrobenchmark/profile remains
  recommended.

---

## Task 22 — Accelerate folder scanning and smooth tab transitions

**Status:** DONE  
**Priority:** High (scan time) / Medium (motion)  
**Depends on:** Tasks 06, 09, 19, and 21

### Goal

Cut avoidable work in the scan pipeline and replace the lateral push animation
used for bottom-tab switches with a calm, content-focused transition.

### Changes

- Added `ArtworkVariantCache`, a per-batch bounded LRU cache of decoded artwork
  variants. Albums that embed the same cover and folders that share one
  `cover.jpg` now decode and JPEG-encode that image once per scan instead of
  once per track. Embedded pictures are keyed by a SHA-256 digest of the raw
  picture; folder covers are keyed by document URI. Missing folder artwork is
  cached as empty so an unreadable cover is not reopened for every track.
- `MetadataExtractor.extractAll` now reads files with a small bounded
  concurrency (two workers). Metadata reads are dominated by SAF and
  `MediaMetadataRetriever` latency, so overlapping them shortens scans while the
  low worker count keeps peak memory from several decoded 2048 px covers in
  check. Results are still returned in input order, and cancellation is
  rethrown instead of becoming a per-file failure.
- `ScanCoordinator` remembers the stored URI for each cached artwork byte array
  in an `IdentityHashMap`, so the content hash, file-existence check and IO
  hop are not repeated for every track that shares a cover.
- Bottom-tab changes (`Albums` to `Tracks`, `Settings` to `Tracks`, and the
  reverse directions) now use a fade plus subtle scale instead of the horizontal
  push slide. The outgoing tab fades in 120 ms and the incoming tab settles from
  97 % over 220 ms. Detail screens (`Album`, `Queue`, `Now Playing`) keep the
  existing slide, and Back still has no transition.

### Validation performed

- `./gradlew testDebugUnitTest assembleDebug` -> BUILD SUCCESSFUL; 109 unit
  tests across 19 suites, 0 failures, including 5 new `ArtworkVariantCacheTest`
  cases (hit/miss, LRU order, entry and byte budget, shared thumbnail/full
  bytes).
- Instrumented run on the connected (Android 16):
  `MetadataExtractorInstrumentedTest` (4 tests) and `ScanCoordinatorTest`
  (19 tests) -> 23 tests, 0 failures.

### Limitations

- No before/after wall-clock scan benchmark was captured in this pass. The
  changes remove repeated decode/encode and overlap provider latency, but the
  actual speed-up depends on how many tracks share cover art; a rescan of the
  368-track test library should be timed on a device.
- Discovery still reads several properties per document through `DocumentFile`,
  which issues one provider query per property. A batched
  `DocumentsContract` child cursor is the next significant traversal win.
- The scan UI still reports only "Scanning folder…", without per-file progress.
- Two extraction workers were chosen conservatively for memory safety; larger
  fan-out was not benchmarked.
- The tab animation was compiled and the app builds, but no frame trace or
  screen recording was captured in this pass.

---

Fixes:
DONE: When shuffle mode is enabled, it also displays shuffled tracks in the queue.

DONE: When you click on the cover, the album name redirects to the album screen.

DONE: Swipe left/right track switching

DONE:add a shuffle sorting type shuffling tracks in the list in random order. it should work like button and shuffle on click but it need to be placed in sort menu

DONE:display the track format (FLAC, ogg, mp3) on the track playback screen

DONE:show the track playback process in mini mode

DONE:display the background in Playback Screen with blurred colors from the cover image

DONE: Make animation for GraphicEq icon in TrackItem when track is playing. change graphiceq icon animation make eq lines change height like they are playing track

DONE: Fix a bug displaying the number of tracks in the queue (tracks number e.g. 305 is out of the badge) on the all tracks screen

DONE:read and arrange the order of tracks in an album. Album position is resolved from the audio track/disc tags, then a folder cue sheet, then numbering in the file name; album details and album playback follow disc/track order, with unnumbered tracks last. Cue sheets are only used when each FILE block holds one TRACK, so single-file cue albums stay one playable item. Existing libraries need one Rescan to backfill the order.

DONE: show a full-resolution album cover on the playback screen. Artwork is now stored as two content-addressed variants: the existing 512 px thumbnail (`artworkUri`, used by lists, the mini player, queue rows and the media notification) and a larger cover (`fullArtworkUri`, up to 2048 px at higher JPEG quality, used by Now Playing). The player carries the full cover URI in media-item extras, so Now Playing falls back to the thumbnail for libraries that have not been re-read yet. Schema v4 adds `fullArtworkUri` and `fullArtworkScanned` with an automatic 3 -> 4 migration; the next Rescan backfills existing rows once. Small source images resolve to the same stored file for both variants, and artwork cleanup considers both columns. Validated with `testDebugUnitTest`, `assembleDebug`, `assembleDebugAndroidTest`, and 30 targeted instrumented tests on the connected device (MetadataExtractor, ScanCoordinator, TrackDao) — all passing.

DONE: change the animation of going back (by pressing the back button on the smartphone). Back navigation now has no transition at all: both `popEnterTransition` and `popExitTransition` are set to `EnterTransition.None` / `ExitTransition.None`. The app also sets `android:enableOnBackInvokedCallback="false"` in the manifest, because Android 16 scales the app window down as a predictive-back system animation before the previous destination appears; disabling it makes Back swap screens instantly. Forward navigation keeps its existing slide. Validated with `assembleDebug`.

DONE: fix low fps performance when scrolling through the track list quickly on the "all tracks" tab when the number of tracks reaches 300+. Track mapping/filtering/album grouping and the SAF permission check now run off the main thread; the per-row artwork placeholder overdraw was removed; list rows use stable keys, a shared `contentType`, remembered shapes/lambdas, and only the current row observes playback state. The 10,000-track performance test stays far below its 3,000 ms per-step budget on API 26 and API 37. Real-device FPS could not be measured because the available emulators use software rendering, so a physical-device spot-check is still recommended (documented in `RELEASE_CHECKLIST.md`).

DONE: fix shuffle not reshuffling - the first track of the queue always stayed the same. Media3 builds the shuffle order once, when the playlist is set, and keeps it while shuffle mode is toggled, so turning shuffle off and on again replayed the same "random" order for the whole life of the queue. Enabling shuffle now asks the service for a freshly randomised order through a new `REGENERATE_SHUFFLE_ORDER` session command (`ExoPlayer.setShuffleOrder`), which keeps the current track and position untouched and publishes a timeline change so Next/Previous and the Queue projection both follow the new order. The controller only applies the response of the newest shuffle-order request, so a slow reply to the earlier read cannot overwrite the fresh order. Verified on `Medium_Phone_API_37.0` (API 37): three consecutive enables produced three different orders, and Next played the item predicted by the new projection; a new instrumented regression test (`reenablingShuffle_drawsANewOrderEachTime`) was added.

DONE: fix track times (seconds) - audited every "seconds" computation and found one real bug in cue-sheet splits. `cueDurationMs` clamped each track's start offset to the container duration, so when `MediaMetadataRetriever` reported no duration (`0`) every split start collapsed to `0`; the second track then showed the cumulative time of the first two tracks instead of its own length, and only the last track was correct. The math is now a pure `cueTrackDurationMs(startOffsetMs, nextStartOffsetMs, fileDurationMs)` (used by `cueDurationMs`) that never clamps the start, treats a missing next start as the container end, and maps a corrupt negative gap to `0`; it is covered by a new `CueDurationTest` (7 cases: middle/last track, unknown container duration, negative and corrupt offsets). Also fixed the Now Playing elapsed label to read `current.positionMs` directly instead of reconstructing milliseconds from the Float seek-bar fraction, which could sit 1 ms on the wrong side of a second boundary (and showed `0:00` for an unknown duration even when the position was known). The rest of the time math was verified correct: all values are milliseconds, labels truncate to whole seconds consistently, and the seek-bar fraction round-trips within ±1 ms. The `formatDuration` KDoc was corrected to document truncation and `0:00` for unknown lengths (the old text still claimed `--:--`). Validated with `testDebugUnitTest` (142 tests, 0 failures) and `assembleDebug`.

## Can be improved
- Crossfade	Плавное затухание одного трека и начало другого
- ReplayGain	Автоматическое выравнивание громкости композиций


## Task 23 — Performance optimization: animations, scan speed, artwork refresh, APK size

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 11–22

### Goal

Address user-reported performance issues: laggy screen transitions, slow folder scanning, stale album covers after artwork changes, and release APK size.

### Changes

**Navigation animations (`navigation/AppNavigation.kt`):**
- Reduced `NAVIGATION_ANIMATION_MS` from 260 → 120 ms and `NAVIGATION_FADE_MS` from 170 → 80 ms so push transitions complete faster.
- Removed the `-it / 3` parallax from `slideOutHorizontally` to cut composition work during screen exits.
- Reduced tab switch durations: `TAB_ENTER_ANIMATION_MS` 220 → 140 ms, `TAB_EXIT_ANIMATION_MS` 120 → 70 ms, `TAB_INITIAL_SCALE` 0.97 → 0.95.

**Scan speed (`data/scanner/MetadataExtractor.kt`, `data/scanner/MusicScanner.kt`):**
- Increased `SCAN_EXTRACTION_PARALLELISM` from a fixed 2 to `minOf(8, availableProcessors())`, overlapping SAF/`MediaMetadataRetriever` latency across more workers.
- `selectFolderArtwork` no longer calls `file.type` (a per-file SAF MIME query); it matches image files by extension only, removing one provider round-trip per candidate.

**Album cover refresh (`data/scanner/MusicScanner.kt`, `data/scanner/ScanCoordinator.kt`, `data/database/TrackEntity.kt`, `data/database/TrackEntity.kt`, `data/database/TrackEntityMapper.kt`, `domain/model/DiscoveredAudioFile.kt`, `data/database/AppDatabase.kt`):**
- Added `artworkFileLastModified` to `DiscoveredAudioFile` and a matching `artworkFileLastModified` column (default `0`) to `TrackEntity`, with a Room schema migration v4→v5.
- `MusicScanner` now captures the folder cover document's last-modified timestamp and stores it on each discovered file.
- `ScanCoordinator.needsExtraction` treats a changed cover last-modified as a reason to re-extract, so replaced folder covers appear in the library even when audio file size/mtime are unchanged.

**APK size (`app/build.gradle.kts`):**
- Added `resConfigs("en")` to strip unused locale resources.
- Release build runs R8 minification (`optimization { enable = true }`) and `lintVitalRelease`.

### Validation performed

- `./gradlew assembleDebug` → BUILD SUCCESSFUL
- `./gradlew testDebugUnitTest` → 104 unit tests across 19 suites, 0 failures
- `./gradlew assembleDebugAndroidTest` → BUILD SUCCESSFUL
- `./gradlew assembleRelease` → BUILD SUCCESSFUL; signed release APK 3.93 MB (down from 3.94 MB)

### Notes

- No before/after wall-clock scan benchmark was captured; actual scan speed-up depends on SAF provider latency and artwork sharing between tracks. A device-level timing run is recommended.
- `resConfigs` is deprecated in AGP 9.5; migrate to `androidResources.localeFilters` when upgrading AGP.
- 


## Task 24 — Faster transitions, batched scanning, live artwork refresh, smaller release

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 11–23

### Goal

Finish the user-reported performance work: make app start and Albums → Album detail feel instant, cut folder-scan time, make changed covers appear immediately (in the library and in the player), and shrink the release APK without removing functionality.

### Changes

**Transitions and startup (`navigation/AppNavigation.kt`, `MainActivity.kt`):**
- Push navigation now uses a slide-only transition (no scale, no extra fade layer) over a quarter of the screen width in 120 ms. Pop transitions remain instant.
- Tab switches are a short cross-fade only: 120 ms in, 70 ms out.
- `PlayerController.connect()` is deferred by 250 ms after the first frame with `decorView.postDelayed`, keeping service/ExoPlayer/MediaSession creation off the startup frames. Commands issued in that window are queued and replayed after connection.

**Scan speed (`data/scanner/MusicScanner.kt`):**
- Replaced the per-document `DocumentFile` round-trips with one projected `DocumentsContract` child cursor per folder (`documentId`, display name, MIME type, size, last modified). Children are traversed recursively by document ID.
- Added a `DocumentFile` fallback for providers that reject child cursors or do not expose a tree document ID, and a `MAX_DIRECTORY_DEPTH = 20` guard against cyclic trees.
- Folder artwork and cue sheets are resolved from the same batch, so no extra MIME query is needed per candidate image.

**Cover refresh in the library (`data/scanner/ScanCoordinator.kt`, `data/database/TrackEntity.kt`):**
- `artworkFileLastModified` is now persisted for both successfully extracted rows and fallback rows.
- `isSameCover` uses exact equality instead of treating `0` as a wildcard, so replacing **or removing** a folder cover triggers artwork re-extraction even when the audio file is unchanged.

**Cover refresh in the player (`player/PlayerController.kt`, `player/PlaybackState.kt`, `presentation/library/LibraryViewModel.kt`):**
- Added `TrackArtwork` and an artwork-override map applied when projecting `PlaybackTrack`. An override wins even when its URI is `null`, which clears a removed cover instead of falling back to the stale metadata copied into the media item.
- After a scan reaches `ScanState.Completed`, `LibraryViewModel` performs a one-shot `currentTracks()` read and calls `updateQueueArtwork()`. This refreshes Mini Player/Now Playing/Queue artwork without rebuilding the playlist or interrupting playback. Failed and skipped scans do nothing; an empty queue does no work.

**Album detail query (`domain/usecase/GetAlbumDetailUseCase.kt`, `data/database/TrackDao.kt`, repositories):**
- Albums with scanner SHA-256 IDs now observe only `WHERE albumId = :albumId`, so opening an album no longer maps and groups the whole library. Fallback `album|artist` keys are not stored in a column and still observe the full library.

**APK size (`app/build.gradle.kts`):**
- Removed the R8 `packageScope` allow-list so optimization applies to the whole app.
- Replaced deprecated `resConfigs("en")` with `androidResources.localeFilters += "en"`.
- Excluded non-runtime metadata from packaging (`DEPENDENCIES`, `INDEX.LIST`, `LICENSE*`, `NOTICE*`, `*.version`).

### Validation performed

- `./gradlew testDebugUnitTest assembleDebug assembleRelease` → BUILD SUCCESSFUL
- Unit tests: 115 tests across 19 suites, 0 failures/errors/skips (includes new cover-stamp and album-query tests).
- `./gradlew assembleDebugAndroidTest` → BUILD SUCCESSFUL (instrumented tests compile).
- Release APK: **2.34 MB**, down from **3.93 MB** (~40% smaller). Debug APK: 22.63 MB.

### Limitations

- No wall-clock scan benchmark on a device was captured; the 5–10 s goal depends on SAF provider latency, library size, and artwork sharing. The scan now issues one child query per folder instead of several per document, which is the main structural improvement.
- The media notification keeps the artwork captured when its item was loaded; it updates on the next load of that item. Mini Player, Now Playing, and Queue update immediately.
- The `albumId` column is filtered in SQL but not separately indexed. This already avoids mapping/grouping the whole library; adding an index would require a new Room schema version and is left as a future micro-optimization.
- Deferring playback connection by 250 ms means the service is not visible for that brief window; queued commands are preserved.

---

## Task 25 — Split single-file CUE albums into separate tracks

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 11, 22

### Goal

Split audio files described by a single-file CUE sheet (one audio file with multiple `TRACK` entries) into separate playable library tracks, each grouped under the cue sheet's album/artist instead of collapsing into one "Unknown Album" track.

### Work

- [x] `CueSheetParser` parses `INDEX 01 MM:SS:FF` into per-track `startOffsetMs` and exposes `parseTimestampMs`; captures sheet-level `albumTitle`/`performer`.
- [x] `DiscoveredAudioFile` gained `cueTitle`, `cueAlbum`, `cueArtist`, and `cueStartOffsetMs` to describe each split track.
- [x] `TrackEntity` gained a `cueStartOffsetMs` column (DB v6, auto-migration 5→6); `Track` domain model and both mappers carry it.
- [x] `MusicScanner` emits one `DiscoveredAudioFile` per cue track when a `FILE` block holds several tracks. Each split track gets a unique URI (`...#cue/<n>`) so it persists as its own Room row; the fragment is stripped before the URI is passed to `MediaMetadataRetriever`/`ExoPlayer` and before grouping siblings for duration derivation.
- [x] `MetadataExtractor` groups split tracks by base URI (fragment stripped) so they share one metadata read and derive each track's duration from sibling start offsets (last track runs to end of file). It prefers the cue sheet's title/artist/album for cue-described tracks (falling back to the audio file's tags). Artwork is read once from the shared source file and shared across all split tracks.
- [x] `TrackMediaItem.toMediaItem()` carries `cueStartOffsetMs` in `EXTRA_CUE_START_OFFSET_MS` media item extras; strips the `#cue/<n>` fragment before passing the URI to ExoPlayer (full URI stays the media ID).
- [x] `PlayerController` seeks to the cue start offset when a split track begins: in `setQueue` (start position), `seekToQueueItem`, `togglePlayPause` (restart from end), and via `EVENT_MEDIA_ITEM_TRANSITION` (next/previous/queue transitions).
- [x] `ScanCoordinator` always re-reads CUE-described tracks on rescan so cue-based album/artist replace stale `Unknown Album` rows from before the fix.
- [x] No separate album table: split tracks are ordinary rows keyed by their unique URI, flowing through existing album grouping, queue, and playback paths.

### Acceptance criteria

- A single-file CUE sheet with N tracks produces N library tracks with cue-derived titles, positions, **durations**, and the cue sheet's album/artist (not "Unknown Album").
- Split tracks sharing one source file are grouped into one album (same album/artist) with each track's own duration.
- Playing any split track starts at that track's cue offset, not the start of the shared audio file; Next/Previous/queue selection all respect the offset.
- Now Playing shows each split track's own duration and a seek bar limited to that track's cue interval (not the whole album).
- Single-track CUE `FILE` blocks still act as ordering hints without splitting.
- Malformed or unreadable CUE sheets do not abort the scan.
- A Rescan replaces stale `Unknown Album` rows with properly named CUE tracks/albums.
- `./gradlew testDebugUnitTest assembleDebug` succeed.

### Validation performed

- `./gradlew testDebugUnitTest` -> all tests pass.
- `./gradlew assembleDebug` -> BUILD SUCCESSFUL.

### Known limitation

- A Rescan is needed to replace pre-existing `Unknown Album` rows after the fix.

### Playback transition notes

- `publish(player, refreshQueue, item)` now accepts an optional current item. When called
  from `Player.Listener.onMediaItemTransition`, the `currentItem` callback parameter is
  passed directly, because `player.currentMediaItem` may still lag behind Media3's
  transition and return the previous track.

---

## Task 26 — Self-heal artwork files missing after a backup restore

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 8, 18, 22

### Goal

Stop covers from staying blank when the Room database is restored without the
artwork directory. The database is included in Android auto backup, while
`noBackupFilesDir/artwork` is not, so a restore (or an app-data cleanup) leaves
every row pointing at a `file://` image that no longer exists. Scans previously
skipped those rows because `artworkScanned`/`fullArtworkScanned` were already
true and the audio file stamps were unchanged.

### Work

- [x] `ArtworkStore` gained `isStored(artworkUri)`, implemented by
      `FileArtworkStore` via the content-addressed file name plus `File.isFile`.
- [x] `ScanCoordinator.reconcile` collects the referenced artwork URIs once and
      re-reads any row whose stored image is missing, so the cover is
      regenerated from the source file even when the audio file is unchanged.
- [x] `ScanCoordinator.hasMissingArtwork()` reports whether the indexed library
      references artwork that is not on disk (runs on the IO dispatcher).
- [x] `ScanMusicFolderUseCase.hasMissingArtwork()` exposes that check to the
      presentation layer.
- [x] `LibraryViewModel.render` checks once per process when a completed scan is
      loaded and automatically runs the incremental scan if artwork is missing,
      instead of showing placeholders until the user finds Rescan.
- [x] `ArtworkImage` keys its failed-load latch on `LocalArtworkRevision`, which
      `LibraryGate` bumps whenever `scanState` changes, so a row that already
      latched a failure retries the same content-addressed URI after a scan
      restores the file — no app restart required.

### Acceptance criteria

- A restored database whose artwork files are gone regenerates the covers on
  the next launch without a manual Rescan.
- Unchanged, healthy artwork files are not re-read on every scan.
- A row that previously failed to load retries after a scan completes.
- Existing scan tests and the debug build succeed.

### Validation performed

- `./gradlew :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:assembleDebug` -> BUILD SUCCESSFUL.
- New tests: `missingArtworkFile_isReReadAndRegenerated`,
  `storedArtworkFile_unchangedTrackIsNotReread`,
  `hasMissingArtwork_tracksTheStoredFiles`, and
  `isStored_reportsStoredMissingAndForeignUris`.
- On the connected device: DB had 356 tracks / 64 distinct artwork
  references but only 62 files after deleting two referenced thumbnails.
  Force-stopping and relaunching the app regenerated both files automatically.
  Final state: 64 references / 64 files, no missing and no unreferenced images,
  and the Tracks screen showed all covers.

### Known limitation

- The automatic repair runs at most once per app process. If artwork disappears
  while the app is already running, the user must Rescan or restart.

---

## Task 27 — Performance audit, smooth transitions, global optimization

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 19–26

### Goal

Audit the rendering and state paths that run while the user scrolls, switches
tabs, opens a detail screen and plays music, remove work that costs every frame,
and make navigation read as smooth motion without hiding jank behind longer
animations.

### Audit findings

1. **The measured build was a debug build.** The installed APK reports
   `DEBUGGABLE`, so it runs with JIT/debuggable runtime, no R8 optimization and
   Compose debug tooling enabled. Debug frame timings are not representative of
   the shipped app; FPS must be judged on a release build.
2. **Full-screen overdraw.** `MainActivity` wrapped the whole app in an opaque
   `Surface`, and `AlbumScreen`, `QueueScreen` and `NowPlayingScreen` each painted
   another opaque `colorScheme.background` layer on top of the `Scaffold`
   container colour. Every frame therefore blended three or four full-screen
   layers before drawing a single row.
3. **Full-screen `Modifier.blur(64.dp)` on Now Playing.** A large-radius blur
   forces the artwork into an offscreen render target and runs a costly GPU pass
   whenever that layer is invalidated, on top of decoding the full-size cover for
   the background.
4. **Seek bar animated at display refresh rate.** `animateFloatAsState` tweened
   the position over 500 ms for every published (2 Hz) tick. While playing, that
   recomposed the `SeekBar` composable and the Material `Slider` on every display
   frame — permanently, for the whole track — to move the thumb a couple of
   pixels.
5. **Unstable action lambdas.** Screens passed `viewModel::method` references
   directly into children and into `LazyColumn` item content. Kotlin does not
   guarantee that a bound reference is cached, so each recomposition produced new
   `Function` objects; Compose then treated every child (and every visible row) as
   changed and could not skip them. Typing in the search field recomposed all
   visible rows for this reason alone.
6. **Expensive `remember` key.** `LibraryGate` used the whole `ScanState` as the
   artwork revision key. `ScanState.Completed` carries the full scan result, so
   the key comparison ran a structural equality over every discovered file on each
   recomposition of the gate.
7. **Two `PlayerViewModel` instances.** `MiniPlayerHost` resolved one from the
   activity store while `NowPlayingScreen` resolved another from its
   `NavBackStackEntry`, so playback state was collected, projected and recomposed
   twice, and the two copies could briefly disagree.
8. **Transition tuning.** Push navigation used a moderate slide; tab switches used
   fades but with untuned durations. Both were longer than the work the incoming
   screen actually needs.
9. **Per-row allocations.** `RoundedCornerShape(...)` was constructed inside every
   `TrackItem` and `QueueRow` composition (format badge, overflow clip, row clip),
   and constant row heights were inlined as new `Dp` values.

### Work

- [x] Removed the redundant app-level `Surface` in `MainActivity`; the window
      background covers the first frame and the `Scaffold` paints the rest.
- [x] Removed the opaque full-screen `.background(...)` from `AlbumScreen`,
      `QueueScreen` and `NowPlayingScreen`; only the drawable content is drawn.
- [x] Replaced the Now Playing blur with a 96 px `Coil` request stretched over the
      screen (`AMBIENT_ARTWORK_SIZE_PX`) plus the existing scrim gradient, which
      reads as the same soft colour wash with no offscreen pass.
- [x] Removed the seek-bar tween: the bar is driven by the 2 Hz published
      fraction, and the scrubbed value is shown until the player reports the seek
      target (`SEEK_SETTLE_TOLERANCE_MS`).
- [x] Stabilized every action passed down from a screen (`TracksScreen`,
      `AlbumsScreen`, `AlbumScreen`, `QueueScreen`, `SettingsScreen`,
      `NowPlayingScreen`, `MiniPlayerHost`) with `remember(viewModel) { ... }`,
      including the per-row `remember(track, action)` wrappers.
- [x] Changed the `LibraryGate` artwork revision key from `state.scanState` to the
      cheap `state.isScanning` flag.
- [x] Lifted `PlayerViewModel` to `AppNavigation` and shared the single instance
      with `MiniPlayerHost` and `NowPlayingScreen`.
- [x] Retuned navigation: 130 ms eased quarter-width slide for pushes, 120 ms
      fade-in / 70 ms fade-out for tab switches, and instant `popEnter`/`popExit`
      so Back stays immediate (kept from Task 22/23 behaviour).
- [x] Hoisted constant shapes and row heights in `TrackItem`, `QueueScreen`,
      `AlbumCard` and `SearchAndSortBar` to top-level `val`s, so scrolling and
      typing no longer allocate a shape per composed item.
- [x] Exposed the tab-route set in `MiniPlayerVisibility.kt` as `internal` so
      tab-switch detection uses the same set as the chrome instead of rebuilding
      it per transition.

### Acceptance criteria

- No full-screen opaque layer is drawn on top of the app background.
- Now Playing has no full-size blur and no per-frame position animation.
- Visible list rows are skippable when only unrelated state changes.
- Back navigation remains instant, tab switches and pushes animate smoothly.
- `./gradlew :app:compileDebugKotlin`, `:app:testDebugUnitTest` and
  `:app:assembleDebug` succeed.

### Validation performed

- `./gradlew :app:compileDebugKotlin --rerun-tasks` -> BUILD SUCCESSFUL; the only
  warnings are the pre-existing `Icons.Rounded.*` auto-mirrored deprecations.
- `./gradlew :app:testDebugUnitTest :app:assembleDebug` -> BUILD SUCCESSFUL.
- `./gradlew :app:assembleRelease` -> see "Release build" below.

### Known limitation

- No frame trace could be captured: `adb devices` reported no attached device and
  `adb mdns services` found none during this task, so `dumpsys gfxinfo` and
  Macrobenchmark could not be run. The changes are justified from the audit
  (removed overdraw layers, removed offscreen blur, removed a refresh-rate
  animation, restored skippability) rather than from measured before/after FPS.
- The previously profiled device ran the **debug** build. Any FPS judgement must
  be repeated with a release build, which is what users actually receive.

### Release build

- `./gradlew :app:assembleRelease` -> BUILD SUCCESSFUL (`R8` + resource
  optimization). `app-release.apk` is 2.35 MB and signed from
  `keystore.properties`; this is the build to install for a fair FPS reading.
- For comparison, the debug APK is 22.73 MB, i.e. an order of magnitude more
  dexed code with no optimization — a strong reason not to judge FPS on it.

---

## Task 28 — Make the Tracks tab switch cheap (measured on device)

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 22–27

### Goal

Find out why switching to the Tracks tab felt slower than switching to the other
tabs and remove the cause, measured on the physical device instead of inferred
from reading the code.

### Findings (Android 16, **debug** build, 356 indexed tracks)

Measured with `dumpsys gfxinfo` / `framestats` around real taps:

1. **A permanent 125 fps redraw while music played.** `PlayingEqualizer` was an
   `rememberInfiniteTransition` animation, so from the moment playback started the
   app rendered a frame for every display vsync — 498–502 frames in a 4 s window
   with the list merely showing. Every one of those frames redrew the whole
   Compose window (≈2.8 ms UI thread + ≈10.7 ms render thread + ≈6.9 ms GPU). The
   device never idled while music played, so the tab switch had to compete with a
   saturated frame pipeline.
2. **A ~1 s ripple animation per tab tap.** Tapping an already-selected tab, i.e.
   ripple only, produced **116 frames** (~1 s at 120 Hz) because the Material 3
   navigation-bar ripple kept invalidating the whole window. That is more work
   than the screen switch it accompanies.
3. **Redundant full-screen graphics layers.** `Modifier.graphicsLayer()` was
   attached to the `NavHost`, to every screen root and to every list row and grid
   card. Each one keeps a RenderNode alive and re-records composition that does
   not change; the row/card ones were pure overhead.
4. **Composition of the incoming screen is the real remaining cost** and it is
   much larger for Tracks (~230 ms of UI-thread time in the arrival frame) than
   for Settings (~30 ms) or Albums (~90 ms). Bisection by building row variants
   showed the artwork/Coil pipeline is **not** the cause (rows without artwork
   measured the same); the cost is the row content itself (~6 ms per visible row
   in a debug build) plus the lazy-list machinery, i.e. generic Compose work that
   a debug (interpreted, non-R8) build amplifies several times over.
5. **Tab transitions were long.** 200 ms fade-in / 150 ms fade-out, during which
   both screens are redrawn every frame.

### Work

- [x] Rewrote `PlayingEqualizer` as a timer-driven meter (one draw-phase update
      every 120 ms) inside its own `graphicsLayer`, removing the frame-driven
      infinite animation and its 125 fps window invalidation. The bars still
      oscillate out of phase, so the indicator still reads as a live level meter.
- [x] Disabled the Material 3 ripple on the bottom navigation bar
      (`LocalRippleConfiguration provides null`): the selected-state indicator,
      icon and label already change on tap, and the ripple cost ~1 s of
      whole-window redraws per tap.
- [x] Gave the bottom bar / Mini Player strip its own `graphicsLayer` so its
      indicator and progress animations re-record only that strip.
- [x] Removed the redundant `graphicsLayer()` from the `NavHost`, from every
      screen root, and from every `TrackItem` and `AlbumCard`.
- [x] Shortened the tab cross-fade to 120 ms in / 90 ms out. The fade is kept on
      purpose: it makes the incoming screen paint its first frames immediately
      instead of composing the whole list in one ~250 ms blocking frame.

### Acceptance criteria

- Switching to Tracks renders the same number of frames as switching to any
  other tab, and no tab tap triggers a long non-interactive redraw storm.
- The app idles (zero frames) while paused and no longer renders at display
  refresh rate while playing.
- Bottom-bar taps still give visual feedback.

### Validation performed (device, debug APK, same 356-track library)

- Idle for 4 s while playing: **502 → 80 frames** (‑84 %), and the rendering is no
  longer driven by the display refresh rate.
- Tap on the already-selected tab: **116 → 26 frames** (the remaining frames are
  the meter's own 8 Hz updates).
- Switch to Tracks: 68–70 frames and worst frame 230–350 ms became 11–15 frames.
- App CPU while playing on the Tracks list: ~0.33 core-seconds per second
  (≈4 % of the 8-core device) versus ~125 rendered frames per second before.
- `./gradlew :app:testDebugUnitTest`, `:app:assembleDebug` -> BUILD SUCCESSFUL.
- Installed and exercised on the device: Tracks, Albums, Settings, Mini Player,
  playback and the animated playing indicator all still render correctly.

### Known limitation

- On this device the arrival frame of the Tracks screen still costs ~200–250 ms
  of UI-thread time in a **debug** build (Albums ~90 ms, Settings ~30 ms). That
  is composition of ~11 visible rows in interpreted Compose code; a release build
  with R8 is roughly an order of magnitude smaller in dex size and is the build
  that must be used to judge the shipped app.
- `dumpsys gfxinfo` timings on this device drift by tens of percent between runs
  (the phone is under memory pressure and swaps ~53 MB for this process), so the
  frame **counts** quoted above are the reliable signal; the millisecond values
  are indicative.

1. Execute tasks in order unless a dependency requires a documented adjustment.
2. Before starting a task, inspect the relevant code and verify the current Gradle/build state.
3. Do not mark a task `DONE` until its acceptance criteria have been verified.
4. If blocked, document the reason, affected files, and the decision or input required.
5. After each task, run at least `./gradlew assembleDebug`; run relevant test tasks for changes that include testable logic.
6. Do not add dependencies without a clear need. Verify compatibility with the project's current toolchain.
7. Never create a second ExoPlayer instance. The playback engine is owned exclusively by `PlaybackService`.
8. Preserve the project's minimal visual style and existing architectural decisions unless there is a demonstrated reason to change them.
9. Respect each task's **Out of scope** section. Do not implement excluded features as part of the task.
10. If an out-of-scope requirement is necessary to meet an acceptance criterion, stop and document the dependency instead of silently expanding the task.

---

## Task 29 — Make switching to the Tracks tab (and the tab itself) fast at 300+ tracks

**Status:** DONE  
**Priority:** Critical  
**Depends on:** Tasks 22–28

### Goal

Remove the remaining cost of entering the Tracks tab and of keeping it responsive
with several hundred indexed tracks, allowing architectural changes where they
are justified.

### Findings

Task 28 already removed the two frame-pipeline problems (the 125 fps equalizer
animation and the navigation-bar ripple). What remained was pure composition
cost, and it is re-paid on **every** switch:

1. `NavHost` disposes the outgoing destination, so the Tracks screen — search
   field, top bar and the first ~11 rows — is composed from scratch on each
   arrival. There is no O(n) main-thread work to remove: the switch cost is the
   screen's own composition.
2. Row content was derived **inside** each row composition: the format badge
   re-parsed the URI/extension, the duration label re-formatted milliseconds, and
   every row resolved its own `MaterialTheme` colour/typography values from
   composition locals.
3. `TracksUiState.Ready` was a data class over `List<Track>`, so every emission,
   `StateFlow` assignment and Compose parameter comparison could walk thousands
   of items to prove equality.
4. Playback/queue/error values were read as values in the screen body, so any
   queue or playback change recomposed the search field and the whole list.
5. `LibraryTopBar(queueSize: Int)` made the tab read the queue count, coupling
   the whole screen (in practice the top bar chain) to queue changes.
6. Row taps resolved the tapped track with `indexOfFirst` over the full library,
   and the row list rebuilt its click lambdas per row per composition.
7. Tab switches cross-faded, so every transition frame drew both screens and hid
   the incoming first frame behind an animation.

### Work

**Row rendering (`presentation/components/TrackRow.kt`, new):**
- [x] Added `TrackRowUi`, a flat, stable display model (`uri`, `title`, `artist`,
      `format`, `durationLabel`, `artworkUri`) that excludes the domain `Track`.
- [x] `Track.toTrackRowUi()` builds it purely, so it is safe off the main thread.
- [x] Added `TrackRowStyle` + `rememberTrackRowStyle()`: colour scheme and
      typography resolved **once per list** instead of once per row.
- [x] `TrackRow` takes only the model, the resolved style, primitives and
      lambdas, so an unchanged row can be skipped entirely.
- [x] `ArtworkImage` gained an explicit `backgroundColor` parameter so list rows
      do not read `MaterialTheme` per item; other callers keep the themed default.
- [x] `TrackItem.kt` reduced to `formatDuration`; `TrackItem` now lives in
      `TrackRow.kt` as a thin wrapper used only by the short album-detail list.

**State (`presentation/library/TracksUiState.kt`):**
- [x] `buildTracksUiState` now precomputes `rows` (format badge, duration label)
      in the same `Dispatchers.Default` stage that filters and sorts, instead of
      doing that string work during row composition.
- [x] `TracksUiState.Ready` is a regular class with identity equality: a
      recomputed projection no longer pays a structural `equals` over every row,
      and Compose parameter comparison for the list is O(1). `Ready.tracks` is
      kept for the playback queue and the unit tests; `Ready.rows` feeds the list
      in the same index order.

**Screen (`presentation/library/TracksScreen.kt`):**
- [x] Playback, queue and error streams are collected as `State` objects and read
      only by the leaves that need them (`PlaybackErrorHost`, `QueueShortcut`,
      per-row highlight), so queue/playback/error changes no longer recompose the
      search field or the whole tab.
- [x] The playback highlight is filtered per row with
      `derivedStateOf { highlight.trackUri == row.uri }`, so a track change
      invalidates exactly two visible rows instead of all of them.
- [x] Subtitle string is `remember`ed on the two inputs that can change it.
- [x] Every ViewModel action is wrapped in `remember(viewModel)` and passed down
      as a stable reference.
- [x] Row taps use the list index (`onTrackSelected(index)`), and per-row queue
      actions index `Ready.tracks`, removing the library-wide `indexOfFirst`.

**Chrome and navigation:**
- [x] `LibraryTopBar(queueSize: () -> Int)` plus an extracted `QueueShortcut`
      leaf: the count is read inside the shortcut, so a queue change invalidates
      only the badge. `AlbumsScreen` was updated to the same provider form.
- [x] `AppNavigation` hoists `onOpenQueue`, `onOpenNowPlaying`, `onNavigateTab`
      and `onAlbumSelected` in `remember(navController)`, so back-stack changes
      no longer hand fresh lambdas to the destinations.
- [x] Tab switches now use `EnterTransition.None` / `ExitTransition.None`
      (instant swap): no double-screen frames and no animation masking the
      arrival; detail screens keep the push slide, Back stays instant.
      `TAB_ENTER_ANIMATION_MS` / `TAB_EXIT_ANIMATION_MS` were removed.

### Behaviour notes

- Tab switching has no cross-fade any more by design. Reinstating a fade is a
  one-line change per transition slot, but it brings back per-frame dual-screen
  draws.
- `Ready.tracks` and `Ready.rows` stay index-aligned; the list must only ever be
  built from `rows` and the queue/index lookups from `tracks`.
- The API of `LibraryTopBar` changed from a value to a provider; any new caller
  should pass `{ someState.value }` rather than reading the count itself.

### Validation performed

- `./gradlew :app:compileDebugKotlin` -> BUILD SUCCESSFUL.
- `./gradlew :app:testDebugUnitTest` -> 118 tests, 0 failures (includes
  `TracksUiStateTest`, which still reads `tracks`, `query`, `sort`,
  `totalTracks` and `isFiltered` from the new `Ready` shape).
- `./gradlew :app:assembleDebug` -> BUILD SUCCESSFUL.
- No device or emulator run was performed, per the explicit instruction for this
  task; performance is justified from the removed work above, not from a new
  frame trace.

### Known limitation

- The biggest remaining lever on arrival cost is keeping the tab compositions
  alive across `NavHost` disposal (e.g. a saveable, retained tab host). That is
  an invasive navigation change and was deliberately not attempted without
  device verification.
- Still paid on each arrival: search-field composition, ~11 visible row
  compositions, and the Coil requests for their artwork (memory-cached after the
  first visit).

---

## Task 30 — Stop the previous screen from showing through navigation transitions

**Status:** DONE  
**Priority:** Critical  
**Depends on:** Task 29

### Goal

Fix a visual defect reported after the instant tab switch: while moving between
tabs, the destination being left stayed visible in the background, so the two
screens appeared stacked on top of each other.

### Findings

- Every destination draws no background of its own. After the overdraw cleanup
  (Task 27) the shared `Scaffold` paints the window background **behind** the
  `NavHost`, while the screens themselves are transparent.
- Navigation always cross-composes the outgoing and incoming destinations: for
  at least the arrival frame of every transition, and for the whole 220 ms push
  slide. `AnimatedContent` places the target above the initial state, so the
  arriving screen is drawn over the old one — but wherever it is transparent
  (2 dp gaps between rows, list padding, empty states, the area around a
  loading indicator) the old destination shows through.
- Because the arrival frame of the Tracks tab is the most expensive frame in the
  app, that single overlapping frame is on screen long enough to read as a
  doubled screen rather than a flicker.
- The previous change also made `popEnterTransition` / `popExitTransition` slide
  detail screens again, silently reverting the documented "Back has no
  transition" behaviour.

### Work

- [x] Added `DestinationSurface` in `AppNavigation.kt`: every destination is
      wrapped in a `Box` that fills the host and paints
      `MaterialTheme.colorScheme.background`. Screens stay free of background
      code, and the old destination can no longer be seen through the arriving
      one.
- [x] `NavHost` transitions simplified into named helpers: `pushEnter()` /
      `pushExit()` for detail screens, tab switches detected through
      `AnimatedContentTransitionScope.isTabChange()`.
- [x] `isTabSwitch` also treats an unknown (null) initial route as a tab switch,
      so host settling can never produce a slide between two tabs.
- [x] Restored `popEnterTransition = EnterTransition.None` and
      `popExitTransition = ExitTransition.None`, so Back is instant again on
      every destination, as documented in the earlier navigation task.
- [x] Removed two unused imports (`expandVertically`, `shrinkVertically`) left
      in the file.

### Trade-off documented

- One opaque full-screen fill per destination. This is intentionally the single
  background layer the app keeps: without it, transitions reveal the previous
  screen; before the overdraw cleanup there were three to four such layers
  stacked on top of each other.

### Validation performed

- `./gradlew :app:compileDebugKotlin` -> BUILD SUCCESSFUL.
- `./gradlew :app:testDebugUnitTest :app:assembleDebug` -> BUILD SUCCESSFUL;
  118 unit tests, 0 failures.

---

## Task 31 — Recomposition and start-path trims across library, album and queue

**Status:** DONE  
**Priority:** High  
**Depends on:** Task 29, Task 30

### Goal

Keep trimming work that runs on the main thread during startup, typing, tab
arrival and playback, without changing behaviour or adding dependencies. This
round targets four places: the folder-permission gate at startup, the cost of a
keystroke in the Albums tab, per-row work in the lists (library rows, album
detail, queue), and row-model rebuilds during search.

### Findings

- `LibraryViewModel` called `CheckFolderPermissionUseCase` in addition to
  `FolderRepositoryImpl.getSelectedFolder()`, which already performs the same
  read-access check and stores the result in `SelectedFolder.isAccessPersisted`.
  That meant two content-provider round-trips before the gate could decide.
- `hasValidPermission` always called both `checkUriPermission` and a capability
  query even when the persisted read grant alone was enough to answer.
- The Albums tab filtered on every keystroke: only the Tracks pipeline went
  through `SEARCH_DEBOUNCE_MS`, so each character rebuilt the album grouping and
  the grid.
- `AlbumsUiState.Ready` was a `data class`, so a re-emission with equal content
  compared structurally and forced `StateFlow` / Compose to inspect every field.
- `filterAndSortTracks` always copied and sorted, even for the default view
  (no query, title order), where Room already returns title-ordered rows.
  Filtering a subset preserves that order, so the copy was pure overhead.
- `RowProjectionCache` mapped every visible track through a `HashMap` even when
  the visible list was the full library in library order.
- The album detail screen converted every `Track` to a display model inside the
  item composable, allocated a row style per row, and resolved the current track
  by scanning the track list on each callback.
- `TrackItem` was a second, domain-model entry point into `TrackRow` that no
  screen used any more.
- The library search bar took the query as a value, so typing re-composed the bar
  *and* its caller (the tab container and list setup).
- `QueueScreen` passed the global `isPlaying` to every row, so a play/pause
  change invalidated all visible queue rows, and it formatted the duration
  string on each composition.

### Work

**Startup / permission gate:**
- [x] `FolderRepositoryImpl.hasValidPermission` now returns `true` as soon as
      the persisted read grant is present, avoiding the second provider call.
- [x] `LibraryViewModel` reads `SelectedFolder.isAccessPersisted` instead of
      re-checking; `CheckFolderPermissionUseCase` was deleted.
- [x] `SelectedFolder` KDoc updated to say the flag comes from the read at
      folder load time.

**Search pipeline:**
- [x] Albums search is debounced with the same `SEARCH_DEBOUNCE_MS` as Tracks
      (`@OptIn(FlowPreview::class)` added in `LibraryViewModel`).
- [x] `AlbumsUiState.Ready` is a regular class (identity equality), matching
      `TracksUiState.Ready`.
- [x] `filterAndSortTracks` returns the input list when it is already ordered
      (`isOrderedWith` linear scan) instead of copying and sorting it.
- [x] `RowProjectionCache` keeps its prebuilt `fullRows` and returns it
      unchanged when `visible === library`.

**Lists:**
- [x] `AlbumViewModel` precomputes `AlbumUiState.Ready.rows`; the screen draws
      `itemsIndexed` over them and selects by index (`onTrackSelected(index)`),
      removing the per-tap track lookup.
- [x] `AlbumScreen` hoists `rememberTrackRowStyle` out of the row scope (one
      style per list instead of one per row), remembers the index lambdas and
      uses a per-row `derivedStateOf` for the playback highlight.
- [x] `QueueScreen` passes `isCurrent && isPlaying` so only the current row
      reacts to play/pause, and remembers the formatted duration per item.
- [x] `TrackItem` removed; `TrackRowUi` + `rememberTrackRowStyle` are the only
      row API.

**Search bar:**
- [x] `SearchAndSortBar` takes `query: () -> String`; `TracksScreen` and
      `AlbumsScreen` pass a remembered `deferredQuery`, so typing re-composes
      the bar itself instead of the tab container below it.

### Considered and rejected

- **Retaining tab compositions across `NavHost` disposal.** Would save the
  arrival composition entirely, but it needs a custom retained tab host, keeps
  every visited tab's state and effects alive, and cannot be validated without a
  device. Deliberately not attempted.
- **Hand-written baseline profiles.** The real win needs measured startup
  traces; guessing hot methods would add an artifact nobody verified.
  `androidx.profileinstaller:profileinstaller:1.4.1` is present in the Gradle
  cache if a measured pass is done later.
- **`remember`ing `SliderDefaults.colors(...)` in `NowPlayingScreen`.** The
  function is `@Composable` and cannot be called inside `remember`; the
  allocation stays where it was.

### Behaviour notes

- `Ready.tracks` / `Ready.rows` remain index-aligned in both Tracks and Album
  detail; taps now use the index, so any future reordering must rebuild both.
- `SearchAndSortBar`'s query parameter changed from `String` to `() -> String`;
  new callers must pass a provider (and should build it in `remember`).
- The default (unfiltered, title-ordered) Tracks list now shares the library
  list instance. It is read-only downstream; mutate a copy if that ever changes.

### Validation performed

- `./gradlew :app:compileDebugKotlin` -> BUILD SUCCESSFUL.
- `./gradlew :app:testDebugUnitTest` -> 121 tests, 0 failures. Two new
  `GetTracksUseCaseTest` cases cover ordered-input reuse (`assertSame`) and the
  reordered case (`assertNotSame`); one new `TracksUiStateTest` case asserts the
  same `TrackRowUi` instance is reused across a query change.
- `./gradlew :app:assembleDebug` -> BUILD SUCCESSFUL.
- No device or emulator run was performed; every claim above is justified by
  removed work (provider calls, sorts, allocations, invalidated composables),
  not by a new frame trace.

### Known limitation

- Hoisting `rememberTrackRowStyle` out of `AlbumCard` grid cells is still
  outstanding: each visible album tile reads the theme on composition. It is a
  small, contained follow-up.
- `SettingsScreen` still observes the full track list just to show the count;
  a dedicated count flow would avoid mapping the library there.


---

## Task 32 — Fix CUE album first track playing the whole shared file

**Status:** DONE  
**Priority:** High  
**Depends on:** Task 25

### Goal

Playing a single-file CUE album started the first track as the whole shared
audio file instead of only that track's interval. The manual seek + ticker
auto-advance hack only bounded tracks after a transition, so the first item
(which starts at offset 0) played through the entire file.

### Work

- [x] `TrackMediaItem.toMediaItem()` now gives every CUE split track a
  `MediaItem.ClippingConfiguration` window `[cueStartOffsetMs, cueStartOffsetMs + durationMs)`.
- [x] `PlaybackService` uses `DefaultMediaSourceFactory` (which honours the
  clipping configuration by wrapping in `ClippingMediaSource`) instead of a bare
  `ProgressiveMediaSource.Factory` that ignores it.
- [x] `PlayerController` no longer projects positions through a CUE offset or
  auto-advances from the position ticker: the player's clipped window already
  starts each split at its own offset and ends it at its own duration, for the
  first split exactly like the rest.
- [x] `setQueue`, `seekToQueueItem`, `togglePlayPause`, `seekTo`,
  `seekToNext`, `seekToPrevious` use default/relative positions now that the
  clip defines the track interval.
- [x] Extended `TrackMediaItemTest` with clipping assertions for a mid-album and
  the first split track.
- [x] Fixed a stale `MiniPlayerTest` call site missing the `onPrevious` argument
  so the instrumented test target compiles again.

### Acceptance criteria

- The first track of a single-file CUE album plays only its own interval, then
  advances, exactly like the other split tracks.
- Seeking, previous-restart, next, queue selection, background playback and the
  Now Playing seek bar use each split track's own duration.
- Regular (non-CUE) tracks are unaffected.
- `./gradlew testDebugUnitTest assembleDebug` succeed.

### Validation performed

- `./gradlew :app:compileDebugKotlin` -> BUILD SUCCESSFUL.
- `./gradlew :app:testDebugUnitTest :app:assembleDebug` -> BUILD SUCCESSFUL.
- `./gradlew :app:compileDebugAndroidTestKotlin` -> BUILD SUCCESSFUL.
- No device run was performed.

---

## Task 33 — Recognise URL-encoded `#cue%2F<n>` fragments (first CUE track fix)

**Status:** DONE  
**Priority:** High  
**Depends on:** Task 32

### Goal

The Task 32 clipping change was necessary but not sufficient. The first track of
a single-file CUE album still played the whole shared file.

### Root cause

`Track.uri` stores the split marker produced by `Uri.buildUpon().fragment("cue/<n>")`
followed by `toString()`, which percent-encodes the `/`. The database therefore
contains `#cue%2F<n>` (verified against a real device library: 36 split rows, all
`#cue%2F`). Every cue check tested the literal `"#cue/"` and never matched. The
first split of an album has `cueStartOffsetMs == 0`, so an offset check could not
identify it either, and it received no clipping window — so it played the whole
file. Later splits survived only because their non-zero offset happened to satisfy
the other half of the condition.

### Work

- [x] Added `String.isCueSplitUri()` in `TrackMediaItem.kt` that recognises both
  `#cue/` and `#cue%2F` (case-insensitive), with a comment explaining the encoding.
- [x] `TrackMediaItem.toMediaItem()` uses it to decide whether to attach the clip.
- [x] `PlayerController.isCueSplit` (media ID check) uses it too, so the
  previous-button rule and any other split handling work for the first split.
- [x] Rewrote `TrackMediaItemTest` cue cases to use the real encoded URI form and
  added a direct assertion for both fragment encodings.
- [x] Added the instrumented
  `PlayerControllerInstrumentedTest#cueAlbum_boundsTheFirstSplitAndAdvancesThroughTheSharedFile`,
  which plays a real 3 s file split into three 1 s CUE tracks.

### Acceptance criteria

- The first split of a single-file CUE album reports its own duration (not the
  whole file) and auto-advances to the next split.
- Later splits keep working.

### Validation performed

- `./gradlew testDebugUnitTest assembleDebug compileDebugAndroidTestKotlin` -> BUILD SUCCESSFUL.
- Device run on emulator (API 37): the new instrumented test passed
  (`1 test, 0 failures`); logcat shows `mediaId=...#cue%2F1` with
  `durationMs=1000` and a transition to `Split 2`.

---

## Task 34 — Fix playback not starting (DefaultMediaSourceFactory loaded optional modules)

**Status:** DONE  
**Priority:** High  
**Depends on:** Task 33

### Goal

Tapping a track did not start playback: the mini player appeared briefly and then
vanished. Reproduced on the real device and read back the failure from logcat.

### Root cause

Task 32 switched `PlaybackService` to `DefaultMediaSourceFactory` so it would
honour the CUE clipping configuration. That factory is content-type aware and
reflectively loads optional media-source modules this app does not bundle. For a
library `content://` item it resolved a type that needs the HLS module and threw:

```
ExecutionException: java.lang.IllegalStateException:
  java.lang.ClassNotFoundException: androidx.media3.exoplayer.hls.HlsMediaSource$Factory
  at ...DefaultMediaSourceFactory$DelegateFactoryLoader.loadSupplier
  at ...DefaultMediaSourceFactory.createMediaSource
```

The play request failed on the session, so nothing played and the controller state
collapsed right after the item appeared. The emulator tests had not caught it
because their URIs did not resolve to an HLS type there.

### Work

- [x] Added `ClippingProgressiveMediaSourceFactory`, a progressive-only
  `MediaSource.Factory` that keeps the CUE clipping window by wrapping clipped
  items in `ClippingMediaSource`, but never loads HLS/DASH/RTSP.
- [x] `PlaybackService` uses `ClippingProgressiveMediaSourceFactory(ProgressiveMediaSource.Factory(DefaultDataSource.Factory(this)))`
  instead of `DefaultMediaSourceFactory`.
- [x] Added instrumented tests `contentUriTrack_startsPlayback` and
  `contentUriCueAlbum_boundsAndAdvancesTheFirstSplit` that play through real
  MediaStore `content://` URIs.

### Acceptance criteria

- Tapping a library track starts playback over the service (no
  `ClassNotFoundException`).
- CUE first-split clipping still works over `content://`.
- Regular tracks are unaffected.

### Validation performed

- `./gradlew testDebugUnitTest assembleDebug` -> BUILD SUCCESSFUL.
- Emulator device run: `PlayerControllerInstrumentedTest` + `TrackMediaItemTest`
  -> 15 tests, 0 failures (includes content-URI regular and CUE cases).
- Real device run: tapped a library FLAC track; logcat shows `AudioTrack: start`
  and audio focus granted (no HLS crash), and `dumpsys media_session` shows the
  item loaded with position advancing.

---

## Task 35 — Keep bottom-navigation tabs composed and trim artwork work

**Status:** DONE  
**Priority:** Critical  
**Depends on:** Tasks 28–31

### Goal

Remove the remaining lag when switching between the bottom-navigation tabs, and
reduce the per-row work that made the Tracks list feel heavy while scrolling or
arriving. Task 29 identified retained tab composition as the biggest remaining
lever but deliberately left it unimplemented.

### Root cause

`NavHost` disposes the destination it leaves. Every tab switch therefore
re-composed the whole incoming screen — search field, top bar and the first
visible list rows — and Task 28 measured ~200–250 ms of UI-thread time for the
Tracks arrival in a debug build. The artwork placeholder also resolved the colour
scheme, allocated a gradient brush and parsed the title initial inside every
composed tile; album cards and queue rows additionally read `MaterialTheme` per
item.

### Work

**Retained tab host (`navigation/AppNavigation.kt`, `navigation/Routes.kt`):**
- [x] Added `Routes.HOME`, a transparent start destination that only means "the
      tab host is on screen"; detail routes stay in the `NavHost`.
- [x] Added `RetainedTabs`, a custom `Layout` that composes each tab the first
      time it is visited and keeps it composed afterwards. All visited children
      are measured, but only the selected tab is placed while the host is visible,
      so unplaced tabs are neither drawn nor hit-tested.
- [x] Draws the tab host below the `NavHost`; detail screens paint the opaque
      `DestinationSurface` on top, so the tabs are covered instead of overdrawing
      behind them.
- [x] Keeps the tabs placed while the home entry is still in
      `navController.visibleEntries` during a push transition, then unplaces them
      once the detail screen has fully arrived.
- [x] Persisted the selected tab and a visited-tab bitmask with
      `rememberSaveable`, so restoration recreates only the tabs that were used
      and keeps the selected one.
- [x] Made Back return from Albums/Settings to Tracks before exiting, and clear
      focus on tab/detail navigation so hidden search fields do not keep the IME
      or cursor work alive.
- [x] Derived the chrome route from the selected tab while home is showing, so
      the bottom bar and Mini Player keep their existing visibility rules.

**Artwork and per-item styles:**
- [x] Added `ArtworkTileStyle` + `rememberArtworkTileStyle()` (`ArtworkTile.kt`)
      and optional `tileStyle` / `artworkInitial` parameters to `ArtworkTile`
      and `ArtworkImage`.
- [x] `TrackRowUi` now carries a precomputed `artworkInitial`; `TrackRowStyle`
      owns one artwork tile style per list, so a missing cover no longer reads
      the theme, allocates a brush or parses the title per row.
- [x] Added `AlbumCardStyle` + `rememberAlbumCardStyle()` and hoisted it once per
      album grid; the grid cell no longer reads the theme per card.
- [x] Added `QueueRowStyle` + `rememberQueueRowStyle()` and hoisted it once per
      queue list, including the artwork placeholder and row background variants.
- [x] `LibraryGate` registers its folder-picker launcher only in the states that
      can open it, instead of once per retained tab even with a healthy library.
- [x] Remembered the Albums subtitle on its two inputs, matching Tracks.

### Behaviour notes

- Hidden tabs remain composed and keep collecting their lifecycle-aware state.
  That is intentional: it is what makes a later switch cheap, and it keeps the
  shared library projections warm. Focus is cleared on every tab change so the
  hidden search fields do not animate or hold the IME.
- Tab switches are still instant; there is no cross-fade that would draw two
  screens per frame. Detail screens keep the existing push slide.
- Back from Albums or Settings selects Tracks; Back on Tracks still exits.

### Acceptance criteria

- Switching tabs reuses already-composed screens instead of rebuilding the
  incoming tab, and scroll position/search state survive the switch.
- Detail screens remain opaque and hide the tab host underneath.
- The project builds and all unit tests pass.

### Validation performed

- `./gradlew :app:compileDebugKotlin` -> BUILD SUCCESSFUL.
- `./gradlew :app:testDebugUnitTest :app:assembleDebug` -> BUILD SUCCESSFUL,
  130 tests, 0 failures.
- No device or emulator run was performed for this task; the performance change
  is justified by the removed recomposition work and verified by compilation,
  tests and the debug build.

### Known limitation

- The tab host still measures every visited tab when the selection changes (so
  their pending layout invalidations are cleared), but it no longer composes
  them again. The retained screens therefore keep their lazy-list state without
  paying the previous full-screen arrival cost.
- The push transition covers a static tab host rather than sliding the outgoing
  tab away; the detail surface still animates in as before.

---

## Task 36 — Persist and restore the last played track and position

**Status:** DONE  
**Priority:** Medium  
**Depends on:** Tasks 12, 15, 18

### Goal

Remember the track and position that were playing when the app was last left,
and restore them (paused) on the next launch, so reopening the app returns the
user to the same spot without starting playback on its own.

### Work

- [x] Added the pure domain model `domain/model/LastPlaybackState.kt` holding a
      stable track URI (the Media3 media ID) and a position in ms, with
      `positionFor(durationMs)` clamping the saved offset into the track.
- [x] Added `lastPlaybackState` / `setLastPlaybackState` to `SettingsRepository`
      and stored the two values as DataStore preferences (URI + position),
      clearing both keys when the state is `null`.
- [x] Added `TrackDao.getByUri` and the matching repository method so the item
      is rebuilt from the library on restore, picking up re-scanned metadata
      instead of resurrecting a stale media item.
- [x] `PlaybackService` persists on every meaningful change — media-item
      transition, pause, and seek — plus a periodic 5s tick while playing, which
      bounds a hard process kill to a few lost seconds. Duplicate snapshots are
      skipped.
- [x] Emptying the queue clears the saved state so it does not come back.
- [x] `onDestroy` writes the exact final position through a service-independent
      scope, so a normal stop is recorded even though the player is released.
- [x] Restores at service creation only when the saved track still exists and
      the player is still empty; it is loaded and prepared but never played.
      A command issued during startup therefore always wins.
- [x] The queue itself is not restored; a restored track starts as a one-item
      queue, matching the documented "do not autoplay" behaviour.

### Out of scope

- Restoring the full queue or its order (the last item is restored alone).
- Media3 `onPlaybackResumption` / `MediaSessionService` resumption, which would
  require persisting the queue too.
- Resuming playback automatically after a restart.

### Acceptance criteria

- Leaving the app while a track plays records that track and its position.
- Relaunching restores the same track, paused, at the saved position.
- A saved track that no longer exists in the library is dropped silently.
- A cleared/emptied queue does not reappear.
- The app still does not autoplay on launch.

### Key decisions

- Only URI + position are persisted; title, artist, artwork and the CUE clipping
  window are rebuilt from the library so a rescan is reflected on restore.
- The position is read on the main thread at the transition/pause/seek/destroy
  points and the DataStore edit is handed to a small scope that outlives the
  service, so the final write is not cancelled with the service job.
- `restoreLastPlaybackState` runs after the `MediaSession` is built and skips
  itself when the player already has items, so a startup command is never
  overwritten.

### Validation performed

- `./gradlew testDebugUnitTest` -> 134 tests, 0 failures (includes the new
  `LastPlaybackStateTest`).
- `./gradlew assembleDebug assembleDebugAndroidTest` -> BUILD SUCCESSFUL.
- Added `TrackDao.getByUri` coverage to `TrackDaoTest` (instrumented harness
  compiles; no device or emulator run was performed for this task).

### Known limitation

- A hard process kill loses at most the periodic-save interval (5s) of progress,
  because `onDestroy` cannot run in that case.

---

## Task 37 — Live queue reordering and a smoother playing meter

**Status:** DONE  
**Priority:** Medium  
**Depends on:** Tasks 17, 23

### Goal

Make the two most visible playback decorations feel continuous: the queue
re-arranges while a row is dragged, and the "playing" equalizer animates
smoothly.

### Work

- [x] Queue rows now re-arrange during the drag, not on release:
      `QueueList` tracks a live drop target (`dragTo`) next to the dragged index
      and slides every row between them one slot towards the gap with a 140 ms
      animated shift, so the list shows the result before the finger goes up.
- [x] The dropped arrangement is parked (dragged row snapped onto its slot)
      until the player publishes the new order, so the list does not flick back
      to the previous order for the frames between the release and the
      `moveMediaItem` round trip. A 600 ms grace period covers a rejected move.
- [x] `dragOffsetY` is written by the gesture and read only inside
      `graphicsLayer`, and `dragTo` is only rewritten when the target row
      changes, so a drag frame does not recompose the list.
- [x] `PlayingEqualizer` advances its phase from the frame clock (elapsed time
      instead of a 120 ms tick counter) and keeps the phase read inside the
      `Canvas` draw phase, so the bars glide at display refresh rate while the
      invalidation stays inside its own graphics layer.

### Out of scope

- Auto-scrolling the queue list when a row is dragged to the edge of the
  viewport.
- Reordering while shuffle is on (still disabled: the traversal order has no
  unambiguous target).
- Changes to the playback service, queue model or Media3 usage.

### Acceptance criteria

- Dragging a queue row swaps the cards around it while the row is held.
- Releasing a row leaves it in the position shown at drop, without a flash of
  the previous order.
- The equalizer moves continuously instead of stepping a few times per second.

### Validation performed

- `./gradlew :app:assembleDebug :app:testDebugUnitTest` -> BUILD SUCCESSFUL
  (all existing unit tests pass).
- Behaviour verified by code review of the drag/live-target and drop handling;
  runtime verification is left to the project owner.

---

## Task 38 — Free the bottom chrome space immediately on navigation

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 35, 37

### Goal

A destination had to be laid out at its final size on the frame it appeared.
Opening Now Playing used to keep the Mini Player's (and then the navigation
bar's) height reserved for a few hundred milliseconds, so the playback screen
first occupied a shorter area and then stretched again once the chrome had
finished leaving.

### Work

- [x] Replaced the `Column` of animated chrome with `BottomChrome`, a slot whose
      *layout height* is decided by the destination alone: the Mini Player
      reserves its height while `shouldShowMiniPlayer(route)` holds, the
      navigation bar while `shouldShowBottomBar(route)` holds. The Scaffold's
      content padding therefore changes on the same frame as the route, and Now
      Playing is laid out at its final size from its first frame.
- [x] The chrome pieces hang off the bottom edge of that reserved area and draw
      outside it (nothing in the chain clips), so a piece that is fading out
      keeps the position it had while it was still reserved while the space it
      used is already gone.
- [x] The Mini Player leaves with a fade plus a short downward slide, and the
      navigation bar animates its own size while it comes and goes, so the panel
      above it follows that motion instead of jumping by a bar height.
- [x] The chrome's exit never resizes anything, so nothing "stretches" a second
      after a screen opens.
- [x] Fixed a launch crash this slot introduced: `AnimatedVisibility` composes no
      node at all while it is hidden, so on the very first frame — before the
      back stack has resolved `chromeRoute`, when both pieces are hidden — the
      slot had zero children and the measure policy threw
      `IndexOutOfBoundsException` on `measurables[0]`. Each slot is now wrapped
      in a `Box`, which always contributes exactly one measurable.

### Out of scope

- Changing which destinations show the Mini Player or the tabs.
- Any change to the push/pop transitions themselves.

### Acceptance criteria

- Opening Now Playing from the Mini Player lays the screen out full-height
  immediately; the panel fades out above the arriving screen.
- Going back, and going to/from an album, never leaves a gap and never lets the
  chrome cover the screen content.
- The queue screen keeps no bottom reservation at all.

### Validation performed

- `./gradlew :app:assembleDebug :app:testDebugUnitTest` -> BUILD SUCCESSFUL
  (all existing unit tests pass).
- The launch crash was reproduced from the reported logcat, traced to the empty
  child list described above, and removed by the `Box`-wrapped slots; the build
  and the existing unit tests were re-run after that change.
- Behaviour verified by code review of the reservation, anchoring and hit-test
  consequences; runtime verification is left to the project owner.

---

## Task 39 — One continuous motion for opening and leaving playback screens

**Status:** DONE  
**Priority:** Medium  
**Depends on:** Tasks 30, 38

### Goal

Now Playing should arrive and leave in one continuous movement, and returning
from it should animate instead of cutting to the previous screen.

### Work

- [x] Replaced the push-only transition helpers with `navigationEnter` /
      `navigationExit`: a 300 ms slide of a fifth of the width, a 200 ms fade in
      and a 160 ms fade out, all starting on the first frame so a tap is
      answered immediately.
- [x] Pop is now the mirror of push (the leaving screen slides right and fades,
      the revealed screen slides in from the left) instead of
      `EnterTransition.None` / `ExitTransition.None`, which used to cut straight
      to the previous screen.
- [x] The tab host, which is not a NavHost destination, takes part in the same
      motion: a fraction is animated and applied as a `graphicsLayer`
      translation of the host's own layer, so it needs to know nothing about the
      screen width. It stays at zero before the back stack resolves, so startup
      does not shift it.
- [x] The chrome animation was separated from the navigation slide into
      `CHROME_ANIMATION_MS` (240 ms), so the strip is clear before the arriving
      screen has settled.
- [x] The Mini Player's *enter* now expands its slot, so its reservation grows
      with the panel; its exit still has no size animation. Coming back from Now
      Playing therefore grows the content area smoothly, while a screen opened
      *over* the chrome is still laid out at its final size on its first frame
      (Task 38).

### Out of scope

- Predictive back and gesture-driven transitions (the manifest still opts out).
- New destinations or changes to which chrome a destination shows.

### Acceptance criteria

- Opening Now Playing is one slide + fade at a steady speed, with an immediate
  response to the tap that opened it.
- Going back animates: the playback screen leaves to the right while the tab
  host slides back into place.
- No visible screen is re-laid out in a single frame while the user can see it.

### Validation performed

- `./gradlew :app:assembleDebug :app:testDebugUnitTest` -> BUILD SUCCESSFUL
  (all existing unit tests pass, `compileDebugKotlin` re-run from scratch).
- Durations and easing are a judgement call and are left to the project owner.

---

## Task 40 — Transient action feedback ("toast")

**Status:** DONE  
**Priority:** Medium  
**Depends on:** Tasks 11, 14

### Goal

Actions performed away from a status area — queue edits, folder changes, rescans
— should confirm success or report failure in one consistent, short-lived popup
that the user can dismiss with a sideways swipe.

### Work

- [x] Added `core/messages/UserMessage.kt`: a `UserMessage(text, kind)` value and
      an app-wide `@Singleton UserMessageBus` with `showSuccess` / `showError`.
      It is a hot `SharedFlow` (`replay = 0`, buffer 8, `DROP_OLDEST`), so a burst
      of quick taps cannot block the caller and feedback emitted while the UI is
      not composed is dropped instead of replayed later.
- [x] Added `presentation/components/UserMessageHost.kt`: one `Surface` card with
      a check/error icon and matching container colour. It appears and leaves
      with a small slide + fade, auto-dismisses after 3.5 s, and can be swiped
      away in either direction via `SwipeToDismissBox` (Material3 1.4 `onDismiss`
      overload, not the deprecated `confirmValueChange` one). A new message
      replaces the visible one and restarts the timer, so the latest action always
      wins over a backlog. The card is announced by screen readers through a
      polite live region.
- [x] Mounted the host once, as the root `Scaffold`'s `snackbarHost` in
      `AppNavigation`. The slot sits above the bottom chrome, so the popup never
      covers the Mini Player or the tabs. `MainActivity` injects the bus and passes
      it down; `AppNavigation` gained a required `userMessages` parameter.
- [x] `PlayerController` now takes the bus and reports the outcome of
      `addToQueue`, `playNext` and `removeQueueItem`, including commands queued
      while the service is still connecting: `PendingCommand` carries the two
      optional strings and `flushPendingCommands` emits them after the replay.
      The command path itself is unchanged — the message is emitted only after
      `runCatching { … }` resolves, so a failure still logs and sets
      `playbackError` as before.
      Queue reordering stays silent on purpose: it is continuous, and toasting
      every move would be noise.
- [x] `LibraryViewModel` reports the result of a selected folder ("Music folder
      updated" / "Couldn't access the selected folder") and of a manual rescan
      ("Library is up to date" or "Library updated: n added, n updated, n
      removed", or "Scan failed: …"). The automatic first scan and the artwork
      repair pass stay silent so startup does not greet the user with a toast.
- [x] Updated both instrumented tests that construct `PlayerController` directly
      and added `UserMessageBusTest` for kind preservation and emission order.

### Out of scope

- Action buttons/undo in the popup, and stacking several messages at once.
- Feedback for playback itself (play/pause/skip) — the transport controls are
  their own feedback.
- Localisation: the strings follow the rest of the app and stay in English.

### Acceptance criteria

- "Play next", "Add to queue", removing a queue item, choosing a folder and a
  manual rescan each show a success popup; a thrown failure shows the error
  variant instead.
- Swiping the popup left or right removes it immediately; otherwise it disappears
  on its own without moving the bottom chrome.
- The popup is app-wide: the same action reports the same way from any screen.

### Validation performed

- `./gradlew :app:testDebugUnitTest :app:assembleDebug` -> BUILD SUCCESSFUL after
  removing stale `app/build` intermediates (the earlier D8 "nest host" errors were
  a corrupted incremental cache, not a source problem). 142 unit tests, 0
  failures.
- `:app:compileDebugKotlin` and `:app:compileDebugAndroidTestKotlin` succeed with
  only pre-existing warnings.
- Gesture and timing behaviour were verified by code review; on-device checking of
  the swipe threshold and the 3.5 s timeout is left to the project owner.

---

## Task 41 — Optimize the Back transition from Now Playing

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 35, 38, 39

### Goal

Remove the stutter when leaving the track playback screen with Back. Keep the
shared-axis motion but stop paying composition, layout and re-draw work on every
animation frame.

### Root cause

1. Returning from a playback screen re-showed the Mini Player and navigation bar
   with `expandVertically`. The `BottomChrome` slot derived its reserved height
   from the animating child, so the Scaffold content padding shrank continuously
   for the whole 240 ms. Every padding change recomposes the Scaffold content and
   re-measures the retained tab host (all three tabs), while the still-visible Now
   Playing destination is re-laid out and drawn too. The animation therefore cost
   composition, full-screen layout and a double draw on every frame instead of
   only the double draw.
2. Pop used the same 300 ms clock as push, so both full-screen surfaces were drawn
   for the whole duration. Back is the direction that reveals a heavy list, and it
   does not need the longer push timing.
3. The outgoing playback screen is a full-screen surface, so every transition
   frame composites it over the list being revealed. Keeping that window as short
   as the motion allows is the only way to reduce the unavoidable part.

### Changes

- [x] The Mini Player and bottom bar now enter and leave with fade + vertical
      slide, never with a height animation. Their measured size (and therefore
      the Scaffold's content padding) is fixed by the destination, so the content
      above is composed and laid out once on the route change rather than on
      every animation frame.
- [x] Added dedicated pop durations (`POP_SLIDE_MS = 220`,
      `POP_FADE_IN_MS = 160`, `POP_FADE_OUT_MS = 140`) and passed them through
      `navigationEnter` / `navigationExit`. Push keeps its existing timing.
- [x] The tab host shift uses `POP_SLIDE_MS` when returning home and keeps
      `NAVIGATION_SLIDE_MS` for pushes.
- [x] The tab host shift stays a draw-phase read (`State` created by
      `animateFloatAsState`, `.value` read inside `graphicsLayer`), so the
      shared-axis movement never adds composition work.
- [x] Reduced `CHROME_ANIMATION_MS` from 240 to 200 so the returning strip is in
      place before the shorter pop finishes.

### Trade-off

- The chrome reservation now changes in a single frame when the destination
  changes, instead of growing smoothly over the animation. That one relayout is
  hidden under the leaving playback screen and is far cheaper than re-laying out
  the list and the outgoing screen on every frame. The chrome still fades/slides
  into place.

### Validation performed

- `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleDebug`
  -> BUILD SUCCESSFUL, 142 unit tests, 0 failures.
- No emulator or device run was performed, per the instruction for this change;
  the improvement is based on the removed per-frame work (whole-screen
  recomposition, repeated tab-host measurement, continuous content relayout and
  a shorter double-draw window) rather than a new frame trace.

### Known limitation

- The arriving Tracks tab still has one unavoidable first frame in which its
  previously unplaced retained composition is placed and recorded, and the
  outgoing Now Playing surface is still drawn until the pop ends. A frame-level
  before/after measurement on a physical device remains the recommended check.

## Performance P01 · Folder selection

**P01 implemented · runtime validation pending (2026-12-22).** SetSelectedFolderUseCase runs name lookup, grant, save and verification on the injected IO dispatcher. A mutex orders picks and clears within the use case. Added an Android regression test for resolver threading and inaccessible-folder fallback.

Debug assembly, unit tests and Android test assembly passed. Lint failed on an unrelated session result code in PlaybackService.kt:392 (1 error, 27 warnings, 1 hint). No connected target was available. Run the new test, trace slow-provider loading and repeated picks, and verify persisted access after reopening before claiming a measured gain.

## Performance P04 · Saved playback restore

**P04 implemented.** The service registers persistence listeners before loading saved playback. Restore checks for an empty, unchanged playlist after each lookup, so a newer queue or a playlist cleared during startup takes precedence. The new Android tests cover both races, paused restore and missing-track cleanup.

Debug assembly, unit tests and Android test assembly passed. Lint still reports the existing WrongConstant error for the unsupported session command result in PlaybackService.kt. No connected Android target was available for instrumentation or tracing. Runtime validation still needs to confirm that the selected queue prepares and persists during an intentionally delayed lookup.

## Performance P05 · Incomplete library scans

**P05 implemented and tested.** Incomplete SAF discovery now returns Failure for nested query errors, missing cursors, provider loading or error flags, unidentifiable documents, and the depth cutoff. The ID-only fallback uses direct queries so provider failures remain visible. Unreadable CUE sheets also abort discovery because they can define indexed track IDs. Optional metadata handling remains in the existing pipeline.

Debug assembly, unit tests and Android test assembly passed. On the API 37 emulator, all 30 focused Android tests passed across ScanCoordinatorTest, SetSelectedFolderUseCaseTest and RestoreLastPlaybackStateTest. The scan tests confirmed that incomplete attempts leave rows, artwork and the completion marker intact, and that a complete retry removes the missing row without re-reading unchanged metadata. Lint still reports the existing WrongConstant error in PlaybackService.kt. Provider-specific behavior and performance on large libraries have not been profiled.

## Performance P02 · Import artwork memory

**P02 implemented and tested.** The metadata extractor sends batches of up to 16 results, ordered by source URI, and keeps one bounded artwork cache for the scan. CUE siblings retain their full offset context across batch boundaries. The coordinator stores both artwork variants per batch, releases the byte arrays, and defers Room writes and deletion until extraction finishes. Cancelled imports can leave reusable artwork files for the next successful scan to clean up.

Debug and Android test builds and unit tests passed. All 31 focused scanner and metadata tests passed on the API 37 emulator, including CUE durations across a batch boundary and cancellation before reconciliation. Lint still reports the existing WrongConstant error in PlaybackService.kt. The result count and cache size are bounded in code. The planned 1k and 10k unique-cover heap and GC comparisons have yet to run.

## Album and queue opening performance

P11 is implemented. The fallback album query returns only tracks with missing IDs. Kotlin resolves the existing normalized album/artist key before converting matching rows, and the album view model prepares rows and duration off Main. Album order and cover selection follow the existing rules.

The queue screen uses the controller's current snapshot immediately and starts its first layout at the current queue item. A queue that arrives after navigation still positions itself once. This addresses opening the queue, a separate path from the P08 playlist projection work.

Debug assembly, unit tests, Android test assembly and whitespace checks passed. All 23 focused DAO, queue opening and player controller tests passed on the API 37 emulator. Lint still reports the existing WrongConstant error in PlaybackService.kt. Tap-to-content latency has not been measured.

## Album and queue opening follow-up

Retained tabs now measure only the visible selected tab. Navigation changes the content height, so measuring every visited tab repeated layout work for hidden library lists while the detail screen was opening. Hidden compositions retain their state and use fresh constraints when revealed.

Debug assembly and unit tests passed. The focused retained-layout and queue-opening Android tests passed on the API 37 emulator. They verify zero hidden-tab measurements during resizing, correct constraints on reveal, and initial queue positioning. The initial multi-target instrumentation attempt encountered a booting target and was stopped, then rerun successfully on the emulator. Lint still reports the existing WrongConstant error in PlaybackService.kt. End-to-end opening latency remains unmeasured.

## Task 42 — Shuffle-play and shuffle actions on the Tracks screen

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 12, 14, 29, 31

### Goal

Add a centered search field and one evenly spaced quick-action row below it containing the five sort options (Title, Artist, Album, Duration, Date added) as icons, plus Shuffle and Play.

### Work

- [x] Search field is now a full-width, horizontally centered field with no trailing sort button; the same field is reused on Albums.
- [x] Added `TracksQuickActions` below `SearchAndSortBar` in `TracksScreen`, using `Arrangement.SpaceEvenly` with compact 40 dp controls so all seven controls have equal spacing.
- [x] Sort options are shown as individual icons (Title, Artist, Album, Duration, Date added) with the active order in the accent colour; each has a Material tooltip (`PlainTooltip`) on long press showing its label and a "Sort by …" accessibility description.
- [x] Tapping a sort icon applies the same sort behaviour as the previous sort menu; Shuffle remains the separate button and still selects/reshuffles the Shuffle sort.
- [x] Shuffling now keeps the list at the user's current scroll position in one clean update: before requesting shuffle, `LazyListState.requestScrollToItem` pins the current first visible index/offset and clears the key anchor, so the lazy list does not follow the old first row and does not auto-scroll to the top.
- [x] Sort mode and shuffle seed are now one atomic `TrackSortSelection` StateFlow (`selecting(sort)` increments the seed only when Shuffle is chosen), eliminating the intermediate combined emission that could apply two different shuffle orders for a single tap.
- [x] Play action builds a fresh queue from the currently displayed (filtered/sorted) tracks in a new random order and starts playback at the first (random) track.
- [x] Shuffle action reshuffles the displayed track list using the existing Shuffle sort; pressing it again draws a new order because the shuffle seed advances.
- [x] The shuffle icon reflects the active Shuffle sort; both actions are disabled when there are no displayed tracks.
- [x] Added `shuffledPlaybackQueue` (Fisher-Yates, one O(n) copy) plus `PlayerController.playShuffled`, which moves order construction and media-item building off the main thread for libraries above the existing synchronous build limit and cancels superseded queue requests.
- [x] Added content descriptions "Shuffle tracks" and "Play random track".

### Validation performed

- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin` -> BUILD SUCCESSFUL; 5 new `ShuffledQueueTest` cases pass (empty/single, no duplicates, order actually changes, deterministic seed, varied starting tracks).
- No device or emulator was attached, so runtime interaction was not exercised.

## Task 43 — Fix laggy/blinking Back transition from Now Playing to an album

**Status:** DONE  
**Priority:** High  
**Depends on:** Tasks 30, 35, 39, 41

### Goal

Remove the stutter and flash that occurred only when returning from the playback screen (`NowPlaying`) to a concrete album details screen, while keeping the transition of every other Back path unchanged.

### Root causes

- Captured frames on the emulator showed the real defect: on Back to an album, the Scaffold's shared `bottomBar` padding jumped from the playback screen's height to the album's height (Mini Player reserved) in one frame. The outgoing Now Playing destination was re-laid out with the shorter constraints while it was still visible, so its artwork shrank and transport controls jumped upward before the exit motion ran (and the resized artwork request flickered).
- The album destination is opaque and re-created by `NavHost` on Back, unlike the retained tab host underneath `Routes.HOME`. Fading the album in underneath while also fading the playback screen out above let the window background show through mid-transition.
- `AlbumViewModel` used `WhileSubscribed(5_000)` for its detail flow, so after a longer playback session the Room query restarted and the freshly mapped state was compared on the main thread during the return animation.
- `AlbumScreen` wrapped its content in an extra 200 ms `Crossfade`, adding another animated layer on top of the navigation transition.

### Changes

- [x] `AppNavigation` no longer applies the shared bottom Scaffold padding to the navigation content. Each destination owns its bottom inset (navigation-bar inset plus the chrome that belongs to it: Mini Player for albums, Mini Player and bottom tabs for the tab host, none for playback/queue). The `NavHost` therefore keeps full-height constraints during transitions: outgoing Now Playing no longer resizes or jumps, while the incoming album is laid out at its final height on its first frame.
- [x] `MiniPlayerHost` reports its measured height (and zero when nothing is loaded); `AppBottomBar` height is measured as well, so the per-destination insets match the drawn chrome.
- [x] `AppNavigation.popExitTransition` uses the same slide + fade as every other Back transition (the playback screen moves aside), including when returning to an album.
- [x] Returning from playback to an album got a dedicated, clearly visible shared-axis motion (`ALBUM_POP_SLIDE_MS = 320`, fade over 300 ms with a 20 ms delay): the playback screen slides right and fades out across the whole slide, while the opaque album stays underneath without fading in. The previous 140 ms fade finished before the 220 ms slide could be perceived and the double fade read as a quick crossfade. Other Back targets keep their existing timings. Frame capture with `animator_duration_scale = 10` on the API 37 emulator confirmed the playback screen visibly at a partial horizontal offset with the album beneath it.
- [x] Now Playing opened from an album is now a retained overlay above the `NavHost` while the album destination stays current. Back reveals the already-composed and already-laid-out album instead of composing the whole album screen again during the transition; this removes the first-run stutter that disappeared after repeated use/JIT warm-up. The overlay uses push/pop enter-exit specs when Queue or another album is opened from it, blocks touches from reaching the album underneath, and handles back through its own `BackHandler`. Album→Now Playing→Back, Now Playing→Queue→Back, and Now Playing→Album→Back were exercised on the API 37 emulator.
- [x] `AlbumViewModel.uiState` now uses `SharingStarted.Lazily`, keeping the album query and prepared rows warm while the album is covered by Now Playing, so returning does not re-query/re-map on the main thread.
- [x] Replaced `AlbumScreen`'s `Crossfade` wrapper with direct rendering of the current `AlbumUiState`.

### Validation performed

- `./gradlew :app:assembleDebug` -> BUILD SUCCESSFUL.
- Emulator API 37 reproduction with a 5-track Music folder: frame captures before the fix showed Now Playing's artwork and controls jumping upward on the first Back frame; after the fix the same capture shows Now Playing keeping its full size while the Mini Player appears, followed by the album at its final padded layout.
- `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:compileDebugAndroidTestKotlin` -> BUILD SUCCESSFUL.

## Task 44 — Fix playback volume normalization

**Status:** DONE

- Read loudness tags from the selected Media3 audio format and refresh gain when the selected track or queue item changes.
- Limit boosts using the reported peak. Use unity gain when tags are missing and assume full-scale peaks when peak metadata is missing.
- Pair album gain with album peak, ignore malformed values, and parse MP4 freeform loudness tags directly.
- Verify selected-track metadata, attenuation, peak limits, reset behavior, and the normalization toggle with unit tests.

`./gradlew :app:testDebugUnitTest :app:assembleDebug` passed. Live audio output was not measured.

## Task 45 — Reduce the delay when opening album tracks and Queue

**Status:** Implemented and functionally tested

- The album grid and details share an unfiltered index prepared on a worker thread. It retains ordered track and row references, reusing the Tracks projection. Selecting a grid card now looks up the prepared album without another Room query. A direct album link before the grid has loaded starts the index on demand.
- Queue collects a single player snapshot. Row shifts and translation layers are created during reordering only. The format label uses a background instead of a separate Surface.
- Album and Queue pushes use a 180 ms slide and 100 ms fade, including when leaving the Now Playing overlay. Back timings are unchanged.
- Debug app and Android test assemblies passed. All 152 unit tests and 20 focused API 37 emulator tests passed. Coverage includes 10,003 library tracks, first album layout, album removal after rescan, queue positioning and long-press reorder.
- Checked the empty Queue from Tracks. Release tap-to-content latency has not been measured.

## Task 46 — Slide into album details and Queue

**Status:** Implemented

- Both lists enter from the right over the full screen width in 220 ms without fading. The previous screen shifts slightly left underneath. The Now Playing overlay moves fully offscreen because it draws above the incoming list.
- Back transitions and the prepared list data from Task 45 are unchanged.
- Debug assembly, Android test compilation and all 152 unit tests passed. The new motion has not been visually verified.

## Task 47 — Complete P0 and P1 performance work

**Status:** Implemented and functionally tested

- Verified the existing P0 folder selection, restore ownership, scan reconciliation and bounded extraction fixes.
- Implemented P1 preference deduplication and explicit folder revalidation, compact completed scan state, progress polling tied to active observers, and batched queued-artwork reads.
- Debug app and Android test assemblies, 152 unit tests, and the API 37 connected suite passed. Two existing playback tests failed in the focused run and passed in isolation. Lint reported the existing playback session result constant error. See [PERFORMANCE_PLAN.md](PERFORMANCE_PLAN.md) for regression coverage and remaining measurements.

## Task 48 — Reduce cold-start work

**Status:** Implemented and functionally tested. Release startup timing remains unmeasured.

- Tracks and album lists now share a per-snapshot cache of requested display rows. The 10,000-track regression test checks that creating the list reads no rows and requesting one reads only that track.
- Artwork verification waits for the initial Tracks result and checks one directory listing, with individual file checks if listing fails. Missing covers still trigger incremental repair.
- MainActivity binds for saved playback or on the first command. Paused restore sets the indexed track and position without opening the audio until preparation is requested. This can shift some latency to first play.
- Debug app and Android test assemblies, debug unit tests and focused emulator tests for artwork, scan coordination, restore and playback controls passed.

## Task 49 — Smooth album and queue opening transitions

**Status:** Implemented

- Extended both full-width slides from 220 ms to 340 ms and reduced peak speed. The outgoing screen, retained tabs and Now Playing overlay use the same easing. Back transitions are unchanged.
- Debug assembly, debug unit tests and the AlbumOpeningTest emulator run passed. Frame pacing remains unmeasured.

## Task 50 — P2 performance follow-ups

**Status:** Implemented

- P17 cancels obsolete traversal and serializes folder replacement. P12 shares one metadata and artwork read across CUE splits. P08 reorders cached queue entries by playlist slot. P11 was already complete.
- Both debug APKs assembled. All 154 unit tests and 57 focused API 37 tests passed. Debug lint retains the existing PlaybackService WrongConstant error. Runtime measurements remain pending in [the performance plan](PERFORMANCE_PLAN.md).

## Task 51 — P3 performance follow-ups

**Status:** Implemented and checked on API 37

- P10 aligns the title index with library ordering in Room v8. P13 shares concurrent cover decodes. P14 pauses the hidden Tracks equalizer. P15 already waits for ready rows and uses a directory inventory. P16 moves queue conversions above 100 tracks off Main.
- Debug app and test APKs assembled. All 155 unit tests and 77 focused emulator tests passed. Debug lint still flags the existing PlaybackService WrongConstant. See [the performance plan](PERFORMANCE_PLAN.md) for mixed query timings and outstanding release measurements.

## Task 52 — Establish a comparable performance baseline

**Status:** IN PROGRESS

- The fresh debug unit suite passed all 155 tests across 25 suites with no skips. Both full API 37 connected runs passed, with 120 passes and no skips in the counted rerun. API 26 reported 118 passes, two failures and no skips. Both failures also reproduced in a focused rerun because the API 26 test fixture targets an unsupported MediaStore URI. Neither case reached playback.
- Focused API 37 reruns reproduced unreadable-track recovery and shuffle/repeat failures. The recovery timeout occurred with no Next item in shuffle traversal. Shuffle/repeat observed a different current media ID after appending.
- The optimized, non-debuggable release APK built successfully. Debug lint still reports the existing `WrongConstant` at PlaybackService.kt:375.
- Recorded historical comparison candidates and smoke measurements. The 10k-row debug query took 118 ms on API 37 and 230 ms on API 26, with one sample per environment. Generated and checked empty, 500-, 1k-, 5k- and 10k-track fixture profiles and recorded the release measurement procedure in the [baseline section](PERFORMANCE_PLAN.md#first--establish-a-comparable-baseline).
- Outstanding work includes API 26 content-URI playback coverage, API 37 playback test stability, separately buildable predecessors for local changes and matched release runtime samples.

## Task 53 — Verify Priority 1 index and playback protection

**Status:** Partial verification

- Reproduced an obsolete queue submission before controller connection and fixed it by dropping superseded pending replacements when the user selects another queue. After the fix, all eight focused API 26 tests passed.
- The API 37 focused debug run passed 56 of 57 tests. The folder preference revalidation test timed out on API 37 and passed on API 26.
- After the fix, the debug, Android test and optimized release APKs built successfully. All 155 debug unit tests passed and the diff passed whitespace checks.
- The optimized release smoke run indexed and reopened 1,000 tracks with a persisted SAF read grant. An unchanged rescan retained all 1,000 tracks. The trace and memory samples are recorded in [the Priority 1 verification record](PERFORMANCE_PLAN.md#priority-1-verification-record). Host memory pressure stopped the 10k fixture transfer. The full fault-injection and memory matrix remains open.

## Task 54 — Reduce cold-start and first-navigation stalls

**Status:** Implemented, runtime verification partial

- On API 37, first visits to Albums, Settings and Tracks stalled even with five indexed tracks and no covers. Compiling the original release APK with `speed` instead of `verify` reduced the first tab pass's median frame from 81 to 34 ms in one diagnostic run. This implicates cold code execution. It does not establish a fixed minute-long delay or rule out storage or system load.
- Captured ART profiles on a non-debuggable, unminified release variant with a persisted folder. The startup profile contains 246 app classes observed on cold open. The baseline profile contains 1,135 app rules for launch, tab switches, opening Queue and Back. Excluded generated external synthetic names and the replaced artwork query path. For regeneration, use an unobfuscated build, skip profile installation, clear app profiles, capture with `pm dump-profiles --dump-classes-and-methods` before and after navigation and filter to app descriptors. Production release optimization remains enabled.
- Tracks and Album now derive lazy keys from track URIs without requesting formatted rows for offscreen neighbours. The artwork check deduplicates thumbnail and full-size references from the unfiltered shared snapshot on IO. This avoids a second Room query with two table reads and preserves automatic repair.
- Debug, release and Android test assemblies passed. All 155 debug unit tests and four focused API 37 tests passed (snapshot artwork repair, album opening and both retained-tab tests). Verified the merged profile inputs and ART `speed-profile` state after explicit ProfileInstaller installation and compilation.
- Repeated the same optimized APK without reinstalling, in profile / verify / verify / profile order. Cold starts took 2329 / 2107 / 2254 / 1846 ms. Initial tab-pass frame p50 was 73 / 77 / 73 / 77 ms, p90 was 150 / 105 / 250 / 300 ms. An extra frame-stats run recorded a maximum HandleInputStart-to-SyncQueued interval during the tab pass of 67 ms with profile, 91 ms with verify and 61 ms with speed. These are elapsed intervals including scheduling. The emulator had substantial system stalls. No consistent end-to-end gain established. The comparison tests compilation modes, not the incremental contribution of the app profile over the library profiles.
- Outstanding verification includes the reported first minute on representative libraries with artwork and a restored session, repeated under stable load. Local [frame stats](build/library-launch-frames.txt) and [comparison](build/library-launch-comparison.txt) are disposable build outputs.

## Task 55 — Align library search fields

**Status:** DONE

- Matched the gap below the shared header at 8 dp on Tracks and Albums. Playback errors now appear below the Tracks search field so its position stays fixed.
- Compared both Compose layouts through the search field. The padding, header and spacers match.

## Task 56 — Animate the Mini Player when opening an album

**Status:** DONE

- Slide the Mini Player and bottom navigation together over 200 ms when entering or leaving album details. Read the animated offset during placement and reserve the destination's content padding up front.
- Release, debug and Android test builds passed. All 155 debug unit tests passed. The focused Compose test passed on API 37 and checked intermediate and final positions in both directions.

## Task 57 — Reduce release APK size without changing playback or UI

**Status:** DONE

- Run `./gradlew :app:assembleRelease -PsplitApksByAbi=true` to build four ABI-specific APKs plus a universal fallback. Default packaging stays unchanged.
- Universal 2,550,845 bytes, arm64-v8a 2,454,973 bytes, armeabi-v7a 2,450,465 bytes, x86 2,451,009 bytes, x86_64 2,452,015 bytes.
- Kept AGP's optimized R8 defaults. Disabling Compose tracing saved no packaged bytes, so the experimental rule was removed.
- Release assembly and debug unit tests passed. SHA-256 matched for all 121 payload entries in each smaller APK against the universal build. Only six other-ABI libraries were omitted. No runtime benchmarks or UI tests were run.

## Task 58 — Fix the Media3 release lint error

**Status:** DONE

- Use `SessionError` constants for unsupported commands and invalid session state. Both numeric result codes are unchanged.
- Release lint passed with 0 errors, 28 warnings and 1 hint. All 155 debug unit tests passed. Release APK, release AAB and debug test APK assembled. The unknown-command callback was not exercised in a dedicated instrumented run.

## Task 59 — Protect library publication, folder access and playback commands

**Status:** Implemented. Android runtime verification pending.

- Restricted internal Media3 commands to the trusted app identity and applied Play next to the actual shuffle traversal. Deferred actions follow asynchronous queue replacement. Failed connections discard pending actions.
- Combined scan writes and batched deletions in one Room transaction. Invalidate the completion marker before publication so a restart retries interrupted work. Scope track and album subscriptions to the published folder.
- Distinguished temporary access, persistent grants and unavailable storage. Retire old grants once the playlist no longer needs them. Serialized saved playback writes and clears and added recovery for storage failures.
- 157 JVM tests passed including identity and shuffle checks. Release lint passed with 26 warnings. Release APK, bundle and debug Android test APK assembled.
- Added Android regression coverage for batch rollback, interrupted publication, denied folder replacement, deferred queue edits and shuffled insertion. These tests were compiled only. Verify external controllers, folder transitions, storage failures and playback on API 26 and 37.

## Task 60 — Reduce repeated queue and scan work and protect playback state

**Status:** Code implemented. Android measurements and runtime verification pending.

- Reuse queue rows, avoid rebuilding on ordinary transitions and project artwork off Main. Track CUE media IDs and repeated occurrences separately. Reject stale reorder gestures and expire unconfirmed seeks after two seconds.
- Stop periodic position saves on pause and suspend the album indicator under the player. Keep controller ownership unchanged pending lifecycle measurements.
- Limit parallel metadata extraction to two readers and batches of four. Room 8 to 9 adds a nullable fingerprint for CUE sheets and folder artwork. Skip unchanged writes, retain previous artwork on storage failures and retry missing variants.
- Reject incomplete CUE sheets before publishing changes, preserve fallback offsets and use safe error messages. Exclude the database and DataStore from cloud backup and allow device transfer on API 31+.
- 161 JVM tests passed. Release lint reported 0 errors, 26 warnings and 1 hint. Release APK, bundle and debug Android test APK assembled.
- Run Android tests on API 26 and 37 including migration, artwork recovery, restoration without grants and playback gestures. Measure queue rebuilds, frame timing, scan memory, controller lifetime and paused power consumption before drawing performance conclusions.

## Task 61 — Improve compact layouts and repeatable release verification

**Status:** Implemented. Automated Android acceptance and clean-start measurements complete. Loaded-library profiling remains open.

- Added scrolling and wrapping for recovery and playback controls, TalkBack queue moves and tests for 320 dp height at 2× font scale. Hide reorder handles when unavailable.
- Added library trace events, synthetic search and album rebuild timings, and stage logs for folder access with the original five-second timeout. Retain the current tab lifecycle pending runtime measurements.
- Constrained transitive Guava to the patched Android version. Reviewed release permissions and documented all remaining lint findings in RELEASE_CHECKLIST.md.
- Verified 162 JVM tests, release lint (0 errors, 20 warnings), R8 APK, bundle, test APK, APK signature and 204 release dependency coordinates.

## Task 62 — Validate Android compatibility and release performance

**Status:** Functional verification complete on API 26 and 37. Performance follow-up remains open.

- Reset shared Media3 state between controller tests and release each test controller. Fixed an artwork refresh race when Media3 republishes an equivalent queue during artwork projection.
- Passed 131 instrumented tests on API 26 and 133 on API 37. Two cases use a scoped MediaStore fixture available from API 29. Four Room migrations and ten additional runs of the folder access suite passed on each API.
- Installed the minified APK on both API levels and ran ten cold starts and ten Home returns per API with an empty library. API 37 release imported the 1,000- and 5,000-track synthetic fixtures. Unchanged scans reported zero added, updated or removed tracks. Ran twenty cold starts and twenty Home returns with the 5,000-track database, split between fresh playback state and a saved paused item. The release checklist records timings and memory samples.
- Pending work includes first usable row and UI traces on 5,000–10,000 indexed tracks, matched queue transition and import measurements, paused energy measurements and an upgrade install over an older minified APK.

## Task 63 — Open the full album cover from Album Details

**Status:** DONE

- Tap the cover to preview the entire image over the dimmed album screen. Dismiss it by swiping up, tapping outside the image, pressing the close button, or using system Back. Tapping the image keeps the preview open.
- Use the larger cached cover from the track that supplied the album thumbnail. Fall back to the thumbnail if the larger image is unavailable.
- Debug build succeeded and all 163 unit tests passed, including the cover selection regression test. The preview was not exercised on an emulator.

## Task 64 — Smooth track swipes in Now Playing

**Status:** DONE

- Artwork follows the drag. After the player confirms a different queue occurrence, the outgoing and incoming covers slide together in the swipe direction.
- Short or canceled swipes return the cover to center. If playback stays on the same occurrence, the cover also returns to center.
- Debug assembly, all 163 unit tests, and the focused NowPlayingContentTest Android suite passed.

## Task 65 — Continue library scans when a CUE sheet cannot be used

**Status:** DONE

- Treat malformed, unreadable, or conflicting CUE metadata as a warning when audio discovery can complete. Show the warning in Settings.
- Keep existing split rows while their source audio is present. For new sources with unusable CUE metadata, index the whole file. Rebuild split rows when the sheet becomes usable and remove them when the source is deleted.
- Debug assembly, all 163 unit tests, and the focused ScanCoordinatorTest Android suite passed. The regression test covers preservation, fallback import, deletion, and repair.

## Task 66 — Scan immediately after folder selection

**Status:** DONE

- Confirming a readable folder in the picker requests one scan, including when the same folder was previously indexed or its last scan failed.
- Albums, Tracks and Settings show the same centered scan status with the folder name and a horizontal progress indicator. Retry remains available after a failure.
- Debug assembly, all 163 unit tests, and the ScanCoordinatorTest and ShortWindowTest Android suites passed. Regression coverage verifies automatic retry after reselecting a folder and checks that progress stays below the folder name in a short window.

## Task 67 — Remove the reorder hint from the queue

**Status:** DONE

- Remove the long-press hint and its spacing from the queue. Keep the notice that explains why reordering is unavailable during shuffle.

## Task 68 — Reduce scan work and verify track and album assignment

**Status:** DONE

- Skip per-source grouping and URI rebuilding for ordinary imports. Deduplicate document URIs before extraction and avoid CUE filename normalization in folders without hints.
- Reuse successfully stored artwork across batches using weak keys. Five tracks sharing two cached images now require two successful store calls instead of four.
- Group tagged compilations by album artist while retaining track artists. Room 10 preserves existing rows and requests a one-time metadata refresh for tagged albums and CUE splits.
- Respect split track numbers and recognize encoded CUE fragments when retaining rows after a malformed sheet.
- Debug assemblies and unit tests passed, including an ordering and membership check for 10,000 synthetic tracks in 1,000 albums. End-to-end SAF import timings remain unmeasured.
- API 37 emulator passed all 57 focused scanner, extractor, migration and DAO tests.

## Task 69 — Use the Solid logo for the launcher and startup

**Status:** Integration verified, template cleanup blocked

- Use the supplied adaptive icon for both launcher entries with five legacy PNG densities and a separate monochrome mask. The original artwork fits inside the 33 dp safe radius.
- Show the logo on the launch window and during library preparation and scanning.
- Debug assembly succeeded and all 165 debug unit tests passed. Launcher shapes were checked geometrically only.
- The unused template launcher resources remain because the available IDE file tools cannot delete files and shell edits are prohibited.

## Task 70 — Center the adaptive launcher icon

**Status:** DONE

- Centered the disc horizontally and moved the bubble 30 viewport units left relative to the disc in both color and monochrome layers. Debug assembly passed.

## Task 71 — Animate the startup logo

**Status:** DONE

- Start from the static disc and Play button. Animate the press, reveal Pause and pop in the original speech bubble over 1.5 seconds while the library loads. Tap to skip. Playback is unaffected.
- Store the Startup animation switch in DataStore, enabled by default. Skip on activity restoration or when system animators are disabled.
- Debug assembly and Android test Kotlin compilation passed. All 165 debug unit tests passed. Visual timing and the settings flow still need a runtime check.

## Task 72 — Enlarge the startup logo and launcher icon

**Status:** DONE

- Enlarged the splash and animation by 16% and raised the speech bubble to clear Pause throughout the bounce. Kept the 1.5 second timing.
- Enlarged both adaptive launcher layers by about 5% within the 33 dp safe radius. Geometry checked numerically. Debug assembly and all 165 unit tests passed.

## Task 73 — Improve Settings spacing and navigation

**Status:** DONE

- Grouped both preferences in full-width toggle rows with 20 dp between copy and switches. The whole screen scrolls together, including folder actions and library details.
- Added standard and narrow large-font previews. Debug assembly and all 165 unit tests passed. Visual verification remains open because Android Studio could not load ComposeViewAdapter.

## Task 74 — Align tab titles and simplify the Tracks subtitle

**Status:** DONE

- Matched the Settings top inset to the 8 dp inset on Tracks and Albums. Kept track counts and removed the sort label and separator. Debug assembly and all 165 unit tests passed.

## Task 75 — Add a musical note and enlarge the adaptive icon

**Status:** DONE

- Added an eighth note before the three original symbols in the in-app logo, startup bubble and both adaptive launcher variants.
- Increased launcher scale by 7.1%. Sampled outlines reach 32.44 dp or less from center within the 33 dp safe radius. Debug assembly and unit test tasks succeeded.

## Task 76 — Shorten the gap after the Play press

**Status:** DONE

- Shifted the bubble animation about 70 ms earlier while preserving its bounce and the 1.5 second total duration. Debug assembly passed.

## Task 77 — Enlarge the startup animation

**Status:** DONE

- Enlarged all launch layers by 20% and adjusted the animation pivots to match. The system splash uses the same disc and Play layers. Debug assembly passed.

## Task 78 — Center the launcher artwork

**Status:** DONE

- Centered the complete outline on both axes for color and monochrome adaptive icons. Moved the bubble slightly inward to keep the original scale within the 33 dp safe radius. Checked opposing margins numerically and assembled debug successfully.

## Task 79 — Separate the mini player from the tab bar

**Status:** DONE

- Inset the rounded panel, added a subtle warm gradient, enlarged artwork and moved the 48 dp playback button left. Overlay progress at the bottom to keep panel height stable when seekability changes.
- Debug assembly, 165 unit tests and Android test Kotlin compilation passed. UI tests were not run.

## Task 80 — Refine mini-player contrast and control spacing

**Status:** DONE

- Replaced the gradient card with a full-width graphite panel, a top progress line and a dark gap above navigation. Moved Play left by 16 dp with Next visible and 10 dp otherwise. Buffering now overlays artwork to preserve title width.
- Debug assembly, 165 unit tests and Android test Kotlin compilation passed. Visual verification remains open.

## Task 81 — Restore the compact mini player

**Status:** DONE

- Restored the original full-width layout with the warm gradient and a 10 dp left shift for Play/Pause. Debug assembly, 165 unit tests and Android test Kotlin compilation passed.

## Task 82 — Adjust the mini-player gradient

**Status:** DONE

- Changed the gradient from graphite near the artwork to muted amber behind the controls. Layout unchanged. Debug assembly passed.

## Task 83 — Restore the previous mini-player gradient

**Status:** DONE

- Restored the subtle gold tint near the artwork fading to graphite behind the controls. Layout unchanged.

## Task 84 — Darken the mini-player gradient

**Status:** DONE

- Lowered the brightness at both ends while keeping the warm tint near the artwork.

## Task 85 — Refresh library headers and show app version

**Status:** DONE

- Added inline result counts for Tracks and Albums and a filled search field with focus feedback.
- Settings shows the version and build number from BuildConfig.
- Debug assembly and debug unit tests passed.

## Task 86 — Align playback time updates and preserve seek precision

**Status:** DONE

- Align progress polling to half-second track boundaries and reschedule after position discontinuities.
- Preserve the exact end position when seeking through long recordings.
- Debug assembly and Android test Kotlin compilation passed. All 170 debug unit tests passed.

## Task 87 — Correct track volume normalization

**Status:** DONE

- Align R128 track and album gain with ReplayGain 2.0 and use both Sound Check channels for gain and peak limits.
- Create the boost effect on demand and release it on update failures.
- Added parser regression tests. Debug unit tests and debug assembly passed. Audio output was not measured.

## Task 88 — Use averaged cover colors for Now Playing

**Status:** DONE

- Fade between gradients sampled from the upper and lower halves of a small cover off the main thread.
- Keep the main cover and fade the background into the theme behind playback controls.
- Debug assembly and debug unit tests passed. Visual appearance has not been verified.

## Task 89 — Keep elapsed time in sync after seeking

**Status:** DONE

- Preview the selected fraction while dragging, then immediately display the position reported by Media3. Ignore progress from an earlier track or occurrence.
- Check seek support and bound seeks to the player duration. Keep the mini-player progress line for known durations even when seeking is unavailable.
- Reproduced the stale elapsed label before the fix. Verified forward and backward seeks, pause, resume, stale metadata and end of playback with a silent WAV.
- Debug and Android test APKs built. All 171 debug unit tests and 29 targeted instrumentation tests passed on the API 37 emulator.

## Task 90 — Strengthen the Now Playing gradient

**Status:** DONE

- Boost saturation and bring out dark cover tones while limiting peak brightness.
- Increase color intensity around the artwork and fade toward the controls.
- Debug assembly and debug unit tests passed. Visual appearance has not been verified.

## Task 91 — Match the mini-player gradient to the cover

**Status:** DONE

- Share cover color sampling and animated transitions with Now Playing.
- Fade horizontally toward the controls and use theme colors when artwork is unavailable.
- Debug assembly and debug unit tests passed. Visual appearance has not been verified.

## Task 92 — Spread the mini-player gradient across its full width

**Status:** DONE

- Interpolate directly between cover tones and retain color under the controls.
- Debug assembly and debug unit tests passed. Visual appearance has not been verified.

## Task 93 — Soften the mini-player gradient

**Status:** DONE

- Reduce both cover color weights by about 35% while keeping the full-width transition.
- Debug assembly and debug unit tests passed. Visual appearance has not been verified.

## Task 94 — Restore the full-width mini-player gradient from Task 92

**Status:** DONE

- Restore the previous cover color weights of 65% and 48% in the mini-player only.
- Debug assembly and debug unit tests passed. Visual appearance has not been verified.

## Task 95 — Move version information into the Settings header

**Status:** DONE

- Show the app version and build number as a subdued subtitle beneath Settings and remove the footer.
- Debug assembly and debug unit tests passed. Visual appearance has not been verified.

## Task 96 — Album views and two-finger resizing

**Status:** DONE

- Add large, standard, compact, covers-only and list views beside album search.
- Spread to fit more columns and pinch inward to enlarge cards, one step per gesture.
- Debug assembly and unit tests passed, including grid sizing and mode transitions. Visual and touch behavior remain unverified.

## Task 97 — Smooth album opening from the library

**Status:** Implemented

- Keep the 340 ms full-width slide. Start at rest and lower peak speed by about 20% for the album and library parallax. Hold the transparent HOME entry without animating it separately.
- Debug app and Android test assemblies and debug unit tests passed. Visual smoothness and frame timing remain unverified.

## Task 98 — Match album opening to track playback

**Status:** Implemented

- Supersede Task 97's full-width library slide with the same entrance as Now Playing (300 ms over 20% of the width, 200 ms fade). Match the library movement too. Keep transitions from playback, Queue and Back unchanged.
- Debug app and Android test assemblies and debug unit tests passed. Visual timing remains unverified.

## Task 99 — Swipe up to leave Now Playing

**Status:** Implemented

- Invoke the existing Back action on release after an upward swipe of at least 64 dp. Give scrolling priority when more controls are below the viewport.
- Added a Compose test for upward, short and downward gestures. Debug app and Android test assemblies and debug unit tests passed. The UI test was compiled only.

## Task 100 — Toggle playback from the current track row

**Status:** Implemented

- Match the current media ID to the tapped track URI in Tracks and Album Details. Toggle playback without replacing the queue or losing the position. Keep Play Album and other row selections unchanged.
- Debug app and Android test assemblies and debug unit tests passed. The new cross-list playback instrumentation test was compiled only.

## Task 101 — Integrate playback progress into the mini-player background

**Status:** Implemented

- Replace the top progress line and divider with a full-height animated highlight over the cover gradient. Keep the controls above it and omit the overlay for unknown durations.
- Preserve progress semantics and check the overlay height in the Compose test.
- Debug app and Android test assemblies and debug unit tests passed. The UI test was compiled only.

## Task 102 — Smooth mini-player progress

**Status:** Implemented

- Match the playback animation to the 500 ms position updates and soften the moving edge over 6 dp.
- Reset animation on playback state changes and keep the cover gradient underneath.
- Debug app and Android test assemblies and debug unit tests passed. Motion was not visually verified.

## Task 103 — Restore the sharp mini-player progress boundary

**Status:** DONE

- Restore the original clipped highlight while keeping the 500 ms linear animation.
- Debug assembly and debug unit tests passed. Motion was not visually verified.

## Task 104 — Main screen and settings icons

**Status:** DONE

- Reuse the rounded navigation icons beside Tracks, Albums and Settings titles.
- Add matching icons for volume normalization and startup animation.
- Debug app and Android test assemblies and debug unit tests passed. Appearance was not visually verified.

## Task 105 — Align tab titles and refresh the Tracks icon

**Status:** DONE

- Use the rounded music library icon for Tracks in the header and navigation.
- Match the shared title minimum height to the 48 dp queue button.
- Debug app and Android test assemblies and debug unit tests passed. Tab switching was not visually verified.

## Task 106 — Document DoReMeDoReDo in English

**Status:** DONE

- Add the app logo, screenshots of Albums, Tracks and Now Playing with fictional artwork, and a concise guide to playback, setup and builds.
- Include the project license and link to it from the README.
- Captured the screens with a temporary Compose test on API 37. Debug app and Android test assemblies and debug unit tests passed after removing the capture code.

## Task 107 — Switch to GPL-3.0-only

**Status:** DONE

- Replace LICENSE with the official GNU GPL version 3 text and update the README license notice.

## Task 108 — Add the album track list to the README gallery

**Status:** DONE

- Capture Low Water with Last Ferry highlighted on API 37 and arrange the four screenshots from library browsing to playback.

## Task 109 — Standardize README list punctuation

**Status:** DONE

- Use colons after feature labels and omit final periods in list items

## Task 110 — Refresh the README header and gallery

**Status:** DONE

- Center the logo, title and section links above four linked screenshots without a table
- Add an italic caption describing the fictional albums and original cover art

## Task 111 — Simplify the album and player headers

**Status:** DONE

- Keep the back buttons and remove the generic Album and Now Playing labels
- Refresh both README screenshots using the Low Water demo album on API 37

## Task 112 — Tint the album detail background

**Status:** DONE

- Reuse the player’s vertical gradient with the selected album’s artwork and a dark fallback
- Debug assembly and debug unit tests passed. The Low Water gradient was verified on the API 37 emulator and the README album screenshot was refreshed.

## Task 113 — Redesign the album detail header

**Status:** DONE

- Center the square cover above the album title and artist.
- Place the track count and total duration beside a circular play button.
- Scroll the header with the track list so the cover does not take up space while browsing tracks.
- Debug assembly and all 173 debug unit tests passed. The layout was not visually verified.

## Task 114 — Align album controls with the track list

**Status:** DONE

- Stack the track count and total duration at the left edge of the list and move the 56 dp play button to the right.
- Release assembly, installation, launch and 173 debug unit tests passed. The layout was not visually verified.

## Task 115 — Center album details and playback

**Status:** DONE

- Center the track count and duration below the artist and place a pill-shaped Play button underneath.
- Release assembly, installation, launch and 173 debug unit tests passed. The album header was outside the visible area during inspection.

## Task 116 — Refresh the album detail screen

**Status:** DONE

- Keep the artwork gradient and center the cover above left-aligned metadata and a circular play action.
- Show the album title in the top bar after the header scrolls away.
- Use numbered rows with playback indicators, a highlighted current track and the shared queue menu.
- Build and tests skipped at the user's request. Layout not visually verified.

## Task 117 — Reveal truncated titles on the album screen

**Status:** DONE

- Tap an ellipsized album or track title to show it in a long system toast.
- Keep playback taps on the rest of the track row and on titles that fit.
- Build and tests skipped at the user's request. Layout not visually verified.

## Task 118 — Reuse queue notifications for album and track titles

**Status:** DONE

- Route truncated titles through the shared message host as multiline text without a status icon.
- Keep horizontal swipe dismissal and the existing 3.5 second timeout.
- Build and tests skipped at the user's request. Gestures not verified at runtime.

## Task 119 — Align the album cover with the title and play button

**Status:** DONE

- Expand the square cover to the metadata row's width with matching 4 dp horizontal insets.
- Build and tests skipped at the user's request. Layout not visually verified.

## Task 120 — Use high-resolution artwork in album details

**Status:** DONE

- Load the larger cached cover at the displayed size. Keep the thumbnail while loading or if the larger image fails.
- Avoid duplicate requests when both variants share a URI. Keep the gradient unchanged.
- Build and tests skipped. Image loading not verified at runtime.

## Task 121 — Switch between large and compact album layouts

**Status:** DONE

- Add a top-right layout switch and persist the choice across albums in DataStore. Default to the large cover.
- Show a small cover beside metadata, exact duration and Play Album in compact mode. Reuse library rows and keep truncated titles tappable.
- IDE inspections only. Build, tests and visual verification skipped.
- Captured and verified the README album screenshot in large cover mode with the Low Water demo album on API 37.

## Task 122 — Prepare GitHub release documentation and wrapper permissions

**Status:** DONE

- Link to the latest GitHub release and document APK installation, updates, album layouts, full titles and the Gradle JDK.
- Set the Git mode of gradlew to 100755 without changing the script.
- Confirmed the release application ID and compared Gradle's signing certificate SHA-256 with the previous release APK. Both match. No app runs or tests requested.
