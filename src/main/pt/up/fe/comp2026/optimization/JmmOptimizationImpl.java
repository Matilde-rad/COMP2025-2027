package pt.up.fe.comp2026.optimization;

import org.specs.comp.ollir.Element;
import org.specs.comp.ollir.Method;
import pt.up.fe.comp.jmm.analysis.JmmSemanticsResult;
import pt.up.fe.comp.jmm.ollir.JmmOptimization;
import pt.up.fe.comp.jmm.ollir.OllirResult;
import pt.up.fe.comp.jmm.report.Report;
import pt.up.fe.comp.jmm.report.Stage;
import pt.up.fe.comp2026.ConfigOptions;
import pt.up.fe.comp2026.optimization.regalloc.GraphColoring;
import pt.up.fe.comp2026.optimization.regalloc.InterferenceGraph;
import pt.up.fe.comp2026.optimization.regalloc.LivenessAnalysis;
import pt.up.fe.comp2026.optimization.regalloc.LivenessResult;
import pt.up.fe.comp2026.optimization.regalloc.RegAllocConfig;

import java.util.Collections;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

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

        if (ConfigOptions.getOptimize(semanticsResult.config())) {
            var root = semanticsResult.getRootNode();
            // keep going until nothing changes: folding can expose new constants
            // to propagate, and propagation can expose new things to fold
            boolean changed = true;
            while (changed) {
                changed = ConstantFolding.apply(root);
                changed |= ConstantPropagation.apply(root);
                changed |= BranchElimination.apply(root);
                changed |= DeadCodeElimination.apply(root);
            }
        }
        return semanticsResult;
    }

    @Override
    public OllirResult transformOllir(OllirResult ollirResult) {

        if (ollirResult.config().getOrDefault("debug", "false").equals("true")) {
            System.out.println("OLLIR CODE:");
            System.out.println(ollirResult.getOllirCode());
        }

        RegAllocConfig cfg = RegAllocConfig.from(ollirResult.config());

        var classUnit = ollirResult.getOllirClass();
        classUnit.buildVarTables();

        if (cfg.mode() != RegAllocConfig.Mode.OFF) {
            classUnit.buildCFGs();

            for (var method : classUnit.getMethods()) {
                LivenessResult liveness = LivenessAnalysis.run(method);
                InterferenceGraph graph = InterferenceGraph.build(liveness);
                int firstSlot = GraphColoring.firstFreeSlot(method);

                Map<String, Integer> coloring;
                if (cfg.mode() == RegAllocConfig.Mode.MINIMIZE) {
                    coloring = GraphColoring.findMinimumK(graph, firstSlot).coloring();
                } else { // CAPPED: -r=N is k for local variable coloring.
                    var attempt = GraphColoring.tryColor(graph, cfg.budget(), firstSlot);
                    if (attempt.isEmpty()) {
                        int minK = GraphColoring.findMinimumK(graph, firstSlot).k();
                        ollirResult.reports().add(Report.newError(
                                Stage.LLIR_OPTIMIZATION, -1, -1,
                                "Method '" + method.getMethodName()
                                        + "' cannot be allocated with -r=" + cfg.budget()
                                        + "; minimum required is " + minK,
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
        }

        // Allocation report (always emitted as LOG reports; see README "Allocation report").
        for (var method : classUnit.getMethods()) {
            ollirResult.reports().add(Report.newLog(
                    Stage.LLIR_OPTIMIZATION, -1, -1,
                    buildAllocationReport(method),
                    null));
        }

        return ollirResult;
    }

    private static String buildAllocationReport(Method method) {
        String params = method.getParams().stream()
                .map(Element::getType)
                .map(Object::toString)
                .collect(Collectors.joining(", "));

        StringBuilder sb = new StringBuilder();
        sb.append("Register allocation: ")
          .append(method.getMethodName())
          .append('(').append(params).append(")\n");

        var varTable = method.getVarTable();
        for (String name : new TreeSet<>(varTable.keySet())) {
            sb.append("  ").append(name)
              .append(" -> ").append(varTable.get(name).getVirtualReg())
              .append('\n');
        }
        return sb.toString();
    }

}
