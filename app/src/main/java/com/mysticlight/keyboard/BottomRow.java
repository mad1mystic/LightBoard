package com.mysticlight.keyboard;

final class BottomRow {
    static final int NORMAL = 0, RIGHT_OF_COMMA = 1, LEFT_OF_COMMA = 2;

    final int[] types;
    final float[] weights;

    private BottomRow(int[] types, float[] weights) {
        this.types = types;
        this.weights = weights;
    }

    static int position(String stored) {
        if ("left".equals(stored)) return RIGHT_OF_COMMA;
        if ("beforecomma".equals(stored)) return LEFT_OF_COMMA;
        return NORMAL;
    }

    static BottomRow arrange(int[] types, float[] weights, int position, boolean commaKey) {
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
            t = t2; w = w2;
        }
        return new BottomRow(t, w);
    }
}
