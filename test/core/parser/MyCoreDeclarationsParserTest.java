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

    @Test
    public void testImportWithLongPath() {
        parseSnippet("import foo.bar.baz.Utils;", IMPORT);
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
    public void testMethodMissingClosingParenthesisHasErrors() {
        parseSnippetWithErrors("int broken(int a { return a; }", METHOD);
    }
}
