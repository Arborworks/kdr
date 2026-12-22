# kdr: a kill/death tracker for Arbor

Counts every player's kills and deaths and shows the kill/death ratio. A port of the
[KDRTracker](https://github.com/Dans-Plugins/KDRTracker) Spigot plugin to
[Arbor](https://github.com/Arborworks/arbor), the Minecraft 26.3 mod loader (a `-javaagent`; no game
files are changed, and removing the mod leaves the world as it was). Built on Arbor's public API only.

![Early version: a player's kill counted in the chat: "You now have 1 kills."](docs/media/kdr-kill.png)

*This screenshot is from an early version; today a kill shows on the action bar (see the newer screens below).*

## Commands

| Command | What | Who |
|---------|------|-----|
| `/kdr` or `/kdrt` | Your kills, deaths, K/D ratio and rank. | players |
| `/kdr <player>` | Another player's record, online or not (by name, case-insensitive). | anyone, console too |
| `/kdrtop [n]` | The leaderboard (default 10, at most 15): a screen for players running Arbor 0.7.0+, the same list in chat for everyone else and the console. The screen has Refresh and Close, and shows your own row when you are not in the top. | anyone |
| `/kdrhelp` | The commands, as clickable chat lines. | anyone |
| `/kdrholo set` / `/kdrholo remove` | Floats the top list as a hologram where you stand (a vanilla client sees it; it is made of packets, so the world save has nothing of it), updated on every kill and death, kept across restarts. Permission node `kdr.hologram` (default op level 2). | op level 2 |
| `/kdrboard` | Toggles the sidebar top list for everyone, until the next restart. Permission node `kdr.board` (default op level 2). | op level 2 |

*The next three screenshots are from an early version: `/kdr` now adds the rank, and the sidebar is now titled
"K/D leaderboard" with ranked lines. The chat list of `/kdrtop` is what a vanilla client still gets.*

![Early version: /kdr in the chat, without the rank](docs/media/kdr-kdr.png)

![Early version: /kdrtop in the chat](docs/media/kdr-kdrtop.png)

![Early version: the /kdrboard sidebar, titled "K/D top"](docs/media/kdr-sidebar.png)

### Newer screens, from the real client

These were taken with eight example records in the data file (the names Wren, Thistle, Marisol, Otto, Sparky, Lantern and Anvil are made up for the screenshot; ArborDev is the test player).

`/kdrtop` on a client with Arbor opens the leaderboard screen, a table ranked by K/D with Refresh and Close. A summary line under it counts the players on record:

![The K/D leaderboard screen: columns #, Player, Kills, Deaths and K/D for eight players ranked by ratio, the line "8 players on record", and the buttons Refresh and Close](docs/media/kdrtop-screen.png)

`/kdr` answers with the player's record and rank:

![The chat line "ArborDev - Kills: 10, Deaths: 4, K/D Ratio: 2.50 (#3 of 8)"](docs/media/kdr-stats-ranked.png)

`/kdrhelp` lists the commands as clickable chat lines (this screenshot is older: the list now also has `/kdrhelp`
itself and, for operators, `/kdrholo set|remove`, and the `/kdr` line names `/kdrt`):

![An older /kdrhelp in the chat: "KDR Tracker: kills, deaths and the K/D ratio" followed by /kdr, /kdr <player>, /kdrtop [n] and /kdrboard with a short description each](docs/media/kdrhelp-chat.png)

A kill shows on the action bar (here a mob kill, with `countMobKills=true`: "Kill | 10 kills, K/D 2.50"; the toast is the game's own advancement):

![The action-bar text "Kill | 10 kills, K/D 2.50" above the hotbar, with an advancement toast at the top](docs/media/kdr-kill-actionbar.png)

`/kdrholo set` floats the top list in the world where an operator stands (the names and numbers are made up for the screenshot). A vanilla client sees it; it is made of packets, so the world save holds nothing of it:

![The top list floating in the world: the title K/D leaderboard and five ranked lines such as "1. Wren 18/3" on a dark panel](docs/media/kdr-hologram.png)

`/kdrboard` turns the sidebar on for everyone (here `sidebarSize=6`, so six lines), and says so in the chat:

![The K/D leaderboard sidebar on the right with six lines such as "1. Wren 18/3", and the chat line "KDR sidebar on for everyone"](docs/media/kdrboard-sidebar.png)

On the death screen the sidebar stays and the chat carries the death line ("You died. 5 deaths, K/D 2.00."); the death was caused by a slime that wandered into the test player:

![The death screen "You Died!" with the sidebar on the right and the chat line "You died. 5 deaths, K/D 2.00."](docs/media/kdr-death-screen-sidebar.png)

The ratio is kills divided by deaths; with no deaths it is the kill count, and "-" when there is nothing yet.
With `tellPlayers`, a kill shows on the action bar ("Kill: Name | 3 kills, K/D 1.50") and a death in the
chat, which the death screen shows ("You died. 2 deaths, K/D 0.50."). The sidebar is "K/D leaderboard", ranked
lines "1. Name kills/deaths".

![Early version: the death message "You now have 1 deaths." on the death screen](docs/media/kdr-death.png)

*This screenshot is from an early version, with the old death message.*

## Config

`config/kdr.properties`, written on first start with the defaults:

| Key | Default | What |
|-----|---------|------|
| `sidebar` | `false` | Show the top list on the sidebar from the start. |
| `sidebarSize` | `5` | Lines on the sidebar (1 to 15). |
| `tellPlayers` | `true` | Tell players their kills (action bar) and deaths (chat) with the K/D ratio. |
| `hologramSize` | `5` | Lines of the hologram (1 to 10). |
| `countMobKills` | `false` | Also count mobs a player kills (the Spigot plugin counts players only). |

## Data

One side file, `arbor-data/kdr/server.properties` (never the world save), one entry per player:
`p.<uuid>=name|kills|deaths`, plus one `hologram` entry with the place set by `/kdrholo set`. Arbor writes it through a temporary file and an atomic rename on every
change, so a crash leaves the old or the new file. A value that does not parse is logged and skipped,
never overwritten or half-read. Fresh start: the Spigot plugin's data is not imported.

## How a kill is found

Every death counts for the victim. The killer is `PlayerDeath.killer()` (Arbor 0.4.0): the damage source's
causing entity, so a player's arrow counts as that player's kill. A kill is credited only when the killer is
present and is not the victim: a player who damages themselves is their own killer, which counts as a death
only, and `/kill` (no killer) is a death only. Mob deaths come from `onEntityDeath` (players never reach it).

`/kdr <player>` asks `Server.playerId` first (the server's user cache, case-insensitive), then looks the name up
in the stored records, so a player who is offline, or who changed their name since the record was written,
is found, and a current name wins over a stale stored one. The stored data format is unchanged.

## Arbor API gaps (all from this port)

| Gap | Status |
|-----|--------|
| Killer of a player death (the death message was parsed before) | **Resolved in Arbor 0.4.0:** `PlayerDeath.killer()`; the message parser is gone. |
| Looking up an offline player by name | **Resolved in Arbor 0.4.0:** `Server.playerId(name)`. |
| Per-player sidebar | Available: `Player.sidebar()` is a sidebar only that player sees. `/kdrboard` is still a server-wide toggle; a per-player toggle is a possible follow-up. |

## Build and check

Needs a JDK 25 and a checkout of Arbor 0.8.0 or newer (`requires-arbor=0.8.0`) (`ARBOR_REPO=PATH`, default `../arbor` then `../mc-arbor`).

```sh
JAVA_HOME=/path/to/jdk-25 ./gradlew jar      # build/libs/kdr.jar
JAVA_HOME=/path/to/jdk-25 ./check.sh         # build + unit checks + a real 26.3 server, pass or fail
```

`check.sh` runs the unit checks (`scripts/unit-test.sh`, no game), then `scripts/run-kdr-test.sh` on a fresh flat world with two scripted clients: one player
is killed by the other (`damage ... minecraft:player_attack by ...`), respawns and is `/kill`ed (a death
with no killer), a zombie is killed, a player damages themselves (a death, no kill), then `/kdr`,
`/kdr <name>`, `/kdrtop`, `/kdrhelp`, the sidebar and the hologram are checked, the server is restarted, one stored name is changed
and `/kdr` finds that offline player through `Server.playerId`, and the counts are read back. Game files are never in this repo
(`MC_SERVER_JAR`, default `/root/scratch/arbor-dl/jar/server.jar`; the EULA must be accepted in
`ARBOR_EULA_FILE`). The test server listens on 127.0.0.1 only (`ARBOR_PORT`, default 25650).

## Not ported yet

Other permission nodes (`kdrt.info`, ...; here only `/kdrboard` and `/kdrholo` need op, as `kdr.board` and `kdr.hologram`), the version info
page, tab completion of offline names (`/kdr` takes a free word so offline players work), importing the Spigot plugin's data, a per-player sidebar toggle (the per-player sidebar itself exists), reset command, resetting on a schedule.

## Install

Put `kdr.jar` in the server's `mods/` folder next to the Arbor agent (see Arbor's README).

## License

MIT, see `LICENSE`.
