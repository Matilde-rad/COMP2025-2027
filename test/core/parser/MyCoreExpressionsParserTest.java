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
}

