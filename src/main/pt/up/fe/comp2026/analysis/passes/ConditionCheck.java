package pt.up.fe.comp2026.analysis.passes;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp2026.analysis.AnalysisVisitor;
import pt.up.fe.comp2026.ast.TypeUtils;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

public class ConditionCheck extends AnalysisVisitor {

    private MethodSymbol currentMethod;

    @Override
    public void buildVisitor() {
        addVisit(METHOD_DECL, this::visitMethodDecl);
        addVisit(IF_ELSE_STMT, this::visitCondition);
        addVisit(IF_STMT, this::visitCondition);
        addVisit(WHILE_STMT, this::visitCondition);
        addVisit(DO_WHILE_STMT, this::visitDoWhileCondition);
    }

    private Void visitMethodDecl(JmmNode method, SymbolTable table) {
        var signature = TypeUtils.with(table).getMethodDeclSignature(method);
        currentMethod = table.getMethod(signature).orElseThrow();
        return null;
    }

    private Void visitCondition(JmmNode stmt, SymbolTable table) {
        // The condition is the first child (the unlabeled expr)
        var condition = stmt.getChildren().get(0);

        try {
            var type = TypeUtils.with(table).getExprType(condition);
            if (!type.equals(JmmPrimitiveType.BOOLEAN)) {
                addReport(newError(condition, "Condition must be of type boolean, but got " + type + "."));
            }
        } catch (UnsupportedOperationException e) {
            // can't determine type yet, skip
        } catch (RuntimeException e) {
            addReport(newError(condition, e.getMessage()));
        }

        return null;
    }

    private Void visitDoWhileCondition(JmmNode stmt, SymbolTable table) {
        // do-while: first child is body (stmt), second child is condition (expr)
        var condition = stmt.getChildren().get(1);

        try {
            var type = TypeUtils.with(table).getExprType(condition);
            if (!type.equals(JmmPrimitiveType.BOOLEAN)) {
                addReport(newError(condition, "Condition must be of type boolean, but got " + type + "."));
            }
        } catch (UnsupportedOperationException e) {
            // can't determine type yet, skip
        } catch (RuntimeException e) {
            addReport(newError(condition, e.getMessage()));
        }

        return null;
    }
}
