package dev.danielstephenson.arbor.kdr;

import dev.danielstephenson.arbor.api.Events;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.PlayerDeath;
import dev.danielstephenson.arbor.fakes.Fakes;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/** Plain checks (no game): what Kdr does to the records of players. */
public final class KdrTest {
    static int failures;
    static Consumer<Player> onJoin;
    static Consumer<PlayerDeath> onDeath;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) {
            failures++;
        }
    }

    static Player player(UUID id, String name) {
        return Fakes.proxy(Player.class, Map.of("uuid", a -> id, "name", a -> name));
    }

    static Fakes.Mem load() {
        Fakes.Mem server = new Fakes.Mem();
        Map<String, Fakes.Handler> ev = new HashMap<>();
        ev.put("onPlayerJoin", a -> { onJoin = cast(a[0]); return null; });
        ev.put("onPlayerDeath", a -> { onDeath = cast(a[0]); return null; });
        Events events = Fakes.proxy(Events.class, ev);
        ModContext ctx = Fakes.proxy(ModContext.class, Map.of("serverData", a -> server, "events", a -> events));
        new Kdr().onLoad(ctx);
        return server;
    }

    @SuppressWarnings("unchecked")
    static <T> Consumer<T> cast(Object o) {
        return (Consumer<T>) o;
    }

    public static void main(String[] args) {
        UUID bob = UUID.randomUUID();
        UUID eve = UUID.randomUUID();

        // normal flow
        Fakes.Mem s = load();
        onJoin.accept(player(bob, "Bob"));
        onDeath.accept(new PlayerDeath(player(bob, "Bob"), "x", "minecraft:generic", Optional.of(player(eve, "Eve"))));
        check("Bob|0|1".equals(s.values.get("p." + bob)), "a death is counted: " + s.values.get("p." + bob));
        check("Eve|1|0".equals(s.values.get("p." + eve)), "the killer gets a kill: " + s.values.get("p." + eve));

        // a damaged record is "ignored, left as it is": a join or a death never replaces it
        s = load();
        s.values.put("p." + bob, "Bob|12|oops");
        onJoin.accept(player(bob, "Bob"));
        check("Bob|12|oops".equals(s.values.get("p." + bob)), "a join leaves a damaged record as it is: " + s.values.get("p." + bob));
        onDeath.accept(new PlayerDeath(player(bob, "Bob"), "x", "minecraft:generic", Optional.empty()));
        check("Bob|12|oops".equals(s.values.get("p." + bob)), "a death leaves a damaged record as it is: " + s.values.get("p." + bob));
        s.values.put("p." + eve, "Eve|40|\u0000bad");
        onDeath.accept(new PlayerDeath(player(bob, "Bob"), "x", "minecraft:generic", Optional.of(player(eve, "Eve"))));
        check("Eve|40|\u0000bad".equals(s.values.get("p." + eve)), "a kill leaves the killer's damaged record as it is: " + s.values.get("p." + eve));

        // the counters never wrap around to zero
        s = load();
        s.values.put("p." + bob, "Bob|" + Integer.MAX_VALUE + "|0");
        onDeath.accept(new PlayerDeath(player(eve, "Eve"), "x", "minecraft:generic", Optional.of(player(bob, "Bob"))));
        check(s.values.get("p." + bob).startsWith("Bob|" + Integer.MAX_VALUE + "|"), "a full counter stays full: " + s.values.get("p." + bob));

        if (failures > 0) {
            System.out.println(failures + " failure(s)");
            System.exit(1);
        }
        System.out.println("KdrTest: PASS");
    }
}
