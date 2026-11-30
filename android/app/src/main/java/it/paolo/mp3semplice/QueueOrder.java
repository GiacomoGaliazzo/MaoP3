package it.paolo.mp3semplice;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;

/** Playback order independent of Android, so end-of-list and shuffle are testable. */
public final class QueueOrder {
    public static final int REPEAT_OFF = 0, REPEAT_ALL = 1, REPEAT_ONE = 2;
    private int count, index = -1, repeat;
    private boolean shuffle;
    private final ArrayList<Integer> bag = new ArrayList<>();
    private final ArrayList<Integer> history = new ArrayList<>();
    private final Random random;

    public QueueOrder() { this(new Random()); }
    public QueueOrder(Random random) { this.random = random; }

    public void reset(int size, int start) {
        count = Math.max(0, size);
        index = count == 0 ? -1 : Math.max(0, Math.min(count - 1, start));
        history.clear();
        refill();
    }

    private void refill() {
        bag.clear();
        for (int i = 0; i < count; i++) if (i != index) bag.add(i);
        Collections.shuffle(bag, random);
    }

    public int index() { return index; }
    public boolean shuffled() { return shuffle; }
    public int repeatMode() { return repeat; }
    public void setRepeat(int mode) { repeat = Math.max(0, Math.min(2, mode)); }
    public void setShuffle(boolean enabled) {
        if (shuffle != enabled) { shuffle = enabled; history.clear(); refill(); }
    }

    public int next(boolean manual) {
        if (count == 0) return -1;
        if (!manual && repeat == REPEAT_ONE) return index;
        int target;
        if (shuffle) {
            if (bag.isEmpty()) {
                if (repeat != REPEAT_ALL) return -1;
                refill();
                if (bag.isEmpty()) return index;
            }
            target = bag.remove(0);
        } else {
            target = index + 1;
            if (target >= count) {
                if (repeat != REPEAT_ALL) return -1;
                target = 0;
            }
        }
        history.add(index);
        // Keep a bounded history even after days of continuous repeat.
        if (history.size() > 10000) history.remove(0);
        index = target;
        return index;
    }

    public int previous() {
        if (count == 0) return -1;
        if (!history.isEmpty()) {
            int old = index;
            index = history.remove(history.size() - 1);
            if (shuffle) { bag.remove(Integer.valueOf(index)); bag.add(0, old); }
        } else if (!shuffle) {
            index = index > 0 ? index - 1 : (repeat == REPEAT_ALL ? count - 1 : 0);
        }
        return index;
    }
}
