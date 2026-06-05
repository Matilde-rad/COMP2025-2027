package core.optimization;

import org.junit.Test;
import pt.up.fe.comp.jmm.analysis.JmmSemanticsResult;
import pt.up.fe.comp.jmm.ollir.OllirResult;
import pt.up.fe.comp2026.analysis.JmmAnalysisImpl;
import pt.up.fe.comp2026.lexer.JmmLexerImpl;
import pt.up.fe.comp2026.optimization.JmmOptimizationImpl;
import pt.up.fe.comp2026.parser.JmmParserImpl;

import java.util.HashMap;
import java.util.regex.Pattern;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * When {@code this} is passed as an argument to a method whose receiver is an imported/external class,
 * the OLLIR front-end cannot know the callee's declared parameter type. The reference compiler widens
 * the {@code this} operand to the enclosing class's <i>superclass</i> via a coercion temporary
 * ({@code temp.Object :=.Object this.Foo; ... invokevirtual(recv.Recv, "m", temp.Object)}), which is
 * exactly the supertype the imported method's parameter expects in these cases ({@code Object} with no
 * {@code extends}, the named superclass otherwise). Without this widening the invocation descriptor
 * encodes the concrete subclass type and the JVM raises {@code NoSuchMethodError} at run time
 * (public {@code ImportedClassesJasminTest} {@code CallWithArgExpectingObject}/{@code ...SuperClass}).
 * <p>
 * These tests pin the front-end behaviour directly on the generated OLLIR.
 */
public class MyImportedCallArgCoercionOllirTest {

    private String toOllir(String code) {
        var config = new HashMap<String, String>();
        var lexerResult = new JmmLexerImpl().lex(code, config);
        var parserResult = new JmmParserImpl().parse(lexerResult, config);
        JmmSemanticsResult sem = new JmmAnalysisImpl().semanticAnalysis(parserResult);
        var opt = new JmmOptimizationImpl();
        OllirResult ollir = opt.transformOllir(opt.toOllir(sem));
        return ollir.getOllirCode();
    }

    @Test
    public void thisPassedToImportedMethodIsWidenedToObjectWhenNoExtends() {
        String ollir = toOllir("""
                package test;
                import examples.Auxi;
                class Foo {
                    public int method(Auxi auxi) {
                        int a;
                        a = auxi.instanceExpectingObject(this);
                        return a;
                    }
                }
                """);
        // The argument passed to the imported method must be typed .Object (the superclass), not .Foo.
        assertTrue("the this argument must be widened to .Object via a coercion temp:\n" + ollir,
                Pattern.compile("instanceExpectingObject\"\\s*,\\s*\\w+\\.Object\\)").matcher(ollir).find());
        assertFalse("this.Foo must not be passed directly as the argument:\n" + ollir,
                Pattern.compile("instanceExpectingObject\"\\s*,\\s*this\\.Foo\\)").matcher(ollir).find());
    }

    @Test
    public void thisPassedToImportedMethodIsWidenedToNamedSuperclass() {
        String ollir = toOllir("""
                package test;
                import examples.Auxi;
                class Foo extends Auxi {
                    public int method(Auxi auxi) {
                        int a;
                        a = auxi.instanceExpectingAuxi(this);
                        return a;
                    }
                }
                """);
        // With `extends Auxi`, this is widened to .Auxi (the declared superclass).
        assertTrue("the this argument must be widened to .Auxi via a coercion temp:\n" + ollir,
                Pattern.compile("instanceExpectingAuxi\"\\s*,\\s*\\w+\\.Auxi\\)").matcher(ollir).find());
        assertFalse("this.Foo must not be passed directly as the argument:\n" + ollir,
                Pattern.compile("instanceExpectingAuxi\"\\s*,\\s*this\\.Foo\\)").matcher(ollir).find());
    }

    @Test
    public void nonThisArgumentToImportedMethodKeepsItsOwnType() {
        // Regression guard: an ordinary argument (already the right type) must NOT be widened.
        String ollir = toOllir("""
                package test;
                import examples.Auxi;
                class Foo {
                    public int method(Auxi auxi) {
                        int a;
                        a = auxi.instanceExpectingAuxi(auxi);
                        return a;
                    }
                }
                """);
        // auxi stays .Auxi (whether passed directly or via a same-typed temp); it is never widened to .Object.
        assertFalse("a same-typed argument must not be widened to .Object:\n" + ollir,
                Pattern.compile("instanceExpectingAuxi\"\\s*,\\s*\\w+\\.Object\\)").matcher(ollir).find());
        assertTrue("the auxi argument stays typed .Auxi:\n" + ollir,
                Pattern.compile("instanceExpectingAuxi\"\\s*,\\s*\\w+\\.Auxi\\)").matcher(ollir).find());
    }
}
