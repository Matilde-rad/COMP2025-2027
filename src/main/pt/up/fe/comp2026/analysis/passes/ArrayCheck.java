package pt.up.fe.comp2026.analysis.passes;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.SymbolTable;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmArrayType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp2026.analysis.AnalysisVisitor;
import pt.up.fe.comp2026.ast.TypeUtils;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

public class ArrayCheck extends AnalysisVisitor {

    private MethodSymbol currentMethod;

    @Override
    public void buildVisitor() {
        addVisit(METHOD_DECL, this::visitMethodDecl);
        addVisit(NEW_INT_ARRAY_EXPR, this::visitNewIntArrayExpr);
        addVisit(NEW_INT_ARRAY_INITIALIZER_EXPR, this::visitNewIntArrayInitializerExpr);
        addVisit(ARRAY_ACCESS_EXPR, this::visitArrayAccessExpr);
        addVisit(LENGTH_EXPR, this::visitLengthExpr);
    }

    private Void visitMethodDecl(JmmNode method, SymbolTable table) {
        var signature = TypeUtils.with(table).getMethodDeclSignature(method);
        currentMethod = table.getMethod(signature).orElseThrow();
        return null;
    }

    // Checks that the target of arr[idx] is an array and the index is int
    private Void visitArrayAccessExpr(JmmNode node, SymbolTable table) {
        try {
            var types = TypeUtils.with(table);
            var targetType = types.getExprType(node.getChild(0));
            if (!(targetType instanceof JmmArrayType)) {
                addReport(newError(node, "Array access on non-array type " + targetType + "."));
                return null;
            }
            var indexType = types.getExprType(node.getChild(1));
            if (!indexType.equals(JmmPrimitiveType.INT)) {
                addReport(newError(node, "Array index must be int, got " + indexType + "."));
            }
        } catch (UnsupportedOperationException e) {
            // skip
        } catch (RuntimeException e) {
            addReport(newError(node, e.getMessage()));
        }
        return null;
    }

    // Checks that .length is only used on arrays
    private Void visitLengthExpr(JmmNode node, SymbolTable table) {
        try {
            var targetType = TypeUtils.with(table).getExprType(node.getChild(0));
            if (!(targetType instanceof JmmArrayType)) {
                addReport(newError(node, "'.length' can only be used on arrays, got " + targetType + "."));
            }
        } catch (UnsupportedOperationException e) {
            // skip
        } catch (RuntimeException e) {
            addReport(newError(node, e.getMessage()));
        }
        return null;
    }

    // Checks that each element in new int[]{...} is of type int
    private Void visitNewIntArrayInitializerExpr(JmmNode node, SymbolTable table) {
        // Child 0 is the ArrayInitializer node
        var initList = node.getChild(0);
        var types = TypeUtils.with(table);
        for (var element : initList.getChildren()) {
            try {
                var elemType = types.getExprType(element);
                if (!elemType.equals(JmmPrimitiveType.INT)) {
                    addReport(newError(element, "Array initializer element must be int, got " + elemType + "."));
                }
            } catch (UnsupportedOperationException e) {
                // skip
            } catch (RuntimeException e) {
                addReport(newError(element, e.getMessage()));
            }
        }
        return null;
    }

    // Checks size expressions and dimension ordering in new int[size1][size2][]...
    private Void visitNewIntArrayExpr(JmmNode node, SymbolTable table) {
        var types = TypeUtils.with(table);
        var children = node.getChildren();

        // Must have at least one sized dimension
        boolean hasSized = children.stream().anyMatch(c -> SIZED_DIMENSION.check(c));
        if (!hasSized) {
            addReport(newError(node, "Array must have at least one sized dimension."));
            return null;
        }

        // Sized dimensions must come before empty ones (no gaps)
        boolean seenEmpty = false;
        for (var child : children) {
            if (EMPTY_DIMENSION.check(child)) {
                seenEmpty = true;
            } else if (seenEmpty) {
                addReport(newError(child, "Sized dimension cannot follow an empty dimension."));
                return null;
            }
        }

        // Check each sized dimension's expression is int
        for (var child : children) {
            if (!SIZED_DIMENSION.check(child)) continue;
            try {
                var sizeType = types.getExprType(child.getChild(0));
                if (!sizeType.equals(JmmPrimitiveType.INT)) {
                    addReport(newError(child, "Array size must be int, got " + sizeType + "."));
                }
            } catch (UnsupportedOperationException e) {
                // skip
            } catch (RuntimeException e) {
                addReport(newError(child, e.getMessage()));
            }
        }
        return null;
    }
}
