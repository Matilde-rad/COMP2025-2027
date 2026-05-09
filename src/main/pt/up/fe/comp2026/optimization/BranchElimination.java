package pt.up.fe.comp2026.optimization;

import pt.up.fe.comp.jmm.ast.JmmNode;

import java.util.ArrayList;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.BINARY_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.BOOLEAN_LITERAL;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.IF_ELSE_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.IF_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.WHILE_STMT;


public class BranchElimination {

    public static void apply(JmmNode root) {
        // walk children first so they get folded before we look at the parent
        for (JmmNode child : new ArrayList<>(root.getChildren())) {
            apply(child);
        }
        rewriteHere(root);
    }

    private static void rewriteHere(JmmNode node) {
        if (BINARY_EXPR.check(node)) {
            tryFoldShortCircuit(node);
        } else if (IF_ELSE_STMT.check(node)) {
            tryEliminateIfElse(node);
        } else if (IF_STMT.check(node)) {
            tryEliminateIf(node);
        } else if (WHILE_STMT.check(node)) {
            tryEliminateWhile(node);
        }
    }

    // fold things like true && false -> false
    private static void tryFoldShortCircuit(JmmNode node) {
        String op = node.get("op");
        if (!"&&".equals(op) && !"||".equals(op)) return;

        JmmNode lhs = node.getChild(0);
        JmmNode rhs = node.getChild(1);
        // only fold if both sides are real bool literals
        if (!BOOLEAN_LITERAL.check(lhs) || !BOOLEAN_LITERAL.check(rhs)) return;

        boolean l = "true".equals(lhs.get("value"));
        boolean r = "true".equals(rhs.get("value"));
        boolean result = "&&".equals(op) ? (l && r) : (l || r);

        // pick the side that already has the right value
        JmmNode survivor = (l == result) ? lhs : rhs;
        node.replace(survivor);
    }

    private static void tryEliminateIfElse(JmmNode node) {
        JmmNode cond = node.getChild(0);
        if (!BOOLEAN_LITERAL.check(cond)) return;

        // keep the winning branch
        JmmNode survivor = "true".equals(cond.get("value"))
                ? node.getChild(1)
                : node.getChild(2);
        node.replace(survivor);
    }

    private static void tryEliminateIf(JmmNode node) {
        JmmNode cond = node.getChild(0);
        if (!BOOLEAN_LITERAL.check(cond)) return;

        if ("true".equals(cond.get("value"))) {
            // unwrap: keep the body
            node.replace(node.getChild(1));
        } else {
         
            node.delete();
        }
    }

    private static void tryEliminateWhile(JmmNode node) {
        JmmNode cond = node.getChild(0);
        if (!BOOLEAN_LITERAL.check(cond)) return;

        // while(false) never runs, drop it. while(true) we leave alone
        if ("false".equals(cond.get("value"))) {
            node.delete();
        }
    }

    private BranchElimination() { }
}
