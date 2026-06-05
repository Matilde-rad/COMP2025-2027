package pt.up.fe.comp2026.optimization;

import pt.up.fe.comp.jmm.ast.JmmNode;

import java.util.ArrayList;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.BINARY_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.INTEGER_LITERAL;

/**
 * Does the arithmetic on constant operands up front, so something like
 * {@code 10 + 20} ends up as {@code 30} in the tree.
 */
public class ConstantFolding {

    /** Folds whatever it can under {@code root}; returns true if it touched anything. */
    public static boolean apply(JmmNode root) {
        boolean changed = false;
        // children first, so nested things like 1 + 2 + 3 collapses inside-out
        for (JmmNode child : new ArrayList<>(root.getChildren())) {
            changed |= apply(child);
        }
        return foldHere(root) || changed;
    }

    private static boolean foldHere(JmmNode node) {
        if (!BINARY_EXPR.check(node)) {
            return false;
        }

        JmmNode lhs = node.getChild(0);
        JmmNode rhs = node.getChild(1);
        if (!INTEGER_LITERAL.check(lhs) || !INTEGER_LITERAL.check(rhs)) {
            return false;
        }

        int l = Integer.parseInt(lhs.get("value"));
        int r = Integer.parseInt(rhs.get("value"));

        Integer result = switch (node.get("op")) {
            case "+" -> l + r;
            case "-" -> l - r;
            case "*" -> l * r;
            case "/" -> r == 0 ? null : l / r; // don't fold x/0
            case "%" -> r == 0 ? null : l % r;
            default -> null; // a comparison or boolean op, don't touch it here
        };

        if (result == null) {
            return false;
        }

        // recycle the left literal instead of building a new node, so its
        // position info comes along for free
        lhs.put("value", Integer.toString(result));
        node.replace(lhs);
        return true;
    }

    private ConstantFolding() { }
}
