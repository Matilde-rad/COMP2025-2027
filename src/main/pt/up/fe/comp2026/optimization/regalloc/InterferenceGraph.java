package pt.up.fe.comp2026.optimization.regalloc;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;


public class InterferenceGraph {

    private final Map<String, Set<String>> adj = new HashMap<>();


    public static InterferenceGraph build(LivenessResult liveness) {
        InterferenceGraph graph = new InterferenceGraph();

        return graph;
    }

    public void addNode(String name) {
        adj.putIfAbsent(name, new HashSet<>());
    }

    
    public void addEdge(String u, String v) {
        if (u.equals(v)) return;
        if (!adj.containsKey(u) || !adj.containsKey(v)) return;
        adj.get(u).add(v);
        adj.get(v).add(u);
    }

    public Set<String> nodes() {
        return Collections.unmodifiableSet(adj.keySet());
    }

    public Set<String> neighbors(String name) {
        return Collections.unmodifiableSet(adj.getOrDefault(name, Set.of()));
    }

    public int degree(String name) {
        return adj.getOrDefault(name, Set.of()).size();
    }

    // for manually checking
    public String dump() {
       
        return "";
    }
}
