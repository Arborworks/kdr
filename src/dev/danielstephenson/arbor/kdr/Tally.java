package dev.danielstephenson.arbor.kdr;

import java.util.Locale;
import java.util.Optional;

/**
 * One player's tally, stored as the single string {@code name|kills|deaths}. {@link #decode}
 * returns empty for anything that does not parse (a damaged value is skipped and logged by the
 * caller, never half-read), and counts never go below zero.
 */
record Tally(String name, int kills, int deaths) {
    Tally {
        kills = Math.max(0, kills);
        deaths = Math.max(0, deaths);
    }

    Tally withKill() {
        return new Tally(name, kills == Integer.MAX_VALUE ? kills : kills + 1, deaths);
    }

    Tally withDeath() {
        return new Tally(name, kills, deaths == Integer.MAX_VALUE ? deaths : deaths + 1);
    }

    Tally named(String newName) {
        return new Tally(newName, kills, deaths);
    }

    /** Kills per death; with no deaths it is the kill count itself (as the Spigot plugin does). */
    double ratio() {
        return deaths == 0 ? kills : (double) kills / deaths;
    }

    String ratioText() {
        return kills == 0 && deaths == 0 ? "-" : String.format(Locale.ROOT, "%.2f", ratio());
    }

    String encode() {
        return name + "|" + kills + "|" + deaths;
    }

    static Optional<Tally> decode(String s) {
        if (s == null) {
            return Optional.empty();
        }
        String[] f = s.split("\\|", -1);
        if (f.length != 3 || f[0].isEmpty()) {
            return Optional.empty();
        }
        try {
            int k = Integer.parseInt(f[1]);
            int d = Integer.parseInt(f[2]);
            if (k < 0 || d < 0) {
                return Optional.empty();
            }
            return Optional.of(new Tally(f[0], k, d));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
