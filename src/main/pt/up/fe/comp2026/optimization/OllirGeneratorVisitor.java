package pt.up.fe.comp2026.optimization;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.type.JmmType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmArrayType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.ast.AJmmVisitor;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp.jmm.utils.Attributes;
import pt.up.fe.comp2026.ast.AccessType;
import pt.up.fe.comp2026.ast.NodeUtils;
import pt.up.fe.comp2026.ast.TypeUtils;
import pt.up.fe.comp2026.jmm.ast.JmmAttributes;
import pt.up.fe.specs.util.utilities.StringLines;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

/**
 * Generates OLLIR code from JmmNodes that are not expressions.
 */
public class OllirGeneratorVisitor extends AJmmVisitor<Void, String> {

    private static final String SPACE = " ";
    private static final String ASSIGN = ":=";
    private final String END_STMT = ";\n";
    private final String NL = "\n";
    private final String L_BRACKET = " {\n";
    private final String R_BRACKET = "}\n";


    private final SymbolTable table;

    private final TypeUtils types;
    private final OptUtils ollirTypes;


    private final OllirExprGeneratorVisitor exprVisitor;

    private MethodSymbol currentMethod;

    private int labelCounter = 0;

    private String newLabel() {
        return "L" + (labelCounter++);
    }

    public OllirGeneratorVisitor(SymbolTable table) {
        this.table = table;
        this.types = new TypeUtils(table);
        this.ollirTypes = new OptUtils(types);
        exprVisitor = new OllirExprGeneratorVisitor(table, ollirTypes);
        currentMethod = null;
    }


    @Override
    protected void buildVisitor() {

        addVisit(PROGRAM, this::visitProgram);
        addVisit(PACKAGE_DECL, this::visitPackageDecl);
        addVisit(IMPORT_DECL, this::visitImport);
        addVisit(CLASS_DECL, this::visitClass);
        addVisit(VAR_DECL, this::simpleVarDecl);
        addVisit(PARAM, this::visitParam);
        addVisit(METHOD_DECL, this::visitMethodDecl);
        addVisit(RETURN_STMT, this::visitReturn);
        addVisit(ASSIGN_STMT, this::visitAssignStmt);
        addVisit(BLOCK_STMT, this::visitBlockStmt);
        addVisit(IF_STMT, this::visitIfStmt);
        addVisit(IF_ELSE_STMT, this::visitIfElseStmt);
        addVisit(WHILE_STMT, this::visitWhileStmt);
        addVisit(FOR_STMT, this::visitForStmt);
        setDefaultVisit(this::defaultVisit);
    }


    private String simpleVarDecl(JmmNode varDecl, Void unused) {
        return varDecl.get("name") + ollirTypes.toOllirType(varDecl.getObject("typeNode", JmmNode.class)) + ";";
    }

    private String visitParam(JmmNode varDecl, Void unused) {
        return varDecl.get("name") + ollirTypes.toOllirType(varDecl.getObject("typeNode", JmmNode.class));
    }



    private String visitPackageDecl(JmmNode packageDecl, Void unused) {
        return "package " + String.join(".", packageDecl.getObjectAsList("path", String.class)) + ";\n";
    }

    private String visitImport(JmmNode importDecl, Void unused) {
        var path = importDecl.getObjectAsList("path", String.class);
        return "import " + String.join(".", path) + ";\n";
    }


    private String visitAssignStmt(JmmNode node, Void unused) {
        var rhs = exprVisitor.visit(node.getChild(0));

        // Determine LHS: it may be stored as an object node or as a string attribute
        JmmNode lhsNode = null;
        try {
            lhsNode = node.getObject(JmmAttributes.ASSIGN_STMT.VAR.getKey(), JmmNode.class);
        } catch (Exception ignored) {
            lhsNode = null;
        }

        JmmType assignType = null;
        String lhsCode;
        if (lhsNode != null) {
            assignType = types.getExprType(lhsNode);
            var lhs = exprVisitor.visit(lhsNode);
            lhsCode = lhs.getCode();
        } else {
            var varName = node.get(JmmAttributes.ASSIGN_STMT.VAR);
            // fallback: use rhs type if lhs type unknown
            assignType = types.getExprType(node.getChild(0));
            lhsCode = ollirTypes.sanitizeId(varName) + ollirTypes.toOllirType(assignType);
        }

        String typeString = ollirTypes.toOllirType(assignType == null ? TypeUtils.intType() : assignType);

        var code = new StringBuilder();
        code.append(rhs.getComputation());

        code.append(lhsCode);
        code.append(SPACE);

        code.append(ASSIGN);
        code.append(typeString);
        code.append(SPACE);

        code.append(rhs.getCode());

        code.append(END_STMT);

        return code.toString();
    }

    private String visitReturn(JmmNode node, Void unused) {
        // Return with expression
        if (!node.getChildren().isEmpty()) {
            var expr = exprVisitor.visit(node.getChild(0));
            var code = new StringBuilder();
            code.append(expr.getComputation());

            // determine return type
            String retType = null;
            if (currentMethod != null) {
                retType = ollirTypes.toOllirType(currentMethod.returnType());
            } else {
                var t = types.getExprType(node.getChild(0));
                retType = ollirTypes.toOllirType(t);
            }

            code.append("ret").append(retType).append(" ").append(expr.getCode()).append(END_STMT);
            return code.toString();
        }

        // void return
        return "ret.V;\n";
    }

    private String visitMethodDecl(JmmNode node, Void unused) {
        boolean isPublic;
        boolean isStatic;
        try {
            isPublic = node.getObject("isPublic", Boolean.class) != null && node.getObject("isPublic", Boolean.class);
        } catch (Exception e) {
            isPublic = false;
        }
        try {
            isStatic = node.getObject("isStatic", Boolean.class) != null && node.getObject("isStatic", Boolean.class);
        } catch (Exception e) {
            isStatic = false;
        }

        var code = new StringBuilder();

        // set current method symbol from table if available
        var methodName = node.get("name");
        if (methodName != null) {
            var methods = table.getMethods(methodName);
            if (methods != null && !methods.isEmpty()) {
                currentMethod = methods.get(0);
            } else {
                currentMethod = null;
            }
        }

        var name = ollirTypes.sanitizeId(node.get("name"));
        code.append(".method ");
        if (isPublic) code.append("public ");
        if (isStatic) code.append("static ");
        code.append(name);

        var paramsCode = visit(node.getChild(1));
        code.append("(" + paramsCode + ")");

        String retTypeStr;
        if (currentMethod != null) {
            retTypeStr = ollirTypes.toOllirType(currentMethod.returnType());
        } else {
            retTypeStr = ".V";
        }
        code.append(retTypeStr);
        code.append(L_BRACKET);

        var stmts = node.getChildren(STMT);
        System.out.println("[DBG] Method children kids: " + node.getChildren().stream().map(JmmNode::getKind).collect(Collectors.toList()));
        if (!stmts.isEmpty()) {
            var stmtsCode = stmts.stream().map(this::visit).collect(Collectors.joining("\n   ", "   ", ""));
            code.append(stmtsCode);
        }

        code.append(R_BRACKET);
        code.append(NL);

        currentMethod = null;

        return code.toString();
    }

    private String visitClass(JmmNode node, Void unused) {

        StringBuilder code = new StringBuilder();

        code.append(NL);
        code.append(table.getClassName()).append(" extends Object  ");

        code.append(L_BRACKET);
        code.append(NL);
        code.append(NL);

        code.append(buildConstructor());
        code.append(NL);

        for (var child : node.getChildren(METHOD_DECL)) {
            var result = visit(child);
            code.append(result);
        }

        for (var member : node.getChildren(CLASS_MEMBER)) {
            for (var m : member.getChildren(METHOD_DECL)) {
                code.append(visit(m));
            }
        }

        code.append(R_BRACKET);

        return code.toString();
    }

    private String buildConstructor() {
        return String.format(".construct %s().V {\n    invokespecial(this, \"<init>\").V;\n}\n", table.getClassName());
    }

    private String visitProgram(JmmNode node, Void unused) {

        StringBuilder code = new StringBuilder();

        node.getChildren().stream().map(this::visit).forEach(code::append);

        return code.toString();
    }

    private String defaultVisit(JmmNode node, Void unused) {

        for (var child : node.getChildren()) {
            visit(child);
        }

        return "";
    }

    private String visitBlockStmt(JmmNode node, Void unused) {
        return node.getChildren().stream().map(this::visit).collect(java.util.stream.Collectors.joining("\n"));
    }

    private String visitIfStmt(JmmNode node, Void unused) {
        var cond = exprVisitor.visit(node.getChild(0));

        var code = new StringBuilder();
        code.append(cond.getComputation());

        var labelTrue = newLabel();
        var labelEnd = newLabel();

        var condCode = cond.getCode();
        code.append("if (");
        code.append(condCode);
        code.append(") goto ");
        code.append(labelTrue);
        code.append(END_STMT);

        // else: goto end
        code.append("goto ").append(labelEnd).append(END_STMT);

        // true block
        code.append(labelTrue).append(":\n");
        code.append(visit(node.getChild(1)));

        // end
        code.append(labelEnd).append(":\n");

        return code.toString();
    }

    private String visitIfElseStmt(JmmNode node, Void unused) {
        var cond = exprVisitor.visit(node.getChild(0));

        var code = new StringBuilder();
        code.append(cond.getComputation());

        var labelTrue = newLabel();
        var labelFalse = newLabel();
        var labelEnd = newLabel();

        var condCode = cond.getCode();
        code.append("if (");
        code.append(condCode);
        code.append(") goto ");
        code.append(labelTrue);
        code.append(END_STMT);

        code.append("goto ").append(labelFalse).append(END_STMT);

        code.append(labelTrue).append(":\n");
        code.append(visit(node.getChild(1)));
        code.append("goto ").append(labelEnd).append(END_STMT);

        code.append(labelFalse).append(":\n");
        code.append(visit(node.getChild(2)));

        code.append(labelEnd).append(":\n");

        return code.toString();
    }

    private String visitWhileStmt(JmmNode node, Void unused) {
        var code = new StringBuilder();

        var labelStart = newLabel();
        var labelTrue = newLabel();
        var labelEnd = newLabel();

        code.append(labelStart).append(":\n");

        var cond = exprVisitor.visit(node.getChild(0));
        code.append(cond.getComputation());

        code.append("if (");
        code.append(cond.getCode());
        code.append(") goto ");
        code.append(labelTrue);
        code.append(END_STMT);

        code.append("goto ").append(labelEnd).append(END_STMT);

        code.append(labelTrue).append(":\n");
        code.append(visit(node.getChild(1)));

        code.append("goto ").append(labelStart).append(END_STMT);

        code.append(labelEnd).append(":\n");

        return code.toString();
    }

    private String visitForStmt(JmmNode node, Void unused) {
        StringBuilder code = new StringBuilder();

        // init clause
        var initClause = node.getObject(JmmAttributes.FOR_STMT.INIT.getKey(), JmmNode.class);
        if (initClause != null && !FOR_EMPTY.check(initClause) && FOR_EXPR.check(initClause)) {
            var children = initClause.getChildren();
            if (!children.isEmpty()) {
                var clauseExpr = children.get(0);
                if (FOR_ASSIGN_EXPR.check(clauseExpr)) {
                    var target = clauseExpr.getObject(JmmAttributes.FOR_ASSIGN_EXPR.TARGET.getKey(), JmmNode.class);
                    if (target == null && !clauseExpr.getChildren().isEmpty()) {
                        // fallback: target may be stored as first child
                        target = clauseExpr.getChildren().get(0);
                    }
                    var value = clauseExpr.getObject(JmmAttributes.FOR_ASSIGN_EXPR.VALUE.getKey(), JmmNode.class);
                    if (value == null && clauseExpr.getChildren().size() >= 2) {
                        value = clauseExpr.getChildren().get(1);
                    }
                    var rhs = exprVisitor.visit(value);
                    code.append(rhs.getComputation());
                    var targetType = types.getExprType(target);
                    var lhs = exprVisitor.visit(target);
                    code.append(lhs.getCode()).append(SPACE)
                            .append(ASSIGN).append(ollirTypes.toOllirType(targetType)).append(SPACE)
                            .append(rhs.getCode()).append(END_STMT);
                }
            }
        }

        var startLabel = newLabel();
        var trueLabel = newLabel();
        var endLabel = newLabel();

        code.append(startLabel).append(":\n");

        // condition
        var condClause = node.getObject(JmmAttributes.FOR_STMT.CONDITION.getKey(), JmmNode.class);
        if (condClause == null || FOR_CONDITION_EMPTY.check(condClause)) {
            code.append("if (true) goto ").append(trueLabel).append(END_STMT);
        } else if (FOR_CONDITION_EXPR.check(condClause)) {
            var condChildren = condClause.getChildren();
            if (!condChildren.isEmpty()) {
                var condExpr = condChildren.get(0);
                var cond = exprVisitor.visit(condExpr);
                code.append(cond.getComputation());
                code.append("if (").append(cond.getCode()).append(") goto ").append(trueLabel).append(END_STMT);
            } else {
                code.append("if (true) goto ").append(trueLabel).append(END_STMT);
            }
        } else {
            code.append("if (true) goto ").append(trueLabel).append(END_STMT);
        }

        code.append("goto ").append(endLabel).append(END_STMT);

        // true block / body
        code.append(trueLabel).append(":\n");
        var bodyStmts = node.getChildren(STMT);
        if (!bodyStmts.isEmpty()) {
            code.append(bodyStmts.stream().map(this::visit).collect(Collectors.joining("\n"))).append("\n");
        }

        // update clause
        var updateClause = node.getObject(JmmAttributes.FOR_STMT.UPDATE.getKey(), JmmNode.class);
        if (updateClause != null && !FOR_EMPTY.check(updateClause) && FOR_EXPR.check(updateClause)) {
            var children = updateClause.getChildren();
            if (!children.isEmpty()) {
                var clauseExpr = children.get(0);
                if (FOR_ASSIGN_EXPR.check(clauseExpr)) {
                    var target = clauseExpr.getObject(JmmAttributes.FOR_ASSIGN_EXPR.TARGET.getKey(), JmmNode.class);
                    if (target == null && !clauseExpr.getChildren().isEmpty()) {
                        target = clauseExpr.getChildren().get(0);
                    }
                    var value = clauseExpr.getObject(JmmAttributes.FOR_ASSIGN_EXPR.VALUE.getKey(), JmmNode.class);
                    if (value == null && clauseExpr.getChildren().size() >= 2) {
                        value = clauseExpr.getChildren().get(1);
                    }
                    var rhs = exprVisitor.visit(value);
                    code.append(rhs.getComputation());
                    var targetType = types.getExprType(target);
                    var lhs = exprVisitor.visit(target);
                    code.append(lhs.getCode()).append(SPACE)
                            .append(ASSIGN).append(ollirTypes.toOllirType(targetType)).append(SPACE)
                            .append(rhs.getCode()).append(END_STMT);
                }
            }
        }

        code.append("goto ").append(startLabel).append(END_STMT);
        code.append(endLabel).append(":\n");

        return code.toString();
    }

}
