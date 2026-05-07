package core.optimization.regalloc;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import pt.up.fe.comp2026.CompilerConfig;
import pt.up.fe.comp2026.optimization.regalloc.RegAllocConfig;
import pt.up.fe.comp2026.optimization.regalloc.RegAllocConfig.Mode;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class RegAllocConfigTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static Map<String, String> mapWith(String value) {
        Map<String, String> m = new HashMap<>();
        m.put("registerAllocation", value);
        return m;
    }

    private File dummyInputFile() throws IOException {
        return tmp.newFile("dummy.jmm");
    }

    // --- factory: defaulting --------------------------------------------------

    @Test
    public void emptyMapDefaultsToOff() {
        RegAllocConfig cfg = RegAllocConfig.from(Collections.emptyMap());
        assertEquals(Mode.OFF, cfg.mode());
    }

    @Test
    public void minusOneIsOff() {
        RegAllocConfig cfg = RegAllocConfig.from(mapWith("-1"));
        assertEquals(Mode.OFF, cfg.mode());
    }

    // --- factory: valid modes -------------------------------------------------

    @Test
    public void zeroIsMinimize() {
        RegAllocConfig cfg = RegAllocConfig.from(mapWith("0"));
        assertEquals(Mode.MINIMIZE, cfg.mode());
    }

    @Test
    public void oneIsCappedWithBudgetOne() {
        RegAllocConfig cfg = RegAllocConfig.from(mapWith("1"));
        assertEquals(Mode.CAPPED, cfg.mode());
        assertEquals(1, cfg.budget());
    }

    @Test
    public void positiveValueIsCappedWithThatBudget() {
        RegAllocConfig cfg = RegAllocConfig.from(mapWith("42"));
        assertEquals(Mode.CAPPED, cfg.mode());
        assertEquals(42, cfg.budget());
    }

    // --- factory: out-of-range ------------------------------------------------

    @Test(expected = RuntimeException.class)
    public void minusTwoThrows() {
        RegAllocConfig.from(mapWith("-2"));
    }

    @Test(expected = RuntimeException.class)
    public void largeNegativeThrows() {
        RegAllocConfig.from(mapWith("-100"));
    }

    @Test
    public void outOfRangeErrorMentionsTheValue() {
        try {
            RegAllocConfig.from(mapWith("-5"));
            fail("expected RuntimeException for n = -5");
        } catch (RuntimeException e) {
            assertTrue("error should mention -5, got: " + e.getMessage(),
                    e.getMessage().contains("-5"));
        }
    }

    // --- factory: not an integer ----------------------------------------------

    @Test(expected = RuntimeException.class)
    public void nonIntegerThrows() {
        RegAllocConfig.from(mapWith("abc"));
    }

    @Test(expected = RuntimeException.class)
    public void emptyValueThrows() {
        RegAllocConfig.from(mapWith(""));
    }

    @Test(expected = RuntimeException.class)
    public void floatValueThrows() {
        RegAllocConfig.from(mapWith("1.5"));
    }

    @Test
    public void nonIntegerErrorMentionsTheInput() {
        try {
            RegAllocConfig.from(mapWith("abc"));
            fail("expected RuntimeException for non-integer");
        } catch (RuntimeException e) {
            assertTrue("error should mention 'abc', got: " + e.getMessage(),
                    e.getMessage().contains("abc"));
        }
    }

    // --- end-to-end: CLI parseArgs feeds the factory --------------------------

    @Test
    public void cliFlagPropagatesIntoFactory() throws IOException {
        File input = dummyInputFile();
        Map<String, String> config = CompilerConfig.parseArgs(new String[]{
                "-r=3",
                "-i=" + input.getAbsolutePath()
        });

        assertEquals("3", config.get("registerAllocation"));

        RegAllocConfig cfg = RegAllocConfig.from(config);
        assertEquals(Mode.CAPPED, cfg.mode());
        assertEquals(3, cfg.budget());
    }

    @Test
    public void cliWithoutFlagDefaultsToOff() throws IOException {
        File input = dummyInputFile();
        Map<String, String> config = CompilerConfig.parseArgs(new String[]{
                "-i=" + input.getAbsolutePath()
        });

        assertEquals("-1", config.get("registerAllocation"));
        assertEquals(Mode.OFF, RegAllocConfig.from(config).mode());
    }

    @Test
    public void cliMinimizeMode() throws IOException {
        File input = dummyInputFile();
        Map<String, String> config = CompilerConfig.parseArgs(new String[]{
                "-r=0",
                "-i=" + input.getAbsolutePath()
        });

        assertEquals(Mode.MINIMIZE, RegAllocConfig.from(config).mode());
    }

    @Test
    public void cliExplicitMinusOneIsOff() throws IOException {
        File input = dummyInputFile();
        Map<String, String> config = CompilerConfig.parseArgs(new String[]{
                "-r=-1",
                "-i=" + input.getAbsolutePath()
        });

        assertEquals(Mode.OFF, RegAllocConfig.from(config).mode());
    }
}
