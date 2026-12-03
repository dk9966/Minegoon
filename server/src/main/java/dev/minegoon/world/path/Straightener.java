package dev.minegoon.world.path;

import dev.minegoon.world.Clearance;
import dev.minegoon.world.Pos;
import java.util.ArrayList;
import java.util.List;

/**
 * Redraws each run of plain walking in a route as the line of blocks closest to
 * a straight one. Over eight directions many routes between two blocks cost the
 * same, and the search may take all the diagonals first, or zigzag. Walked,
 * either is a string of turns where the ground allowed one straight line.
 */
final class Straightener {

    /** Steps one line may replace, which keeps a long route cheap to redraw. */
    private static final int REACH = 24;

    private final Moves moves;

    Straightener(Moves moves) {
        this.moves = moves;
    }

    /** From each step, the longest stretch of plain walking ahead that a straight line can replace. */
    List<Step> straighten(List<Step> steps) {
        List<Step> out = new ArrayList<>(steps.size());
        int i = 0;
        while (i < steps.size()) {
            Step first = steps.get(i);
            List<Step> best = List.of(first);
            int end = i;
            if (plain(first)) {
                for (int j = i + 1; j < Math.min(steps.size(), i + REACH) && plain(steps.get(j)); j++) {
                    List<Step> line = line(first.from(), steps.get(j).to());
                    if (line != null) {
                        best = line;
                        end = j;
                    }
                }
            }
            out.addAll(best);
            i = end + 1;
        }
        return out;
    }

    private boolean plain(Step step) {
        Pos from = step.from();
        return (step.move() == Move.TRAVERSE || step.move() == Move.DIAGONAL) && !step.places()
            && moves.flat(from.x(), from.y(), from.z(), step.dx(), step.dz()) != Clearance.IMPOSSIBLE;
    }

    /** The blocks nearest the straight line between two on one level, as steps, or null where one is not plain ground. */
    private List<Step> line(Pos from, Pos to) {
        int dx = to.x() - from.x();
        int dz = to.z() - from.z();
        int n = Math.max(Math.abs(dx), Math.abs(dz));
        List<Step> line = new ArrayList<>(n);
        Pos at = from;
        for (int t = 1; t <= n; t++) {
            Pos next = new Pos(from.x() + (int) Math.round((double) dx * t / n), from.y(),
                from.z() + (int) Math.round((double) dz * t / n));
            int sx = next.x() - at.x();
            int sz = next.z() - at.z();
            double cost = moves.flat(at.x(), at.y(), at.z(), sx, sz);
            if (cost == Clearance.IMPOSSIBLE) {
                return null;
            }
            line.add(new Step(sx != 0 && sz != 0 ? Move.DIAGONAL : Move.TRAVERSE, at, next, cost, false));
            at = next;
        }
        return line;
    }
}
