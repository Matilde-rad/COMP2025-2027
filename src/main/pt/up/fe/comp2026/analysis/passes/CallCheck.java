package pt.up.fe.comp2026.analysis.passes;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.type.JmmType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmClassType;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp.jmm.report.Report;
import pt.up.fe.comp2026.analysis.AnalysisVisitor;
import pt.up.fe.comp2026.ast.TypeUtils;
import pt.up.fe.comp2026.symboltable.JmmSymbolTable;

import java.util.List;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

public class CallCheck extends AnalysisVisitor {

    private MethodSymbol currentMethod;
    private JmmSymbolTable jmmTable;

    @Override
    public List<Report> analyze(JmmNode root, SymbolTable table) {
        this.jmmTable = (JmmSymbolTable) table;
        return super.analyze(root, table);
    }

    @Override
    public void buildVisitor() {
        addVisit(METHOD_DECL, this::visitMethodDecl);
        addVisit(NEW_OBJECT_EXPR, this::visitNewObjectExpr);
    }

    private Void visitMethodDecl(JmmNode method, SymbolTable table) {
        var signature = TypeUtils.with(table).getMethodDeclSignature(method);
        currentMethod = table.getMethod(signature).orElseThrow();
        return null;
    }

    // Checks if the new class is known
    private Void visitNewObjectExpr(JmmNode node, SymbolTable table) {
        var className = node.get("name");

        //is it the current class?
        if (className.equals(jmmTable.getClassName())) return null;
        //is it explicitly imported?
        if (jmmTable.getImportNames().contains(className)) return null;
        //implicitly imported?
        if (jmmTable.isImplicitImport(className)) return null;

        //if it doesnt match any known class, returns error
        addReport(newError(node, "Class '" + className + "' is not declared or imported."));
        return null;
    }

}
