package pt.up.fe.comp2026.analysis.passes;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp2026.analysis.AnalysisVisitor;
import pt.up.fe.comp2026.ast.TypeUtils;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

public class ForCheck extends AnalysisVisitor {

    private MethodSymbol currentMethod;

    @Override
    public void buildVisitor() {
        addVisit(METHOD_DECL, this::visitMethodDecl);
        addVisit(FOR_STMT, this::visitForStmt);
        addVisit(FOR_ASSIGN_EXPR, this::visitForAssignExpr);
    }

    private Void visitMethodDecl(JmmNode method, SymbolTable table) {
        var signature = TypeUtils.with(table).getMethodDeclSignature(method);
        currentMethod = table.getMethod(signature).orElseThrow();
        return null;
    }

    private Void visitForStmt(JmmNode forStmt, SymbolTable table) {
        var conditionClause = forStmt.getObject("condition", JmmNode.class);

        // Only check if there is an actual condition expression (not empty)
        if (!FOR_CONDITION_EXPR.check(conditionClause)) {
            return null;
        }

        var condition = conditionClause.getChild(0);

        try {
            var type = TypeUtils.with(table).getExprType(condition);
            if (!type.equals(JmmPrimitiveType.BOOLEAN)) {
                addReport(newError(condition, "For condition must be of type boolean, but got " + type + "."));
            }
        } catch (UnsupportedOperationException e) {
            // can't determine type yet, skip
        }

        return null;
    }

    private Void visitForAssignExpr(JmmNode forAssignExpr, SymbolTable table) {
        var target = forAssignExpr.getObject("target", JmmNode.class);
        var value = forAssignExpr.getObject("value", JmmNode.class);

        try {
            var types = TypeUtils.with(table);
            var targetType = types.getExprType(target);
            var valueType = types.getExprType(value);
            if (!types.isAssignableTo(valueType, targetType)) {
                addReport(newError(forAssignExpr, "Assignment type mismatch: cannot assign " + valueType + " to " + targetType + "."));
            }
        } catch (UnsupportedOperationException e) {
            // can't determine type yet, skip
        }

        return null;
    }
}
