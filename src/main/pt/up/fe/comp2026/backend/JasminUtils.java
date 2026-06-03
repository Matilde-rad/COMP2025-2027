package pt.up.fe.comp2026.backend;

import org.specs.comp.ollir.*;
import org.specs.comp.ollir.type.*;
import pt.up.fe.comp.jmm.analysis.table.reflection.Importer;
import pt.up.fe.comp.jmm.ollir.OllirResult;
import pt.up.fe.specs.util.SpecsCheck;
import pt.up.fe.specs.util.exceptions.NotImplementedException;

import java.util.HashMap;
import java.util.Map;

public class JasminUtils {

    private final OllirResult ollirResult;

    private final Map<String, String> fullClassnames;

    private final Importer importer;

    public JasminUtils(OllirResult ollirResult) {
        this.ollirResult = ollirResult;
        this.importer = Importer.fromThisClassPath();
        // Build imports table
        fullClassnames = new HashMap<>();

        // The current class resolves to its fully-qualified internal name,
        // both under the OLLIR keyword 'this' and under its own simple name.
        // Without the simple-name entry, a method that refers to its own class
        // (a parameter, return, or field of that type) would emit an unqualified
        // descriptor like LFoo; instead of Lpkg/Foo;, and the class would fail to load.
        var thisClass = ollirResult.getOllirClass();
        var thisClassName = thisClass.getClassFullyQualifiedName().replace('.', '/');
        fullClassnames.put("this", thisClassName);
        fullClassnames.put(thisClass.getClassName(), thisClassName);

        // This will be get caught as STRING OLLIR element type.
        // And classes cannot be named String, since it is an OLLIR reserved keyword
        //imports.put("String", "java/lang/String");

        for (var fullImport : ollirResult.getOllirClass().getImports()) {
            var splitted = fullImport.split("\\.");

            // Last element will be the key
            var key = splitted[splitted.length - 1];
            fullClassnames.put(key, fullImport.replace('.', '/'));
        }
    }



    public String getTypePrefix(Type type) {
        if (type instanceof BuiltinType builtinType) {
            return switch (builtinType.getKind()) {
                case INT32, BOOLEAN -> "i";
                case VOID -> ""; // void returns with a bare 'return'
                case STRING -> "a"; // strings are references
            };
        }

        // References (classes, arrays, this) use the 'a': aload, astore, areturn.
        return "a";
    }

    public String getTypeDescriptor(Type type) {

        if (type instanceof BuiltinType builtinType) {
            return switch (builtinType.getKind()) {
                case INT32 -> "I";
                case BOOLEAN -> "Z";
                case VOID -> "V";
                case STRING -> "Ljava/lang/String;";
            };
        }

        // [I, [[Ljava/lang/String;, ... : one '[' per dimension, then the element
        if (type instanceof ArrayType arrayType) {
            return "[".repeat(arrayType.getNumDimensions()) + getTypeDescriptor(arrayType.getElementType());
        }

        // a class reference: L<full/name>;
        if (type instanceof ClassType classType) {
            return "L" + getFullClassName(classType.getName()) + ";";
        }

        throw new RuntimeException("Not implemented for element type '" + type + "'");
    }

 
    // internal name of the class that a type refers to
    // this/super in a constructor call
    public String getClassName(Type type) {
        if (type instanceof ClassType classType) {
            return getFullClassName(classType.getName());
        }

        throw new RuntimeException("Cannot resolve class name for type '" + type + "'");
    }

 
    // fully qualified, slash-separated form of a class name
    public String getFullClassName(String className) {
        // check known names
        if (fullClassnames.containsKey(className)) {
            return fullClassnames.get(className);
        }

        // check implicit imports (Object, etc)
        var implicit = importer.loadImplicit(className);
        if (implicit.isPresent()) {
            return implicit.get().getName().replace('.', '/');
        }

        // Already fully qualified, or a local class without an import entry
        return className.replace('.', '/');
    }




    public String getModifier(AccessModifier accessModifier) {
        // jmm methods are public by default, and constructors must stay public
        // to be instantiable, so an unspecified (DEFAULT) modifier becomes public.
        return switch (accessModifier) {
            case PUBLIC, DEFAULT -> "public ";
            case PRIVATE -> "private ";
            case PROTECTED -> "protected ";
        };
    }

    public String getLoad(Descriptor reg) {
        var prefix = getTypePrefix(reg.getVarType());
        var value = reg.getVirtualReg();

        return getLoadStoreInstruction(prefix, "load", value);
    }

    public String getStore(Descriptor reg) {
        var prefix = getTypePrefix(reg.getVarType());
        var value = reg.getVirtualReg();

        return getLoadStoreInstruction(prefix, "store", value);
    }

    private String getLoadStoreInstruction(String prefix, String op, int value) {
        if (0 <= value && value <= 3) {
            return prefix + op + "_" + value;
        }

        return prefix + op + " " + value;
    }



}
