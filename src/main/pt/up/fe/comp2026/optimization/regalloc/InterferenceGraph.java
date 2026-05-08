package pt.up.fe.comp2026.optimization.regalloc;

import org.specs.comp.ollir.Method;
import org.specs.comp.ollir.VarScope;
import org.specs.comp.ollir.inst.Instruction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;


public class InterferenceGraph {

    private final Map<String, Set<String>> adj = new HashMap<>();


    public static InterferenceGraph build(LivenessResult liveness) {
        InterferenceGraph graph = new InterferenceGraph();
        Method method = liveness.getMethod();

        for (var entry : method.getVarTable().entrySet()) {
            String name = entry.getKey();
            VarScope scope = entry.getValue().getScope();

            if (scope == VarScope.PARAMETER) continue;
            if (name.equals("this")) continue;

            graph.addNode(name);
        }

        for (Instruction n : method.getInstructions()) {
            Set<String> live = new HashSet<>(liveness.def(n));
            live.addAll(liveness.liveOut(n));

            List<String> arr = new ArrayList<>(live);
            for (int i = 0; i < arr.size(); i++) {
                for (int j = i + 1; j < arr.size(); j++) {
                    graph.addEdge(arr.get(i), arr.get(j));
                }
            }
        }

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
    // public String dump() {
    //     StringBuilder sb = new StringBuilder();
    //     sb.append("Interference graph (").append(adj.size()).append(" nodes)\n");
    //     for (String name : new TreeSet<>(adj.keySet())) {
    //         sb.append("  ").append(name)
    //           .append(" -> ").append(new TreeSet<>(adj.get(name)))
    //           .append('\n');
    //     }
    //     return sb.toString();
    // }
}
