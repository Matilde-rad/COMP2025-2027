package pt.up.fe.comp2026.optimization.regalloc;

import org.specs.comp.ollir.Method;
import org.specs.comp.ollir.inst.Instruction;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
// import java.util.TreeSet;


public class LivenessResult {

    private final Method method;
    private final Map<Instruction, Set<String>> use = new HashMap<>();
    private final Map<Instruction, Set<String>> def = new HashMap<>();
    private final Map<Instruction, Set<String>> liveIn = new HashMap<>();
    private final Map<Instruction, Set<String>> liveOut = new HashMap<>();

    public LivenessResult(Method method) {
        this.method = method;
        for (Instruction n : method.getInstructions()) {
            use.put(n, new HashSet<>());
            def.put(n, new HashSet<>());
            liveIn.put(n, new HashSet<>());
            liveOut.put(n, new HashSet<>());
        }
    }

    public Method getMethod()                  { return method; }

    public Set<String> use(Instruction n)      { return use.get(n); }
    public Set<String> def(Instruction n)      { return def.get(n); }
    public Set<String> liveIn(Instruction n)   { return liveIn.get(n); }
    public Set<String> liveOut(Instruction n)  { return liveOut.get(n); }

    public Map<Instruction, Set<String>> liveInMap()  { return liveIn; }
    public Map<Instruction, Set<String>> liveOutMap() { return liveOut; }

//
// I used it for testing manually, they are not actually useful if not for manually testing it

//    public String dump() {
//        StringBuilder sb = new StringBuilder();
//        sb.append("Liveness for method ").append(method.getMethodName()).append('\n');
//
//        int i = 0;
//        for (Instruction n : method.getInstructions()) {
//            sb.append(String.format(
//                    "  [%2d] %-22s  use=%s  def=%s  in=%s  out=%s%n",
//                    i++,
//                    n.getInstType(),
//                    sorted(use.get(n)),
//                    sorted(def.get(n)),
//                    sorted(liveIn.get(n)),
//                    sorted(liveOut.get(n))));
//        }
//        return sb.toString();
//    }
//
//    private static Set<String> sorted(Set<String> s) {
//        return new TreeSet<>(s);
//    }
}
