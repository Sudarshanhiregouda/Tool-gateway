package io.toolgate.registry;

/** Formats a float array as a pgvector text literal, e.g. [0.1,0.2]. */
public final class PgVector {
    private PgVector() {
    }

    public static String literal(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }
}
