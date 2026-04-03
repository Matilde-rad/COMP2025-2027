// java
package core.semantics;

import org.junit.Test;
import pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType;
import pt.up.fe.comp.test.env.JmmTestEnv;

public class MySymbolTableTest extends JmmTestEnv {
    private static final String BASE_PATH = "core/semantics/symboltable/";
    private static final String RESOURCES_LOCATION = "test";

    public MySymbolTableTest() {
        super(BASE_PATH, RESOURCES_LOCATION);
    }

    @Test
    public void testClassName() {
        var st = symbolTable("Factorial.jmm", false).getSymbolTable();
        assertEquals("Expected class name to be Factorial", "Factorial", st.getClassName());
    }

    @Test
    public void testMainMethodExists() {
        var st = symbolTable("Factorial.jmm", false).getSymbolTable();
        assertTrue("Expected main method to exist", !st.getMethods("main").isEmpty());
    }

    @Test
    public void testFactorialImportExists() {
        var st = symbolTable("Factorial.jmm", false).getSymbolTable();
        assertTrue("Expected at least one import", !st.getImports().isEmpty());
    }

    @Test
    public void testClassFields() {
        var st = symbolTable("ClassWithFields.jmm", false).getSymbolTable();
        var fields = st.getFields();
        assertEquals("Expected 3 fields", 3, fields.size());
        assertTrue("Expected field 'counter'", fields.stream().anyMatch(f -> f.name().equals("counter")));
        assertTrue("Expected field 'enabled'", fields.stream().anyMatch(f -> f.name().equals("enabled")));
        assertTrue("Expected field 'scores'", fields.stream().anyMatch(f -> f.name().equals("scores")));
    }

    @Test
    public void testFieldTypes() {
        var st = symbolTable("ClassWithFields.jmm", false).getSymbolTable();

        var counter = st.getField("counter");
        assertTrue("Expected field 'counter' to exist", counter.isPresent());
        assertEquals("Expected counter to be int", JmmPrimitiveType.INT, counter.get().type());

        var enabled = st.getField("enabled");
        assertTrue("Expected field 'enabled' to exist", enabled.isPresent());
        assertEquals("Expected enabled to be boolean", JmmPrimitiveType.BOOLEAN, enabled.get().type());

        var scores = st.getField("scores");
        assertTrue("Expected field 'scores' to exist", scores.isPresent());
        assertTrue("Expected scores to be array", scores.get().type().isArray());
    }

    @Test
    public void testMethodParams() {
        var st = symbolTable("MethodWithLocals.jmm", false).getSymbolTable();
        var methods = st.getMethods("compute");
        assertTrue("Expected method 'compute' to exist", !methods.isEmpty());
        var compute = methods.get(0);
        assertEquals("Expected 2 parameters", 2, compute.parameters().size());
        assertTrue("Expected param 'a'", compute.getParameter("a").isPresent());
        assertTrue("Expected param 'b'", compute.getParameter("b").isPresent());
    }

    @Test
    public void testMethodLocals() {
        var st = symbolTable("MethodWithLocals.jmm", false).getSymbolTable();
        var compute = st.getMethods("compute").get(0);
        assertTrue("Expected local 'result'", compute.getLocalVariable("result").isPresent());
        assertTrue("Expected local 'flag'", compute.getLocalVariable("flag").isPresent());
    }

    @Test
    public void testMethodReturnType() {
        var st = symbolTable("MethodWithLocals.jmm", false).getSymbolTable();
        var compute = st.getMethods("compute").get(0);
        assertEquals("Expected return type int", JmmPrimitiveType.INT, compute.returnType());
    }

    @Test
    public void testDuplicateParamError() {
        symbolTable("DuplicateParam.jmm", true);
    }

    @Test
    public void testDuplicateLocalError() {
        symbolTable("DuplicateLocal.jmm", true);
    }

    @Test
    public void testSnippetClassNameFromSnippet() {
        var st = symbolTableFromSnippet("""
                package x;
                class MyClass {}
                """, false).getSymbolTable();
        assertEquals("Expected class name MyClass", "MyClass", st.getClassName());
    }

    @Test
    public void testSnippetNoFields() {
        var st = symbolTableFromSnippet("""
                package x;
                class Empty {}
                """, false).getSymbolTable();
        assertTrue("Expected no fields", st.getFields().isEmpty());
    }

    @Test
    public void testSnippetNoMethods() {
        var st = symbolTableFromSnippet("""
                package x;
                class Empty {}
                """, false).getSymbolTable();
        assertTrue("Expected no methods", st.getMethods().isEmpty());
    }

    // --- Complex program tests ---

    @Test
    public void testComplexProgramParsesWithoutErrors() {
        symbolTable("ComplexProgram.jmm", false);
    }

    @Test
    public void testComplexProgramFieldCount() {
        var st = symbolTable("ComplexProgram.jmm", false).getSymbolTable();
        assertTrue("Expected at least 3 fields", st.getFields().size() >= 3);
    }

    @Test
    public void testComplexProgramMethodCount() {
        var st = symbolTable("ComplexProgram.jmm", false).getSymbolTable();
        assertTrue("Expected at least 5 methods", st.getMethods().size() >= 5);
    }

    @Test
    public void testComplexProgramMainIsStatic() {
        var st = symbolTable("ComplexProgram.jmm", false).getSymbolTable();
        var mainMethods = st.getMethods("main");
        assertTrue("Expected main method", !mainMethods.isEmpty());
        assertTrue("Expected main to be static", mainMethods.get(0).isStatic());
    }

    @Test
    public void testComplexProgramArrayField() {
        var st = symbolTable("ComplexProgram.jmm", false).getSymbolTable();
        var arrayField = st.getFields().stream().filter(f -> f.type().isArray()).findFirst();
        assertTrue("Expected at least one array field", arrayField.isPresent());
    }

    // --- Overloaded methods tests ---

    @Test
    public void testOverloadedMethodsAllExist() {
        var st = symbolTable("OverloadedMethods.jmm", false).getSymbolTable();
        var computeMethods = st.getMethods("compute");
        assertEquals("Expected 3 overloads of compute", 3, computeMethods.size());
    }

    @Test
    public void testOverloadedMethodsDistinctSignatures() {
        var st = symbolTable("OverloadedMethods.jmm", false).getSymbolTable();
        var computeMethods = st.getMethods("compute");
        var paramCounts = computeMethods.stream()
                .map(m -> m.parameters().size())
                .sorted()
                .toList();
        assertEquals("Expected overloads with 0, 1, 2 params", java.util.List.of(0, 1, 2), paramCounts);
    }

    @Test
    public void testOverloadedMethodsReturnTypes() {
        var st = symbolTable("OverloadedMethods.jmm", false).getSymbolTable();
        for (var m : st.getMethods("compute")) {
            assertEquals("All compute overloads should return int",
                    pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType.INT, m.returnType());
        }
    }

    // --- Multiple errors test ---

    @Test
    public void testMultipleErrorsDetected() {
        symbolTable("MultipleErrors.jmm", true);
    }

    // --- Static vs instance methods ---

    @Test
    public void testStaticMethodIsStatic() {
        var st = symbolTable("StaticAndInstance.jmm", false).getSymbolTable();
        var helper = st.getMethods("helper");
        assertTrue("Expected helper method", !helper.isEmpty());
        assertTrue("Expected helper to be static", helper.get(0).isStatic());
    }

    @Test
    public void testInstanceMethodIsNotStatic() {
        var st = symbolTable("StaticAndInstance.jmm", false).getSymbolTable();
        var compute = st.getMethods("compute");
        assertTrue("Expected compute method", !compute.isEmpty());
        assertTrue("Expected compute to NOT be static", !compute.get(0).isStatic());
    }

    @Test
    public void testStaticAndInstanceBothPresent() {
        var st = symbolTable("StaticAndInstance.jmm", false).getSymbolTable();
        assertTrue("Expected at least 3 methods", st.getMethods().size() >= 3);
    }

    // --- Import validation tests ---

    @Test
    public void testNonExistentImportReportsError() {
        symbolTable("NonExistentImport.jmm", true);
    }

    @Test
    public void testDuplicateImportOnlyRegisteredOnce() {
        var st = symbolTableFromSnippet("""
                package x;
                import util.io;
                import util.io;
                class A {}
                """, false).getSymbolTable();
        var ioImports = st.getImports().stream()
                .filter(i -> i.endsWith("io"))
                .toList();
        assertEquals("Duplicate import should only appear once", 1, ioImports.size());
    }

    @Test
    public void testDuplicateImportClassStillUsable() {
        var st = symbolTableFromSnippet("""
                package x;
                import util.io;
                import util.io;
                class A {}
                """, false).getSymbolTable();
        assertTrue("Import should still be registered despite duplicate",
                st.getImports().stream().anyMatch(i -> i.endsWith("io")));
    }

    // --- Super class tests ---

    @Test
    public void testSuperClassRegistered() {
        var st = symbolTableFromSnippet("""
                package x;
                import examples.Quicksort;
                class Sub extends Quicksort {}
                """, false).getSymbolTable();
        assertEquals("Expected super class Quicksort", "Quicksort", st.getSuper());
    }

    @Test
    public void testNoSuperDefaultsToObject() {
        var st = symbolTableFromSnippet("""
                package x;
                class NoSuper {}
                """, false).getSymbolTable();
        assertEquals("Expected super to default to Object", "Object", st.getSuper());
    }

    @Test
    public void testExtendingUndeclaredClassError() {
        symbolTableFromSnippet("""
                package x;
                class Bad extends NotImported {}
                """, true);
    }

    // --- Method visibility tests ---

    @Test
    public void testPublicMethodVisibility() {
        var st = symbolTableFromSnippet("""
                package x;
                class A { public int foo() { return 0; } }
                """, false).getSymbolTable();
        var foo = st.getMethods("foo");
        assertTrue("Expected method foo", !foo.isEmpty());
        assertEquals("Expected PUBLIC visibility",
                pt.up.fe.comp.jmm.analysis.table.Visibility.PUBLIC, foo.get(0).visibility());
    }

    @Test
    public void testPackageProtectedMethodVisibility() {
        var st = symbolTableFromSnippet("""
                package x;
                class A { int foo() { return 0; } }
                """, false).getSymbolTable();
        var foo = st.getMethods("foo");
        assertTrue("Expected method foo", !foo.isEmpty());
        assertEquals("Expected PACKAGE_PROTECTED visibility",
                pt.up.fe.comp.jmm.analysis.table.Visibility.PACKAGE_PROTECTED, foo.get(0).visibility());
    }

    // --- Void return type ---

    @Test
    public void testVoidReturnType() {
        var st = symbolTableFromSnippet("""
                package x;
                class A { public void reset() {} }
                """, false).getSymbolTable();
        var reset = st.getMethods("reset");
        assertTrue("Expected method reset", !reset.isEmpty());
        assertEquals("Expected VOID return type",
                pt.up.fe.comp.jmm.analysis.table.type.impls.JmmPrimitiveType.VOID, reset.get(0).returnType());
    }

    // --- Class type in symbol ---

    @Test
    public void testFieldOfClassType() {
        var st = symbolTableFromSnippet("""
                package x;
                class Node {
                    Node next;
                    int value;
                }
                """, false).getSymbolTable();
        var next = st.getField("next");
        assertTrue("Expected field next", next.isPresent());
        assertTrue("Expected next to be a class type", next.get().type() instanceof pt.up.fe.comp.jmm.analysis.table.type.impls.JmmClassType);
    }

    @Test
    public void testMethodReturnClassType() {
        var st = symbolTableFromSnippet("""
                package x;
                class Builder {
                    Builder create() { return this; }
                }
                """, false).getSymbolTable();
        var create = st.getMethods("create");
        assertTrue("Expected method create", !create.isEmpty());
        assertTrue("Expected class return type", create.get(0).returnType() instanceof pt.up.fe.comp.jmm.analysis.table.type.impls.JmmClassType);
    }

    @Test
    public void testParamOfClassType() {
        var st = symbolTableFromSnippet("""
                package x;
                class Graph {
                    int process(Graph other) { return 0; }
                }
                """, false).getSymbolTable();
        var process = st.getMethods("process");
        assertTrue("Expected method process", !process.isEmpty());
        var param = process.get(0).getParameter("other");
        assertTrue("Expected param other", param.isPresent());
        assertTrue("Expected class type param", param.get().type() instanceof pt.up.fe.comp.jmm.analysis.table.type.impls.JmmClassType);
    }
}
