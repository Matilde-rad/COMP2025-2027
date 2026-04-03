package pt.up.fe.comp2026.analysis.passes;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp2026.analysis.AnalysisVisitor;
import pt.up.fe.comp2026.ast.TypeUtils;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.METHOD_DECL;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.VAR_REF_EXPR;

public class UndeclaredVariable extends AnalysisVisitor {

    private MethodSymbol currentMethod;

    @Override
    public void buildVisitor() {
        addVisit(METHOD_DECL, this::visitMethodDecl);
        addVisit(VAR_REF_EXPR, this::visitVarRefExpr);
    }

    private Void visitMethodDecl(JmmNode method, SymbolTable table) {
        var signature = TypeUtils.with(table).getMethodDeclSignature(method);
        currentMethod = table.getMethod(signature).orElseThrow();
        return null;
    }

    private Void visitVarRefExpr(JmmNode varRefExpr, SymbolTable table) {
        var name = varRefExpr.get("name");

        if (currentMethod == null) return null; // inside a field initializer, skip

        if (currentMethod.getParameter(name).isPresent())
            return null;

        if (currentMethod.getLocalVariable(name).isPresent())
            return null;

        // Also check class fields
        if (table.getField(name).isPresent())
            return null;

        // Check if it's a class name (used for static method calls like N.zero() frmo the test case)
        if (name.equals(table.getClassName()))
            return null;

        // Imported classes can appear as static call callers
        var importSuffix = "." + name;
        if (table.getImports().stream().anyMatch(imp -> imp.equals(name) || imp.endsWith(importSuffix)))
            return null;

        addReport(newError(varRefExpr, String.format("Variable '%s' does not exist.", name)));
        return null;
    }
}
