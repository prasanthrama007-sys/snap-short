# SnapShort: Android editor for YouTube Shorts

SnapShort is a native Android video editor built for YouTube Shorts and every other common aspect ratio.
It is written in Kotlin with Jetpack Compose and uses **AndroidX Media3** (ExoPlayer for the live preview,
Transformer for export), so the same effect chain powers what you see and what you export.

The app **updates itself from this repository**: every change merged to `main` is built by GitHub Actions and
published as a GitHub Release, and the app offers to download and install it.

## Install

1. Open the [Releases page](https://github.com/prasanthrama007-sys/snap-short/releases) on your phone.
2. Download `snap-short-v1.0.N.apk` from the newest release and open it. Allow "Install unknown apps" when asked.
3. From then on SnapShort checks for updates on launch (and from **Check for updates** on the home screen).

Requires Android 8.0 (API 26) or newer. Auto-captions need Android 13 or newer.

## Features

### Aspect ratios and framing
| Preset | Use |
|---|---|
| 9:16 | YouTube Shorts, Instagram Reels, TikTok |
| 1:1 | Square feed posts (also shown in the Shorts feed) |
| 4:5 | Instagram portrait |
| 3:4, 2:3 | Portrait photo, Pinterest |
| 16:9 | Regular YouTube videos |
| 4:3 | Classic TV |
| 21:9 | Cinematic letterbox |
| Original | Keep the source shape |

* **Fill (crop)**, **Fit (black bars)**, **Fit (blur)** with a blurred copy of the video behind it, or **Stretch**.
* **Reframe**: zoom up to 3x and pan to choose what stays in frame. Rotate in 90° steps and mirror.
* **Shorts safe-zone guide** shades the areas covered by YouTube's buttons, channel name and caption.

### Timeline
* Import up to 20 clips with the photo picker, or **Share** a video into SnapShort from any app.
* Trim with a range slider, **split at the playhead**, duplicate, reorder and delete.
* Total length indicator with a warning above YouTube's **3-minute Shorts limit**.

### Speed, transitions and motion
* Speed from **0.25x to 4x** with natural pitch.
* **Speed ramps**: Hero, Montage, Bullet, Rush in, Slow end. A ramp splits the clip into constant-speed pieces so
  audio stays in sync.
* **Transitions** into each clip: Cut, Fade (through black), Flash (from white), Zoom punch-in, Slide.
* **Ken Burns motion** per clip: zoom in/out, pan left/right.

### Look
* 10 filters (Vivid, Warm, Cool, Vintage, Fade, Drama, B&W, Noir, Invert) and brightness/contrast/saturation/hue.
* **Green screen**: chroma key for green or blue backdrops with strength control and a replacement colour.

### Text, captions and stickers
* **Auto-captions**: on-device speech recognition turns your clips' speech into short, timed captions (4 words per
  line) above the Shorts caption area. English, Hindi, Tamil, Telugu, Kannada, Malayalam, Marathi, Bengali and
  Spanish, when the phone has the language.
* Text with 7 colours, background box, size, position and start/end timing. One-tap hooks ("Wait for it…", "POV:").
* 24 emoji stickers you can place and time like text.

### Audio
* Original sound from mute to 200%.
* Background music, looped to the video length, with its own volume.
* **Beat sync**: detects the beats in your music and re-trims clips so cuts land on every 1, 2, 4 or 8 beats.
* **Voice-over**: record from the playhead while the video plays muted; per-take volume; music ducks automatically.

### Projects and export
* Every edit is **auto-saved as a draft**; reopen or delete drafts from the home screen.
* **Cover/thumbnail maker**: pick a frame, add a title in one of 4 styles, save to Pictures/SnapShort.
* **Long video to Shorts**: split a clip into 15/30/45/60-second parts and export each clip as its own Short, with
  optional "Part 1, Part 2…" labels.
* 720p, 1080p or 1440p H.264 MP4 with AAC audio, sized exactly to the ratio (1080×1920 for 9:16 at 1080p).
* Saved to **Movies/SnapShort**, with **Upload to YouTube** and **Share** buttons.

## Auto-update: how it works

```
push / merge to main ──► GitHub Actions (.github/workflows/build-release.yml)
                           ├─ builds a signed release APK, versionCode = workflow run number
                           └─ creates GitHub Release "v1.0.<run>" with the APK attached
App launch ─► GET api.github.com/repos/prasanthrama007-sys/snap-short/releases/latest
           └─ tag number > installed versionCode? ─► "Update available" dialog
                 └─ downloads the APK ─► Android installer ─► updated in place, data kept
```

* Pull requests are built too; the APK is attached to the workflow run as an artifact.
* Android only installs an update when it is signed with the **same key** as the installed app. The key is kept out
  of this public repo, in repository secrets: `KEYSTORE_BASE64` (base64 of the `.jks`), `KEYSTORE_PASSWORD`,
  `KEY_ALIAS`, `KEY_PASSWORD`. Keep a backup of the keystore: losing it means reinstalling once.
* Until those secrets exist, `main` publishes a **test pre-release** (`test-v1.0.N`) signed with a temporary key so
  there is always an APK to download. The updater ignores pre-releases.
* To make your own key: `keytool -genkeypair -keystore release.jks -alias snapshort -keyalg RSA -keysize 2048 -validity 10000`,
  then `base64 -w0 release.jks` for the secret value.

## Build locally

```bash
./gradlew assembleDebug      # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease    # debug-signed unless KEYSTORE_FILE etc. are set
```

Open the folder in Android Studio (Ladybug or newer). JDK 17 is required.

## Project layout

```
app/src/main/java/com/snapshort/editor/
├── MainActivity.kt              Entry point, share-intent handling, update dialog
├── model/Project.kt             Clips, aspect presets, filters, text, transitions, voice-overs
├── editor/EffectsBuilder.kt     Project ➜ Media3 effects (crop, blur fit, motion, fades, filters, overlays, audio)
├── editor/ChromaKeyEffect.kt    Green-screen GLSL shader effect
├── editor/EditorViewModel.kt    Editor state, previews, export, captions, beats, voice-over, drafts, updates
├── audio/                       PCM decoding, beat detection, on-device caption generation
├── drafts/DraftStore.kt         JSON drafts in app storage
├── export/                      Transformer export, cover maker, gallery saving
├── update/UpdateManager.kt      GitHub Releases check, APK download, install
└── ui/                          Compose screens: Home, Editor, tool panels, dialogs
```

## Research: what popular Shorts editors offer

| Feature | Seen in | SnapShort |
|---|---|---|
| Multiple aspect ratios with fit/fill/blur | CapCut, InShot, VN | ✅ |
| Safe-zone guide for platform UI | CapCut | ✅ |
| Trim, split, reorder, speed | All | ✅ |
| Filters and colour adjust | All | ✅ |
| Timed text and stickers | All | ✅ |
| Background music, volume mixing | All | ✅ |
| Auto-captions (speech to text) | CapCut, YouTube Create | ✅ on-device |
| Beat sync / auto cut to music | CapCut, YouTube Create | ✅ |
| Voice-over recording | All | ✅ with music ducking |
| Speed ramps, Ken Burns motion | CapCut, VN | ✅ presets |
| Transitions between clips | All | ✅ fade, flash, zoom, slide |
| Green screen | CapCut, InShot | ✅ chroma key |
| Drafts, covers, batch Shorts | CapCut, VN | ✅ |
| Direct upload to YouTube | YouTube Create | ✅ via share to YouTube |
| Templates | CapCut, YouTube Create | 🔜 |
| AI background removal | CapCut | 🔜 |

## Roadmap / next ideas

1. AI background removal (ML Kit selfie segmentation) without a green screen.
2. Templates: ready-made Shorts layouts with placeholder clips and text.
3. Word-by-word highlighted ("karaoke") captions and caption styles.
4. True cross-dissolve transitions that overlap two clips.
5. Custom speed curves and keyframes for zoom, pan and text.
6. Noise reduction and voice enhancement for voice-overs.
7. AI highlight picker for long videos.
