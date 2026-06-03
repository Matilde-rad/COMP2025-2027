package core.jasmin;

import org.junit.Test;

/**
 * Tests for the relational comparison operators that materialize a boolean: {@code <=} ({@code LTE}),
 * {@code >=} ({@code GTE}) and {@code !=} ({@code NEQ}). These complete the relational family alongside
 * the already-supported {@code <}, {@code >} and {@code ==}.
 * <p>
 * Each comparison pushes both operands and uses an {@code if_icmp*} branch to select {@code 1} when it
 * holds and {@code 0} otherwise. The concerns exercised:
 * <ul>
 *   <li><b>Branch selection</b> — {@code <=} uses {@code if_icmple}, {@code >=} uses {@code if_icmpge},
 *       {@code !=} uses {@code if_icmpne}.</li>
 *   <li><b>Execution</b> — the materialized boolean is correct on both sides of the boundary, including
 *       the equal case where {@code <=}/{@code >=} hold but {@code <}/{@code >} would not.</li>
 * </ul>
 * Tests build OLLIR inline so they isolate the backend; a couple go through the real front-end
 * ({@link #fromJmm}) on authentic instruction shapes.
 */
public class MyRelationalComparisonJasminTest extends MyJasminTestEnv {

    // -------------------------------------------------------------- branch selection

    @Test
    public void lessOrEqualUsesIfIcmple() {
        var res = toJasmin(clazz("""
                    .method public le(a.i32, b.i32).bool {
                        r.bool :=.bool a.i32 <=.bool b.i32;
                        ret.bool r.bool;
                    }
                """));
        matches("<= uses if_icmple", method(res, "le"), "if_icmple");
    }

    @Test
    public void greaterOrEqualUsesIfIcmpge() {
        var res = toJasmin(clazz("""
                    .method public ge(a.i32, b.i32).bool {
                        r.bool :=.bool a.i32 >=.bool b.i32;
                        ret.bool r.bool;
                    }
                """));
        matches(">= uses if_icmpge", method(res, "ge"), "if_icmpge");
    }

    @Test
    public void notEqualUsesIfIcmpne() {
        var res = toJasmin(clazz("""
                    .method public ne(a.i32, b.i32).bool {
                        r.bool :=.bool a.i32 !=.bool b.i32;
                        ret.bool r.bool;
                    }
                """));
        matches("!= uses if_icmpne", method(res, "ne"), "if_icmpne");
    }

    // ------------------------------------------------------------------- execution

    @Test
    public void executesLessOrEqualAcrossTheBoundary() {
        var res = compile(toJasmin(clazz("""
                    .method public le(a.i32, b.i32).bool {
                        r.bool :=.bool a.i32 <=.bool b.i32;
                        ret.bool r.bool;
                    }
                """)));
        assertEquals("2 <= 3 is true", Boolean.TRUE, res.invoke("le", Boolean.class, 2, 3).returnValue());
        assertEquals("3 <= 3 is true (the equal case)", Boolean.TRUE,
                res.invoke("le", Boolean.class, 3, 3).returnValue());
        assertEquals("4 <= 3 is false", Boolean.FALSE, res.invoke("le", Boolean.class, 4, 3).returnValue());
    }

    @Test
    public void executesGreaterOrEqualAcrossTheBoundary() {
        var res = compile(toJasmin(clazz("""
                    .method public ge(a.i32, b.i32).bool {
                        r.bool :=.bool a.i32 >=.bool b.i32;
                        ret.bool r.bool;
                    }
                """)));
        assertEquals("4 >= 3 is true", Boolean.TRUE, res.invoke("ge", Boolean.class, 4, 3).returnValue());
        assertEquals("3 >= 3 is true (the equal case)", Boolean.TRUE,
                res.invoke("ge", Boolean.class, 3, 3).returnValue());
        assertEquals("2 >= 3 is false", Boolean.FALSE, res.invoke("ge", Boolean.class, 2, 3).returnValue());
    }

    @Test
    public void executesNotEqual() {
        var res = compile(toJasmin(clazz("""
                    .method public ne(a.i32, b.i32).bool {
                        r.bool :=.bool a.i32 !=.bool b.i32;
                        ret.bool r.bool;
                    }
                """)));
        assertEquals("2 != 3 is true", Boolean.TRUE, res.invoke("ne", Boolean.class, 2, 3).returnValue());
        assertEquals("3 != 3 is false", Boolean.FALSE, res.invoke("ne", Boolean.class, 3, 3).returnValue());
    }

    // ----------------------------------------------------------- as a branch condition

    @Test
    public void executesLessOrEqualAsIfCondition() {
        // Used directly as a condition, the comparison still drives control flow correctly.
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int clamp(int x) {
                        if (x <= 0) {
                            return 0;
                        }
                        return x;
                    }
                }
                """));
        assertEquals("clamp(-5) = 0", Integer.valueOf(0), res.invoke("clamp", Integer.class, -5).returnValue());
        assertEquals("clamp(0) = 0", Integer.valueOf(0), res.invoke("clamp", Integer.class, 0).returnValue());
        assertEquals("clamp(7) = 7", Integer.valueOf(7), res.invoke("clamp", Integer.class, 7).returnValue());
    }
}
