package pt.up.fe.comp2026.symboltable;

import pt.up.fe.comp.jmm.analysis.table.MethodSymbol;
import pt.up.fe.comp.jmm.analysis.table.Symbol;
import pt.up.fe.comp.jmm.analysis.table.Visibility;
import pt.up.fe.comp.jmm.analysis.table.reflection.Importer;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.jmm.analysis.table.type.JmmType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmArrayType;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmClassType;
import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp.jmm.report.Report;
import pt.up.fe.comp.jmm.report.Stage;
import pt.up.fe.comp.jmm.utils.Attributes;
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
            if (declaredClasses.containsKey(qualifiedPath) && declaredClasses.get(qualifiedPath).equals(fullyQualifiedPath)) {
                reports.add(newError(root, "Invalid import declaration:" + fullyQualifiedPath));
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
        var fullyQualifiedName = packagePath + "." + className;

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


        var fields = classDecl.getChildren(CLASS_MEMBER).stream()
                .flatMap(cm -> cm.getChildren(FIELD_DECL).stream())
                .map(fieldDecl -> new Symbol(convertType(fieldDecl.getObject("typeNode", JmmNode.class)), fieldDecl.get(JmmAttributes.FIELD_DECL.NAME)))
                .toList();

        var methods = buildMethods(classDecl);

        var symbolTable = new JmmSymbolTable(imports, fullyQualifiedName, superFullyQualifiedName, fields, methods, importer);

        return new SymbolTableBuilderResult(symbolTable, reports);
    }

    private List<MethodSymbol> buildMethods(JmmNode classDecl) {

        return classDecl.getChildren(CLASS_MEMBER).stream()
                .flatMap(cm -> cm.getChildren(METHOD_DECL).stream())
                .map(this::buildMethod)
                .toList();

    }

    private JmmType convertType(JmmNode typeNode) {
        var name = typeNode.get("name");
        var isArray = typeNode.getInteger(JmmAttributes.TYPE.ARRAY_DEPTH, 0) > 0;

        JmmType baseType;
        var primitiveOpt = JmmPrimitiveType.fromString(name);
        if (primitiveOpt.isPresent()) {
            baseType = primitiveOpt.get();
        } else if (declaredClasses.containsKey(name)) {
            var fqn = declaredClasses.get(name);
            baseType = JmmClassType.ofInstance(fqn, imports.contains(fqn));
        } else {
            var implicitOpt = importer.tryImplicitImport(name);
            if (implicitOpt.isPresent()) {
                baseType = JmmClassType.ofInstance(implicitOpt.get().getFullyQualifiedName(), false);
            } else {
                baseType = JmmClassType.ofInstance(name, false);
            }
        }

        return isArray ? JmmArrayType.of(baseType) : baseType;
    }

    private MethodSymbol buildMethod(JmmNode method) {
        var methodName = method.get("name");

        var returnTypeNode = method.getObject("returnType", JmmNode.class);
        var returnType = convertType(returnTypeNode);

        var params = method.getChildren(PARAM).stream()
                .map(param -> new Symbol(convertType(param.getObject("typeNode", JmmNode.class)), param.get(JmmAttributes.PARAM.NAME)))
                .toList();

        var locals = method.getChildren(VAR_DECL).stream()
                .map(varDecl -> new Symbol(convertType(varDecl.getObject("typeNode", JmmNode.class)), varDecl.get(JmmAttributes.VAR_DECL.NAME)))
                .toList();

        var seen = new HashSet<String>();
        for (var param : params) {
            if (!seen.add(param.name())) {
                reports.add(newError(method, "Duplicate parameter name '" + param.name() + "' in method '" + methodName + "'"));
            }
        }
        for (var local : locals) {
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
