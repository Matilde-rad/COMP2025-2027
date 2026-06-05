package pt.up.fe.comp2026.optimization.regalloc;

import org.specs.comp.ollir.Method;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;


// Chaitin graph coloring
// based on https://web.stanford.edu/class/archive/cs/cs143/cs143.1128/lectures/17/Slides17.pdf
// and https://docs.google.com/document/d/1IkP4EVRQ85I-enBIUVZz_d4O8HLMb5Xg1T542OYMeeg/edit?pli=1&tab=t.0
public class GraphColoring {


    public static Optional<Map<String, Integer>> tryColor(
            InterferenceGraph graph, int k, int firstSlot) {

        // working copy of adjacency map
        Map<String, Set<String>> work = new HashMap<>();
        for (String n : graph.nodes()) {
            work.put(n, new HashSet<>(graph.neighbors(n)));
        }

        // pop low-degree nodes onto the stack.
        Deque<String> stack = new ArrayDeque<>();
        while (!work.isEmpty()) {
            String candidate = null;
            for (var entry : work.entrySet()) {
                if (entry.getValue().size() < k) {
                    candidate = entry.getKey();
                    break;
                }
            }
            if (candidate == null) {
                // No low-degree node does not prove the graph is uncolorable:
                // some k-colorable graphs still need one "optimistic" removal
                // before simplification resumes.
                // Pick a node anyway and defer the real feasibility check to
                // the coloring phase below.
                candidate = pickSpillCandidate(work);
            }
            stack.push(candidate);
            work.remove(candidate);
            for (Set<String> neighbors : work.values()) {
                neighbors.remove(candidate);
            }
        }

        // Select: pop stack, assign each node the lowest slot >= firstSlot
        // not already used by its (already-colored) original neighbors.
        Map<String, Integer> coloring = new HashMap<>();
        while (!stack.isEmpty()) {
            String name = stack.pop();

            Set<Integer> usedByNeighbors = new HashSet<>();
            for (String neighbor : graph.neighbors(name)) {
                Integer c = coloring.get(neighbor);
                if (c != null) usedByNeighbors.add(c);
            }

            int slot = firstSlot;
            while (usedByNeighbors.contains(slot)) slot++;
            if (slot >= firstSlot + k) {
                return Optional.empty();
            }
            coloring.put(name, slot);
        }

        return Optional.of(coloring);
    }


    public static int firstFreeSlot(Method method) {
        int reserved = method.isStaticMethod() ? 0 : 1;
        return reserved + method.getParams().size();
    }


    public record MinimumKResult(int k, Map<String, Integer> coloring) { }

    public static MinimumKResult findMinimumK(InterferenceGraph graph, int firstSlot) {
        int k = 0;
        while (true) {
            var result = tryColor(graph, k, firstSlot);
            if (result.isPresent()) {
                return new MinimumKResult(k, result.get());
            }
            k++;
        }
    }

    private static String pickSpillCandidate(Map<String, Set<String>> work) {
        String candidate = null;
        int highestDegree = -1;

        for (var entry : work.entrySet()) {
            int degree = entry.getValue().size();
            if (degree > highestDegree) {
                candidate = entry.getKey();
                highestDegree = degree;
            }
        }

        return candidate;
    }

    private GraphColoring() { }
}
