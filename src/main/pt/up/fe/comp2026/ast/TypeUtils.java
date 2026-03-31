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
            case BINARY_EXPR -> getBinExprType(expr);
            case VAR_REF_EXPR -> getVarExprType(expr);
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

        return switch (operator) {
            case "+", "*" -> intType();
            default ->
                    throw new RuntimeException("Unknown operator '" + operator + "' of expression '" + binaryExpr + "'");
        };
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
