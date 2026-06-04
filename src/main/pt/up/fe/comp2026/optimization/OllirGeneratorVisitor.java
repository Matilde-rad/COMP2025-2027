package pt.up.fe.comp2026.optimization;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.Symbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.Visibility;
import pt.up.fe.comp.jmm.analysis.table.type.JmmType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmArrayType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.ast.AJmmVisitor;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp2026.ast.NodeUtils;
import pt.up.fe.comp2026.ast.TypeUtils;
import pt.up.fe.comp2026.jmm.ast.JmmAttributes;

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
        addVisit(IMPORT_DECL, this::visitImportDecl);
        addVisit(CLASS_DECL, this::visitClass);
        addVisit(VAR_DECL, this::simpleVarDecl);
        addVisit(FIELD_DECL, this::visitFieldDecl);
        addVisit(PARAM, this::visitParam);
        addVisit(METHOD_DECL, this::visitMethodDecl);
        addVisit(RETURN_STMT, this::visitReturn);
        addVisit(ASSIGN_STMT, this::visitAssignStmt);
        addVisit(IF_ELSE_STMT, this::visitIfElseStmt);
        addVisit(IF_STMT, this::visitIfStmt);
        addVisit(WHILE_STMT, this::visitWhileStmt);
        addVisit(DO_WHILE_STMT, this::visitDoWhileStmt);
        addVisit(FOR_STMT, this::visitForStmt);
        addVisit(BLOCK_STMT, this::visitBlockStmt);
        addVisit(EXPR_STMT, this::visitExprStmt);
        setDefaultVisit(this::defaultVisit);
    }


    private String simpleVarDecl(JmmNode varDecl, Void unused) {
        return ollirTypes.sanitizeId(varDecl.get("name")) + ollirTypes.toOllirType(varDecl.getObject("typeNode", JmmNode.class)) + ";";
    }

    private String visitParam(JmmNode varDecl, Void unused) {
        return ollirTypes.sanitizeId(varDecl.get("name")) + ollirTypes.toOllirType(varDecl.getObject("typeNode", JmmNode.class));
    }

    private String visitFieldDecl(JmmNode fieldDecl, Void unused) {
        var fieldName = ollirTypes.sanitizeId(fieldDecl.get("name"));
        var fieldType = ollirTypes.toOllirType(fieldDecl.getObject("typeNode", JmmNode.class));
        return ".field " + fieldName + fieldType + END_STMT;
    }



    private String visitPackageDecl(JmmNode packageDecl, Void unused) {
        return "package " + String.join(".", packageDecl.getObjectAsList("path", String.class)) + ";\n";
    }

    private String visitImportDecl(JmmNode importDecl, Void unused) {
        return "import " + String.join(".", importDecl.getObjectAsList("path", String.class)) + ";\n";
    }


    private JmmType getVarType(String varName) {
        var local = currentMethod.getLocalVariable(varName);
        if (local.isPresent()) return local.get().type();

        var param = currentMethod.getParameter(varName);
        if (param.isPresent()) return param.get().type();

        return table.getFields().stream()
                .filter(f -> f.name().equals(varName))
                .map(Symbol::type)
                .findFirst()
                .orElseThrow();
    }

    private String visitAssignStmt(JmmNode node, Void unused) {
        var lhsNode = node.getChild(0);
        var rhs = exprVisitor.visit(node.getChild(1));

        return emitAssignment(lhsNode, rhs);
    }

    private String emitAssignment(JmmNode lhsNode, OllirExprResult rhs) {
        var code = new StringBuilder();

        // Array element assignment
        if (ARRAY_ACCESS_EXPR.check(lhsNode)) {
            var arrayExpr = exprVisitor.visit(lhsNode.getChild(0));
            var indexExpr = exprVisitor.visit(lhsNode.getChild(1));

            code.append(arrayExpr.getComputation());
            code.append(indexExpr.getComputation());
            code.append(rhs.getComputation());

            String targetType = ollirTypes.toOllirType(types.getExprType(lhsNode));
            String arrayBase = toArrayBase(arrayExpr.getCode());

            code.append(arrayBase).append("[")
                    .append(indexExpr.getCode()).append("]")
                    .append(targetType)
                    .append(SPACE).append(ASSIGN).append(targetType).append(SPACE)
                    .append(rhs.getCode()).append(END_STMT);
            return code.toString();
        }

        code.append(rhs.getComputation());

        // Field assignment → putfield
        if (VAR_REF_EXPR.check(lhsNode) && isFieldVar(lhsNode.get("name"))) {
            String fieldName = lhsNode.get("name");
            JmmType fieldType = types.getExprType(lhsNode);
            String typeString = ollirTypes.toOllirType(fieldType);
            code.append("putfield(this.").append(table.getClassName())
                    .append(", ").append(ollirTypes.sanitizeId(fieldName)).append(typeString)
                    .append(", ").append(rhs.getCode())
                    .append(").V").append(END_STMT);
        } else {
            // Local variable or parameter assignment
            String varName = lhsNode.get("name");
            JmmType varType = getVarType(varName);
            String typeString = ollirTypes.toOllirType(varType);
            code.append(ollirTypes.sanitizeId(varName)).append(typeString)
                    .append(SPACE).append(ASSIGN).append(typeString).append(SPACE)
                    .append(rhs.getCode()).append(END_STMT);
        }

        return code.toString();
    }

    private String toArrayBase(String code) {
        // Strip the type suffix to leave just the operand name. The type starts at
        // the FIRST '.array': a multidimensional operand like a.array.array.i32 must
        // reduce to 'a', so lastIndexOf would wrongly keep the inner '.array' levels.
        int arrayTypeIndex = code.indexOf(".array");
        if (arrayTypeIndex < 0) {
            return code;
        }

        return code.substring(0, arrayTypeIndex);
    }

    private String visitBlockStmt(JmmNode node, Void unused) {
        return node.getChildren(STMT).stream().map(this::visit).collect(Collectors.joining());
    }

    private String visitExprStmt(JmmNode node, Void unused) {
        var exprResult = exprVisitor.visit(node.getChild(0));
        return exprResult.getComputation();
    }

    private String emitStmt(JmmNode stmtNode) {
        if (BLOCK_STMT.check(stmtNode)) {
            return visitBlockStmt(stmtNode, null);
        }
        return visit(stmtNode);
    }

    private String visitIfElseStmt(JmmNode node, Void unused) {
        var cond = exprVisitor.visit(node.getChild(0));
        var thenStmt = node.getObject(JmmAttributes.IF_ELSE_STMT.THEN_STMT, JmmNode.class);
        var elseStmt = node.getObject(JmmAttributes.IF_ELSE_STMT.ELSE_STMT, JmmNode.class);

        String thenLabel = ollirTypes.nextTemp("then");
        String endLabel = ollirTypes.nextTemp("endif");

        StringBuilder code = new StringBuilder();
        code.append(cond.getComputation());
        code.append("if (").append(cond.getCode()).append(") goto ").append(thenLabel).append(END_STMT);
        code.append(emitStmt(elseStmt));
        code.append("goto ").append(endLabel).append(END_STMT);
        code.append(thenLabel).append(":\n");
        code.append(emitStmt(thenStmt));
        code.append(endLabel).append(":\n");

        return code.toString();
    }

    private String visitIfStmt(JmmNode node, Void unused) {
        var cond = exprVisitor.visit(node.getChild(0));
        var thenStmt = node.getObject(JmmAttributes.IF_STMT.THEN_STMT, JmmNode.class);

        String thenLabel = ollirTypes.nextTemp("then");
        String endLabel = ollirTypes.nextTemp("endif");

        StringBuilder code = new StringBuilder();
        code.append(cond.getComputation());
        code.append("if (").append(cond.getCode()).append(") goto ").append(thenLabel).append(END_STMT);
        code.append("goto ").append(endLabel).append(END_STMT);
        code.append(thenLabel).append(":\n");
        code.append(emitStmt(thenStmt));
        code.append(endLabel).append(":\n");

        return code.toString();
    }

    private String visitWhileStmt(JmmNode node, Void unused) {
        var condStmt = exprVisitor.visit(node.getChild(0));
        var bodyStmt = node.getChild(1);

        String condLabel = ollirTypes.nextTemp("whileCond");
        String bodyLabel = ollirTypes.nextTemp("whileBody");
        String endLabel = ollirTypes.nextTemp("whileEnd");

        StringBuilder code = new StringBuilder();
        code.append(condLabel).append(":\n");
        code.append(condStmt.getComputation());
        code.append("if (").append(condStmt.getCode()).append(") goto ").append(bodyLabel).append(END_STMT);
        code.append("goto ").append(endLabel).append(END_STMT);
        code.append(bodyLabel).append(":\n");
        code.append(emitStmt(bodyStmt));
        code.append("goto ").append(condLabel).append(END_STMT);
        code.append(endLabel).append(":\n");

        return code.toString();
    }

    private String visitDoWhileStmt(JmmNode node, Void unused) {
        var bodyStmt = node.getChild(0);
        var condStmt = exprVisitor.visit(node.getChild(1));

        String bodyLabel = ollirTypes.nextTemp("doWhileBody");
        String endLabel = ollirTypes.nextTemp("doWhileEnd");

        StringBuilder code = new StringBuilder();
        code.append(bodyLabel).append(":\n");
        code.append(emitStmt(bodyStmt));
        code.append(condStmt.getComputation());
        code.append("if (").append(condStmt.getCode()).append(") goto ").append(bodyLabel).append(END_STMT);
        code.append("goto ").append(endLabel).append(END_STMT);
        code.append(endLabel).append(":\n");

        return code.toString();
    }

    private String visitForStmt(JmmNode node, Void unused) {
        var initClause = node.getObject(JmmAttributes.FOR_STMT.INIT, JmmNode.class);
        var condClause = node.getObject(JmmAttributes.FOR_STMT.CONDITION, JmmNode.class);
        var updateClause = node.getObject(JmmAttributes.FOR_STMT.UPDATE, JmmNode.class);
        var bodyStmt = node.getChildren(STMT).get(0);

        String condLabel = ollirTypes.nextTemp("forCond");
        String bodyLabel = ollirTypes.nextTemp("forBody");
        String endLabel = ollirTypes.nextTemp("forEnd");

        StringBuilder code = new StringBuilder();
        code.append(emitForClause(initClause));
        code.append(condLabel).append(":\n");

        if (FOR_CONDITION_EXPR.check(condClause)) {
            var condExpr = exprVisitor.visit(condClause.getChild(0));
            code.append(condExpr.getComputation());
            code.append("if (").append(condExpr.getCode()).append(") goto ").append(bodyLabel).append(END_STMT);
        } else {
            code.append("if (1.bool) goto ").append(bodyLabel).append(END_STMT);
        }

        code.append("goto ").append(endLabel).append(END_STMT);
        code.append(bodyLabel).append(":\n");
        code.append(emitStmt(bodyStmt));
        code.append(emitForClause(updateClause));
        code.append("goto ").append(condLabel).append(END_STMT);
        code.append(endLabel).append(":\n");

        return code.toString();
    }

    private String emitForClause(JmmNode clause) {
        if (FOR_EMPTY.check(clause) || clause.getNumChildren() == 0) {
            return "";
        }

        if (!FOR_EXPR.check(clause)) {
            return "";
        }

        var clauseExpr = clause.getChild(0);

        if (FOR_ASSIGN_EXPR.check(clauseExpr)) {
            var target = clauseExpr.getObject(JmmAttributes.FOR_ASSIGN_EXPR.TARGET, JmmNode.class);
            var value = clauseExpr.getObject(JmmAttributes.FOR_ASSIGN_EXPR.VALUE, JmmNode.class);
            var rhs = exprVisitor.visit(value);
            return emitAssignment(target, rhs);
        }

        if (FOR_VALUE_EXPR.check(clauseExpr) && clauseExpr.getNumChildren() > 0) {
            var exprResult = exprVisitor.visit(clauseExpr.getChild(0));
            return exprResult.getComputation();
        }

        return "";
    }

    private boolean isFieldVar(String varName) {
        return currentMethod.getLocalVariable(varName).isEmpty()
                && currentMethod.getParameter(varName).isEmpty()
                && table.getFields().stream().anyMatch(f -> f.name().equals(varName));
    }

    private String visitReturn(JmmNode node, Void unused) {

        JmmType retType = currentMethod.returnType();

        StringBuilder code = new StringBuilder();

        if (node.getNumChildren() == 0) {
            code.append("ret.V");
            code.append(END_STMT);
            return code.toString();
        }

        var expr = exprVisitor.visit(node.getChild(0));

        code.append(expr.getComputation());
        code.append("ret");
        code.append(ollirTypes.toOllirType(retType));
        code.append(SPACE);

        code.append(expr.getCode());

        code.append(END_STMT);

        return code.toString();
    }

    private String visitMethodDecl(JmmNode node, Void unused) {

        currentMethod = table.getMethod(TypeUtils.with(table).getMethodDeclSignature(node)).orElseThrow();
        exprVisitor.setCurrentMethod(currentMethod);

        StringBuilder code = new StringBuilder(".method ");

        if (currentMethod.visibility() == Visibility.PUBLIC) {
            code.append("public ");
        } else if (currentMethod.visibility() == Visibility.PRIVATE) {
            code.append("private ");
        } else if (currentMethod.visibility() == Visibility.PROTECTED) {
            code.append("protected ");
        }

        if (node.getObject("isStatic", Boolean.class)) {
            code.append("static ");
        }

        // name
        var name = ollirTypes.sanitizeId(node.get("name"));
        code.append(name);

        // params
        var paramsCode = node.getChildren(PARAM).stream()
                .map(this::visit)
                .collect(Collectors.joining(", "));
        code.append("(").append(paramsCode).append(")");

        // type
        var retType = ollirTypes.toOllirType(currentMethod.returnType());//table.getReturnType(node.get("name")));
        code.append(retType);
        code.append(L_BRACKET);

        var stmts = node.getChildren(STMT);
        if (!stmts.isEmpty()) {
            // rest of its children stmts
            var stmtsCode = stmts.stream().map(this::visit).collect(Collectors.joining("\n   ", "   ", ""));
            code.append(stmtsCode);
        }

        if (currentMethod.returnType() == JmmPrimitiveType.VOID) {
            code.append("   ret.V;\n");
        }

        code.append(R_BRACKET);
        code.append(NL);

        currentMethod = null;
        exprVisitor.setCurrentMethod(null);

        return code.toString();
    }

    private String visitClass(JmmNode node, Void unused) {

        StringBuilder code = new StringBuilder();

        code.append(NL);
        code.append(table.getClassName());

        var superClass = table.getSuper();
        if (superClass != null && !superClass.isEmpty()) {
            code.append(" extends ").append(superClass);
        }

        code.append(L_BRACKET);
        code.append(NL);

        for (var member : node.getChildren(CLASS_MEMBER)) {
            for (var fieldDecl : member.getChildren(FIELD_DECL)) {
                code.append(visit(fieldDecl));
            }
        }
        code.append(NL);

        code.append(buildConstructor(node));
        code.append(NL);

        for (var member : node.getChildren(CLASS_MEMBER)) {
            for (var methodDecl : member.getChildren(METHOD_DECL)) {
                code.append(visit(methodDecl));
            }
        }

        code.append(R_BRACKET);

        return code.toString();
    }

    private String buildConstructor(JmmNode classDeclNode) {
        var superClass = table.getSuper();
        if (superClass == null || superClass.isBlank()) {
            superClass = "java.lang.Object";
        }

        var code = new StringBuilder();
        code.append(".construct \"<init>\"().V {\n");
        code.append("    invokespecial(this.").append(superClass)
                .append(", \"<init>\" \"").append(superClass).append("\").V;\n");
        code.append(buildFieldInitializersInConstructor(classDeclNode));
        code.append("}\n");
        return code.toString();
    }

    private String buildFieldInitializersInConstructor(JmmNode classDeclNode) {
        var code = new StringBuilder();

        for (var classMember : classDeclNode.getChildren(CLASS_MEMBER)) {
            for (var fieldDecl : classMember.getChildren(FIELD_DECL)) {
                if (fieldDecl.getNumChildren() < 2) {
                    continue;
                }

                var fieldName = ollirTypes.sanitizeId(fieldDecl.get("name"));
                var fieldType = ollirTypes.toOllirType(fieldDecl.getObject("typeNode", JmmNode.class));
                var initializerExpr = fieldDecl.getChild(1);
                var initExprResult = exprVisitor.visit(initializerExpr);

                for (var line : initExprResult.getComputation().split("\n")) {
                    if (!line.isBlank()) {
                        code.append("    ").append(line).append("\n");
                    }
                }

                code.append("    putfield(this.")
                        .append(table.getClassName())
                        .append(", ")
                        .append(fieldName).append(fieldType)
                        .append(", ")
                        .append(initExprResult.getCode())
                        .append(").V")
                        .append(END_STMT);
            }
        }

        return code.toString();
    }

    private String visitProgram(JmmNode node, Void unused) {

        StringBuilder code = new StringBuilder();

        node.getChildren().stream().map(this::visit).forEach(code::append);

        return code.toString();
    }

    /**
     * Default visitor. Visits every child node and return an empty string.
     *
     * @param node
     * @param unused
     * @return
     */
    private String defaultVisit(JmmNode node, Void unused) {

        for (var child : node.getChildren()) {
            visit(child);
        }

        return "";
    }
}
