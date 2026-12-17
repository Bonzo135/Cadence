# Cadence — Fabric mod for Minecraft 26.3 (stage 1, streaming)

Client-side music player with a Spotify-style GUI. Music is **streamed** from the free public
[Audius](https://docs.audius.org/developers/guides/rest-api) API: no downloads, no folders, no API key.
Please keep artist names visible (the GUI always shows them); Audius asks apps to credit artists.

## Build
Requires **JDK 25**. The Gradle wrapper jar is not included; run once:

    gradle wrapper --gradle-version 9.6.0
    ./gradlew build

Jar ends up in `build/libs/`. Needs Fabric Loader 0.19.5+ and Fabric API for 26.3.

## Use
Press **M** in game (rebindable) to open Cadence.

| Action | How |
|---|---|
| Search | type in the bar, press **Enter** |
| Play | click a song / album / "Play" row |
| Like | right-click song, or hover + **L** |
| Song radio | hover + **R** |
| Add to playlist N | hover + number key **1-9** |
| Remove from playlist | hover + **Delete** |
| Pause | **Space** or the bar button |
| Seek / volume | click the progress / volume bars |

Home: **Made for you** and **Discover** are built live from Audius trending + your taste profile
(likes, completions, skips, artist and genre affinity). History: `.minecraft/cadence/stats.json`,
playlists: `playlists.json`, remembered song info: `tracks.json`.

## Roadmap
Stage 2: backend (accounts, friends, profiles) + share songs  
Stage 3: chat rooms  
Stage 4: listening parties (shared playback clock)  
Also: more sources (Jamendo needs a free key), cover art, drag sliders.
