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
        String input = config.getOrDefault("registerAllocation", "-1");
        int n;
        try{
            n = Integer.parseInt(input);
        }
        catch (NumberFormatException e){
            throw new RuntimeException("-r must be an integer, got '" + input + "'");

        }
        if (n < -1) throw new RuntimeException("-r must be >= -1, got '" + n + "'");

        if (n == -1) return new RegAllocConfig(Mode.OFF, 0);
        if (n == 0)  return new RegAllocConfig(Mode.MINIMIZE, 0);
        return new RegAllocConfig(Mode.CAPPED, n);
    }

    public Mode mode()   { return mode; }
    public int budget()  { return budget; }
}