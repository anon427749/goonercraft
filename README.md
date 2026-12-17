<h1 align="center">
  <img src="art/logo.png" alt="GoonerCraft: The Sex Update" width="640">
</h1>

<p align="center">
  <b>An adult adventure mod for Minecraft.</b><br>
  Meet the girls, win their hearts, break the seal and face the dragon queen.
</p>

<p align="center">
  <a href="https://anon427749.github.io/goonercraft/"><b>Website</b></a>: every character in 3D, scenes, items and the install guide.
</p>

<p align="center">
  <img alt="Minecraft 26.3" src="https://img.shields.io/badge/Minecraft-26.3-62b47a?style=flat-square">
  <img alt="NeoForge 26.3.0.99+" src="https://img.shields.io/badge/NeoForge-26.3.0.99%2B-e68c36?style=flat-square">
  <img alt="GeckoLib 5.5.7+" src="https://img.shields.io/badge/GeckoLib-5.5.7%2B-5aa9e6?style=flat-square">
  <img alt="Java 25" src="https://img.shields.io/badge/Java-25-b07219?style=flat-square">
  <img alt="18+" src="https://img.shields.io/badge/18%2B-adults%20only-c2185b?style=flat-square">
</p>

<p align="center">
  <a href="https://anon427749.github.io/goonercraft/">Website</a> &nbsp;|&nbsp;
  <a href="#features">Features</a> &nbsp;|&nbsp;
  <a href="#setup">Setup</a> &nbsp;|&nbsp;
  <a href="#how-to-play">How to play</a> &nbsp;|&nbsp;
  <a href="#troubleshooting">Troubleshooting</a> &nbsp;|&nbsp;
  <a href="#build-from-source">Build from source</a>
</p>

> [!WARNING]
> **18+ only.** This mod contains explicit sexual content.

## Features

- **Characters:** girls across the Overworld, the Nether and the End, each with her own look, home and dialogue.
- **Bonds:** talk, do quests and give gifts. Higher bond levels unlock more scenes.
- **Story:** a main line from your first house to the End, with optional characters on the way.
- **Boss fights:** Galath in the Nether and Amalyth in the End, with telegraphed moves you can read and dodge.
- **Index, quests and map:** one in-game menu for everyone you have met and everything left to do.
- **Skins:** different looks for the girls.
- **Multiplayer:** runs on dedicated servers.

## Setup

### Requirements

| | Version |
|---|---|
| Minecraft: Java Edition | 26.3 |
| [NeoForge](https://neoforged.net) | 26.3.0.99 or newer, for 26.3 |
| [GeckoLib](https://modrinth.com/mod/geckolib) | 5.5.7 or newer, NeoForge version for 26.3 |

### Client

1. **Install NeoForge.** Download the 26.3 installer from [neoforged.net](https://neoforged.net), run it and choose
   **Install client**.
2. **Download GeckoLib** from [Modrinth](https://modrinth.com/mod/geckolib). Pick the NeoForge file for 26.3.
3. **Get GoonerCraft.** Download the jar from [Releases](../../releases), or [build it yourself](#build-from-source).
4. **Put both jars in your `mods` folder.** Create the folder if it isn't there.

   | System | Folder |
   |---|---|
   | Windows | `%APPDATA%\.minecraft\mods` |
   | macOS | `~/Library/Application Support/minecraft/mods` |
   | Linux | `~/.minecraft/mods` |

5. **Start the game** with the NeoForge profile in the Minecraft Launcher.

Start a **new world**: the mod changes the main progression, including how you reach the Nether and the End. Back up
any existing world before you open it with the mod.

### Server

1. Install Java 25.
2. Run the NeoForge installer and choose **Install server**.
3. Start the server once, then accept the EULA by setting `eula=true` in `eula.txt`.
4. Put the GeckoLib and GoonerCraft jars in the server's `mods` folder and start it again.

Every player needs the same versions of both mods.

## How to play

A new world starts next to Jenny's house. Right click a girl to talk to her, and press `J` to see your quests.

| Key | Action |
|---|---|
| `J` | Open the index, quests, map and settings |
| `U` | Open the "You" panel |
| `G` | Interact with your goblin |
| `X` | Toggle the x-ray view |
| `Right Shift` | Leave a scene |

Rebind any key in **Options > Controls > Key Binds**.

## Troubleshooting

| Problem | Fix |
|---|---|
| The game says NeoForge or GeckoLib is missing | Install it, or update it to the version under [Requirements](#requirements). |
| The mod isn't in the mod list | Start the NeoForge profile, and check that both jars are in the right `mods` folder. |
| You can't join a server | Use the same GoonerCraft and GeckoLib versions as the server. |
| The game crashes | [Open an issue](../../issues) and attach `logs/latest.log` and the newest file in `crash-reports`. |

## Build from source

You need [Git](https://git-scm.com) and [JDK 25](https://adoptium.net).

```sh
git clone https://github.com/anon427749/goonercraft.git
cd goonercraft
```

| | Windows | macOS and Linux |
|---|---|---|
| Build the mod | `.\gradlew.bat build` | `sh gradlew build` |
| Run a test client | `.\gradlew.bat runClient` | `sh gradlew runClient` |
| Run a test server | `.\gradlew.bat runServer` | `sh gradlew runServer` |

The finished jar is in `build/libs/`. The first build downloads Minecraft and NeoForge, so it takes a while.

## License

MIT, see [LICENSE](LICENSE). This covers the mod's own code. Bundled third-party assets (skins, sound packs) keep
their original licenses and credits.
