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

        // a kill and the victim's death are one write, so a crash or a failed save keeps both or neither
        s = load();
        onDeath.accept(new PlayerDeath(player(bob, "Bob"), "x", "minecraft:generic", Optional.of(player(eve, "Eve"))));
        check(s.writes == 1, "a death with a killer is saved in one write: " + s.writes);
        s = load();
        s.failWriteIn = 1;
        try {
            onDeath.accept(new PlayerDeath(player(bob, "Bob"), "x", "minecraft:generic", Optional.of(player(eve, "Eve"))));
        } catch (RuntimeException expected) {
            // the failed save throws; nothing may have changed
        }
        check(s.values.isEmpty(), "a failed save counts neither the death nor the kill: " + s.values);

        // self-damage is a death only; a killer with a damaged record does not stop the victim's death
        s = load();
        onDeath.accept(new PlayerDeath(player(bob, "Bob"), "x", "minecraft:generic", Optional.of(player(bob, "Bob"))));
        check("Bob|0|1".equals(s.values.get("p." + bob)), "self-damage is a death, no kill: " + s.values.get("p." + bob));
        s = load();
        s.values.put("p." + eve, "Eve|bad");
        onDeath.accept(new PlayerDeath(player(bob, "Bob"), "x", "minecraft:generic", Optional.of(player(eve, "Eve"))));
        check("Bob|0|1".equals(s.values.get("p." + bob)) && "Eve|bad".equals(s.values.get("p." + eve)),
                "the victim's death is counted when the killer's record is damaged: " + s.values);

        // a renamed player keeps the record, under the new name
        s = load();
        s.values.put("p." + bob, "OldBob|3|1");
        onJoin.accept(player(bob, "Bob"));
        check("Bob|3|1".equals(s.values.get("p." + bob)), "a join stores the new name: " + s.values.get("p." + bob));

        if (failures > 0) {
            System.out.println(failures + " failure(s)");
            System.exit(1);
        }
        System.out.println("KdrTest: PASS");
    }
}
