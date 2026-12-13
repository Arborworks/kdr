# kdr: a kill/death tracker for Arbor

Counts every player's kills and deaths and shows the kill/death ratio. A port of the
[KDRTracker](https://github.com/Dans-Plugins/KDRTracker) Spigot plugin to
[Arbor](https://github.com/Arborworks/arbor), the Minecraft 26.3 mod loader (a `-javaagent`; no game
files are changed, and removing the mod leaves the world as it was). Built on Arbor's public API only.

![A player's kill counted in the chat: "You now have 1 kills."](docs/media/kdr-kill.png)

## Commands

| Command | What | Who |
|---------|------|-----|
| `/kdr` or `/kdrt` | Your kills, deaths, K/D ratio and rank. | players |
| `/kdr <player>` | Another player's record, online or not (by name, case-insensitive). | anyone, console too |
| `/kdrtop [n]` | The leaderboard (default 10, at most 15): a screen for players running Arbor 0.7.0+, the same list in chat for everyone else and the console. The screen has Refresh and Close, and shows your own row when you are not in the top. | anyone |
| `/kdrhelp` | The commands, as clickable chat lines. | anyone |
| `/kdrboard` | Toggles the sidebar top list for everyone, until the next restart. Permission node `kdr.board` (default op level 2). | op level 2 |

![/kdr in the chat](docs/media/kdr-kdr.png)

![/kdrtop in the chat](docs/media/kdr-kdrtop.png)

![The /kdrboard sidebar with the top list](docs/media/kdr-sidebar.png)

The ratio is kills divided by deaths; with no deaths it is the kill count, and "-" when there is nothing yet.
With `tellPlayers`, a kill shows on the action bar ("Kill: Name | 3 kills, K/D 1.50") and a death in the
chat, which the death screen shows ("You died. 2 deaths, K/D 0.50."). The sidebar is "K/D leaderboard", ranked
lines "1. Name kills/deaths".

![The death message "You now have 1 deaths." on the death screen](docs/media/kdr-death.png)

## Config

`config/kdr.properties`, written on first start with the defaults:

| Key | Default | What |
|-----|---------|------|
| `sidebar` | `false` | Show the top list on the sidebar from the start. |
| `sidebarSize` | `5` | Lines on the sidebar (1 to 15). |
| `tellPlayers` | `true` | Send "You now have N kills/deaths." |
| `countMobKills` | `false` | Also count mobs a player kills (the Spigot plugin counts players only). |

## Data

One side file, `arbor-data/kdr/server.properties` (never the world save), one entry per player:
`p.<uuid>=name|kills|deaths`. Arbor writes it through a temporary file and an atomic rename on every
change, so a crash leaves the old or the new file. A value that does not parse is logged and skipped,
never overwritten or half-read. Fresh start: the Spigot plugin's data is not imported.

## How a kill is found

Every death counts for the victim. The killer is `PlayerDeath.killer()` (Arbor 0.4.0): the damage source's
causing entity, so a player's arrow counts as that player's kill. A kill is credited only when the killer is
present and is not the victim: a player who damages themselves is their own killer, which counts as a death
only, and `/kill` (no killer) is a death only. Mob deaths come from `onEntityDeath` (players never reach it).

`/kdr <player>` looks the name up in the stored records first, then asks `Server.playerId` (the server's user
cache, case-insensitive), so a player who is offline, or who changed their name since the record was written,
is found. The stored data format is unchanged.

## Arbor API gaps (all from this port)

| Gap | Status |
|-----|--------|
| Killer of a player death (the death message was parsed before) | **Resolved in Arbor 0.4.0:** `PlayerDeath.killer()`; the message parser is gone. |
| Looking up an offline player by name | **Resolved in Arbor 0.4.0:** `Server.playerId(name)`. |
| Per-player sidebar | Available: `Player.sidebar()` is a sidebar only that player sees. `/kdrboard` is still a server-wide toggle; a per-player toggle is a possible follow-up. |

## Build and check

Needs a JDK 25 and a checkout of Arbor 0.7.0 or newer (`requires-arbor=0.7.0`) (`ARBOR_REPO=PATH`, default `../arbor` then `../mc-arbor`).

```sh
JAVA_HOME=/path/to/jdk-25 ./gradlew jar      # build/libs/kdr.jar
JAVA_HOME=/path/to/jdk-25 ./check.sh         # build + a real 26.3 server, pass or fail
```

`check.sh` runs `scripts/run-kdr-test.sh` on a fresh flat world with two scripted clients: one player
is killed by the other (`damage ... minecraft:player_attack by ...`), respawns and is `/kill`ed (a death
with no killer), a zombie is killed, a player damages themselves (a death, no kill), then `/kdr`,
`/kdr <name>`, `/kdrtop` and the sidebar are checked, the server is restarted, one stored name is changed
and `/kdr` finds that offline player through `Server.playerId`, and the counts are read back. Game files are never in this repo
(`MC_SERVER_JAR`, default `/root/scratch/arbor-dl/jar/server.jar`; the EULA must be accepted in
`ARBOR_EULA_FILE`). The test server listens on 127.0.0.1 only (`ARBOR_PORT`, default 25650).

## Not ported yet

Other permission nodes (`kdrt.info`, ...; here only `/kdrboard` needs op, as `kdr.board`), the version info
page, tab completion of offline names (`/kdr` takes a free word so offline players work), importing the Spigot plugin's data, per-player sidebar (open API gap), reset command, resetting on a schedule.

## Install

Put `kdr.jar` in the server's `mods/` folder next to the Arbor agent (see Arbor's README).

## License

MIT, see `LICENSE`.
