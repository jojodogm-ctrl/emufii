# Android game catalogue

The Android APK embeds the compatibility list, 11 regional title indexes for locally selected music and 37 case indexes. Android Gradle Plugin expands the case files from `.json.gz` to `.json` while merging assets. The build can run offline with the locked tools and dependencies available.

## Covers and manuals

The case indexes contain scan links for DS, 3DS, GC, Wii, NES, SNES, N64, PS2 and PSP. GC families in the combined Wii disc index use the `gc:` prefix here to match the library. Each entry keeps the original provider and release information. Emufii downloads the images on the device and splits a full sleeve into the front, spine and back.

With multiple sources enabled, Emufii also requests covers from [GameTDB](https://www.gametdb.com/) by product code. Download the optional [LaunchBox](https://gamesdb.launchbox-app.com/) database in artwork settings for additional scans, including Sw covers. LaunchBox matches titles locally. Neither provider's image URLs are bundled. The APK contains no game scans or remote manual list.

Use the image picker in the artwork editor to select a personal image. Optional iiDB and SteamGridDB lookups require your own keys. Check [iiSU's terms](https://iisu.network/terms) and [SteamGridDB's terms](https://www.steamgriddb.com/terms) before using these services. Artwork remains separate from the metadata licences below. Keep downloaded images in the personal app cache.

To read a PDF you are entitled to use, open the case viewer and import it through the system document picker. Keep the original file available for reopening after cache eviction. For publisher information, see the official [DS](https://en-americas-support.nintendo.com/app/answers/detail/a_id/16905/), [Wii](https://en-americas-support.nintendo.com/app/answers/detail/a_id/16890/) and [GC and GBA](https://en-americas-support.nintendo.com/app/answers/detail/a_id/16961/) support pages. Those are ordinary documentation links. The app neither contacts those pages nor imports their contents.

## Using the snapshot

The release Gradle task `buildReleasePhysicalMedia` verifies this snapshot before writing the Android assets. To build those assets separately, install the locked dependencies in `shared/physical-media`, then run the following command at the repository root with a new output directory.

```sh
node shared/physical-media/build.mjs --android-release-output ./android-media
```

To prepare service data offline, run the staging command in a private workspace.

```sh
node shared/release-catalogue/stage.mjs ./android-catalogue
```

The staging directory must be new. It receives `compat.json`, `titles.json`, `art.json`, `meta.json` and the compressed inputs under `catalogue/` and `releases/`. The staging tool performs no network or deployment operations.

The prepared coordinator checks the byte digest of each configured file before returning the `android-3` edition header. Use an absolute staging path for `EMUFII_CATALOGUE_DIR` and keep that directory immutable. Missing or mismatched data is unavailable for that endpoint. The header alone conveys no authenticity guarantee. The release ignores unmarked responses. Internal builds retain the previous service contract when the staging directory is unset.

An unavailable or older service leaves local game names, bundled compatibility, PS2 routes, the case viewer, local imports and regional music titles usable. A matching service can provide information cards, regional display titles and compatibility updates. Local titles take precedence. The service stages an empty `/art` response for protocol compatibility. Release clients skip it and discard screenshot links from old information cards. Upgrading keeps internal caches on disk and separates the release editions.

## Provenance and reuse

[`index.json`](index.json) records the digests of the compressed files, the unpacked JSON, each pinned upstream input and the original queries used for structured Wikidata. The matching [packaged notice](../../app-android/app/src/main/assets/licenses/GameData-NOTICES.txt) accompanies these extracts. Retain the notice and relevant licence texts when redistributing data.

When regenerating the snapshot, apply `inputs.corrections` after the pinned inputs. Merge `compat` fields into the exact key’s compatibility row and insert the `meta` record in key order with that same key.

| Data | Source and changes | Terms |
| --- | --- | --- |
| DS, DSi, 3DS and PSP product codes and titles, NES, SNES and N64 CRC32 keys | [No-Intro records in libretro-database](https://github.com/libretro/libretro-database/tree/78e7c2022fae3416dd02092ebe3c8b317f389998/metadat/no-intro), by No-Intro and the Libretro contributors. Selected identifiers, normalized punctuation, release tags and regions. | Adapted extracts under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). See the [libretro-database licence at this revision](https://raw.githubusercontent.com/libretro/libretro-database/78e7c2022fae3416dd02092ebe3c8b317f389998/LICENSE) and [No-Intro data terms](https://datomatic.no-intro.org/terms.html). |
| Wii and GC disc identifiers | [Wikidata P5838](https://www.wikidata.org/wiki/Property:P5838) and the explicitly enumerated serials in the first-line comments of the [Dolphin game settings](https://github.com/dolphin-emu/dolphin/tree/e8c42467964da77011f7da93a06f9e0a72ca868f/Data/Sys/GameSettings). The product family omits the region byte. | Wikidata [CC0 1.0](https://www.wikidata.org/wiki/Wikidata:Licensing). Dolphin Emulator Project [GPL-2.0-or-later](https://github.com/dolphin-emu/dolphin/blob/e8c42467964da77011f7da93a06f9e0a72ca868f/Readme.md). |
| Sw names and title IDs | [titledb](https://github.com/blawar/titledb/tree/d424690446eec6f4484209b9a1c067c7f7511398) by Blake Warner. Only names and IDs from the US, French and Japanese entries. | [MIT](https://github.com/blawar/titledb/blob/d424690446eec6f4484209b9a1c067c7f7511398/LICENSE). |
| PS2 serials and titles | [PCSX2 GameIndex](https://github.com/PCSX2/pcsx2/blob/af906de33b76fe7cfac7844471a90ce1f1906cba/bin/resources/GameIndex.yaml), PCSX2 Dev Team. PCSX2 credits SonyIndex, SerialStation, PSX DataCenter and Redump. Extracted the serial and name fields. | [GPL-3.0-or-later](https://github.com/PCSX2/pcsx2/blob/af906de33b76fe7cfac7844471a90ce1f1906cba/COPYING.GPLv3). |
| PS2 revival service choices | Emufii resolver and activity settings, including an adaptation of the Server Alternatives column of the [list of online PS2 games](https://en.wikipedia.org/wiki/Special:PermanentLink/1376139519) by [Wikipedia contributors](https://en.wikipedia.org/w/index.php?curid=2245068&action=history). The list is mapped to supported resolver names and disc identifiers. | Adapted list under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). |
| Descriptions, dates and genres | [Wikidata contributors](https://www.wikidata.org/wiki/Wikidata:Licensing). Matched by platform and unambiguous title or a direct disc identifier. Dates retained only for an existing, matching item and product, excluding dates with an additional source. | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/). |

Emufii matches existing verdicts by independently sourced identifier. A negative verdict also requires a title match. DS ratings start as untested. The client and engine still check files, regions, profiles and admission independently of display names. An unlisted regional variant retains its local fallback title.

The Android release uses 16-digit Sw title IDs and omits the five-character aliases. Credits for the scan indexes and earlier test builds are in the packaged notice.
