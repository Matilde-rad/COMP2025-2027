// java
package core.parser;

import org.junit.Test;
import pt.up.fe.comp.test.env.JmmTestEnv;

import static pt.up.fe.comp.cp1.core.parser.RulesNames.CLASS;
import static pt.up.fe.comp.cp1.core.parser.RulesNames.IMPORT;
import static pt.up.fe.comp.cp1.core.parser.RulesNames.METHOD;

public class MyCoreDeclarationsParserTest extends JmmTestEnv {

    public MyCoreDeclarationsParserTest() {
        super("", "");
    }

    // --- Import tests ---

    @Test
    public void testImportWithLongPath() {
        parseSnippet("import foo.bar.baz.Utils;", IMPORT);
    }

    @Test
    public void testImportTwoSegments() {
        parseSnippet("import pkg.Foo;", IMPORT);
    }

    @Test
    public void testImportMissingSemicolonHasErrors() {
        parseSnippetWithErrors("package x; import foo.Bar class A{}");
    }

    @Test
    public void testImportStartsWithDotHasErrors() {
        parseSnippetWithErrors("import .foo.Bar;", IMPORT);
    }

    // --- Class declaration tests ---

    @Test
    public void testClassEmpty() {
        parseSnippet("class Foo {}", CLASS);
    }

    @Test
    public void testClassWithSuper() {
        parseSnippet("class Dog extends Animal {}", CLASS);
    }

    @Test
    public void testClassWithOnlyFields() {
        parseSnippet("""
                class Point {
                    int x;
                    int y;
                }
                """, CLASS);
    }

    @Test
    public void testClassWithFieldsAndMethods() {
        parseSnippet("""
                class ParserSample extends BaseNode {
                    int counter;
                    boolean enabled;

                    int inc(int value) {
                        int result;
                        result = value + 1;
                        return result;
                    }

                    void reset() {
                        counter = 0;
                    }
                }
                """, CLASS);
    }

    @Test
    public void testClassMissingOpenBraceHasErrors() {
        parseSnippetWithErrors("class A }", CLASS);
    }

    @Test
    public void testClassExtendsKeywordWithoutNameHasErrors() {
        parseSnippetWithErrors("class A extends {}", CLASS);
    }

    // --- Method declaration tests ---

    @Test
    public void testMethodNoParams() {
        parseSnippet("void greet() {}", METHOD);
    }

    @Test
    public void testMethodWithArrayParameterAndLocalDeclaration() {
        parseSnippet("""
                int sum(int[] values, int size) {
                    int total;
                    total = values[0];
                    return total;
                }
                """, METHOD);
    }

    @Test
    public void testMethodReturnsArray() {
        parseSnippet("int[] toArray() {}", METHOD);
    }

    @Test
    public void testPublicStaticMethod() {
        parseSnippet("public static void main(String[] args) {}", METHOD);
    }

    @Test
    public void testMethodWithManyLocals() {
        parseSnippet("""
                int compute(int a) {
                    int b;
                    int c;
                    boolean flag;
                    b = a + 1;
                    return b;
                }
                """, METHOD);
    }

    @Test
    public void testMethodMissingClosingParenthesisHasErrors() {
        parseSnippetWithErrors("int broken(int a { return a; }", METHOD);
    }

    @Test
    public void testMethodMissingReturnTypeHasErrors() {
        parseSnippetWithErrors("broken() {}", METHOD);
    }

    @Test
    public void testMethodLocalMissingSemicolonHasErrors() {
        parseSnippetWithErrors("void foo() { int a }", METHOD);
    }

    // --- Complex parser tests ---

    @Test
    public void testComplexClassFullProgram() {
        parseSnippet("""
                package x;
                import util.io;
                class QuickSortLike {
                    int[] data;
                    int size;
                    boolean sorted;

                    public static void main(String[] args) {
                        int[] arr;
                        int i;
                        QuickSortLike q;
                        arr = new int[10];
                        i = 0;
                        while (i < arr.length) {
                            arr[i] = i;
                            i = i + 1;
                        }
                        q = new QuickSortLike();
                        q.sort(arr, 0, arr.length - 1);
                    }

                    public boolean sort(int[] arr, int lo, int hi) {
                        int pivot;
                        if (lo < hi) {
                            pivot = this.partition(arr, lo, hi);
                            this.sort(arr, lo, pivot - 1);
                            this.sort(arr, pivot + 1, hi);
                        } else {
                        }
                        return true;
                    }

                    public int partition(int[] arr, int lo, int hi) {
                        int pivot;
                        int i;
                        int tmp;
                        pivot = arr[hi];
                        i = lo;
                        tmp = 0;
                        return i;
                    }
                }
                """);
    }

    @Test
    public void testOverloadedMethodsParse() {
        parseSnippet("""
                class Overloaded {
                    int compute() { return 0; }
                    int compute(int a) { return a; }
                    int compute(int a, int b) { return a + b; }
                }
                """, CLASS);
    }

    @Test
    public void testDeepNestedIfElse() {
        parseSnippet("""
                boolean classify(int n) {
                    boolean result;
                    if (n < 0) {
                        result = false;
                    } else {
                        if (n < 10) {
                            result = true;
                        } else {
                            if (n < 100) {
                                result = true;
                            } else {
                                result = false;
                            }
                        }
                    }
                    return result;
                }
                """, METHOD);
    }

    @Test
    public void testNestedWhileLoops() {
        parseSnippet("""
                void matrix(int n) {
                    int i;
                    int j;
                    i = 0;
                    while (i < n) {
                        j = 0;
                        while (j < n) {
                            j = j + 1;
                        }
                        i = i + 1;
                    }
                }
                """, METHOD);
    }

    @Test
    public void testMethodCallChain() {
        parseSnippet("""
                int chain(int a) {
                    int result;
                    result = this.step1(this.step2(a));
                    return result;
                }
                """, METHOD);
    }

    @Test
    public void testArrayAccessInExpression() {
        parseSnippet("""
                int sumFirst(int[] arr, int n) {
                    int total;
                    int i;
                    total = 0;
                    i = 0;
                    while (i < n) {
                        total = total + arr[i];
                        i = i + 1;
                    }
                    return total;
                }
                """, METHOD);
    }

    @Test
    public void testMissingElseBranchIsValid() {
        parseSnippet("""
                void check(int x) {
                    if (x < 0) {
                        x = 0;
                    } else {
                    }
                }
                """, METHOD);
    }

    @Test
    public void testComplexArithmeticExpression() {
        parseSnippet("""
                int calc(int a, int b, int c) {
                    int result;
                    result = a + b * c + a;
                    return result;
                }
                """, METHOD);
    }
}
