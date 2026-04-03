package pt.up.fe.comp2026.analysis.passes;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp2026.analysis.AnalysisVisitor;
import pt.up.fe.comp2026.ast.TypeUtils;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.METHOD_DECL;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.RETURN_STMT;

public class ReturnCheck extends AnalysisVisitor {

    private MethodSymbol currentMethod;

    @Override
    public void buildVisitor() {
        addVisit(METHOD_DECL, this::visitMethodDecl);
        addVisit(RETURN_STMT, this::visitReturnStmt);
    }

    private Void visitMethodDecl(JmmNode method, SymbolTable table) {
        var signature = TypeUtils.with(table).getMethodDeclSignature(method);
        currentMethod = table.getMethod(signature).orElseThrow();

        // Non-void methods must have a return statement
        var returnType = currentMethod.returnType();
        if (!returnType.equals(JmmPrimitiveType.VOID)) {
            var hasReturn = !method.getDescendants(RETURN_STMT).isEmpty();
            if (!hasReturn) {
                addReport(newError(method, "Method '" + currentMethod.name() + "' must have a return statement."));
            }
        }

        return null;
    }

    private Void visitReturnStmt(JmmNode returnStmt, SymbolTable table) {
        var returnType = currentMethod.returnType();
        var children = returnStmt.getChildren();

        if (returnType.equals(JmmPrimitiveType.VOID)) {
            // void method: return must have no expression
            if (!children.isEmpty()) {
                addReport(newError(returnStmt, "Void method '" + currentMethod.name() + "' cannot return a value."));
            }
            return null;
        }

        // non-void method: return must have an expression with the correct type
        if (children.isEmpty()) {
            addReport(newError(returnStmt, "Return statement must have an expression of type " + returnType + "."));
            return null;
        }

        try {
            var types = TypeUtils.with(table);
            var exprType = types.getExprType(children.get(0));
            if (!types.isAssignableTo(exprType, returnType)) {
                addReport(newError(returnStmt, "Return type mismatch: expected " + returnType + " but got " + exprType + "."));
            }
        } catch (UnsupportedOperationException e) {
            // can't determine type yet, skip
        }

        return null;
    }
}
