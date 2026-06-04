package core.jasmin;

import org.junit.Test;

/**
 * Tests for array initializers (extension item 2.2.5): {@code new int[]{10, 20, 30}}.
 * The front-end lowers an initializer into a sized allocation of the literal length followed by one
 * array store per element ({@code tmp.array.i32 :=.array.i32 new(array, 3.i32).array.i32;} then
 * {@code tmp[0.i32].i32 :=.i32 10.i32; ...}). The backend therefore sees nothing new — a {@code newarray}
 * plus a run of {@code iastore} — so these tests mostly exercise the full front-end round-trip
 * ({@link #fromJmm}), where the lowering actually happens, and pin the emitted instruction shape with a
 * couple of inline-OLLIR cases.
 * <p>
 * The concerns exercised:
 * <ul>
 *   <li><b>Allocation length</b> — the array is allocated with the element <i>count</i>, not a runtime
 *       size: {@code {10, 20, 30}} allocates length 3, {@code {}} allocates length 0.</li>
 *   <li><b>Per-element stores</b> — each element is written to its index in source order.</li>
 *   <li><b>Element flavours</b> — constants, arithmetic, and variable references as elements.</li>
 *   <li><b>Execution</b> — the assembled class, run through reflection, yields a real array whose length
 *       and contents match the initializer.</li>
 * </ul>
 */
public class MyArrayInitializerJasminTest extends MyJasminTestEnv {

    // ------------------------------------------------------ instruction shape (inline OLLIR)

    @Test
    public void emitsNewarrayThenOneStorePerElement() {
        // The lowered OLLIR an initializer produces: allocate length 3, then store each element.
        var res = toJasmin(clazz("""
                    .method public make().array.i32 {
                        tmp0.array.i32 :=.array.i32 new(array, 3.i32).array.i32;
                        tmp0[0.i32].i32 :=.i32 10.i32;
                        tmp0[1.i32].i32 :=.i32 20.i32;
                        tmp0[2.i32].i32 :=.i32 30.i32;
                        ret.array.i32 tmp0.array.i32;
                    }
                """));
        // newarray for the allocation, then three iastore for the three elements.
        matches("newarray then three iastore", method(res, "make"),
                "newarray\\s+int[\\s\\S]*iastore[\\s\\S]*iastore[\\s\\S]*iastore");
    }

    // ----------------------------------------------------- front-end lowering + execution

    @Test
    public void executesInitializerListFromRealFrontEnd() {
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int[] method() {
                        int[] a;
                        a = new int[]{10, 20, 30};
                        return a;
                    }
                }
                """));
        var ret = res.invoke("method", int[].class).returnValue();
        assertEquals("initializer {10,20,30} has length 3", 3, ret.length);
        assertEquals("element 0 is 10", 10, ret[0]);
        assertEquals("element 1 is 20", 20, ret[1]);
        assertEquals("element 2 is 30", 30, ret[2]);
    }

    @Test
    public void executesEmptyInitializerFromRealFrontEnd() {
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int[] method() {
                        int[] a;
                        a = new int[]{};
                        return a;
                    }
                }
                """));
        var ret = res.invoke("method", int[].class).returnValue();
        assertEquals("empty initializer {} has length 0", 0, ret.length);
    }

    @Test
    public void executesSingleElementInitializer() {
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int[] method() {
                        int[] a;
                        a = new int[]{42};
                        return a;
                    }
                }
                """));
        var ret = res.invoke("method", int[].class).returnValue();
        assertEquals("single-element initializer has length 1", 1, ret.length);
        assertEquals("the only element is 42", 42, ret[0]);
    }

    @Test
    public void executesInitializerWithComputedAndVariableElements() {
        // Elements may be arbitrary expressions, each evaluated before its store.
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int[] method() {
                        int n;
                        int[] a;
                        n = 7;
                        a = new int[]{1 + 2, n, n * 2};
                        return a;
                    }
                }
                """));
        var ret = res.invoke("method", int[].class).returnValue();
        assertEquals("initializer with three elements has length 3", 3, ret.length);
        assertEquals("element 0 is 1+2", 3, ret[0]);
        assertEquals("element 1 is the variable n", 7, ret[1]);
        assertEquals("element 2 is n*2", 14, ret[2]);
    }

    @Test
    public void initializerLengthComesFromElementCountNotValues() {
        // Guard: the allocated length is the number of elements, independent of the element values.
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int method() {
                        int[] a;
                        a = new int[]{100, 200, 300, 400, 500};
                        return a.length;
                    }
                }
                """));
        assertEquals("five elements allocate length 5", 5, res.invoke("method", Integer.class).returnValue());
    }
}
