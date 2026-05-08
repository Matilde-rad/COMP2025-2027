package pt.up.fe.comp2026.optimization;

import pt.up.fe.comp.jmm.analysis.JmmSemanticsResult;
import pt.up.fe.comp.jmm.ollir.JmmOptimization;
import pt.up.fe.comp.jmm.ollir.OllirResult;
import pt.up.fe.comp2026.ConfigOptions;
import pt.up.fe.comp2026.optimization.regalloc.GraphColoring;
import pt.up.fe.comp2026.optimization.regalloc.InterferenceGraph;
import pt.up.fe.comp2026.optimization.regalloc.LivenessAnalysis;
import pt.up.fe.comp2026.optimization.regalloc.LivenessResult;

import java.util.Collections;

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

        int r = ConfigOptions.getRegisterAllocation(ollirResult.config());
        if (r != -1) {
            var classUnit = ollirResult.getOllirClass();
            classUnit.buildVarTables();
            classUnit.buildCFGs();

            for (var method : classUnit.getMethods()) {
                LivenessResult liveness = LivenessAnalysis.run(method);
                InterferenceGraph graph = InterferenceGraph.build(liveness);

                //for manually checking
                //  System.out.println(liveness.dump());
                //System.out.println(graph.dump());

             
                int firstSlot = GraphColoring.firstFreeSlot(method);

                // hardcoded right now but will be replaced when we actually wire in issue 10
                int k = 4;
                var coloring = GraphColoring.tryColor(graph, k, firstSlot);
                if (coloring.isPresent()) {
                    System.out.println("Coloring " + method.getMethodName()
                            + " (k=" + k + ", firstSlot=" + firstSlot + "): "
                            + new java.util.TreeMap<>(coloring.get()));
                } else {
                    System.out.println("Uncolorable " + method.getMethodName()
                            + " with k=" + k);
                }
            }
        }

        return ollirResult;
    }

}
