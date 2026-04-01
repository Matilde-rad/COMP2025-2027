package pt.up.fe.comp2026.ast;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.Signature;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.analysis.table.type.JmmType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmArrayType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmClassType;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp2026.jmm.ast.JmmAttributes;
import pt.up.fe.comp2026.jmm.ast.JmmKind;
import pt.up.fe.comp2026.symboltable.JmmSymbolTable;
import pt.up.fe.specs.util.SpecsCheck;
import pt.up.fe.specs.util.exceptions.NotImplementedException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;


/**
 * Utility methods regarding types.
 */
public class TypeUtils {


    private final JmmSymbolTable table;

    public TypeUtils(SymbolTable table) {
        this.table = (JmmSymbolTable) table;
    }

    public static TypeUtils with(SymbolTable table) {
        return new TypeUtils(table);
    }

    public static JmmPrimitiveType intType() {
        return JmmPrimitiveType.INT;
    }

    public static JmmType convertType(JmmNode typeNode, List<String> imports, String currentClassFQN) {
        assert (TYPE.check(typeNode));

        var name = typeNode.get("name");
        var arrayDepth = typeNode.getInteger(JmmAttributes.TYPE.ARRAY_DEPTH, 0);

        JmmType baseType;
        var primitiveOpt = JmmPrimitiveType.fromString(name);
        if (primitiveOpt.isPresent()) {
            baseType = primitiveOpt.get();
        } else if (currentClassFQN.equals(name) || currentClassFQN.endsWith("." + name)) {
            baseType = JmmClassType.ofInstance(currentClassFQN, false);
        } else {
            var fqn = imports.stream()
                    .filter(imp -> imp.equals(name) || imp.endsWith("." + name))
                    .findFirst();
            if (fqn.isPresent()) {
                baseType = JmmClassType.ofInstance(fqn.get(), true);
            } else {
                baseType = JmmClassType.ofInstance(name, false);
            }
        }

        return arrayDepth > 0 ? JmmArrayType.of(baseType, arrayDepth) : baseType;
    }

    public JmmType convertType(JmmNode typeNode) {
        return convertType(typeNode, table.getImports(), table.getFullyQualifiedName());
    }


    /**
     * Gets the {@link JmmType} of an arbitrary expression.
     *
     * @param expr
     * @return
     */
    public JmmType getExprType(JmmNode expr) {
        return switch (expr.getKind()) {
            case INTEGER_LITERAL -> intType();
            case BOOLEAN_LITERAL -> JmmPrimitiveType.BOOLEAN;
            case BINARY_EXPR -> getBinExprType(expr);
            case UNARY_EXPR -> getUnaryExprType(expr);
            case PARENTHESIS_EXPR -> getExprType(expr.getChild(0));
            case VAR_REF_EXPR -> getVarExprType(expr);
            case THIS_EXPR -> JmmClassType.ofInstance(table.getFullyQualifiedName(), false);
            case CALL_EXPR -> getCallExprType(expr);
            default ->
                    throw new UnsupportedOperationException("Can't compute type for expression kind '" + expr.getKind() + "'");
        };
    }


    public Signature getMethodDeclSignature(JmmNode methodDecl) {
        // Ensure given node is a MethodDecl
        METHOD_DECL.check(methodDecl);

        // Get name of the method
        var methodName = methodDecl.get("name");

        var paramTypes = methodDecl.getChildren(PARAM).stream()
                .map(param -> convertType(param.getObject("typeNode", JmmNode.class)))
                .toList();

        // Create method signature with method name and types of parameters
        return new Signature(methodName, paramTypes);
    }


    private JmmType getBinExprType(JmmNode binaryExpr) {

        // Get operator
        String operator = binaryExpr.get("op");

        var left = getExprType(binaryExpr.getChild(0));
        var right = getExprType(binaryExpr.getChild(1));

        return switch (operator) {
            case "+", "-", "*", "/" -> {
                if (!left.equals(intType()) || !right.equals(intType()))
                    throw new RuntimeException("Operands of '" + operator + "' must be int, got " + left + " and " + right);
                yield intType();
            }
            case "<", ">", "<=", ">=" -> {
                if (!left.equals(intType()) || !right.equals(intType()))
                    throw new RuntimeException("Operands of '" + operator + "' must be int, got " + left + " and " + right);
                yield JmmPrimitiveType.BOOLEAN;
            }
            case "==", "!=" -> {
                if (!left.equals(right))
                    throw new RuntimeException("Operands of '" + operator + "' must be same type, got " + left + " and " + right);
                yield JmmPrimitiveType.BOOLEAN;
            }
            case "&&", "||" -> {
                if (!left.equals(JmmPrimitiveType.BOOLEAN) || !right.equals(JmmPrimitiveType.BOOLEAN))
                    throw new RuntimeException("Operands of '" + operator + "' must be boolean, got " + left + " and " + right);
                yield JmmPrimitiveType.BOOLEAN;
            }
            default ->
                    throw new RuntimeException("Unknown operator '" + operator + "' of expression '" + binaryExpr + "'");
        };
    }

    private JmmType getUnaryExprType(JmmNode unaryExpr) {
        String op = unaryExpr.get("op");
        return switch (op) {
            case "!" -> JmmPrimitiveType.BOOLEAN;
            case "-", "+", "++", "--" -> intType();
            default -> throw new RuntimeException("Unknown unary operator '" + op + "'");
        };
    }

    private JmmType getCallExprType(JmmNode callExpr) {
        var caller = callExpr.getChild(0);
        var methodName = callExpr.get("name");

        // Resolve the caller's class type
        JmmType callerType;
        if (THIS_EXPR.check(caller)) {
            callerType = JmmClassType.ofInstance(table.getFullyQualifiedName(), false);
        } else {
            callerType = getExprType(caller);
        }

        if (!(callerType instanceof JmmClassType classType)) {
            throw new UnsupportedOperationException("Cannot resolve method call on non-class type");
        }

        var fqn = classType.fullyQualifiedName();

        // Local method
        if (fqn.equals(table.getFullyQualifiedName())) {
            var methods = table.getMethods(methodName);
            if (!methods.isEmpty()) return methods.getFirst().returnType();

            // Check super
            var superFQN = table.getSuperFullyQualifiedName();
            if (superFQN != null) {
                var superTable = table.getImportedSymbolTable(superFQN);
                if (superTable.isPresent()) {
                    var superMethods = superTable.get().getMethods(methodName);
                    if (!superMethods.isEmpty()) return superMethods.getFirst().returnType();
                }
            }
        } else {
            // External method
            var importedTable = table.getImportedSymbolTable(fqn);
            if (importedTable.isPresent()) {
                var methods = importedTable.get().getMethods(methodName);
                if (!methods.isEmpty()) return methods.getFirst().returnType();
            }
        }

        throw new UnsupportedOperationException("Cannot resolve return type of method '" + methodName + "'");
    }

    private JmmType getVarExprType(JmmNode varRefExpr) {
        var name = varRefExpr.get("name");

        // Find enclosing method declaration
        var methodDecl = varRefExpr.getAncestor(METHOD_DECL);
        if (methodDecl.isPresent()) {
            var signature = getMethodDeclSignature(methodDecl.get());
            var methodSymbol = table.getMethod(signature);
            if (methodSymbol.isPresent()) {
                var local = methodSymbol.get().getLocalVariable(name);
                if (local.isPresent()) return local.get().type();

                var param = methodSymbol.get().getParameter(name);
                if (param.isPresent()) return param.get().type();
            }
        }

        // Fall back to fields
        return table.getField(name).map(pt.up.fe.comp.jmm.analysis.table.Symbol::type)
                .orElseThrow(() -> new RuntimeException("Cannot find variable '" + name + "'"));
    }

}
