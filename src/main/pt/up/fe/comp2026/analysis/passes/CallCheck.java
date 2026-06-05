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

import java.util.ArrayList;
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
        addVisit(CALL_EXPR, this::visitCallExpr);
        addVisit(NEW_OBJECT_EXPR, this::visitNewObjectExpr);
        addVisit(IMPLICIT_CALL_EXPR, this::visitImplicitCallExpr);
    }

    // Tracks the current method and checks override return type consistency
    private Void visitMethodDecl(JmmNode method, SymbolTable table) {
        var signature = TypeUtils.with(table).getMethodDeclSignature(method);
        currentMethod = table.getMethod(signature).orElseThrow();

        var superFQN = jmmTable.getSuperFullyQualifiedName();
        if (superFQN != null) {
            var superTable = jmmTable.getImportedSymbolTable(superFQN);
            if (superTable.isPresent()) {
                var superMethods = superTable.get().getMethods(currentMethod.name());
                for (var superMethod : superMethods) {
                    if (superMethod.parameters().size() == currentMethod.parameters().size()) {
                        if (!currentMethod.returnType().equals(superMethod.returnType())) {
                            addReport(newError(method, "Method '" + currentMethod.name()
                                    + "' overrides inherited method but return type '"
                                    + currentMethod.returnType() + "' does not match inherited return type '"
                                    + superMethod.returnType() + "'."));
                        }
                        break;
                    }
                }
            }
        }

        return null;
    }

    // Checks if the new class is known, and validates constructor arguments
    private Void visitNewObjectExpr(JmmNode node, SymbolTable table) {
        var className = node.get("name");

        //is it the current class?
        if (className.equals(jmmTable.getClassName())) return null;
        //is it explicitly imported?
        if (jmmTable.getImportNames().contains(className)) {
            checkConstructorArgs(node, className, table);
            return null;
        }
        //implicitly imported?
        if (jmmTable.isImplicitImport(className)) return null;

        //if it doesnt match any known class, returns error
        addReport(newError(node, "Class '" + className + "' is not declared or imported."));
        return null;
    }

    // Checks constructor argument count and types via the <init> methods from reflection
    private void checkConstructorArgs(JmmNode node, String className, SymbolTable table) {
        var args = node.getChildren();
        var fqn = jmmTable.getImportedFullyQualifiedName(className);
        if (fqn.isEmpty()) return;

        var importedTable = jmmTable.getImportedSymbolTable(fqn.get());
        if (importedTable.isEmpty()) return;

        var constructors = importedTable.get().getMethods("<init>");
        if (constructors.isEmpty()) return;

        checkMethodArgs(node, constructors, className, args, table);
    }

    // Checks caller.method(args): resolves the caller's type, then checks local or external methods
    private Void visitCallExpr(JmmNode callExpr, SymbolTable table) {
        var caller = callExpr.getChild(0);
        var methodName = callExpr.get("name");
        var args = callExpr.getChildren().subList(1, callExpr.getChildren().size());

        JmmType callerType = resolveExprType(caller, table);
        if (callerType == null) return null;
        if (!(callerType instanceof JmmClassType classType)) {
            addReport(newError(callExpr, "Cannot call method '" + methodName + "' on a non-class type '" + callerType + "'."));
            return null;
        }

        var fqn = classType.fullyQualifiedName();
        if (fqn.equals(jmmTable.getFullyQualifiedName())) {
            checkLocalOrInheritedMethod(callExpr, methodName, args, table);
        } else {
            checkExternalMethod(callExpr, fqn, methodName, args, table);
        }

        return null;
    }

    // Checks method(args) without explicit caller, treats as local/inherited call (implicit this)
    private Void visitImplicitCallExpr(JmmNode node, SymbolTable table) {
        var methodName = node.get("name");
        var args = node.getChildren();
        checkLocalOrInheritedMethod(node, methodName, args, table);
        return null;
    }

    // Returns the type of an expression: this -> current class, new Foo() -> that class, variables -> their declared type. Returns null if unresolvable.
    private JmmType resolveExprType(JmmNode expr, SymbolTable table) {
        try {
            if (THIS_EXPR.check(expr)) {
                return JmmClassType.ofInstance(jmmTable.getFullyQualifiedName(), false);
            }
            if (NEW_OBJECT_EXPR.check(expr)) {
                var className = expr.get("name");
                var fqn = jmmTable.getImportedFullyQualifiedName(className);
                if (fqn.isPresent()) return JmmClassType.ofInstance(fqn.get(), true);
                if (className.equals(jmmTable.getClassName()))
                    return JmmClassType.ofInstance(jmmTable.getFullyQualifiedName(), false);
                return JmmClassType.ofInstance(className, false);
            }
            return TypeUtils.with(table).getExprType(expr);
        } catch (Exception e) {
            return null;
        }
    }

    // Looks for the method in the current class first, then in the superclass (via reflection). Reports error if not found.
    private void checkLocalOrInheritedMethod(JmmNode node, String methodName, List<JmmNode> args, SymbolTable table) {
        var candidates = new ArrayList<MethodSymbol>(table.getMethods(methodName));

        var superFQN = jmmTable.getSuperFullyQualifiedName();
        if (superFQN != null) {
            var superTable = jmmTable.getImportedSymbolTable(superFQN);
            if (superTable.isPresent()) {
                var superMethods = superTable.get().getMethods(methodName);
                candidates.addAll(superMethods);
            }
        }

        if (!candidates.isEmpty()) {
            checkMethodArgs(node, candidates, methodName, args, table);
            return;
        }

        addReport(newError(node, "Method '" + methodName + "' does not exist."));
    }

    // Loads the imported class's symbol table via reflection and checks if the method exists there
    private void checkExternalMethod(JmmNode node, String classFQN, String methodName, List<JmmNode> args, SymbolTable table) {
        var importedTable = jmmTable.getImportedSymbolTable(classFQN);
        if (importedTable.isEmpty()) return;

        var methods = importedTable.get().getMethods(methodName);
        if (methods.isEmpty()) {
            addReport(newError(node, "Method '" + methodName + "' does not exist in '" + classFQN + "'."));
            return;
        }

        checkMethodArgs(node, methods, methodName, args, table);
    }

    // Checks if any method overload matches the call's argument count and types. Reports "wrong number" or "wrong types" if none match.
    private void checkMethodArgs(JmmNode node, List<MethodSymbol> methods, String methodName, List<JmmNode> args, SymbolTable table) {
        boolean anyArgCountMatch = false;

        for (var method : methods) {
            if (method.parameters().size() != args.size()) continue;
            anyArgCountMatch = true;

            boolean allTypesMatch = true;
            for (int i = 0; i < args.size(); i++) {
                var argType = resolveExprType(args.get(i), table);
                var paramType = method.parameters().get(i).type();
                if (argType != null && !typesCompatible(argType, paramType)) {
                    allTypesMatch = false;
                    break;
                }
            }

            if (allTypesMatch) return;
        }

        if (!anyArgCountMatch) {
            addReport(newError(node, "Wrong number of arguments for method '" + methodName + "'."));
        } else {
            addReport(newError(node, "Wrong argument types for method '" + methodName + "'."));
        }
    }

    // Compares two types: uses equals() first, falls back to simple name comparison for class types (handles FQN mismatches like "String" vs "java.lang.String")
    private boolean typesCompatible(JmmType argType, JmmType paramType) {
        if (argType.equals(paramType)) return true;

        if (TypeUtils.with(jmmTable).isAssignableTo(argType, paramType)) return true;

        if (argType instanceof JmmClassType argClass && paramType instanceof JmmClassType paramClass) {
            return argClass.name().equals(paramClass.name());
        }

        return false;
    }
}
