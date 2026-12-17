package io.toolgate.search;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds a Postgres tsquery that ORs the query's words. Users rarely repeat a tool's exact wording,
 * so requiring every word (plainto_tsquery's AND) returns nothing for most natural requests;
 * OR plus ts_rank lets the best-covered tools rise to the top.
 */
public final class KeywordQuery {
    private KeywordQuery() {
    }

    /** Returns a safe tsquery string such as "refund | order | payment", or empty if no usable words. */
    public static String orQuery(String text) {
        if (text == null) {
            return "";
        }
        Set<String> words = Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{M}\\p{N}]+"))
                .filter(w -> w.length() > 1)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return String.join(" | ", words);
    }
}
