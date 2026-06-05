package core.jasmin;

import org.junit.Test;

/**
 * Tests for multidimensional array instantiation (extension item 2.2.5): {@code new int[4][2]}.
 * In OLLIR this is a single {@code NewInstruction} carrying one size per dimension and a multi-dimension
 * array return type ({@code new(array, 4.i32, 2.i32).array.array.i32}). Unlike a one-dimensional
 * {@code newarray}, the JVM allocates every requested dimension at once: each size is pushed (outermost
 * first), then {@code multianewarray <descriptor> <count>} pops them and leaves the array reference.
 * <p>
 * The concerns exercised:
 * <ul>
 *   <li><b>multianewarray emission</b> — the full array descriptor ({@code [[I}) and the number of
 *       sizes provided, after the sizes are pushed in order.</li>
 *   <li><b>Single-dimension is unaffected</b> — {@code new int[5]} still uses {@code newarray int}.</li>
 *   <li><b>Limits</b> — the stack peaks at the number of dimensions being allocated.</li>
 *   <li><b>Execution</b> — the generated class assembles and, run through reflection, yields a real
 *       nested array with the right length at each level, for two and three dimensions, both from
 *       inline OLLIR and through the real front-end.</li>
 * </ul>
 */
public class MyMultiDimArrayInstantiationJasminTest extends MyJasminTestEnv {

    // ------------------------------------------------------ multianewarray emission

    @Test
    public void emitsMultianewarrayForTwoDimensions() {
        var res = toJasmin(clazz("""
                    .method public make().array.array.i32 {
                        a.array.array.i32 :=.array.array.i32 new(array, 4.i32, 2.i32).array.array.i32;
                        ret.array.array.i32 a.array.array.i32;
                    }
                """));
        // Both sizes pushed (4 then 2), then multianewarray with the [[I descriptor and 2 dimensions.
        matches("sizes pushed then multianewarray [[I 2", method(res, "make"),
                "4[\\s\\S]*2[\\s\\S]*multianewarray\\s+\\[\\[I\\s+2");
    }

    @Test
    public void emitsMultianewarrayForThreeDimensions() {
        var res = toJasmin(clazz("""
                    .method public make().array.array.array.i32 {
                        a.array.array.array.i32 :=.array.array.array.i32 new(array, 5.i32, 3.i32, 2.i32).array.array.array.i32;
                        ret.array.array.array.i32 a.array.array.array.i32;
                    }
                """));
        matches("multianewarray [[[I 3", method(res, "make"), "multianewarray\\s+\\[\\[\\[I\\s+3");
    }

    @Test
    public void singleDimensionStillUsesNewarray() {
        // Regression guard: a one-dimensional array must keep using newarray, not multianewarray.
        var res = toJasmin(clazz("""
                    .method public make().array.i32 {
                        a.array.i32 :=.array.i32 new(array, 5.i32).array.i32;
                        ret.array.i32 a.array.i32;
                    }
                """));
        var make = method(res, "make");
        matches("single dimension uses newarray int", make, "newarray\\s+int");
        assertFalse("single dimension must not use multianewarray", make.contains("multianewarray"));
    }

    // --------------------------------------------------------------------- limits

    @Test
    public void twoDimensionConstructionPeaksAtStackDepthTwo() {
        var res = toJasmin(clazz("""
                    .method public make().array.array.i32 {
                        a.array.array.i32 :=.array.array.i32 new(array, 4.i32, 2.i32).array.array.i32;
                        ret.array.array.i32 a.array.array.i32;
                    }
                """));
        // Two sizes sit on the stack before multianewarray collapses them into the reference.
        assertEquals("two-dimension construction needs a stack depth of two", 2, limitStack(res, "make"));
    }

    // ------------------------------------------------------------------- assembly

    @Test
    public void classWithMultiDimInstantiationAssembles() {
        var res = toJasmin(clazz("""
                    .method public make().array.array.i32 {
                        a.array.array.i32 :=.array.array.i32 new(array, 4.i32, 2.i32).array.array.i32;
                        ret.array.array.i32 a.array.array.i32;
                    }
                """));
        var classFile = res.compile();
        assertNotNull("a class that allocates a 2D array should assemble", classFile);
        assertTrue("the assembled .class should exist", classFile.exists());
    }

    // ------------------------------------------------------------------ execution

    @Test
    public void executesTwoDimensionConstruction() {
        var res = compile(toJasmin(clazz("""
                    .method public make().array.array.i32 {
                        a.array.array.i32 :=.array.array.i32 new(array, 4.i32, 2.i32).array.array.i32;
                        ret.array.array.i32 a.array.array.i32;
                    }
                """)));
        var ret = res.invoke("make", int[][].class).returnValue();
        assertEquals("outer dimension has length 4", 4, ret.length);
        assertEquals("inner dimension has length 2", 2, ret[0].length);
        assertEquals("every inner array is allocated", 2, ret[3].length);
    }

    @Test
    public void executesThreeDimensionConstruction() {
        var res = compile(toJasmin(clazz("""
                    .method public make().array.array.array.i32 {
                        a.array.array.array.i32 :=.array.array.array.i32 new(array, 5.i32, 3.i32, 2.i32).array.array.array.i32;
                        ret.array.array.array.i32 a.array.array.array.i32;
                    }
                """)));
        var ret = res.invoke("make", int[][][].class).returnValue();
        assertEquals("first dimension is 5", 5, ret.length);
        assertEquals("second dimension is 3", 3, ret[0].length);
        assertEquals("third dimension is 2", 2, ret[0][0].length);
    }

    @Test
    public void executesVariableSizedTwoDimensionConstruction() {
        var res = compile(toJasmin(clazz("""
                    .method public make(n.i32, m.i32).array.array.i32 {
                        a.array.array.i32 :=.array.array.i32 new(array, n.i32, m.i32).array.array.i32;
                        ret.array.array.i32 a.array.array.i32;
                    }
                """)));
        var ret = res.invoke("make", int[][].class, 6, 3).returnValue();
        assertEquals("outer length from n", 6, ret.length);
        assertEquals("inner length from m", 3, ret[0].length);
    }

    // ---------------------------------------------------- front-end integration

    @Test
    public void executesMultiDimInstantiationFromRealFrontEnd() {
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int[][] method() {
                        int[][] a;
                        a = new int[4][2];
                        return a;
                    }
                }
                """));
        var ret = res.invoke("method", int[][].class).returnValue();
        assertEquals("front-end new int[4][2] outer length 4", 4, ret.length);
        assertEquals("front-end new int[4][2] inner length 2", 2, ret[0].length);
    }
}
