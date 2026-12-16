package dev.danielstephenson.arbor.kdr;

import dev.danielstephenson.arbor.api.ArgType;
import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.CommandSender;
import dev.danielstephenson.arbor.api.DataStore;
import dev.danielstephenson.arbor.api.Hologram;
import dev.danielstephenson.arbor.api.Location;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Node;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.ScreenEvents;
import dev.danielstephenson.arbor.api.ScreenSession;
import dev.danielstephenson.arbor.api.Text;
import dev.danielstephenson.arbor.api.Ui;
import dev.danielstephenson.arbor.api.UiScreen;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * KDR Tracker for Arbor: counts every player's kills and deaths ({@code /kdr [player]},
 * {@code /kdrtop [n]}, optional sidebar). A port of the KDRTracker Spigot plugin on Arbor's public API.
 *
 * <p>Data: one entry per player in the mod's server data ({@code arbor-data/kdr/server.properties}),
 * key {@code p.<uuid>}, value {@code name|kills|deaths}. Arbor writes every change at once through a
 * temporary file and an atomic rename, so a crash leaves the old or the new file, never half of one;
 * a value that does not parse is skipped and logged, not overwritten. The world save is never touched.
 *
 * <p>Who killed a player: {@code PlayerDeath.killer()} (Arbor 0.4.0), the damage source's causing entity, so a
 * player's arrow counts as that player's kill. No killer, or the victim themselves ({@code /kill}-style
 * self-damage), is a death only.
 */
public final class Kdr implements ArborMod {
    static final String PREFIX = "p.";
    static final String HOLOGRAM_KEY = "hologram";

    private ModContext ctx;
    private ModLogger log;
    private DataStore data;
    private boolean sidebarOn;
    private int sidebarSize;
    private boolean tell;
    private boolean mobKills;
    private int hologramSize;
    /** Where the leaderboard hologram floats (null: none); kept in the data file under {@link #HOLOGRAM_KEY}. */
    private Location hologramAt;
    private Hologram hologram;

    @Override
    public String id() {
        return "kdr";
    }

    @Override
    public void onLoad(ModContext context) {
        ctx = context;
        log = context.logger();
        data = context.serverData();
        sidebarOn = context.config().getBoolean("sidebar", false);
        sidebarSize = Math.max(1, Math.min(15, context.config().getInt("sidebarSize", 5)));
        tell = context.config().getBoolean("tellPlayers", true);
        mobKills = context.config().getBoolean("countMobKills", false);
        hologramSize = Math.max(1, Math.min(10, context.config().getInt("hologramSize", 5)));
        hologramAt = data.get(HOLOGRAM_KEY).flatMap(Kdr::decodeLocation).orElse(null);

        context.events().onPlayerJoin(p -> {
            Tally r = get(p.uuid()).orElse(new Tally(p.name(), 0, 0));
            if (!damaged(p.uuid()) && (!r.name().equals(p.name()) || get(p.uuid()).isEmpty())) {
                put(p.uuid(), r.named(p.name()));
            }
            refreshBoards();
        });
        context.events().onPlayerDeath(e -> {
            Player victim = e.player();
            // a kill needs a killer who is not the victim (a player who damages themselves is their own killer)
            Optional<Player> killer = e.killer().filter(k -> !k.uuid().equals(victim.uuid()));
            Tally vr = get(victim.uuid()).orElse(new Tally(victim.name(), 0, 0)).named(victim.name()).withDeath();
            Tally kr = killer.map(k -> get(k.uuid()).orElse(new Tally(k.name(), 0, 0)).named(k.name()).withKill()).orElse(null);
            // the death and the kill are saved in one write: a crash keeps both or neither, never one without the other
            Map<String, String> changes = new LinkedHashMap<>();
            addChange(changes, victim.uuid(), vr);
            if (kr != null) {
                addChange(changes, killer.get().uuid(), kr);
            }
            save(changes);
            log.info(victim.name() + " died (" + e.damageType() + "): " + e.message() + " -> "
                    + vr.kills() + " kills, " + vr.deaths() + " deaths");
            if (tell) {
                // chat, because the death screen shows chat and no action bar
                tellChat(victim, "You died. " + plural(vr.deaths(), "death") + ", K/D " + vr.ratioText() + ".");
            }
            if (kr != null) {
                Player k = killer.get();
                log.info(k.name() + " killed " + victim.name() + " -> " + kr.kills() + " kills, " + kr.deaths() + " deaths");
                if (tell) {
                    tellKill(k, kr, "Kill: " + victim.name());
                }
            }
            refreshBoards();
        });
        if (mobKills) {
            // players never reach onEntityDeath, so this is mobs only
            context.events().onEntityDeath(e -> e.killer().ifPresent(k -> {
                Tally kr = get(k.uuid()).orElse(new Tally(k.name(), 0, 0)).named(k.name()).withKill();
                put(k.uuid(), kr);
                log.info(k.name() + " killed " + e.entity().typeId() + " -> " + kr.kills() + " kills, " + kr.deaths() + " deaths");
                if (tell) {
                    tellKill(k, kr, "Kill");
                }
                refreshBoards();
            }));
        }
        context.events().onServerStarted(s -> refreshBoards());

        for (String name : List.of("kdr", "kdrt")) {
            context.commands().command(name).optionalArgument("player", ArgType.WORD).executes(this::stats);
        }
        context.commands().command("kdrtop").optionalArgument("count", ArgType.INTEGER).executes(this::top);
        context.commands().command("kdrhelp").executes(this::help);
        context.commands().command("kdrboard").permission("kdr.board", 2).executes(sender -> {
            sidebarOn = !sidebarOn;
            refreshBoards();
            sender.reply("KDR sidebar " + (sidebarOn ? "on" : "off") + " for everyone (until the server restarts; config key 'sidebar' sets the default).");
        });
        context.commands().command("kdrholo").permission("kdr.hologram", 2)
                .literal("set", c -> c.executes(this::hologramSet))
                .literal("remove", c -> c.executes(this::hologramRemove))
                .executes(sender -> sender.reply("Usage: /kdrholo set (floating top list where you stand) or /kdrholo remove"));
        log.info("loaded: /kdr, /kdrt, /kdrtop, /kdrhelp, /kdrboard, /kdrholo (game " + context.gameVersion() + "; mob kills "
                + (mobKills ? "counted" : "not counted") + "; " + all().size() + " players on record)");
    }

    // ---- commands

    private void stats(CommandSender sender) {
        String target = sender.args().has("player") ? sender.args().string("player") : null;
        Optional<Tally> r;
        UUID id = null;
        if (target == null) {
            Optional<Player> me = sender.player();
            if (me.isEmpty()) {
                sender.reply("The console has no record of its own. Use /kdr <player>, or /kdrtop for the leaderboard.");
                return;
            }
            id = me.get().uuid();
            r = Optional.of(get(id).orElse(new Tally(me.get().name(), 0, 0)));
        } else {
            // the server's user cache knows the current name; a stored name can be out of date (renamed player),
            // so the cache is asked first and the stored names only after it
            id = ctx.server().playerId(target).filter(u -> get(u).isPresent()).orElse(null);
            if (id != null) {
                r = get(id);
            } else {
                Optional<Map.Entry<UUID, Tally>> byName = all().entrySet().stream()
                        .filter(x -> x.getValue().name().equalsIgnoreCase(target)).findFirst();
                id = byName.map(Map.Entry::getKey).orElse(null);
                r = byName.map(Map.Entry::getValue);
            }
            if (r.isEmpty()) {
                sender.reply("No record for " + target + ": they have not joined since the tracker was installed, or the name is misspelled. /kdrtop lists who has one.");
                return;
            }
        }
        Tally rec = r.get();
        List<Tally> ranked = ranked();
        int rank = id == null ? 0 : rankOf(id);
        String line = rec.name() + " - Kills: " + rec.kills() + ", Deaths: " + rec.deaths() + ", K/D Ratio: " + rec.ratioText()
                + (rank > 0 ? " (#" + rank + " of " + ranked.size() + ")" : "");
        sender.reply(Text.literal(line).color("gold").hover("Click for the leaderboard").runCommand("/kdrtop"));
        log.info(sender.name() + " viewed the record of " + rec.name() + ": " + rec.kills() + "/" + rec.deaths());
    }

    private void top(CommandSender sender) {
        int asked = sender.args().has("count") ? sender.args().integer("count") : 10;
        int n = Math.max(1, Math.min(15, asked));
        if (n != asked) {
            sender.reply("The list shows 1 to 15 players; showing " + n + ".");
        }
        List<Tally> list = ranked();
        if (list.isEmpty()) {
            sender.reply("Nobody has a record yet. Kills and deaths are counted from now on.");
            return;
        }
        List<Tally> shown = list.subList(0, Math.min(n, list.size()));
        Optional<Player> me = sender.player();
        if (me.isPresent()) {
            ScreenSession screen = me.get().openScreen(leaderboard(shown, list, me.get()), new ScreenEvents() {
                @Override
                public void onClick(ScreenSession s, String buttonId) {
                    if (buttonId.equals("refresh")) {
                        List<Tally> now = ranked();
                        s.replace(leaderboard(now.subList(0, Math.min(n, now.size())), now, s.player()));
                    } else {
                        s.close();
                    }
                }
            });
            if (screen.isOpen()) {
                log.info(sender.name() + " opened the leaderboard screen (" + list.size() + " players)");
                return;
            }
        }
        // console, a vanilla client, or a screen that could not open: the same list in the chat
        sender.reply("Top " + shown.size() + " by K/D ratio:");
        int i = 1;
        for (Tally r : shown) {
            sender.reply(i++ + ". " + r.name() + " " + r.ratioText() + " (" + r.kills() + " kills, " + r.deaths() + " deaths)");
        }
        log.info(sender.name() + " viewed the top list (" + list.size() + " players)");
    }

    /** The leaderboard as a server screen: rank, name, kills, deaths, ratio, then the viewer's own row. */
    private static UiScreen leaderboard(List<Tally> shown, List<Tally> all, Player viewer) {
        List<Node> cells = new ArrayList<>();
        for (String h : List.of("#", "Player", "Kills", "Deaths", "K/D")) {
            cells.add(Ui.label(h));
        }
        int rank = 1;
        for (Tally r : shown) {
            addRow(cells, rank++, r);
        }
        List<Node> col = new ArrayList<>();
        col.add(Ui.grid(5, cells.toArray(new Node[0])));
        int mine = rankOf(viewer.uuid()) - 1;
        for (int i = mine; i >= 0 && i < all.size(); i++) {
            if (i >= shown.size()) {
                col.add(Ui.label("Your rank (outside the list above):"));
                col.add(Ui.grid(5, rowCells(i + 1, all.get(i)).toArray(new Node[0])));
            }
            break;
        }
        col.add(Ui.label(all.size() + (all.size() == 1 ? " player" : " players") + " on record. Ratio is kills per death (kills when there are no deaths)."));
        col.add(Ui.row(Ui.button("refresh", "Refresh"), Ui.button("close", "Close")));
        return UiScreen.builder("K/D leaderboard").root(Ui.column(col.toArray(new Node[0]))).build();
    }

    private static void addRow(List<Node> cells, int rank, Tally r) {
        cells.addAll(rowCells(rank, r));
    }

    private static List<Node> rowCells(int rank, Tally r) {
        return List.of(Ui.label(String.valueOf(rank)), Ui.label(r.name()), Ui.label(String.valueOf(r.kills())),
                Ui.label(String.valueOf(r.deaths())), Ui.label(r.ratioText()));
    }

    private void help(CommandSender sender) {
        sender.reply(Text.literal("KDR Tracker: kills, deaths and the K/D ratio").color("gold").bold());
        helpLine(sender, "/kdr", "your record (/kdrt is the short form)");
        helpLine(sender, "/kdr <player>", "another player's record, online or not");
        helpLine(sender, "/kdrtop [n]", "the leaderboard (a screen with Arbor, else chat)");
        helpLine(sender, "/kdrhelp", "this list");
        if (sender.hasPermission("kdr.board", 2)) {
            helpLine(sender, "/kdrboard", "toggle the sidebar top list");
        }
        if (sender.hasPermission("kdr.hologram", 2)) {
            helpLine(sender, "/kdrholo set|remove", "float the top list where you stand, or take it away");
        }
    }

    private static void helpLine(CommandSender sender, String command, String what) {
        sender.reply(Text.literal(command).color("yellow").suggestCommand(command.split(" ")[0]).append(Text.literal(" - " + what).color("gray")));
    }

    // ---- feedback

    private void tellKill(Player k, Tally kr, String what) {
        String msg = what + " | " + plural(kr.kills(), "kill") + ", K/D " + kr.ratioText();
        k.sendActionBar(msg);
        log.info("told " + k.name() + " (action bar): " + msg);
    }

    private void tellChat(Player p, String msg) {
        p.sendMessage(msg);
        log.info("told " + p.name() + ": " + msg);
    }

    private static String plural(int n, String word) {
        return n + " " + word + (n == 1 ? "" : "s");
    }

    // ---- hologram: the top list as floating text (packets only, nothing saved in the world)

    private void hologramSet(CommandSender sender) {
        Optional<Player> me = sender.player();
        if (me.isEmpty()) {
            sender.reply("Stand where the list should float and run /kdrholo set as a player.");
            return;
        }
        Location at = me.get().location();
        hologramAt = new Location(at.dimension(), at.x(), at.y() + 2, at.z(), 0f, 0f);
        data.set(HOLOGRAM_KEY, encodeLocation(hologramAt));
        removeHologram();
        refreshHologram();
        sender.reply(hologram != null ? "The leaderboard now floats here." : "Could not show the hologram (see the log).");
        log.info("hologram set at " + encodeLocation(hologramAt) + " by " + sender.name());
    }

    private void hologramRemove(CommandSender sender) {
        hologramAt = null;
        data.remove(HOLOGRAM_KEY);
        removeHologram();
        sender.reply("The leaderboard hologram is gone.");
        log.info("hologram removed by " + sender.name());
    }

    private void removeHologram() {
        if (hologram != null) {
            hologram.remove();
            hologram = null;
        }
    }

    private void refreshBoards() {
        refreshSidebar();
        refreshHologram();
    }

    private void refreshHologram() {
        if (hologramAt == null) {
            return;
        }
        Text text = hologramText();
        try {
            if (hologram == null || hologram.removed()) {
                hologram = ctx.server().holograms().create(hologramAt, text).background(0x90000000).shadow(true);
                log.info("hologram shown at " + encodeLocation(hologramAt));
            } else {
                hologram.setText(text);
            }
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException e) {
            // an old Arbor, a dimension that no longer exists, or the server not started yet: the next refresh tries again
            hologram = null;
            log.warn("hologram not shown: " + e.getMessage());
        }
    }

    private Text hologramText() {
        Text text = Text.literal("K/D leaderboard").color("gold").bold();
        List<Tally> list = ranked();
        if (list.isEmpty()) {
            return text.append(Text.literal("\nno kills yet").color("gray"));
        }
        int i = 1;
        for (Tally r : list.subList(0, Math.min(hologramSize, list.size()))) {
            text = text.append(Text.literal("\n" + i + ". ").color("yellow"))
                    .append(Text.literal(r.name() + " " + r.kills() + "/" + r.deaths()).color("white"));
            i++;
        }
        return text;
    }

    static String encodeLocation(Location l) {
        return l.dimension() + "|" + l.x() + "|" + l.y() + "|" + l.z();
    }

    static Optional<Location> decodeLocation(String s) {
        String[] f = s.split("\\|");
        if (f.length != 4) {
            return Optional.empty();
        }
        try {
            return Optional.of(new Location(f[0], Double.parseDouble(f[1]), Double.parseDouble(f[2]),
                    Double.parseDouble(f[3]), 0f, 0f));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    // ---- sidebar

    private void refreshSidebar() {
        if (!sidebarOn) {
            ctx.server().sidebar().clear();
            return;
        }
        List<String> lines = new ArrayList<>();
        List<Tally> top = ranked();
        for (Tally r : top.subList(0, Math.min(sidebarSize, top.size()))) {
            lines.add((lines.size() + 1) + ". " + r.name() + " " + r.kills() + "/" + r.deaths());
        }
        if (lines.isEmpty()) {
            lines.add("no kills yet");
        }
        ctx.server().sidebar().title("K/D leaderboard").lines(lines);
        log.info("sidebar: " + String.join(", ", lines));
    }

    // ---- data

    private List<Tally> ranked() {
        return rankedRows().stream().map(Map.Entry::getValue).toList();
    }

    /** The 1-based place of the player in the ranking, 0 when there is no record. */
    private int rankOf(UUID id) {
        List<Map.Entry<UUID, Tally>> rows = rankedRows();
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).getKey().equals(id)) {
                return i + 1;
            }
        }
        return 0;
    }

    private List<Map.Entry<UUID, Tally>> rankedRows() {
        List<Map.Entry<UUID, Tally>> list = new ArrayList<>(all().entrySet());
        list.sort(Map.Entry.comparingByValue(Comparator.comparingDouble(Tally::ratio).reversed()
                .thenComparing(Comparator.comparingInt(Tally::kills).reversed())
                .thenComparing(Tally::name, String.CASE_INSENSITIVE_ORDER)));
        return list;
    }

    private Optional<Tally> get(UUID id) {
        return data.get(PREFIX + id).flatMap(v -> {
            Optional<Tally> r = Tally.decode(v);
            if (r.isEmpty()) {
                log.warn("record of " + id + " is damaged (" + v + "); ignored, left as it is");
            }
            return r;
        });
    }

    /** True when a record is stored for the player but does not parse: it is kept for a person to repair. */
    private boolean damaged(UUID id) {
        return data.get(PREFIX + id).filter(v -> Tally.decode(v).isEmpty()).isPresent();
    }

    private void put(UUID id, Tally r) {
        Map<String, String> changes = new LinkedHashMap<>();
        addChange(changes, id, r);
        save(changes);
    }

    /** Adds the change unless a damaged record is stored for the player (kept for a person to repair). */
    private void addChange(Map<String, String> changes, UUID id, Tally r) {
        if (damaged(id)) {
            log.warn("record of " + id + " is damaged; not replaced, this change was not counted");
            return;
        }
        changes.put(PREFIX + id, r.encode());
    }

    private void save(Map<String, String> changes) {
        if (!changes.isEmpty()) {
            data.setAll(changes);
        }
    }

    private Map<UUID, Tally> all() {
        Map<UUID, Tally> out = new TreeMap<>();
        for (String key : data.keys()) {
            if (!key.startsWith(PREFIX)) {
                continue;
            }
            try {
                UUID id = UUID.fromString(key.substring(PREFIX.length()));
                data.get(key).flatMap(Tally::decode).ifPresent(r -> out.put(id, r));
            } catch (IllegalArgumentException e) {
                // not one of ours
            }
        }
        return out;
    }
}
