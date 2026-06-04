package core.jasmin;

import org.junit.Test;

/**
 * Tests for the "writing elements to arrays" checklist item (issue iss-19): the {@code a[i] = v}
 * statement. In OLLIR this is an assignment whose <i>destination</i> is an {@code ArrayOperand}
 * ({@code a.array.i32[idx].i32 :=.i32 v.i32}). Unlike a plain register store, the array reference and
 * the index must sit on the stack under the value, then {@code iastore} pops all three.
 * <p>
 * The concerns exercised, each with edge cases:
 * <ul>
 *   <li><b>iastore emission</b> — the array reference is loaded first, then the index, then the value,
 *       then {@code iastore} ({@code bastore} for {@code boolean[]}); index and value may each be a
 *       constant, a variable, or a computed/read value.</li>
 *   <li><b>Limits</b> — a store of simple operands peaks at a stack depth of three (reference, index,
 *       value).</li>
 *   <li><b>Execution</b> — the generated class assembles and, run through reflection, actually mutates
 *       the array: the written slot holds the new value and reads of it return it, for constant and
 *       variable positions, computed values, multiple writes, and a full front-end round-trip.</li>
 * </ul>
 * Tests build OLLIR inline so they isolate the backend; a couple go through the real front-end
 * ({@link #fromJmm}) to guard against hand-written OLLIR diverging from real instruction shapes.
 */
public class MyArrayWriteJasminTest extends MyJasminTestEnv {

    // ------------------------------------------------------------- iastore emission

    @Test
    public void emitsIastoreReferenceIndexValueInOrder() {
        var res = toJasmin(clazz("""
                    .method public store(a.array.i32).V {
                        a.array.i32[0.i32].i32 :=.i32 30.i32;
                        ret.V;
                    }
                """));
        // Array reference (parameter 1) first, then the index, then the value, then iastore.
        matches("aload array, push index, push value, then iastore", method(res, "store"),
                "aload\\s+1[\\s\\S]*30[\\s\\S]*iastore");
    }

    @Test
    public void usesVariableIndexAndValueForIastore() {
        var res = toJasmin(clazz("""
                    .method public store(a.array.i32, i.i32, v.i32).V {
                        a.array.i32[i.i32].i32 :=.i32 v.i32;
                        ret.V;
                    }
                """));
        // a = param 1, i = param 2, v = param 3: reference, index, value, then iastore.
        matches("array, variable index, variable value, then iastore", method(res, "store"),
                "aload\\s+1[\\s\\S]*iload\\s+2[\\s\\S]*iload\\s+3[\\s\\S]*iastore");
    }

    @Test
    public void arrayStoreDoesNotEmitAPlainStore() {
        var res = toJasmin(clazz("""
                    .method public store(a.array.i32).V {
                        a.array.i32[0.i32].i32 :=.i32 30.i32;
                        ret.V;
                    }
                """));
        // The write must go through iastore, never a plain istore/astore of the destination.
        var store = method(res, "store");
        assertTrue("the element write uses iastore", store.contains("iastore"));
        assertFalse("an array-element write must not emit a plain istore", store.contains("istore"));
    }

    // --------------------------------------------------------------------- limits

    @Test
    public void elementWritePeaksAtStackDepthThree() {
        var res = toJasmin(clazz("""
                    .method public store(a.array.i32, i.i32, v.i32).V {
                        a.array.i32[i.i32].i32 :=.i32 v.i32;
                        ret.V;
                    }
                """));
        // Reference, index and value are all on the stack before iastore collapses them.
        assertEquals("an element write needs a stack depth of three", 3, limitStack(res, "store"));
    }

    // ------------------------------------------------------------------- assembly

    @Test
    public void classWithArrayWriteAssembles() {
        var res = toJasmin(clazz("""
                    .method public store(a.array.i32).V {
                        a.array.i32[0.i32].i32 :=.i32 30.i32;
                        ret.V;
                    }
                """));
        var classFile = res.compile();
        assertNotNull("a class that writes an array element should assemble", classFile);
        assertTrue("the assembled .class should exist", classFile.exists());
    }

    // ------------------------------------------------------------------ execution

    @Test
    public void executesWriteAtConstantIndexMutatingTheArray() {
        var res = compile(toJasmin(clazz("""
                    .method public store(a.array.i32).V {
                        a.array.i32[0.i32].i32 :=.i32 30.i32;
                        ret.V;
                    }
                """)));
        var input = new int[]{3, 4, 5, 67, 8};
        res.invoke("store", (Object) input);
        assertEquals("a[0] was overwritten with 30", 30, input[0]);
        assertEquals("untouched slot is unchanged", 4, input[1]);
    }

    @Test
    public void executesWriteAtEveryVariablePosition() {
        var res = compile(toJasmin(clazz("""
                    .method public store(a.array.i32, pos.i32, value.i32).V {
                        a.array.i32[pos.i32].i32 :=.i32 value.i32;
                        ret.V;
                    }
                """)));
        var arr = new int[]{3, 4, 5, 67, 8};
        var newValues = new int[]{4, 3, 2, 1, 0};
        for (var n = 0; n < newValues.length; n++) {
            res.invoke("store", (Object) arr, n, newValues[n]);
            assertEquals("a[" + n + "] now holds " + newValues[n], newValues[n], arr[n]);
        }
    }

    @Test
    public void executesWriteThenReadBack() {
        // Store-then-read in one method: the read must observe the value just written.
        var res = compile(toJasmin(clazz("""
                    .method public setGet(a.array.i32, i.i32, v.i32).i32 {
                        a.array.i32[i.i32].i32 :=.i32 v.i32;
                        t.i32 :=.i32 a.array.i32[i.i32].i32;
                        ret.i32 t.i32;
                    }
                """)));
        var arr = new int[]{3, 4, 5, 67, 8};
        var ret = res.invoke("setGet", Integer.class, arr, 2, 99);
        assertEquals("the read returns the value just written", Integer.valueOf(99), ret.returnValue());
        assertEquals("the array slot was actually mutated", 99, arr[2]);
    }

    @Test
    public void executesWriteWithComputedValue() {
        // a[0] = a[0] + 10: the new value is computed from a read of the same slot.
        var res = compile(toJasmin(clazz("""
                    .method public bump(a.array.i32).V {
                        cur.i32 :=.i32 a.array.i32[0.i32].i32;
                        next.i32 :=.i32 cur.i32 +.i32 10.i32;
                        a.array.i32[0.i32].i32 :=.i32 next.i32;
                        ret.V;
                    }
                """)));
        var arr = new int[]{3, 4, 5};
        res.invoke("bump", (Object) arr);
        assertEquals("a[0] was increased by 10", 13, arr[0]);
    }

    @Test
    public void executesMultipleWritesInOneMethod() {
        var res = compile(toJasmin(clazz("""
                    .method public fill(a.array.i32).V {
                        a.array.i32[0.i32].i32 :=.i32 10.i32;
                        a.array.i32[1.i32].i32 :=.i32 20.i32;
                        a.array.i32[2.i32].i32 :=.i32 30.i32;
                        ret.V;
                    }
                """)));
        var arr = new int[]{0, 0, 0, 99};
        res.invoke("fill", (Object) arr);
        assertEquals("slot 0", 10, arr[0]);
        assertEquals("slot 1", 20, arr[1]);
        assertEquals("slot 2", 30, arr[2]);
        assertEquals("untouched slot", 99, arr[3]);
    }

    @Test
    public void executesWriteWhereValueComesFromAnotherArray() {
        // a[0] = b[1]: the value is an element read from a different array (extracted into a temp).
        var res = compile(toJasmin(clazz("""
                    .method public copyFirst(a.array.i32, b.array.i32).V {
                        temp.i32 :=.i32 b.array.i32[1.i32].i32;
                        a.array.i32[0.i32].i32 :=.i32 temp.i32;
                        ret.V;
                    }
                """)));
        var a = new int[]{3, 4, 5};
        var b = new int[]{40, 30, 20};
        res.invoke("copyFirst", (Object) a, (Object) b);
        assertEquals("a[0] now holds b[1]", 30, a[0]);
    }

    // -------------------------------------------------------- boolean element write

    @Test
    public void emitsBastoreForBooleanArrayWrite() {
        var res = toJasmin(clazz("""
                    .method public store(a.array.bool, v.bool).V {
                        a.array.bool[0.i32].bool :=.bool v.bool;
                        ret.V;
                    }
                """));
        matches("boolean[] element write uses bastore", method(res, "store"), "bastore");
    }

    // ---------------------------------------------------- front-end integration

    @Test
    public void executesElementWriteFromRealFrontEnd() {
        var res = compile(fromJmm("""
                package test;
                class Foo {
                    public int setGet(int[] a, int i, int v) {
                        a[i] = v;
                        return a[i];
                    }
                }
                """));
        var arr = new int[]{3, 4, 5, 67, 8};
        var ret = res.invoke("setGet", Integer.class, arr, 3, 123);
        assertEquals("front-end a[3] = 123 then read back", Integer.valueOf(123), ret.returnValue());
        assertEquals("front-end actually mutated the array", 123, arr[3]);
    }
}
