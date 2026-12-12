package dev.danielstephenson.arbor.kdr;

import dev.danielstephenson.arbor.api.ArgType;
import dev.danielstephenson.arbor.api.ArborMod;
import dev.danielstephenson.arbor.api.CommandSender;
import dev.danielstephenson.arbor.api.DataStore;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.Player;
import java.util.ArrayList;
import java.util.Comparator;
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

    private ModContext ctx;
    private ModLogger log;
    private DataStore data;
    private boolean sidebarOn;
    private int sidebarSize;
    private boolean tell;
    private boolean mobKills;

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

        context.events().onPlayerJoin(p -> {
            Tally r = get(p.uuid()).orElse(new Tally(p.name(), 0, 0));
            if (!r.name().equals(p.name()) || get(p.uuid()).isEmpty()) {
                put(p.uuid(), r.named(p.name()));
            }
            refreshSidebar();
        });
        context.events().onPlayerDeath(e -> {
            Player victim = e.player();
            // a kill needs a killer who is not the victim (a player who damages themselves is their own killer)
            Optional<Player> killer = e.killer().filter(k -> !k.uuid().equals(victim.uuid()));
            put(victim.uuid(), get(victim.uuid()).orElse(new Tally(victim.name(), 0, 0)).named(victim.name()).withDeath());
            Tally vr = get(victim.uuid()).orElseThrow();
            log.info(victim.name() + " died (" + e.damageType() + "): " + e.message() + " -> "
                    + vr.kills() + " kills, " + vr.deaths() + " deaths");
            if (tell) {
                victim.sendMessage("You now have " + vr.deaths() + " deaths.");
            }
            killer.ifPresent(k -> {
                Tally kr = get(k.uuid()).orElse(new Tally(k.name(), 0, 0)).named(k.name()).withKill();
                put(k.uuid(), kr);
                log.info(k.name() + " killed " + victim.name() + " -> " + kr.kills() + " kills, " + kr.deaths() + " deaths");
                if (tell) {
                    k.sendMessage("You now have " + kr.kills() + " kills.");
                }
            });
            refreshSidebar();
        });
        if (mobKills) {
            // players never reach onEntityDeath, so this is mobs only
            context.events().onEntityDeath(e -> e.killer().ifPresent(k -> {
                Tally kr = get(k.uuid()).orElse(new Tally(k.name(), 0, 0)).named(k.name()).withKill();
                put(k.uuid(), kr);
                log.info(k.name() + " killed " + e.entity().typeId() + " -> " + kr.kills() + " kills, " + kr.deaths() + " deaths");
                if (tell) {
                    k.sendMessage("You now have " + kr.kills() + " kills.");
                }
                refreshSidebar();
            }));
        }
        context.events().onServerStarted(s -> refreshSidebar());

        for (String name : List.of("kdr", "kdrt")) {
            context.commands().command(name).optionalArgument("player", ArgType.WORD).executes(this::stats);
        }
        context.commands().command("kdrtop").optionalArgument("count", ArgType.INTEGER).executes(this::top);
        context.commands().command("kdrboard").permission(2).executes(sender -> {
            sidebarOn = !sidebarOn;
            refreshSidebar();
            sender.reply("KDR sidebar " + (sidebarOn ? "on" : "off") + " (until the server restarts; config key 'sidebar' sets the default).");
        });
        log.info("loaded: /kdr, /kdrt, /kdrtop, /kdrboard (game " + context.gameVersion() + "; mob kills "
                + (mobKills ? "counted" : "not counted") + "; " + all().size() + " players on record)");
    }

    // ---- commands

    private void stats(CommandSender sender) {
        String target = sender.args().has("player") ? sender.args().string("player") : null;
        Optional<Tally> r;
        if (target == null) {
            Optional<Player> me = sender.player();
            if (me.isEmpty()) {
                sender.reply("The console has no record. Use /kdr <player>.");
                return;
            }
            r = Optional.of(get(me.get().uuid()).orElse(new Tally(me.get().name(), 0, 0)));
        } else {
            r = all().values().stream().filter(x -> x.name().equalsIgnoreCase(target)).findFirst();
            if (r.isEmpty()) {
                // a stored name can be out of date (renamed player): ask the server's user cache for the id
                r = ctx.server().playerId(target).flatMap(this::get);
            }
            if (r.isEmpty()) {
                sender.reply("No record for " + target + " (they have not joined since the tracker was installed).");
                return;
            }
        }
        Tally rec = r.get();
        sender.reply(rec.name() + " - Kills: " + rec.kills() + ", Deaths: " + rec.deaths() + ", K/D Ratio: " + rec.ratioText());
        log.info(sender.name() + " viewed the record of " + rec.name() + ": " + rec.kills() + "/" + rec.deaths());
    }

    private void top(CommandSender sender) {
        int n = sender.args().has("count") ? Math.max(1, Math.min(15, sender.args().integer("count"))) : 5;
        List<Tally> list = ranked();
        if (list.isEmpty()) {
            sender.reply("Nobody has a record yet.");
            return;
        }
        sender.reply("Top " + Math.min(n, list.size()) + " by K/D ratio:");
        int i = 1;
        for (Tally r : list.subList(0, Math.min(n, list.size()))) {
            sender.reply(i++ + ". " + r.name() + " " + r.ratioText() + " (" + r.kills() + " kills, " + r.deaths() + " deaths)");
        }
        log.info(sender.name() + " viewed the top list (" + list.size() + " players)");
    }

    // ---- sidebar

    private void refreshSidebar() {
        if (!sidebarOn) {
            ctx.server().sidebar().clear();
            return;
        }
        List<String> lines = new ArrayList<>();
        for (Tally r : ranked().subList(0, Math.min(sidebarSize, ranked().size()))) {
            lines.add(r.name() + " " + r.kills() + "/" + r.deaths());
        }
        if (lines.isEmpty()) {
            lines.add("no records yet");
        }
        ctx.server().sidebar().title("K/D top").lines(lines);
        log.info("sidebar: " + String.join(", ", lines));
    }

    // ---- data

    private List<Tally> ranked() {
        List<Tally> list = new ArrayList<>(all().values());
        list.sort(Comparator.comparingDouble(Tally::ratio).reversed()
                .thenComparing(Comparator.comparingInt(Tally::kills).reversed())
                .thenComparing(Tally::name, String.CASE_INSENSITIVE_ORDER));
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

    private void put(UUID id, Tally r) {
        data.set(PREFIX + id, r.encode());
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
