#!/usr/bin/env bash
# Proves kdr on a real 26.3 server with the arbor agent, a fresh flat world and arbor's scripted
# client (scripts/join_bot.py there), using arbor's own test-server helpers. Two bots join.
#
#   JAVA_HOME=<jdk 25> MC_SERVER_JAR=<official server.jar> ARBOR_REPO=<arbor checkout> \
#     ARBOR_SERVER_DIR=<empty folder with the accepted eula.txt> scripts/run-kdr-test.sh
#
# Run 1: both bots are put in survival. The console deals KillerBot's player attack to VictimBot
#   (`damage VictimBot 1000 minecraft:player_attack by KillerBot`): VictimBot dies "slain by KillerBot"
#   -> 1 kill, 1 death. VictimBot respawns and is /kill-ed: a death with no killer. KillerBot damages
#   itself (`damage KillerBot ... by KillerBot`): a death, no kill. A zombie is killed
#   "by" KillerBot (countMobKills=true in this test's config). /kdr, /kdr <name>, /kdrtop, the sidebar.
# Run 2: same world, restarted, VictimBot's stored name changed: /kdr victimbot (offline, any case) finds it by
#   Server.playerId; the counts are read back from the side file; the file is intact (no
#   temporary files left behind) and the world folder holds nothing of the mod.
# Loopback only (127.0.0.1), offline mode; the server is stopped by its own PID every time.
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
: "${JAVA_HOME:?set JAVA_HOME to a JDK 25}"
: "${MC_SERVER_JAR:?set MC_SERVER_JAR to the official server jar}"
: "${ARBOR_SERVER_DIR:?set ARBOR_SERVER_DIR to the test server folder}"
if [ -z "${ARBOR_REPO:-}" ]; then ARBOR_REPO="$HERE/../arbor"; [ -d "$ARBOR_REPO" ] || ARBOR_REPO="$HERE/../mc-arbor"; fi
ARBOR_REPO="$(cd "$ARBOR_REPO" && pwd)"
DIR="$ARBOR_SERVER_DIR"
PORT="${ARBOR_PORT:-25650}"
source "$ARBOR_REPO/scripts/test-server-lib.sh"

arbor_port_free "$PORT" || { echo "port $PORT is in use; set ARBOR_PORT" >&2; exit 1; }
arbor_prepare_dir "$DIR" "$PORT" 1
rm -f "$DIR"/mods/*.jar
cp "$HERE/build/libs/kdr.jar" "$DIR/mods/"
# requires-arbor is the release that will carry the APIs (0.4.0, tentative). While the arbor checkout is a
# snapshot that still reports an older version (it has the APIs, not the number), the copy under test is patched
# to require that checkout's own version; the jar in build/libs is untouched.
ARBOR_NOW="$(sed -n 's/.*ARBOR = "\([0-9.]*\)".*/\1/p' "$ARBOR_REPO/agent/src/dev/danielstephenson/arbor/agent/Versions.java")"
NEED="$(sed -n 's/^requires-arbor=//p' "$HERE/resources/arbor-mod.properties")"
if [ -n "$ARBOR_NOW" ] && [ "$(printf '%s\n%s\n' "$NEED" "$ARBOR_NOW" | sort -V | head -1)" != "$NEED" ]; then
  echo "note: arbor checkout reports $ARBOR_NOW, kdr requires $NEED (tentative release): testing a copy that requires $ARBOR_NOW"
  python3 -I - "$DIR/mods/kdr.jar" "$ARBOR_NOW" <<'PY'
import sys, zipfile, shutil, re
jar, ver = sys.argv[1], sys.argv[2]
tmp = jar + ".new"
with zipfile.ZipFile(jar) as zi, zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as zo:
    for it in zi.infolist():
        data = zi.read(it.filename)
        if it.filename == "arbor-mod.properties":
            data = re.sub(rb"(?m)^requires-arbor=.*$", b"requires-arbor=" + ver.encode(), data)
        zo.writestr(it, data)
shutil.move(tmp, jar)
PY
fi
printf 'countMobKills=true\nsidebar=true\nsidebarSize=3\n' > "$DIR/config/kdr.properties"
export ARBOR_AGENT="$ARBOR_REPO/build/jars/arbor-agent.jar"
bot() { python3 -I "$ARBOR_REPO/scripts/join_bot.py" "$PORT" "$1" "$2" --events > "$1.$3.log" 2>&1 & }
cd "$DIR"
trap arbor_cleanup EXIT

start_server console.log
wait_for '1 mod(s) loaded' 60
wait_for 'loaded: /kdr, /kdrt, /kdrtop, /kdrhelp, /kdrboard' 60
wait_for 'Done (' 240
bot KillerBot 70 r1; KP=$!
bot VictimBot 70 r1; VP=$!
wait_for 'KillerBot joined the game' 40
wait_for 'VictimBot joined the game' 40
echo "gamemode survival KillerBot" >&3
echo "gamemode survival VictimBot" >&3
echo "op KillerBot" >&3
sleep 2
# the leaderboard hologram: set where KillerBot stands (packets only), then it follows the deaths below
echo "execute as KillerBot run kdrholo set" >&3
wait_for 'hologram shown at minecraft:overworld' 30
echo "damage VictimBot 1000 minecraft:player_attack by KillerBot" >&3
wait_for 'KillerBot killed VictimBot -> 1 kills, 0 deaths' 30
wait_for 'VictimBot died (.*): VictimBot was slain by KillerBot -> 0 kills, 1 deaths' 30
echo 'tellraw VictimBot "arbor-cue respawn"' >&3
sleep 4
echo "kill VictimBot" >&3
wait_for 'VictimBot died .*-> 0 kills, 2 deaths' 30
[ "$(grep -c 'killed VictimBot' console.log)" = 1 ] || { echo "the /kill was credited to someone" >&2; exit 1; }
echo "summon minecraft:zombie 0 -60 0 {NoAI:1b,PersistenceRequired:1b}" >&3
sleep 2
echo "damage @e[type=minecraft:zombie,limit=1] 100 minecraft:player_attack by KillerBot" >&3
wait_for 'KillerBot killed minecraft:zombie -> 2 kills, 0 deaths' 30
echo 'tellraw KillerBot "arbor-cue respawn"' >&3
sleep 4
# self-damage: KillerBot is both victim and causing entity: a death, never a kill
echo "damage KillerBot 1000 minecraft:player_attack by KillerBot" >&3
wait_for 'KillerBot died .*-> 2 kills, 1 deaths' 30
sleep 1
echo "execute if entity @e[type=minecraft:text_display]" >&3
wait_for 'Test failed' 30
[ "$(grep -c 'killed KillerBot' console.log)" = 0 ] || { echo "self-damage was credited as a kill" >&2; exit 1; }
echo 'tellraw KillerBot "arbor-cue respawn"' >&3
sleep 4
echo "execute as KillerBot run kdr" >&3
echo "kdr VictimBot" >&3
echo "kdr nobody" >&3
echo "kdrtop" >&3
echo "kdrhelp" >&3
echo "execute as KillerBot run kdrtop" >&3
wait_for 'viewed the top list' 30
sleep 2
echo "execute as KillerBot run kdrholo remove" >&3
wait_for 'hologram removed by KillerBot' 30
sleep 2
echo "execute as KillerBot run kdrholo set" >&3
wait_for 'hologram set at .* by KillerBot' 30
sleep 2
echo 'tellraw KillerBot "arbor-cue leave"' >&3
echo 'tellraw VictimBot "arbor-cue leave"' >&3
wait "$KP" || true; wait "$VP" || true
cat KillerBot.r1.log
expect 'told KillerBot \(action bar\): Kill: VictimBot \| 1 kill, K/D 1.00' console.log "the killer told (action bar)"
expect 'You died. 2 deaths, K/D 0.00' VictimBot.r1.log "the victim told"
expect 'bot: hologram [0-9]* added at' KillerBot.r1.log "the hologram reached the killer's client"
expect 'bot: hologram [0-9]* added at' VictimBot.r1.log "the hologram reached the other player's client"
expect 'bot: hologram [0-9]* data: .*K/D leaderboard' KillerBot.r1.log "the hologram's title"
expect 'bot: hologram [0-9]* data: .*1\. .*KillerBot.*2/1' KillerBot.r1.log "the hologram updated to the final standing"
expect 'bot: hologram [0-9]* removed' KillerBot.r1.log "/kdrholo remove took it away"
expect 'KDR Tracker: kills, deaths' console.log "/kdrhelp"
expect '/kdrtop \[n\] - the leaderboard' console.log "/kdrhelp lists /kdrtop"
expect 'KillerBot - Kills: 2, Deaths: 1, K/D Ratio: 2.00 \(#1 of 2\)' KillerBot.r1.log "/kdr for the player"
expect 'K/D leaderboard' KillerBot.r1.log "the sidebar title"
expect '1\. KillerBot 2/1' KillerBot.r1.log "the sidebar line"
expect 'VictimBot - Kills: 0, Deaths: 2, K/D Ratio: 0.00' console.log "/kdr <name>"
expect 'No record for nobody: ' console.log "unknown player"
expect '1\. KillerBot 2.00 \(2 kills, 1 deaths\)' console.log "/kdrtop"
expect '2\. VictimBot 0.00 \(0 kills, 2 deaths\)' console.log "/kdrtop second"
stop_server
python3 -I "$ARBOR_REPO/scripts/check-world-clean.py" world || { echo "the saved world holds a hologram" >&2; exit 1; }
grep -E 'arbor|\[kdr' console.log | grep -v hooked | tail -25
find arbor-data -type f
ls arbor-data/kdr | grep -qv tmp || { echo "no side file" >&2; exit 1; }
! find arbor-data -name '*.tmp' | grep -q . || { echo "temporary file left behind" >&2; exit 1; }
! grep -rl 'KillerBot|' world 2>/dev/null | grep -q . || { echo "mod data leaked into the world save" >&2; exit 1; }

# offline lookup through Server.playerId: store VictimBot under another name, so only the
# server's user cache (name -> id) can find the record; the value format is untouched
sed -i 's/^\(p\.[0-9a-f-]*=\)VictimBot|/\1OldVictim|/' arbor-data/kdr/server.properties
grep -q '=OldVictim|0|2$' arbor-data/kdr/server.properties || { echo "could not rename the stored name for the test" >&2; exit 1; }

start_server console2.log
wait_for 'Done (' 240
wait_for '2 players on record' 5 || wait_for 'players on record' 5
echo "kdr KillerBot" >&3
echo "kdr victimbot" >&3
wait_for 'OldVictim - Kills: 0, Deaths: 2' 30
expect 'OldVictim - Kills: 0, Deaths: 2, K/D Ratio: 0.00' console2.log "/kdr on an offline player (found by Server.playerId, any case)"
expect 'KillerBot - Kills: 2, Deaths: 1, K/D Ratio: 2.00' console2.log "counts after the restart"
expect '2 players on record' console2.log "records loaded"
# the hologram place was kept in the mod's data file and is shown again after the restart; still nothing in the level
expect 'hologram shown at minecraft:overworld' console2.log "the hologram came back after the restart"
echo "execute if entity @e[type=minecraft:text_display]" >&3
wait_for 'Test failed' 30
stop_server
python3 -I "$ARBOR_REPO/scripts/check-world-clean.py" world || { echo "the saved world holds a hologram after the restart" >&2; exit 1; }
trap - EXIT
