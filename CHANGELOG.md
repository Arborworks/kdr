# Changelog

## Unreleased

- Fixed: a death and the killer's kill are saved in one write (`DataStore.setAll`), so a crash or a failed save keeps both or neither;
  before, a crash between the two writes could count a death with no kill.
- Fixed: the rank in `/kdr` and the "your row" in the leaderboard screen are found by player id, not by name (two records with the
  same name, after a rename, could show the wrong rank). `/kdr <name>` asks the server's user cache first, so a new name wins over a stale stored one.
- Docs: `/kdrhelp` lists itself and `/kdrholo`; the README's `tellPlayers` row matches the real messages, and its old screenshots are marked as old;
  the build note says Arbor 0.8.0.
- Docs: the README gives the real lookup order of `/kdr <player>` (the server's user cache, then the stored names), names `/kdrholo` among the
  op commands and the `hologram` entry in the data file, says what `check.sh` runs, and marks every old screenshot as old.

## 0.2.0 (2026-12-15)

- Fixed: a damaged record is left as it is on join, death and kill (it was overwritten before), and the counters stop at the maximum
  instead of wrapping to 0.
- New `/kdrholo set` and `/kdrholo remove` (permission node `kdr.hologram`, default op level 2): the top list floats where the
  operator stands, as a hologram (Arbor's packet-only text display, so nothing is added to or saved in the world), and updates on
  every kill and death. The place is kept in kdr's data file and shown again after a restart. Config key `hologramSize` (1-10, default 5).
  `requires-arbor` is now `0.8.0` (holograms). Stored records are unchanged.
- UX: `/kdrtop [n]` opens a leaderboard screen (rank, player, kills, deaths, K/D; your own row when outside the
  list; Refresh and Close) on Arbor 0.7.0 clients, with the chat list as the fallback for vanilla clients and the console.
- UX: `/kdr` shows your rank ("#1 of 2"), is clickable to the leaderboard, and a missing record explains why. New `/kdrhelp`.
- UX: kills show on the action bar, deaths in chat, with correct plurals ("1 kill") and the ratio; a 0/0 ratio shows "-".
- UX: the sidebar is titled "K/D leaderboard" with ranked lines; `/kdrboard` uses the permission node `kdr.board` (default op level 2, as before).
- `requires-arbor` is now `0.7.0` (screens, rich text, permission nodes). Stored data is unchanged.

- Docs: screenshots of the commands, the sidebar and the kill/death messages (`docs/media/`, taken by `scripts/doc-shots-steps.sh`).
- The killer now comes from `PlayerDeath.killer()` (a player's arrow counts as that player's kill). The death-message
  parser is deleted. A kill needs a killer who is not the victim: self-damage is a death only, as is `/kill`.
- `/kdr <player>` also finds offline players (and renamed ones) through `Server.playerId`, after the stored names.
- `requires-arbor` is now `0.4.0`.
- Stored data (`arbor-data/kdr/server.properties`, `p.<uuid>=name|kills|deaths`) is unchanged and loads as before.
- Killer and offline-lookup gaps marked resolved in the README; the per-player sidebar gap stays open.
- The check now proves a PvP kill, `/kill`, self-damage and an offline `/kdr`.

## 0.1.0

- First version: kills, deaths and K/D ratio, `/kdr`, `/kdrtop`, optional sidebar.
