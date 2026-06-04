package pt.up.fe.comp2026.optimization;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.type.JmmType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.ast.AJmmVisitor;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp2026.ast.TypeUtils;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

/**
 * Generates OLLIR code from JmmNodes that are expressions.
 */
public class OllirExprGeneratorVisitor extends AJmmVisitor<Void, OllirExprResult> {

    private static final String SPACE = " ";
    private static final String ASSIGN = ":=";
    private final String END_STMT = ";\n";

    private final SymbolTable table;

    private final TypeUtils types;
    private final OptUtils ollirTypes;

    private MethodSymbol currentMethod;

    public OllirExprGeneratorVisitor(SymbolTable table, OptUtils ollirTypes) {
        this.table = table;
        this.types = new TypeUtils(table);
        this.ollirTypes = ollirTypes;
        this.currentMethod = null;
    }

    public void setCurrentMethod(MethodSymbol method) {
        this.currentMethod = method;
    }

    @Override
    protected void buildVisitor() {
        addVisit(VAR_REF_EXPR, this::visitVarRef);
        addVisit(BINARY_EXPR, this::visitBinExpr);
        addVisit(INTEGER_LITERAL, this::visitInteger);
        addVisit(BOOLEAN_LITERAL, this::visitBooleanLiteral);
        addVisit(UNARY_EXPR, this::visitUnaryExpr);
        addVisit(THIS_EXPR, this::visitThisExpr);
        addVisit(PARENTHESIS_EXPR, this::visitParenthesis);
        addVisit(NEW_OBJECT_EXPR, this::visitNewObjectExpr);
        addVisit(NEW_INT_ARRAY_EXPR, this::visitNewIntArrayExpr);
        addVisit(NEW_INT_ARRAY_INITIALIZER_EXPR, this::visitNewIntArrayInitializerExpr);
        addVisit(ARRAY_ACCESS_EXPR, this::visitArrayAccessExpr);
        addVisit(LENGTH_EXPR, this::visitLengthExpr);
        addVisit(CALL_EXPR, this::visitCallExpr);
        addVisit(IMPLICIT_CALL_EXPR, this::visitImplicitCallExpr);
    }

    private OllirExprResult visitInteger(JmmNode node, Void unused) {
        var intType = TypeUtils.intType();
        String ollirIntType = ollirTypes.toOllirType(intType);
        String code = node.get("value") + ollirIntType;
        return new OllirExprResult(code);
    }

    private OllirExprResult visitBooleanLiteral(JmmNode node, Void unused) {
        String value = "true".equals(node.get("value")) ? "1" : "0";
        return new OllirExprResult(value + ".bool");
    }

    private OllirExprResult visitUnaryExpr(JmmNode node, Void unused) {
        var op = node.get("op");
        var operandNode = node.getChild(0);

        return switch (op) {
            case "!" -> emitLogicalNot(operandNode);
            case "+" -> visit(operandNode);
            case "-" -> emitUnaryMinus(operandNode);
            case "++" -> emitIncrementDecrement(operandNode, "+");
            case "--" -> emitIncrementDecrement(operandNode, "-");
            default -> throw new RuntimeException("Unsupported unary operator '" + op + "'");
        };
    }

    private OllirExprResult emitLogicalNot(JmmNode operandNode) {
        var operand = visit(operandNode);
        String temp = ollirTypes.nextTemp() + ".bool";

        StringBuilder computation = new StringBuilder(operand.getComputation());
        computation.append(temp).append(SPACE).append(ASSIGN).append(".bool").append(SPACE)
                .append("!.bool").append(SPACE)
                .append(operand.getCode()).append(END_STMT);

        return new OllirExprResult(temp, computation);
    }

    private OllirExprResult emitUnaryMinus(JmmNode operandNode) {
        var operand = visit(operandNode);
        String intType = ".i32";
        String temp = ollirTypes.nextTemp() + intType;

        StringBuilder computation = new StringBuilder(operand.getComputation());
        computation.append(temp).append(SPACE).append(ASSIGN).append(intType).append(SPACE)
                .append("0").append(intType).append(SPACE)
                .append("-").append(intType).append(SPACE)
                .append(operand.getCode()).append(END_STMT);

        return new OllirExprResult(temp, computation);
    }

    private OllirExprResult emitIncrementDecrement(JmmNode operandNode, String op) {
        var target = unwrapParenthesis(operandNode);

        if (VAR_REF_EXPR.check(target)) {
            return emitIncDecVar(target, op);
        }

        if (ARRAY_ACCESS_EXPR.check(target)) {
            return emitIncDecArrayAccess(target, op);
        }

        // Fallback for non-assignable targets.
        var operand = visit(operandNode);
        String intType = ".i32";
        String temp = ollirTypes.nextTemp() + intType;

        StringBuilder computation = new StringBuilder(operand.getComputation());
        computation.append(temp).append(SPACE).append(ASSIGN).append(intType).append(SPACE)
                .append(operand.getCode()).append(SPACE)
                .append(op).append(intType).append(SPACE)
                .append("1").append(intType).append(END_STMT);

        return new OllirExprResult(temp, computation);
    }

    private OllirExprResult emitIncDecVar(JmmNode varRefNode, String op) {
        String intType = ".i32";
        var currentValue = visit(varRefNode);
        String updated = ollirTypes.nextTemp() + intType;

        StringBuilder computation = new StringBuilder();
        computation.append(currentValue.getComputation());
        computation.append(updated).append(SPACE).append(ASSIGN).append(intType).append(SPACE)
                .append(currentValue.getCode()).append(SPACE)
                .append(op).append(intType).append(SPACE)
                .append("1").append(intType).append(END_STMT);

        String varName = varRefNode.get("name");
        if (isFieldVar(varRefNode)) {
            computation.append("putfield(this.").append(table.getClassName())
                    .append(", ").append(ollirTypes.sanitizeId(varName)).append(intType)
                    .append(", ").append(updated)
                    .append(").V").append(END_STMT);
        } else {
            String target = ollirTypes.sanitizeId(varName) + intType;
            computation.append(target).append(SPACE).append(ASSIGN).append(intType).append(SPACE)
                    .append(updated).append(END_STMT);
        }

        return new OllirExprResult(updated, computation);
    }

    private OllirExprResult emitIncDecArrayAccess(JmmNode arrayAccessNode, String op) {
        var arrayExpr = visit(arrayAccessNode.getChild(0));
        var indexExpr = visit(arrayAccessNode.getChild(1));
        String intType = ".i32";

        String current = ollirTypes.nextTemp() + intType;
        String updated = ollirTypes.nextTemp() + intType;
        String arrayBase = toArrayBase(arrayExpr.getCode());

        StringBuilder computation = new StringBuilder();
        computation.append(arrayExpr.getComputation());
        computation.append(indexExpr.getComputation());
        computation.append(current).append(SPACE).append(ASSIGN).append(intType).append(SPACE)
                .append(arrayBase).append("[")
                .append(indexExpr.getCode()).append("]")
                .append(intType).append(END_STMT);
        computation.append(updated).append(SPACE).append(ASSIGN).append(intType).append(SPACE)
                .append(current).append(SPACE)
                .append(op).append(intType).append(SPACE)
                .append("1").append(intType).append(END_STMT);
        computation.append(arrayBase).append("[")
                .append(indexExpr.getCode()).append("]")
                .append(intType).append(SPACE)
                .append(ASSIGN).append(intType).append(SPACE)
                .append(updated).append(END_STMT);

        return new OllirExprResult(updated, computation);
    }

    private JmmNode unwrapParenthesis(JmmNode node) {
        var current = node;
        while (PARENTHESIS_EXPR.check(current)) {
            current = current.getChild(0);
        }
        return current;
    }

    private OllirExprResult visitThisExpr(JmmNode node, Void unused) {
        JmmType type = types.getExprType(node);
        String ollirType = ollirTypes.toOllirType(type);
        return new OllirExprResult("this" + ollirType);
    }

    private OllirExprResult visitParenthesis(JmmNode node, Void unused) {
        return visit(node.getChild(0));
    }

    private OllirExprResult visitBinExpr(JmmNode node, Void unused) {
        var op = node.get("op");

        if ("&&".equals(op)) return visitAndExpr(node);
        if ("||".equals(op)) return visitOrExpr(node);

        if ("||".equals(op)) {
            return visitOrExpr(node);
        }

        var lhs = visit(node.getChild(0));
        var rhs = visit(node.getChild(1));

        StringBuilder computation = new StringBuilder();
        computation.append(lhs.getComputation());
        computation.append(rhs.getComputation());

        JmmType resType = types.getExprType(node);
        String resOllirType = ollirTypes.toOllirType(resType);
        String code = ollirTypes.nextTemp() + resOllirType;

        computation.append(code).append(SPACE)
                .append(ASSIGN).append(resOllirType).append(SPACE)
                .append(lhs.getCode()).append(SPACE)
                .append(op).append(resOllirType).append(SPACE)
                .append(rhs.getCode()).append(END_STMT);

        return new OllirExprResult(code, computation);
    }
    // Short-circuit && using conditional branches
    private OllirExprResult visitAndExpr(JmmNode node) {
        var lhs = visit(node.getChild(0));

        String temp = ollirTypes.nextTemp() + ".bool";
        String checkLabel = ollirTypes.nextTemp("andCheck");
        String endLabel = ollirTypes.nextTemp("andEnd");

        var rhs = visit(node.getChild(1));

        StringBuilder computation = new StringBuilder();
        computation.append(lhs.getComputation());
        computation.append("if (").append(lhs.getCode()).append(") goto ").append(checkLabel).append(";\n");
        computation.append(temp).append(" :=.bool 0.bool").append(END_STMT);
        computation.append("goto ").append(endLabel).append(";\n");
        computation.append(checkLabel).append(":\n");
        computation.append(rhs.getComputation());
        computation.append(temp).append(" :=.bool ").append(rhs.getCode()).append(END_STMT);
        computation.append(endLabel).append(":\n");

        return new OllirExprResult(temp, computation);
    }

    // Short-circuit || using conditional branches
    private OllirExprResult visitOrExpr(JmmNode node) {
        var lhs = visit(node.getChild(0));
        var rhs = visit(node.getChild(1));

        String temp = ollirTypes.nextTemp() + ".bool";
        String trueLabel = ollirTypes.nextTemp("orTrue");
        String endLabel = ollirTypes.nextTemp("orEnd");

        StringBuilder computation = new StringBuilder();
        computation.append(lhs.getComputation());
        computation.append("if (").append(lhs.getCode()).append(") goto ").append(trueLabel).append(";\n");
        computation.append(rhs.getComputation());
        computation.append("if (").append(rhs.getCode()).append(") goto ").append(trueLabel).append(";\n");
        computation.append(temp).append(" :=.bool 0.bool").append(END_STMT);
        computation.append("goto ").append(endLabel).append(";\n");
        computation.append(trueLabel).append(":\n");
        computation.append(temp).append(" :=.bool 1.bool").append(END_STMT);
        computation.append(endLabel).append(":\n");

        return new OllirExprResult(temp, computation);
    }

    private OllirExprResult visitVarRef(JmmNode node, Void unused) {
        var name = node.get("name");
        JmmType type = types.getExprType(node);
        String ollirType = ollirTypes.toOllirType(type);

        if (isFieldVar(node)) {
            String className = table.getClassName();
            String temp = ollirTypes.nextTemp() + ollirType;
            String computation = temp + SPACE + ASSIGN + ollirType + SPACE
                    + "getfield(this." + className + ", "
                    + ollirTypes.sanitizeId(name) + ollirType + ")"
                    + ollirType + END_STMT;
            return new OllirExprResult(temp, computation);
        }

        return new OllirExprResult(ollirTypes.sanitizeId(name) + ollirType);
    }

    private boolean isFieldVar(JmmNode varRefNode) {
        String name = varRefNode.get("name");
        if (currentMethod != null) {
            if (currentMethod.getLocalVariable(name).isPresent()) return false;
            if (currentMethod.getParameter(name).isPresent()) return false;
        }
        return table.getFields().stream().anyMatch(f -> f.name().equals(name));
    }

    private OllirExprResult visitNewObjectExpr(JmmNode node, Void unused) {
        JmmType type = types.getExprType(node);
        String ollirType = ollirTypes.toOllirType(type);
        String className = node.get("name");
        String temp = ollirTypes.nextTemp() + ollirType;

        StringBuilder computation = new StringBuilder();
        computation.append(temp)
                .append(SPACE).append(ASSIGN).append(ollirType).append(SPACE)
                .append("new(").append(className).append(")").append(ollirType)
                .append(END_STMT);

        StringBuilder invokeCode = new StringBuilder();
        invokeCode.append("invokespecial(").append(temp).append(", \"<init>\"");
        for (int i = 0; i < node.getNumChildren(); i++) {
            var argExpr = visit(node.getChild(i));
            computation.append(argExpr.getComputation());
            invokeCode.append(", ").append(argExpr.getCode());
        }
        invokeCode.append(").V");
        computation.append(invokeCode).append(END_STMT);

        return new OllirExprResult(temp, computation);
    }

    private OllirExprResult visitNewIntArrayExpr(JmmNode node, Void unused) {
        // One sized dimension per allocated level, in source order (outermost first):
        // new int[a][b] carries both sizes so multidimensional allocation keeps them all.
        var sizeExprs = node.getChildren().stream()
                .filter(SIZED_DIMENSION::check)
                .map(dim -> visit(dim.getChild(0)))
                .toList();
        if (sizeExprs.isEmpty()) {
            throw new RuntimeException("Expected at least one sized dimension in new int array.");
        }

        JmmType arrayType = types.getExprType(node);
        String ollirType = ollirTypes.toOllirType(arrayType);
        String temp = ollirTypes.nextTemp() + ollirType;

        StringBuilder computation = new StringBuilder();
        StringBuilder sizes = new StringBuilder();
        for (int i = 0; i < sizeExprs.size(); i++) {
            computation.append(sizeExprs.get(i).getComputation());
            if (i > 0) {
                sizes.append(", ");
            }
            sizes.append(sizeExprs.get(i).getCode());
        }

        computation.append(temp).append(SPACE).append(ASSIGN).append(ollirType).append(SPACE)
                .append("new(array, ").append(sizes).append(")")
                .append(ollirType).append(END_STMT);

        return new OllirExprResult(temp, computation);
    }

    private OllirExprResult visitNewIntArrayInitializerExpr(JmmNode node, Void unused) {
        // new int[]{e0, e1, ...} lowers to a sized allocation of the literal length followed by
        // one array store per element: allocate, then fill index 0, 1, ... in source order.
        var elements = node.getChild(0).getChildren();

        JmmType arrayType = types.getExprType(node);
        String arrayOllirType = ollirTypes.toOllirType(arrayType);
        // Element type is the array type with one dimension peeled off (.array.i32 -> .i32).
        String elemOllirType = arrayOllirType.replaceFirst("\\.array", "");
        String temp = ollirTypes.nextTemp() + arrayOllirType;
        String arrayBase = toArrayBase(temp);

        StringBuilder computation = new StringBuilder();
        computation.append(temp).append(SPACE).append(ASSIGN).append(arrayOllirType).append(SPACE)
                .append("new(array, ").append(elements.size()).append(".i32)")
                .append(arrayOllirType).append(END_STMT);

        for (int i = 0; i < elements.size(); i++) {
            var elementExpr = visit(elements.get(i));
            computation.append(elementExpr.getComputation());
            computation.append(arrayBase).append("[").append(i).append(".i32]").append(elemOllirType)
                    .append(SPACE).append(ASSIGN).append(elemOllirType).append(SPACE)
                    .append(elementExpr.getCode()).append(END_STMT);
        }

        return new OllirExprResult(temp, computation);
    }

    private OllirExprResult visitArrayAccessExpr(JmmNode node, Void unused) {
        var arrayExpr = visit(node.getChild(0));
        var indexExpr = visit(node.getChild(1));

        JmmType elemType = types.getExprType(node);
        String elemOllirType = ollirTypes.toOllirType(elemType);

        String temp = ollirTypes.nextTemp() + elemOllirType;
        String arrayBase = toArrayBase(arrayExpr.getCode());

        StringBuilder computation = new StringBuilder();
        computation.append(arrayExpr.getComputation());
        computation.append(indexExpr.getComputation());
        computation.append(temp).append(SPACE).append(ASSIGN).append(elemOllirType).append(SPACE)
                .append(arrayBase).append("[")
                .append(indexExpr.getCode()).append("]")
                .append(elemOllirType)
                .append(END_STMT);

        return new OllirExprResult(temp, computation);
    }

    private OllirExprResult visitLengthExpr(JmmNode node, Void unused) {
        var targetExpr = visit(node.getChild(0));

        String temp = ollirTypes.nextTemp() + ".i32";
        StringBuilder computation = new StringBuilder();
        computation.append(targetExpr.getComputation());
        computation.append(temp).append(SPACE).append(ASSIGN).append(".i32").append(SPACE)
                .append("arraylength(").append(targetExpr.getCode()).append(").i32")
                .append(END_STMT);

        return new OllirExprResult(temp, computation);
    }

    private OllirExprResult visitCallExpr(JmmNode node, Void unused) {
        var callerNode = node.getChild(0);
        var callerExpr = visit(callerNode);
        var methodName = node.get("name");

        StringBuilder computation = new StringBuilder();
        computation.append(callerExpr.getComputation());

        StringBuilder invokeCode = new StringBuilder();
        boolean isStaticCall = isStaticCallTarget(callerNode);
        String invokeName = isStaticCall ? "invokestatic" : "invokevirtual";
        String callerCode = isStaticCall ? getStaticCallTargetName(callerNode) : callerExpr.getCode();
        invokeCode.append(invokeName).append("(").append(callerCode)
                .append(", \"").append(methodName).append("\"");

        for (int i = 1; i < node.getNumChildren(); i++) {
            var argNode = node.getChild(i);
            var argExpr = visit(argNode);
            computation.append(argExpr.getComputation());
            String argCode = argExpr.getCode();
            if (!isStaticCall && isThisArgument(argNode) && !receiverIsCurrentClass(callerNode)) {
                argCode = widenThisToSuperclass(argCode, computation);
            }
            invokeCode.append(", ").append(argCode);
        }

        JmmType retType = types.getExprType(node);
        String retOllirType = ollirTypes.toOllirType(retType);
        invokeCode.append(")").append(retOllirType);

        if (retType.equals(JmmPrimitiveType.VOID)) {
            computation.append(invokeCode).append(END_STMT);
            return new OllirExprResult("", computation);
        }

        String temp = ollirTypes.nextTemp() + retOllirType;
        computation.append(temp).append(SPACE).append(ASSIGN).append(retOllirType).append(SPACE)
                .append(invokeCode).append(END_STMT);

        return new OllirExprResult(temp, computation);
    }
 private boolean isThisArgument(JmmNode node) {
        if (PARENTHESIS_EXPR.check(node)) {
            return isThisArgument(node.getChild(0));
        }
        return THIS_EXPR.check(node);
    }

    private boolean receiverIsCurrentClass(JmmNode callerNode) {
        JmmType receiverType = types.getExprType(callerNode);
        return ollirTypes.toOllirType(receiverType).equals("." + table.getClassName());
    }

    private String widenThisToSuperclass(String thisCode, StringBuilder computation) {
        String superName = table.getSuper();
        if (superName == null || superName.isBlank()) {
            superName = "Object";
        }
        String superType = "." + superName;
        String coerced = ollirTypes.nextTemp() + superType;
        computation.append(coerced).append(SPACE).append(ASSIGN).append(superType).append(SPACE)
                .append(thisCode).append(END_STMT);
        return coerced;
    }

    private OllirExprResult visitImplicitCallExpr(JmmNode node, Void unused) {
        var methodName = node.get("name");

        StringBuilder computation = new StringBuilder();
        StringBuilder invokeCode = new StringBuilder();
        invokeCode.append("invokevirtual(").append("this.").append(table.getClassName())
                .append(", \"").append(methodName).append("\"");

        for (int i = 0; i < node.getNumChildren(); i++) {
            var argExpr = visit(node.getChild(i));
            computation.append(argExpr.getComputation());
            invokeCode.append(", ").append(argExpr.getCode());
        }

        JmmType retType = types.getExprType(node);
        String retOllirType = ollirTypes.toOllirType(retType);
        invokeCode.append(")").append(retOllirType);

        if (retType.equals(JmmPrimitiveType.VOID)) {
            computation.append(invokeCode).append(END_STMT);
            return new OllirExprResult("", computation);
        }

        String temp = ollirTypes.nextTemp() + retOllirType;
        computation.append(temp).append(SPACE).append(ASSIGN).append(retOllirType).append(SPACE)
                .append(invokeCode).append(END_STMT);

        return new OllirExprResult(temp, computation);
    }

    private boolean isStaticCallTarget(JmmNode callerNode) {
        if (PARENTHESIS_EXPR.check(callerNode)) {
            return isStaticCallTarget(callerNode.getChild(0));
        }

        if (!VAR_REF_EXPR.check(callerNode)) {
            return false;
        }

        String name = callerNode.get("name");
        if (currentMethod != null) {
            if (currentMethod.getLocalVariable(name).isPresent()) return false;
            if (currentMethod.getParameter(name).isPresent()) return false;
        }

        if (table.getFields().stream().anyMatch(f -> f.name().equals(name))) {
            return false;
        }

        return name.equals(table.getClassName())
                || table.getImportedFullyQualifiedName(name).isPresent()
                || table.getFullyQualifiedName().equals(name);
    }

    private String getStaticCallTargetName(JmmNode callerNode) {
        if (PARENTHESIS_EXPR.check(callerNode)) {
            return getStaticCallTargetName(callerNode.getChild(0));
        }

        if (!VAR_REF_EXPR.check(callerNode)) {
            return visit(callerNode).getCode();
        }

        return ollirTypes.sanitizeId(callerNode.get("name"));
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

}
