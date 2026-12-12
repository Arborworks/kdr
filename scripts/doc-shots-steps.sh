# Takes the README screenshots of kdr (docs/media). Steps for Arbor's scripts/run-test-client.sh; rerun with
# (ports, display and folders are examples; <arbor> is an Arbor 0.4.0 checkout with built jars):
#   mkdir -p <server-dir>/config && cp <eula.txt> <server-dir>/ && printf 'countMobKills=true\nsidebarSize=5\n' > <server-dir>/config/kdr.properties
#   JAVA_HOME=<jdk25> MC_SERVER_JAR=<server.jar> ARBOR_PORT=25661 ARBOR_PACK_PORT=26661 ARBOR_DISPLAY=:161 \
#     ARBOR_SERVER_DIR=<server-dir> ARBOR_SHOTS=<raw-shots-dir> ARBOR_SERVER_MODS=$PWD/build/libs/kdr.jar \
#     ARBOR_CLIENT_STEPS=$PWD/scripts/doc-shots-steps.sh <arbor>/scripts/run-test-client.sh
# Then crop each shot: convert in.png -crop 854x480+85+80 +repage -strip out.png
say() { client_key t; sleep 1; xdotool type --delay 40 "$1"; sleep 0.5; client_key Return; }
sleep 14
echo "op ArborDev" >&3
echo "gamemode survival ArborDev" >&3
sleep 3
# a kill: a zombie killed by the player (countMobKills=true)
echo "summon minecraft:zombie ~ ~ ~ {NoAI:1b,PersistenceRequired:1b}" >&3
sleep 2
echo "damage @e[type=minecraft:zombie,limit=1] 1000 minecraft:player_attack by ArborDev" >&3
wait_for 'ArborDev killed minecraft:zombie' 30
sleep 1.5
client_shot kdr-01-kill
sleep 10
# a death
echo "kill ArborDev" >&3
wait_for 'ArborDev died' 30
sleep 2
client_shot kdr-02-death-screen
sleep 8
xdotool mousemove 512 363; sleep 0.5; xdotool click 1
sleep 5
client_shot kdr-02b-after-respawn
say "/kdr"
sleep 1.5
client_shot kdr-03-kdr
sleep 10
say "/kdrtop"
sleep 1.5
client_shot kdr-04-kdrtop
sleep 10
say "/kdrboard"
sleep 3
client_shot kdr-05-sidebar
