package pt.up.fe.comp2026.symboltable;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.Symbol;
import pt.up.fe.comp.jmm.analysis.table.Visibility;
import pt.up.fe.comp.jmm.analysis.table.reflection.Importer;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp.jmm.report.Report;
import pt.up.fe.comp.jmm.report.Stage;
import pt.up.fe.comp2026.ast.NodeUtils;
import pt.up.fe.comp2026.ast.TypeUtils;
import pt.up.fe.comp2026.jmm.ast.JmmAttributes;
import pt.up.fe.specs.util.SpecsCheck;


import java.util.*;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

public class JmmSymbolTableBuilder {

    private final JmmNode root;
    private final Importer importer;
    public String className;
    private String fullyQualifiedName;
    private final List<Report> reports;
    private final List<String> imports;
    private final Map<String, String> declaredClasses;

    /**
     * Only build() can create new instances, this ensures that each instance is used only once,
     * and we do not have to worry about "cleaning state".
     */
    private JmmSymbolTableBuilder(JmmNode root) {
        this.root = root;
        reports = new ArrayList<>();
        imports = new ArrayList<>();
        declaredClasses = new HashMap<>();
        this.importer = Importer.fromThisClassPath();
    }

    private static Report newError(JmmNode node, String message) {
        return Report.newError(
                Stage.SEMANTIC,
                NodeUtils.getLine(node),
                NodeUtils.getColumn(node),
                message,
                null);
    }

    private static Report newWarn(JmmNode node, String message) {
        return Report.newWarn(
                Stage.SEMANTIC,
                NodeUtils.getLine(node),
                NodeUtils.getColumn(node),
                message,
                null);

    }

    public static SymbolTableBuilderResult build(JmmNode root) {
        return new JmmSymbolTableBuilder(root).buildInternal();
    }

    private SymbolTableBuilderResult buildInternal() {


        var packageDecl = root.getChildren(PACKAGE_DECL).getFirst();
        var packagePathList = packageDecl.getObjectAsList("path", String.class);
        var packagePath = String.join(".", packagePathList);

        var importNodes =  root.getChildren(IMPORT_DECL);

        for(var importNode : importNodes) {
            var pathList = importNode.getObjectAsList("path", String.class);
            var fullyQualifiedPath = String.join(".", pathList);
            var qualifiedPath = pathList.getLast();
            var importedClass = importer.tryClassOf(fullyQualifiedPath);

            if (declaredClasses.containsValue(fullyQualifiedPath)) {
                reports.add(newWarn(root, "Duplicate import declaration:" + fullyQualifiedPath));
                continue;
            }
            if (declaredClasses.containsKey(qualifiedPath)) {
                reports.add(newError(root, "Simple name '" + qualifiedPath + "' already imported as '" + declaredClasses.get(qualifiedPath) + "', cannot re-import as '" + fullyQualifiedPath + "'"));
                continue;
            }

            if (importedClass.isEmpty()) {
                reports.add(newError(root, "No class found for " + fullyQualifiedPath));
            }
            declaredClasses.put(qualifiedPath, fullyQualifiedPath);
            imports.add(fullyQualifiedPath);
        }
        var classDecl = root.getObject("classNode", JmmNode.class);
        SpecsCheck.checkArgument(CLASS_DECL.check(classDecl), () -> "Expected a class declaration: " + classDecl);


        this.className = classDecl.get("name");
        this.fullyQualifiedName = packagePath + "." + className;

        var superClassName = classDecl.hasAttribute(JmmAttributes.CLASS_DECL.SUPER_NAME) ? classDecl.get(JmmAttributes.CLASS_DECL.SUPER_NAME) : Object.class.getSimpleName();
        var superFullyQualifiedName = declaredClasses.get(superClassName);

        var implicitClass = importer.tryImplicitImport(superClassName);
        if (implicitClass.isEmpty() && !declaredClasses.containsKey(superClassName)) {
            reports.add(newError(root, "Class" + superClassName + " is not a declared class"));
        } else if (superFullyQualifiedName == null && implicitClass.isPresent()) {
            superFullyQualifiedName = implicitClass.get().getFullyQualifiedName();
        }

        // Check if className is available
        if (declaredClasses.containsKey(className)) {
            reports.add(newError(root, "'" + className + "' is already defined in this compilation unit"));
        }
        declaredClasses.put(className, fullyQualifiedName);


        var fields = new ArrayList<Symbol>();
        var fieldNames = new HashSet<String>();
        for (var cm : classDecl.getChildren(CLASS_MEMBER)) {
            for (var fieldDecl : cm.getChildren(FIELD_DECL)) {
                var type = TypeUtils.convertType(fieldDecl.getObject("typeNode", JmmNode.class), imports, fullyQualifiedName);
                var name = fieldDecl.get(JmmAttributes.FIELD_DECL.NAME);
                if (type.equals(JmmPrimitiveType.VOID)) {
                    reports.add(newError(fieldDecl, "Field '" + name + "' cannot have type void."));
                }
                if (!fieldNames.add(name)) {
                    reports.add(newError(fieldDecl, "Duplicate field '" + name + "'."));
                } else {
                    fields.add(new Symbol(type, name));
                }
            }
        }

        var methods = buildMethods(classDecl);

        var symbolTable = new JmmSymbolTable(imports, fullyQualifiedName, superFullyQualifiedName, fields, methods, importer);

        return new SymbolTableBuilderResult(symbolTable, reports);
    }

    private List<MethodSymbol> buildMethods(JmmNode classDecl) {
        var methods = new ArrayList<MethodSymbol>();
        var seenSignatures = new HashSet<String>();
        for (var cm : classDecl.getChildren(CLASS_MEMBER)) {
            for (var methodDecl : cm.getChildren(METHOD_DECL)) {
                var method = buildMethod(methodDecl);
                var sig = method.name() + method.parameters().stream()
                        .map(p -> p.type().toString()).toList().toString();
                if (!seenSignatures.add(sig)) {
                    reports.add(newError(methodDecl, "Duplicate method '" + method.name() + "' with the same parameter types."));
                } else {
                    methods.add(method);
                }
            }
        }
        return methods;
    }

    private MethodSymbol buildMethod(JmmNode method) {
        var methodName = method.get("name");

        var returnTypeNode = method.getObject("returnType", JmmNode.class);
        var returnType = TypeUtils.convertType(returnTypeNode, imports, fullyQualifiedName);

        var params = method.getChildren(PARAM).stream()
                .map(param -> new Symbol(TypeUtils.convertType(param.getObject("typeNode", JmmNode.class), imports, fullyQualifiedName), param.get(JmmAttributes.PARAM.NAME)))
                .toList();

        var locals = method.getChildren(VAR_DECL).stream()
                .map(varDecl -> new Symbol(TypeUtils.convertType(varDecl.getObject("typeNode", JmmNode.class), imports, fullyQualifiedName), varDecl.get(JmmAttributes.VAR_DECL.NAME)))
                .toList();

        var seen = new HashSet<String>();
        for (var param : params) {
            if (param.type().equals(JmmPrimitiveType.VOID)) {
                reports.add(newError(method, "Parameter '" + param.name() + "' in method '" + methodName + "' cannot have type void."));
            }
            if (!seen.add(param.name())) {
                reports.add(newError(method, "Duplicate parameter name '" + param.name() + "' in method '" + methodName + "'"));
            }
        }
        for (var local : locals) {
            if (local.type().equals(JmmPrimitiveType.VOID)) {
                reports.add(newError(method, "Local variable '" + local.name() + "' in method '" + methodName + "' cannot have type void."));
            }
            if (!seen.add(local.name())) {
                reports.add(newError(method, "Duplicate local variable name '" + local.name() + "' in method '" + methodName + "'"));
            }
        }

        Visibility visibility = Visibility.PACKAGE_PROTECTED;
        if (method.hasAttribute(JmmAttributes.METHOD_DECL.VISIBILITY)) {
            visibility = switch (method.get(JmmAttributes.METHOD_DECL.VISIBILITY)) {
                case "public" -> Visibility.PUBLIC;
                case "protected" -> Visibility.PROTECTED;
                case "private" -> Visibility.PRIVATE;
                default -> Visibility.PACKAGE_PROTECTED;
            };
        }

        var isStatic = method.getBoolean(JmmAttributes.METHOD_DECL.IS_STATIC, false);
        return new MethodSymbol(methodName, returnType, params, locals, isStatic, visibility);
    }


}
