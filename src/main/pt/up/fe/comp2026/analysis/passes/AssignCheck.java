package pt.up.fe.comp2026.analysis.passes;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.type.JmmType;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp.jmm.report.Report;
import pt.up.fe.comp2026.analysis.AnalysisVisitor;
import pt.up.fe.comp2026.ast.TypeUtils;
import pt.up.fe.comp2026.symboltable.JmmSymbolTable;

import java.util.List;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

public class AssignCheck extends AnalysisVisitor {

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
        addVisit(ASSIGN_STMT, this::visitAssignStmt);
    }

    private Void visitMethodDecl(JmmNode method, SymbolTable table) {
        var signature = TypeUtils.with(table).getMethodDeclSignature(method);
        currentMethod = table.getMethod(signature).orElseThrow();
        return null;
    }

    // Checks that the right side type is compatible with the left side variable type
    private Void visitAssignStmt(JmmNode assignStmt, SymbolTable table) {
        var lhs = assignStmt.getChild(0);
        var rhs = assignStmt.getChild(1);

        try {
            var types = TypeUtils.with(table);
            var lhsType = types.getExprType(lhs);
            var rhsType = resolveExprType(rhs, table);
            if (rhsType == null) return null;

            if (!lhsType.equals(rhsType)) {
                addReport(newError(assignStmt, "Type mismatch in assignment: cannot assign " + rhsType + " to " + lhsType + "."));
            }
        } catch (Exception e) {
            //TODO; not sure if we should actually use an exception here
        }

        return null;
    }

    // Returns the type of an expression, handling this and call expressions
    private JmmType resolveExprType(JmmNode expr, SymbolTable table) {
        try {
            return TypeUtils.with(table).getExprType(expr);
        } catch (Exception e) {
            return null;
        }
    }
}
