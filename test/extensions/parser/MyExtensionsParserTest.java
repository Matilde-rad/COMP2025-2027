// java
package extensions.parser;

import org.junit.Test;
import pt.up.fe.comp.test.env.JmmTestEnv;

import static pt.up.fe.comp.cp1.core.parser.RulesNames.*;

public class MyExtensionsParserTest extends JmmTestEnv {

    public MyExtensionsParserTest() {
        super("", "");
    }

    @Test
    public void testForLoopWithImplicitCallUpdate() {
        parseSnippet("for (i = 0; i < 10; tick(i)) {}", STATEMENT);
    }

    @Test
    public void testForLoopWithUnaryAndModuloExpressions() {
        parseSnippet("for (i = +0; i <= n % 10; i = i + 1) {}", STATEMENT);
    }

    @Test
    public void testDoWhileWithIfNoElseAndImplicitCall() {
        parseSnippet("""
                do {
                    if (ready())
                        step();
                } while (--remaining > 0);
                """, STATEMENT);
    }

    @Test
    public void testNewObjectWithArgsAndChainedCall() {
        parseSnippet("new Node(1, build(2)).next().value()", EXPRESSION);
    }

    @Test
    public void testArrayInitializerAsCallArgument() {
        parseSnippet("consume(new int[] {1, 2, a + 3})", EXPRESSION);
    }

    @Test
    public void testComplexMethodWithExtensionFeatures() {
        parseSnippet("""
                protected static int sumPositives(int[][] data, int n) {
                    int i;
                    int sum;
                    i = 0;
                    sum = 0;
                    for (; i < n; i = i + 1) {
                        if (data[i][0] >= 0 || shouldInclude(i)) {
                            sum = sum + data[i][0];
                        }
                    }
                    return sum;
                }
                """, METHOD);
    }

    @Test
    public void testClassWithInterleavedExtendedMembers() {
        parseSnippet("""
                class Mixed {
                    int cfg = 1;
                    private static int build(int x) { return x; }
                    int value = new Box(build(2)).get();
                    protected void use() {
                        value = new int[] {1, 2, 3}[0];
                    }
                }
                """, CLASS);
    }

    @Test
    public void testForLoopMissingSecondSemicolonHasErrors() {
        parseSnippetWithErrors("for (i = 0; i < 10 i = i + 1) {}", STATEMENT);
    }

    @Test
    public void testDoWhileMissingTrailingSemicolonHasErrors() {
        parseSnippetWithErrors("do { i = i + 1; } while (i < 10)", STATEMENT);
    }

    @Test
    public void testArrayInitializerWithTrailingCommaHasErrors() {
        parseSnippetWithErrors("new int[] {1, 2, }", EXPRESSION);
    }

    @Test
    public void testNewWithArgsTrailingCommaHasErrors() {
        parseSnippetWithErrors("new Foo(1, )", EXPRESSION);
    }

    @Test
    public void testMethodWithTwoVisibilityModifiersHasErrors() {
        parseSnippetWithErrors("public private void broken() {}", METHOD);
    }
}
