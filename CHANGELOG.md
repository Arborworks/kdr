# Changelog

## Unreleased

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
