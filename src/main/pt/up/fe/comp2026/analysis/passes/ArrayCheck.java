package pt.up.fe.comp2026.analysis.passes;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp2026.analysis.AnalysisVisitor;
import pt.up.fe.comp2026.ast.TypeUtils;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

public class ArrayCheck extends AnalysisVisitor {

    private MethodSymbol currentMethod;

    @Override
    public void buildVisitor() {
        addVisit(METHOD_DECL, this::visitMethodDecl);
        addVisit(NEW_INT_ARRAY_EXPR, this::visitNewIntArrayExpr);
    }

    private Void visitMethodDecl(JmmNode method, SymbolTable table) {
        var signature = TypeUtils.with(table).getMethodDeclSignature(method);
        currentMethod = table.getMethod(signature).orElseThrow();
        return null;
    }

    // Checks that each size expression in new int[size] is of type int
    private Void visitNewIntArrayExpr(JmmNode node, SymbolTable table) {
        var types = TypeUtils.with(table);
        for (var child : node.getChildren()) {
            try {
                var sizeType = types.getExprType(child);
                if (!sizeType.equals(JmmPrimitiveType.INT)) {
                    addReport(newError(child, "Array size must be int, got " + sizeType + "."));
                }
            } catch (UnsupportedOperationException e) {
                // Can't determine type, skip
            } catch (RuntimeException e) {
                addReport(newError(child, e.getMessage()));
            }
        }
        return null;
    }
}
