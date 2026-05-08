package pt.up.fe.comp2026.optimization;

import pt.up.fe.comp.jmm.analysis.JmmSemanticsResult;
import pt.up.fe.comp.jmm.ollir.JmmOptimization;
import pt.up.fe.comp.jmm.ollir.OllirResult;
import pt.up.fe.comp.jmm.report.Report;
import pt.up.fe.comp.jmm.report.Stage;
import pt.up.fe.comp2026.optimization.regalloc.GraphColoring;
import pt.up.fe.comp2026.optimization.regalloc.InterferenceGraph;
import pt.up.fe.comp2026.optimization.regalloc.LivenessAnalysis;
import pt.up.fe.comp2026.optimization.regalloc.LivenessResult;
import pt.up.fe.comp2026.optimization.regalloc.RegAllocConfig;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;

public class JmmOptimizationImpl implements JmmOptimization {

    @Override
    public OllirResult toOllir(JmmSemanticsResult semanticsResult) {

        // Create visitor that will generate the OLLIR code
        var visitor = new OllirGeneratorVisitor(semanticsResult.getSymbolTable());

        // Visit the AST and obtain OLLIR code
        var ollirCode = visitor.visit(semanticsResult.getRootNode());

//        System.out.println("\nOLLIR:\n\n" + ollirCode);

        return new OllirResult(semanticsResult, ollirCode, Collections.emptyList());
    }

    @Override
    public JmmSemanticsResult transformAst(JmmSemanticsResult semanticsResult) {

        //TODO: Do your AST-based optimizations here
        return semanticsResult;
    }

    @Override
    public OllirResult transformOllir(OllirResult ollirResult) {

        if (ollirResult.config().getOrDefault("debug", "false").equals("true")) {
            System.out.println("OLLIR CODE:");
            System.out.println(ollirResult.getOllirCode());
        }

        RegAllocConfig cfg = RegAllocConfig.from(ollirResult.config());
        if (cfg.mode() == RegAllocConfig.Mode.OFF) return ollirResult;

        var classUnit = ollirResult.getOllirClass();
        classUnit.buildVarTables();
        classUnit.buildCFGs();

        for (var method : classUnit.getMethods()) {
            LivenessResult liveness = LivenessAnalysis.run(method);
            InterferenceGraph graph = InterferenceGraph.build(liveness);
            int firstSlot = GraphColoring.firstFreeSlot(method);

            Map<String, Integer> coloring;
            if (cfg.mode() == RegAllocConfig.Mode.MINIMIZE) {
                coloring = GraphColoring.findMinimumK(graph, firstSlot).coloring();
            } else { // CAPPED
                // -r=N is the total register budget (including this+params).
                // Locals get N - firstSlot slots; if that's negative the
                // budget can't even fit the reserved registers.
                int localsBudget = cfg.budget() - firstSlot;
                Optional<Map<String, Integer>> attempt = (localsBudget >= 0)
                        ? GraphColoring.tryColor(graph, localsBudget, firstSlot)
                        : Optional.empty();
                if (attempt.isEmpty()) {
                    int minTotal = firstSlot
                            + GraphColoring.findMinimumK(graph, firstSlot).k();
                    ollirResult.reports().add(Report.newError(
                            Stage.LLIR_OPTIMIZATION, -1, -1,
                            "Method '" + method.getMethodName()
                                    + "' cannot be allocated with -r=" + cfg.budget()
                                    + "; minimum required is " + minTotal,
                            null));
                    ollirResult.throwIfErrors();
                    return ollirResult; // unreachable
                }
                coloring = attempt.get();
            }

            // Apply coloring: backend reads Descriptor.getVirtualReg() when
            // emitting iload/istore.
            var varTable = method.getVarTable();
            for (var entry : coloring.entrySet()) {
                varTable.get(entry.getKey()).setVirtualReg(entry.getValue());
            }
        }

        return ollirResult;
    }

}
