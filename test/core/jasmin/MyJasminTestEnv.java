package core.jasmin;

import pt.up.fe.comp.jmm.jasmin.JasminResult;
import pt.up.fe.comp.test.env.JasminTestEnv;
import pt.up.fe.specs.util.SpecsStrings;

import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;

/**
 * Base class for our own Jasmin backend tests.
 * <p>
 * Instead of resource files, tests build small OLLIR classes inline as strings and feed them
 * straight to the backend through {@link #toJasmin(String)}. This isolates the Jasmin generation
 * stage (the code we wrote) from the parser/semantic/OLLIR stages.
 */
public abstract class MyJasminTestEnv extends JasminTestEnv {

    protected MyJasminTestEnv() {
        // No resource directory needed: we feed OLLIR text directly via ollirSnippet.
        super("", "test");
    }

    /** Generate Jasmin from an inline OLLIR class. */
    protected JasminResult toJasmin(String ollir) {
        return jasmin(ollirSnippet(ollir));
    }

    /**
     * Generate Jasmin from JMM source through the <b>real front-end</b>
     * (lexer → parser → semantics → OLLIR → Jasmin). Unlike {@link #toJasmin(String)},
     * the OLLIR here is whatever the compiler actually produces, so the limits are
     * exercised against authentic instruction shapes rather than hand-written ones.
     * Each stage asserts it has no errors, so invalid JMM fails the test loudly.
     */
    protected JasminResult fromJmm(String jmm) {
        return jasmin(ollir(analyse(symbolTable(parse(lexCodeSnippet(jmm), true)))));
    }

    /**
     * Wrap method members in a minimal {@code Foo extends Object} class with the standard
     * Object constructor, so each test only has to write the methods it cares about.
     */
    protected String clazz(String members) {
        return """
                package test;
                Foo extends Object {
                    .construct "<init>"().V {
                        invokespecial(this."java.lang.Object", "<init>").V;
                    }
                %s
                }
                """.formatted(members);
    }

    /**
     * Extract the full {@code .method ... .end method} block for the named method.
     * <p>
     * We do not reuse {@code getJasminMethod} here because its regex only tolerates a
     * {@code public}/{@code private} modifier before the name, which trips over
     * {@code static} and {@code protected} methods.
     */
    protected String method(JasminResult res, String name) {
        var code = res.getJasminCode();
        var matcher = Pattern.compile("\\.method[^\\n]*\\s" + Pattern.quote(name) + "\\(.*?\\.end method",
                Pattern.DOTALL).matcher(code);
        assertTrue("Should find method '" + name + "' in:\n" + code, matcher.find());
        return matcher.group();
    }

    protected int limitStack(JasminResult res, String name) {
        return Integer.parseInt(SpecsStrings.getRegexGroup(method(res, name), getLimitStackRegex(), 1));
    }

    protected int limitLocals(JasminResult res, String name) {
        return Integer.parseInt(SpecsStrings.getRegexGroup(method(res, name), getLimitLocalsRegex(), 1));
    }
}
