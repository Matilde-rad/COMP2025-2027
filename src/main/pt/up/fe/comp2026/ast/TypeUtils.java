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
 *
 * TODO: Make convertType resolve implicit imports (java.lang.*) to their full FQN,
 *       so that resolveClassSymbolTable becomes unnecessary -- every class type would
 *       already carry its real FQN.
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
            case IMPLICIT_CALL_EXPR -> getImplicitCallExprType(expr);
            case NEW_OBJECT_EXPR -> getNewObjectExprType(expr);
            case FIELD_ACCESS_EXPR -> getFieldAccessExprType(expr);
            case NEW_INT_ARRAY_EXPR -> getNewIntArrayExprType(expr);
            case NEW_INT_ARRAY_INITIALIZER_EXPR -> JmmArrayType.of(intType(), 1);
            case ARRAY_ACCESS_EXPR -> getArrayAccessExprType(expr);
            case LENGTH_EXPR -> getLengthExprType(expr);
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
            case "+", "-", "*", "/", "%" -> {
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
        var operandType = getExprType(unaryExpr.getChild(0));
        return switch (op) {
            case "!" -> {
                if (!operandType.equals(JmmPrimitiveType.BOOLEAN))
                    throw new RuntimeException("Operand of '!' must be boolean, got " + operandType);
                yield JmmPrimitiveType.BOOLEAN;
            }
            case "-", "+", "++", "--" -> {
                if (!operandType.equals(intType()))
                    throw new RuntimeException("Operand of '" + op + "' must be int, got " + operandType);
                yield intType();
            }
            default -> throw new RuntimeException("Unknown unary operator '" + op + "'");
        };
    }

    private JmmType getArrayAccessExprType(JmmNode arrayAccessExpr) {
        var arrayExpr = arrayAccessExpr.getChild(0);
        var indexExpr = arrayAccessExpr.getChild(1);

        var arrayType = getExprType(arrayExpr);
        if (!(arrayType instanceof JmmArrayType arrType)) {
            throw new RuntimeException("Array access on non-array type " + arrayType);
        }

        var indexType = getExprType(indexExpr);
        if (!indexType.equals(intType())) {
            throw new RuntimeException("Array index must be int, got " + indexType);
        }

        // Unwrap one dimension
        return arrType.dimension() > 1
                ? JmmArrayType.of(arrType.itemType(), arrType.dimension() - 1)
                : arrType.itemType();
    }

    private JmmType getLengthExprType(JmmNode lengthExpr) {
        var targetType = getExprType(lengthExpr.getChild(0));
        if (!(targetType instanceof JmmArrayType)) {
            throw new RuntimeException("'.length' can only be used on arrays, got " + targetType);
        }
        return intType();
    }

    private JmmType getFieldAccessExprType(JmmNode fieldAccessExpr) {
        var caller = fieldAccessExpr.getChild(0);
        var fieldName = fieldAccessExpr.get("name");

        var callerType = getExprType(caller);
        if (!(callerType instanceof JmmClassType classType)) {
            throw new RuntimeException("Cannot access field on non-class type " + callerType);
        }

        // Current class: look up in our own fields
        if (classType.fullyQualifiedName().equals(table.getFullyQualifiedName())) {
            return table.getField(fieldName)
                    .map(pt.up.fe.comp.jmm.analysis.table.Symbol::type)
                    .orElseThrow(() -> new RuntimeException("Field '" + fieldName + "' does not exist."));
        }

        // External class: look up via imported symbol table
        var importedTable = table.getImportedSymbolTable(classType.fullyQualifiedName());
        if (importedTable.isPresent()) {
            return importedTable.get().getField(fieldName)
                    .map(pt.up.fe.comp.jmm.analysis.table.Symbol::type)
                    .orElseThrow(() -> new RuntimeException("Field '" + fieldName + "' does not exist in '" + classType.name() + "'."));
        }

        throw new UnsupportedOperationException("Cannot resolve field access on " + classType);
    }

    private JmmType getNewIntArrayExprType(JmmNode newIntArrayExpr) {
        // Total dimensions = number of children (SizedDimension + EmptyDimension nodes)
        return JmmArrayType.of(intType(), newIntArrayExpr.getChildren().size());
    }

    private JmmType getNewObjectExprType(JmmNode newObjectExpr) {
        var className = newObjectExpr.get("name");
        if (table.getFullyQualifiedName().endsWith("." + className) || table.getFullyQualifiedName().equals(className)) {
            return JmmClassType.ofInstance(table.getFullyQualifiedName(), false);
        }
        var fqn = table.getImportedFullyQualifiedName(className);
        if (fqn.isPresent()) return JmmClassType.ofInstance(fqn.get(), true);
        return JmmClassType.ofInstance(className, false);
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

    private JmmType getImplicitCallExprType(JmmNode implicitCallExpr) {
        var methodName = implicitCallExpr.get("name");

        var methods = table.getMethods(methodName);
        if (!methods.isEmpty()) return methods.getFirst().returnType();

        var superFQN = table.getSuperFullyQualifiedName();
        if (superFQN != null) {
            var superTable = table.getImportedSymbolTable(superFQN);
            if (superTable.isPresent()) {
                var superMethods = superTable.get().getMethods(methodName);
                if (!superMethods.isEmpty()) return superMethods.getFirst().returnType();
            }
        }

        throw new UnsupportedOperationException("Cannot resolve return type of implicit method '" + methodName + "'");
    }

    // Checks if rhsType can be assigned to lhsType, including subclass compatibility
    public boolean isAssignableTo(JmmType rhsType, JmmType lhsType) {
        if (rhsType.equals(lhsType)) return true;

        if (!(rhsType instanceof JmmClassType rhsClass) || !(lhsType instanceof JmmClassType lhsClass))
            return false;

        // Same simple name (handles FQN vs simple name mismatches)
        if (rhsClass.name().equals(lhsClass.name())) return true;

        // Check if RHS is a subclass of LHS (e.g., NullPointerException assignable to Exception)
        return isSubclassOf(rhsClass, lhsClass);
    }

    // Walks up the inheritance chain to check if child is a subclass of parent
    private boolean isSubclassOf(JmmClassType child, JmmClassType parent) {
        String parentSimple = parent.name();

        // Get the super FQN of the child class
        String superFQN;
        if (child.fullyQualifiedName().equals(table.getFullyQualifiedName())) {
            // Child is the current class, get super from our own symbol table
            superFQN = table.getSuperFullyQualifiedName();
        } else {
            // Child is an external class, resolve its symbol table
            var childST = resolveClassSymbolTable(child);
            if (childST == null) return false;
            superFQN = childST.getSuperFullyQualifiedName();
        }

        // Walk up the inheritance chain
        while (superFQN != null) {
            String superSimple = superFQN.contains(".")
                    ? superFQN.substring(superFQN.lastIndexOf('.') + 1)
                    : superFQN;
            if (superSimple.equals(parentSimple)) return true;
            if (superFQN.equals("java.lang.Object")) break;

            var st = table.getImportedSymbolTable(superFQN);
            if (st.isEmpty()) break;
            superFQN = st.get().getSuperFullyQualifiedName();
        }

        return false;
    }

    // Resolves a class type to its symbol table via explicit imports, or implicit imports (java.lang.*)
    private SymbolTable resolveClassSymbolTable(JmmClassType type) {
        if (type.fullyQualifiedName().contains(".")) {
            var st = table.getImportedSymbolTable(type.fullyQualifiedName());
            if (st.isPresent()) return st.get();
        }

        var imported = table.getImportedFullyQualifiedName(type.name());
        if (imported.isPresent()) {
            var st = table.getImportedSymbolTable(imported.get());
            if (st.isPresent()) return st.get();
        }

        var implicit = table.getImplicitImport(type.name());
        return implicit.orElse(null);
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
        var field = table.getField(name);
        if (field.isPresent()) return field.get().type();

        // Check if it's the current class name (static reference like N.zero() from the test case)
        if (name.equals(table.getClassName())) {
            return JmmClassType.ofInstance(table.getFullyQualifiedName(), false);
        }

        // Imported classes can also be valid expression roots for static calls.
        var importedFqn = table.getImportedFullyQualifiedName(name);
        if (importedFqn.isPresent()) {
            return JmmClassType.ofInstance(importedFqn.get(), true);
        }

        if (table.isImplicitImport(name)) {
            return JmmClassType.ofInstance(name, false);
        }

        throw new RuntimeException("Cannot find variable '" + name + "'");
    }

}
