package core.semantics;

import org.junit.Test;
import pt.up.fe.comp.test.env.JmmTestEnv;

/**
 * TDD tests for the CP1 feedback issues:
 *
 *  1. Duplicate fields and methods in the symbol table must be rejected.
 *  2. void as a variable / field / parameter type must be rejected.
 *  3. Assignment LHS must be a variable reference or array access
 *     (not a method call return value).
 *  4. Method chaining on a primitive return type must be rejected.
 *  5. Override return-type mismatch with an inherited method must be rejected.
 *  6. Static context rules: 'this' and instance fields in static methods,
 *     and calling instance methods via the class name, must be rejected.
 */
public class MyCp1FeedbackTest extends JmmTestEnv {

    public MyCp1FeedbackTest() {
        super("", "test");
    }

    // --------------------------------------------------------- 1. Duplicates

    @Test
    public void duplicateFieldIsRejected() {
        setDescription("Two fields with the same name in one class must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    int x;
                    int x;
                }
                """, true);
    }

    @Test
    public void duplicateMethodSignatureIsRejected() {
        setDescription("Two methods with identical name and parameter types must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public int bar(int a) { return a; }
                    public int bar(int a) { return 0; }
                }
                """, true);
    }

    @Test
    public void sameNameDifferentSignatureIsAccepted() {
        setDescription("Overloaded methods (same name, different param types) are distinct");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public int bar(int a) { return a; }
                    public int bar(boolean b) { return 0; }
                }
                """, false);
    }

    @Test
    public void duplicateFieldDifferentTypeIsRejected() {
        setDescription("Two fields with the same name but different types must still be rejected");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    int x;
                    boolean x;
                }
                """, true);
    }

    // --------------------------------------------------------- 2. void type

    @Test
    public void voidLocalVariableIsRejected() {
        setDescription("A local variable declared with type void must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public int method() {
                        void v;
                        return 0;
                    }
                }
                """, true);
    }

    @Test
    public void voidFieldIsRejected() {
        setDescription("A field declared with type void must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    void v;
                }
                """, true);
    }

    @Test
    public void voidParameterIsRejected() {
        setDescription("A method parameter declared with type void must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public int method(void v) { return 0; }
                }
                """, true);
    }

    // --------------------------------------------------------- 3. Invalid LHS

    @Test
    public void assignToMethodCallIsRejected() {
        setDescription("Assigning to the return value of a method call must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public int get() { return 1; }
                    public void method() {
                        get() = 2;
                    }
                }
                """, true);
    }

    @Test
    public void assignToLiteralIsRejected() {
        setDescription("Assigning to an integer literal must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public void method() {
                        1 = 2;
                    }
                }
                """, true);
    }

    @Test
    public void assignToVariableIsAccepted() {
        setDescription("Assigning to a plain variable is valid");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public void method() {
                        int x;
                        x = 5;
                    }
                }
                """, false);
    }

    @Test
    public void assignToArrayElementIsAccepted() {
        setDescription("Assigning to an array element is valid");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public void method() {
                        int[] arr;
                        arr = new int[3];
                        arr[0] = 42;
                    }
                }
                """, false);
    }

    // --------------------------------------------------------- 4. Method chaining on primitive

    @Test
    public void chainingOnIntReturnIsRejected() {
        setDescription("Calling a method on an int variable (primitive) must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public int method(int x) {
                        return x.someMethod();
                    }
                }
                """, true);
    }

    @Test
    public void chainingOnBooleanReturnIsRejected() {
        setDescription("Calling a method on a boolean variable (primitive) must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public int method(boolean b) {
                        return b.someMethod();
                    }
                }
                """, true);
    }

    // --------------------------------------------------------- 5. Override return-type mismatch

    @Test
    public void overrideWithWrongReturnTypeIsRejected() {
        setDescription("Overriding an inherited method with a different return type must produce an error");
        semanticsFromSnippet("""
                package test;
                import examples.Auxi;
                class Foo extends Auxi {
                    public boolean instanceCallInt() { return true; }
                }
                """, true);
    }

    // --------------------------------------------------------- 6. Static context

    @Test
    public void thisInStaticMethodIsRejected() {
        setDescription("Using 'this' inside a static method must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    int x;
                    public static int method() {
                        return this.x;
                    }
                }
                """, true);
    }

    @Test
    public void instanceFieldInStaticMethodIsRejected() {
        setDescription("Accessing an instance field inside a static method must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    int x;
                    public static int method() {
                        return x;
                    }
                }
                """, true);
    }

    @Test
    public void instanceMethodCalledViaClassNameIsRejected() {
        setDescription("Calling an instance method via the class name (Foo.method()) must produce an error");
        semanticsFromSnippet("""
                package test;
                class Foo {
                    public int get() { return 1; }
                    public static int caller() {
                        return Foo.get();
                    }
                }
                """, true);
    }
}
