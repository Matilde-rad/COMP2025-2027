// java
package core.parser;

import org.junit.Test;
import pt.up.fe.comp.test.env.JmmTestEnv;

import static pt.up.fe.comp.cp1.core.parser.RulesNames.EXPRESSION;
import static pt.up.fe.comp.cp1.core.parser.RulesNames.METHOD;
import static pt.up.fe.comp.cp1.core.parser.RulesNames.STATEMENT;

public class MyCoreExpressionsParserTest extends JmmTestEnv {
    public MyCoreExpressionsParserTest() {
        super("", "");
    }

    @Test
    public void testChainedCallWithArrayAccess() {
        parseSnippet("foo.bar(1, values[0], this.baz())", EXPRESSION);
    }

    @Test
    public void testNewIntArrayAndLengthAccess() {
        parseSnippet("new int[size + 1].length", EXPRESSION);
    }

    @Test
    public void testWhileWithNestedIfAndAssignments() {
        parseSnippet("""
                void loop() {
                    while (a < b) {
                        if (ready) {
                            data[index] = data[index] + 1;
                        } else {
                            index = index + 1;
                        }
                    }
                }
                """, METHOD);
    }

    @Test
    public void testReturnStatementWithCallExpression() {
        parseSnippet("return this.compute(a, b[1]);", STATEMENT);
    }

    @Test
    public void testAssignmentWithoutSemicolonHasErrors() {
        parseSnippetWithErrors("value = foo()", STATEMENT);
    }

    // --- Boolean literals ---

    @Test
    public void testTrueLiteral() {
        parseSnippet("true", EXPRESSION);
    }

    @Test
    public void testFalseLiteral() {
        parseSnippet("false", EXPRESSION);
    }

    // --- Unary operators ---

    @Test
    public void testUnaryNot() {
        parseSnippet("!flag", EXPRESSION);
    }

    @Test
    public void testUnaryNotComplex() {
        parseSnippet("!(a < b)", EXPRESSION);
    }

    // --- Arithmetic operators ---

    @Test
    public void testSubtraction() {
        parseSnippet("a - b", EXPRESSION);
    }

    @Test
    public void testDivision() {
        parseSnippet("a / b", EXPRESSION);
    }

    @Test
    public void testMixedArithmetic() {
        parseSnippet("a + b * c - d / 2", EXPRESSION);
    }

    // --- Logical operators ---

    @Test
    public void testLogicalAnd() {
        parseSnippet("a && b", EXPRESSION);
    }

    @Test
    public void testLessThan() {
        parseSnippet("x < y", EXPRESSION);
    }

    @Test
    public void testComplexLogical() {
        parseSnippet("(a < b) && !(c && d)", EXPRESSION);
    }

    // --- Instantiation and length ---

    @Test
    public void testNewObject() {
        parseSnippet("new Foo()", EXPRESSION);
    }

    @Test
    public void testLengthAccess() {
        parseSnippet("arr.length", EXPRESSION);
    }

    @Test
    public void testNewArrayAndLength() {
        parseSnippet("new int[10].length", EXPRESSION);
    }

    // --- Array write statement ---

    @Test
    public void testArrayWriteStatement() {
        parseSnippet("arr[0] = 42;", STATEMENT);
    }

    @Test
    public void testArrayWriteWithExpression() {
        parseSnippet("arr[i + 1] = arr[i] * 2;", STATEMENT);
    }

    // --- Void return ---

    @Test
    public void testReturnNoExpression() {
        parseSnippet("return;", STATEMENT);
    }

    @Test
    public void testVoidMethodWithReturn() {
        parseSnippet("""
                void reset() {
                    counter = 0;
                    return;
                }
                """, METHOD);
    }
}

