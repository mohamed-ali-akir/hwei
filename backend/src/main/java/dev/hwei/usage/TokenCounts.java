package dev.hwei.usage;

/** Tokens consommés par un appel au modèle. {@code input} n'inclut pas les tokens lus ou écrits en cache. */
public record TokenCounts(long input, long output, long cacheRead, long cacheWrite) {

    public TokenCounts {
        if (input < 0 || output < 0 || cacheRead < 0 || cacheWrite < 0) {
            throw new IllegalArgumentException("Un nombre de tokens ne peut pas être négatif");
        }
    }
}
