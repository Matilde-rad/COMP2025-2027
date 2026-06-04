package pt.up.fe.comp2026.analysis.passes;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp2026.analysis.AnalysisVisitor;
import pt.up.fe.comp2026.ast.TypeUtils;
import pt.up.fe.comp2026.symboltable.JmmSymbolTable;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

public class StaticCheck extends AnalysisVisitor {

    private MethodSymbol currentMethod;
    private JmmSymbolTable jmmTable;

    @Override
    public java.util.List<pt.up.fe.comp.jmm.report.Report> analyze(JmmNode root, SymbolTable table) {
        this.jmmTable = (JmmSymbolTable) table;
        return super.analyze(root, table);
    }

    @Override
    public void buildVisitor() {
        addVisit(METHOD_DECL, this::visitMethodDecl);
        addVisit(THIS_EXPR, this::visitThisExpr);
        addVisit(VAR_REF_EXPR, this::visitVarRef);
        addVisit(CALL_EXPR, this::visitCallExpr);
    }

    private Void visitMethodDecl(JmmNode method, SymbolTable table) {
        var signature = TypeUtils.with(table).getMethodDeclSignature(method);
        currentMethod = table.getMethod(signature).orElseThrow();
        return null;
    }

    // 'this' is illegal inside a static method
    private Void visitThisExpr(JmmNode node, SymbolTable table) {
        if (currentMethod != null && currentMethod.isStatic()) {
            addReport(newError(node, "Cannot use 'this' inside static method '" + currentMethod.name() + "'."));
        }
        return null;
    }

    // Instance field access is illegal inside a static method
    private Void visitVarRef(JmmNode node, SymbolTable table) {
        if (currentMethod == null || !currentMethod.isStatic()) return null;
        var name = node.get("name");
        // If the name resolves to an instance field, that is illegal
        var field = jmmTable.getField(name);
        if (field.isPresent()) {
            addReport(newError(node, "Cannot access instance field '" + name + "' in static method '" + currentMethod.name() + "'."));
        }
        return null;
    }

    // ClassName.instanceMethod() is illegal — static call on an instance method
    private Void visitCallExpr(JmmNode node, SymbolTable table) {
        var caller = node.getChild(0);
        if (!VAR_REF_EXPR.check(caller)) return null;

        var callerName = caller.get("name");
        // Is the caller the current class name (not a variable)?
        if (!callerName.equals(jmmTable.getClassName())) return null;
        // Is the caller name actually a local/param variable? If so, it's an instance ref.
        if (currentMethod != null) {
            var isVar = currentMethod.parameters().stream().anyMatch(p -> p.name().equals(callerName))
                    || currentMethod.localVariables().stream().anyMatch(v -> v.name().equals(callerName));
            if (isVar) return null;
        }

        // caller is the class name itself; the called method must be static
        var methodName = node.get("name");
        var methods = jmmTable.getMethods(methodName);
        for (var method : methods) {
            if (!method.isStatic()) {
                addReport(newError(node, "Cannot call instance method '" + methodName + "' via class name '" + callerName + "'."));
                return null;
            }
        }
        return null;
    }
}
