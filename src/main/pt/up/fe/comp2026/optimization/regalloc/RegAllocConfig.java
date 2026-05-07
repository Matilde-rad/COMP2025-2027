package pt.up.fe.comp2026.optimization.regalloc;

import java.util.Map;

public class RegAllocConfig {

    public enum Mode { OFF, MINIMIZE, CAPPED }

    private final Mode mode;
    private final int budget;

    private RegAllocConfig(Mode mode, int budget) {
        this.mode = mode;
        this.budget = budget;
    }

    public static RegAllocConfig from(Map<String, String> config) {
        int n = Integer.parseInt(config.getOrDefault("registerAllocation", "-1"));

        if (n == -1) return new RegAllocConfig(Mode.OFF, 0);
        if (n == 0)  return new RegAllocConfig(Mode.MINIMIZE, 0);

        return new RegAllocConfig(Mode.CAPPED, n);
    }

    public Mode mode()   { return mode; }
    public int budget()  { return budget; }
}