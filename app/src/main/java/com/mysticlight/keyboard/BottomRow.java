package com.mysticlight.keyboard;

/** Orders the letter page's bottom row for the period-key setting and the collapse key. Pure maths, easy to test. */
final class BottomRow {
    /** Period key position: next to the space bar on the right, between comma and space, or before the comma. */
    static final int NORMAL = 0, RIGHT_OF_COMMA = 1, LEFT_OF_COMMA = 2;

    final int[] types;
    final float[] weights;

    private BottomRow(int[] types, float[] weights) {
        this.types = types;
        this.weights = weights;
    }

    /** Maps the stored setting value ("right", "left", "beforecomma") to a position. */
    static int position(String stored) {
        if ("left".equals(stored)) return RIGHT_OF_COMMA;
        if ("beforecomma".equals(stored)) return LEFT_OF_COMMA;
        return NORMAL;
    }

    /**
     * @param types     key types in their normal order, with the period key after the space bar
     * @param weights   one width weight per key
     * @param position  one of NORMAL, RIGHT_OF_COMMA, LEFT_OF_COMMA
     * @param commaKey  whether the emoji key is drawn as a comma
     * @param hideW     width weight of the collapse key, or 0 for none
     */
    static BottomRow arrange(int[] types, float[] weights, int position, boolean commaKey, float hideW) {
        int n = types.length;
        int punct = -1, space = -1, emoji = -1;
        for (int i = 0; i < n; i++) {
            if (types[i] == BoardView.T_PUNCT) punct = i;
            else if (types[i] == BoardView.T_SPACE) space = i;
            else if (types[i] == BoardView.T_EMOJI) emoji = i;
        }
        int[] t = types.clone();
        float[] w = weights.clone();
        if (position != NORMAL && punct >= 0 && space >= 0) {
            float pw = w[punct];
            int[] t2 = new int[n];
            float[] w2 = new float[n];
            int q = 0, target;
            if (position == LEFT_OF_COMMA && emoji >= 0) target = commaKey ? emoji : emoji + 1;
            else target = space;
            for (int i = 0; i < n; i++) {
                if (i == punct) continue;
                if (i == target) { t2[q] = BoardView.T_PUNCT; w2[q++] = pw; }
                t2[q] = t[i]; w2[q++] = w[i];
            }
            // The period key sat after its target in the normal order, so the loop always reaches the target.
            t = t2; w = w2;
        }
        if (hideW > 0f) {
            int[] t3 = new int[t.length + 1];
            float[] w3 = new float[w.length + 1];
            t3[0] = BoardView.T_HIDE; w3[0] = hideW;
            System.arraycopy(t, 0, t3, 1, t.length);
            System.arraycopy(w, 0, w3, 1, w.length);
            t = t3; w = w3;
        }
        return new BottomRow(t, w);
    }
}
