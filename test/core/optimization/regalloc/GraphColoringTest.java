package core.optimization.regalloc;

import org.junit.Test;
import pt.up.fe.comp2026.optimization.regalloc.GraphColoring;
import pt.up.fe.comp2026.optimization.regalloc.InterferenceGraph;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class GraphColoringTest {

    private static InterferenceGraph evenCycle() {
        InterferenceGraph graph = new InterferenceGraph();
        graph.addNode("a");
        graph.addNode("b");
        graph.addNode("c");
        graph.addNode("d");

        graph.addEdge("a", "b");
        graph.addEdge("b", "c");
        graph.addEdge("c", "d");
        graph.addEdge("d", "a");

        return graph;
    }

    @Test
    public void evenCycleIsTwoColorableEvenWithoutLowDegreeNode() {
        InterferenceGraph graph = evenCycle();

        var result = GraphColoring.tryColor(graph, 2, 1);

        assertTrue("a 4-cycle is 2-colorable", result.isPresent());
        var coloring = result.orElseThrow();
        assertEquals("should use exactly two slots", 2,
                coloring.values().stream().distinct().count());
        assertEquals("adjacent nodes need different colors",
                coloring.get("a"), coloring.get("c"));
        assertEquals("adjacent nodes need different colors",
                coloring.get("b"), coloring.get("d"));
    }

    @Test
    public void minimumKForEvenCycleIsTwo() {
        InterferenceGraph graph = evenCycle();

        var result = GraphColoring.findMinimumK(graph, 3);

        assertEquals("the cycle only needs two local colors", 2, result.k());
    }

    @Test
    public void evenCycleStillNeedsTwoColorsWhenSlotsStartAfterThisAndParams() {
        InterferenceGraph graph = evenCycle();

        var result = GraphColoring.tryColor(graph, 2, 3);

        assertTrue("the slot offset must not change the local colorability", result.isPresent());
        var coloring = result.orElseThrow();
        assertEquals("only the two shifted slots should be used", 2,
                coloring.values().stream().distinct().count());
        assertTrue("shifted colors stay within the two available slots",
                coloring.values().stream().allMatch(slot -> slot == 3 || slot == 4));
        assertEquals("opposite nodes may share a slot",
                coloring.get("a"), coloring.get("c"));
        assertEquals("opposite nodes may share a slot",
                coloring.get("b"), coloring.get("d"));
    }
}
