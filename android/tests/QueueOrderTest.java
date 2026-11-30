package it.paolo.mp3semplice;
import java.util.HashSet;
import java.util.Random;

public final class QueueOrderTest {
    private static int checks;
    private static void check(boolean condition, String reason) {
        checks++;
        if (!condition) throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        QueueOrder q = new QueueOrder(new Random(42));
        q.reset(0, 0); check(q.index() == -1 && q.next(false) == -1 && q.previous() == -1, "Empty queue");
        q.reset(3, 0);
        check(q.next(false) == 1 && q.next(false) == 2, "Automatic sequential progression");
        check(q.next(false) == -1 && q.index() == 2, "Stop at end without losing current track");
        check(q.previous() == 1, "Previous after end");
        q.setRepeat(QueueOrder.REPEAT_ALL); q.reset(3, 2);
        check(q.next(false) == 0 && q.previous() == 2, "Repeat-all wraps and preserves history");
        q.setRepeat(QueueOrder.REPEAT_ONE); q.reset(3, 1);
        check(q.next(false) == 1, "Repeat-one repeats automatically");
        check(q.next(true) == 2, "Manual next can leave repeat-one");
        q.setRepeat(QueueOrder.REPEAT_OFF); q.reset(30, 8); q.setShuffle(true);
        HashSet<Integer> visited = new HashSet<>(); visited.add(q.index());
        for (int i = 1; i < 30; i++) {
            int n = q.next(false);
            check(n >= 0 && visited.add(n), "Shuffle must visit every track once per cycle");
        }
        check(visited.size() == 30 && q.next(false) == -1, "Shuffle stops after a full cycle");
        q.setRepeat(QueueOrder.REPEAT_ALL); int end = q.index();
        int after = q.next(false); check(after >= 0 && after != end, "Shuffle repeat avoids immediate duplicate");
        check(q.previous() == end && q.next(true) == after, "Shuffle previous/next returns to same track");
        q.reset(1, 0); check(q.next(false) == 0, "Single-track shuffle loop");
        q.setRepeat(QueueOrder.REPEAT_OFF); check(q.next(false) == -1, "Single-track shuffle stop");
        q.setShuffle(false); q.reset(3, 999); check(q.index() == 2, "Clamp invalid restored index");
        q.reset(3, -5); check(q.index() == 0 && q.previous() == 0, "Clamp start/previous at beginning");
        System.out.println("QueueOrder: " + checks + " checks passed");
    }
}
