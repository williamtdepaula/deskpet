<div align="center">

# 🐾 DeskPet

**A pixel-art virtual pet that lives on your desktop and doubles as your personal assistant.**

Made by **William Tristão de Paula**

<img src="docs/gifs/hero.gif" alt="A duck walking, a happy shih tzu under the sun and a cat being petted" width="576">

### [⬇️ Download for macOS (Apple Silicon)](https://github.com/williamtdepaula/deskpet/releases/latest/download/DeskPet-macOS-arm64.dmg)

### [⬇️ Download for Windows (x64, beta)](https://github.com/williamtdepaula/deskpet/releases/latest/download/DeskPet-Windows-x64.msi)

Version **1.0.0** · [all releases](https://github.com/williamtdepaula/deskpet/releases)

</div>

> The app's interface and the pet's answers are in **Brazilian Portuguese**.

## What it does

- **Lives on your screen.** It walks, runs, jumps, sleeps, eats, plays fetch and chases your pointer in a small transparent window that never steals focus.
- **Has needs and moods.** Hunger, energy and fun change over time (also while the app is closed), and the mood shows in animations and effects.
- **Answers you.** Click the pet to chat. On macOS you can also hold `⌥ Space` and talk, and it replies out loud.
- **Gets things done.** It opens apps and websites, remembers what you tell it, tells the time and the weather, and proposes file operations that only run after you confirm them.
- **Stays out of the way.** Quiet mode mutes its sounds, automatically during fullscreen apps and meetings. Pause/hide turns it off completely.

## Meet the pets

### 🦆 Duck
<img src="docs/gifs/duck.gif" alt="Duck animations: idle, walk, run, peck, eat, sleep, flip and roll" width="576">

### 🐶 Shih tzu
<img src="docs/gifs/dog.gif" alt="Shih tzu animations: idle, walk, run, sniff, eat, sleep, flip and roll" width="576">

### 🐱 Cat
<img src="docs/gifs/cat.gif" alt="Cat animations: idle, walk, run, stalk, eat, sleep, flip and roll" width="576">

Top row: idle, walk, run and each pet's signature move (peck, sniff, stalk). Bottom row: eat, sleep, flip and roll.

## Moods and effects

<img src="docs/gifs/moods.gif" alt="Twelve moods, each with its own effect" width="576">

| | | | |
|---|---|---|---|
| sad + rain | tantrum + anger | happy + sun | petted + hearts |
| grumpy + smoke | thinking | listening + sound waves | bored + bubble |
| confused + question | surprised + exclamation | excited + sparkles | dragged + sweat |

## Screenshots

| Chat | Conversations | Settings |
|---|---|---|
| <img src="docs/screenshots/chat.png" alt="Chat panel" width="250"> | <img src="docs/screenshots/conversations.png" alt="Conversation list" width="250"> | <img src="docs/screenshots/settings.png" alt="Settings window" width="250"> |

## Install

If the `claude` command is found when the app starts, the assistant comes **on**; otherwise it is **just a pet**: no chat, voice or commands. You can switch it under "Inteligência artificial" in Settings, and your choice is kept. The only option today is **Claude**, which uses your own Claude subscription through the CLI, so install it and log in once (run `claude` in a terminal).

The installers are **not code-signed**, so the system warns you the first time.

### macOS (13+, Apple Silicon)

1. Open `DeskPet-macOS-arm64.dmg` and drag **DeskPet** into **Applications**.
2. Open it. When macOS blocks it, go to **System Settings → Privacy & Security** and click **Open Anyway**.
3. If macOS says the app is damaged, remove the download quarantine flag:

```bash
xattr -dr com.apple.quarantine /Applications/DeskPet.app
```

The app has no Dock icon. Look for the pet's icon in the menu bar.

### Windows (10/11, x64) — beta

1. Run `DeskPet-Windows-x64.msi`. If SmartScreen appears, click **More info → Run anyway**.
2. Open **DeskPet** from the Start menu and look for its icon in the system tray.
3. For the chat, use the **native** Claude Code installer (it provides `claude.exe`). The `claude.cmd` wrapper from npm is not used, for safety.

The Windows version is new. It is built and tested automatically (unit tests, plus a launch check where the pet shows up on screen), but chat, voice, shortcuts and sounds have had no hands-on testing yet.

| Feature | macOS | Windows |
|---|:---:|:---:|
| Pet, needs, moods, toys, animal sounds | ✅ | ✅ (beta) |
| Text chat, quick commands, weather | ✅ | ✅ (beta) |
| Spoken answers (needs a Portuguese voice) | ✅ | ✅ (beta) |
| Global shortcuts (`⌥` is `Alt` on Windows) | ✅ | ✅ (beta) |
| Voice input | ✅ | ❌ |
| Reacting to your typing | ✅ | ❌ |
| Automatic quiet mode (mute) | ✅ | ✅ (beta) |

## How to use

| Do this | And the pet |
|---|---|
| Click the pet or its house | opens or closes the chat (`Esc` closes it) |
| Hover over it | shows its current mood |
| Drag it | sweats, and stays where you drop it |
| Move the pointer back and forth over it | enjoys being petted |
| Right-click | shows the menu: food, toys, tag, house, quiet mode, settings |
| Hold `⌥ Space` (macOS) | listens while you hold it |
| `⌥ P` while it talks | pauses and resumes the speech |

Settings let you pick the species, name, AI (none or Claude), size (1x, 2x, 3x), voice, shortcuts, Claude model, your city (for weather) and whether it starts with the computer (on by default on macOS; you can turn it off there).

With the assistant on, these commands are handled locally, without using your Claude quota:

| Say | Result |
|---|---|
| `abra o <app>` | opens an app |
| `abra <site.com>` | opens a website |
| `lembre que <something>` | saves a memory |
| `que horas são?` / `vai chover?` | time and weather |
| `obrigado` | makes the pet happy |

## Privacy and safety

- The AI can be **turned off** in Settings; then no message goes to any AI.
- Claude runs with **every tool disabled**. It can only *propose* an action; the app checks it and executes it.
- File operations always ask for confirmation, only work inside your user folder, and send removed or replaced files to the Trash / Recycle Bin.
- Typing detection (macOS) only counts key presses, never which keys.
- Only the city you configure is sent to the weather service ([open-meteo.com](https://open-meteo.com), free for non-commercial use). Chat messages go to Claude through your own account.
- Data stays on your computer: `~/Library/Application Support/PetAssistente/` on macOS, `%APPDATA%\PetAssistente\` on Windows.
- No API keys are needed, and none are stored in this repository.

## Build from source

Requires JDK 17+. macOS also needs Xcode, to compile the speech helper.

```bash
./gradlew desktopTest
```

On macOS, build and open the app:

```bash
./gradlew :app:desktop:createDistributable
```

```bash
open app/desktop/build/compose/binaries/main/app/DeskPet.app
```

Installers: `./gradlew :app:desktop:packageDmg` on macOS and `gradlew.bat :app:desktop:packageMsi` on Windows (each one only builds on its own system). The Windows installer is also built by [GitHub Actions](.github/workflows/windows.yml).

Art is generated by code: `python3 tools/gen_sprites.py assets` for the sprites and `python3 tools/make_gifs.py` for the GIFs above.

## Architecture

Kotlin Multiplatform and Compose Multiplatform (desktop/JVM target), Koin, SQLDelight, Coroutines and JNA. Clean Architecture with MVVM: every module depends only on `:core:domain`, and `:app:desktop` wires the implementations.

| Module | Role |
|---|---|
| `core:domain` | entities and ports, pure Kotlin |
| `core:pet` | needs, moods, behaviour and movement |
| `core:assistant` | brain chain, quick commands, confirmation gate |
| `core:data` | SQLite persistence |
| `brain:claude` | talks to `claude -p` |
| `weather:openmeteo` | weather |
| `platform:macos`, `platform:windows` | native integration |
| `feature:pet`, `feature:chat` | UI |
| `app:desktop` | application, windows and dependency wiring |

## Known limitations

- Main monitor only.
- The pet walks over your windows and may cover a click; drag it out of the way.
- On macOS, Do Not Disturb is only detected with Full Disk Access, and screen sharing only in Zoom.
- Wake word, walking on windows and Android are not implemented.

## Credits

Animal sounds from [Pixabay](https://pixabay.com/), under the [Pixabay Content License](https://pixabay.com/service/license-summary/), trimmed and converted for the app:

- Cat meow: `sound_garage-cat-meow-7-fx-306186`
- Dog bark: `u_5wgfa0ekjt-dog-bark-179915`
- Duck quack: `freesound_community-075176_duck-quack-40345`
