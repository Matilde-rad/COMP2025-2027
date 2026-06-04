package pt.up.fe.comp2026.optimization;

import pt.up.fe.comp.jmm.ast.JmmNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.ASSIGN_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.BLOCK_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.BOOLEAN_LITERAL;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.DO_WHILE_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.FOR_ASSIGN_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.FOR_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.IF_ELSE_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.IF_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.INTEGER_LITERAL;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.METHOD_DECL;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.PARAM;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.RETURN_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.VAR_DECL;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.VAR_REF_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.WHILE_STMT;


public class ConstantPropagation {

    // return true if any use was replaced by a literal
    public static boolean apply(JmmNode root) {
        boolean changed = false;
        for (JmmNode method : root.getDescendants(METHOD_DECL)) {
            changed |= propagateMethod(method);
        }
        return changed;
    }

    private static boolean propagateMethod(JmmNode method) {
        Set<String> locals = new HashSet<>();
        for (JmmNode decl : method.getChildren(VAR_DECL)) {
            locals.add(decl.get("name"));
        }
        for (JmmNode param : method.getChildren(PARAM)) {
            locals.add(param.get("name"));
        }

        Map<String, JmmNode> consts = new HashMap<>();
        boolean changed = false;
        for (JmmNode stmt : method.getChildren()) {
            if (STMT.check(stmt)) {
                changed |= processStmt(stmt, consts, locals);
            }
        }
        return changed;
    }

    private static boolean processStmt(JmmNode stmt, Map<String, JmmNode> consts, Set<String> locals) {
        if (ASSIGN_STMT.check(stmt)) {
            return processAssign(stmt, consts, locals);
        }
        if (RETURN_STMT.check(stmt)) {
            return stmt.getNumChildren() > 0 && propagateInExpr(stmt.getChild(0), consts);
        }
        if (IF_ELSE_STMT.check(stmt)) {
            return processIf(stmt, consts, locals, true);
        }
        if (IF_STMT.check(stmt)) {
            return processIf(stmt, consts, locals, false);
        }
        if (WHILE_STMT.check(stmt) || DO_WHILE_STMT.check(stmt) || FOR_STMT.check(stmt)) {
            return processLoop(stmt, consts, locals);
        }
        if (BLOCK_STMT.check(stmt)) {
            boolean changed = false;
            for (JmmNode child : new ArrayList<>(stmt.getChildren())) {
                changed |= processStmt(child, consts, locals);
            }
            return changed;
        }
        // ExprStmt and anything else: nothing to track, just substitute inside
        boolean changed = false;
        for (JmmNode child : new ArrayList<>(stmt.getChildren())) {
            changed |= propagateInExpr(child, consts);
        }
        return changed;
    }

    private static boolean processAssign(JmmNode stmt, Map<String, JmmNode> consts, Set<String> locals) {
        JmmNode target = stmt.getChild(0);
        boolean changed = propagateInExpr(stmt.getChild(1), consts);

        // a write through an array access (or similar) still has sub-expressions to fix
        if (!VAR_REF_EXPR.check(target)) {
            changed |= propagateInExpr(target, consts);
            return changed;
        }

        String name = target.get("name");
        if (!locals.contains(name)) {
            return changed; // a field; leave it untracked
        }

        JmmNode rhs = stmt.getChild(1);
        if (isLiteral(rhs)) {
            consts.put(name, rhs);
        } else {
            consts.remove(name);
        }
        return changed;
    }


    // Walk each branch with its own copy of what we know; afterwards a constant
    // only survives if both paths ended up agreeing on the same literal.
    private static boolean processIf(JmmNode stmt, Map<String, JmmNode> consts, Set<String> locals, boolean hasElse) {
        boolean changed = propagateInExpr(stmt.getChild(0), consts);

        Map<String, JmmNode> thenMap = new HashMap<>(consts);
        changed |= processStmt(stmt.getChild(1), thenMap, locals);

        // no else means the else path leaves everything as it was
        Map<String, JmmNode> elseMap = new HashMap<>(consts);
        if (hasElse) {
            changed |= processStmt(stmt.getChild(2), elseMap, locals);
        }

        consts.clear();
        consts.putAll(intersect(thenMap, elseMap));
        return changed;
    }

    // A loop body can run any number of times, so whatever it assigns can't be
    // trusted as constant across it; drop those, then push what survives inside.
    private static boolean processLoop(JmmNode stmt, Map<String, JmmNode> consts, Set<String> locals) {
        for (String assigned : assignedVars(stmt)) {
            consts.remove(assigned);
        }

        Map<String, JmmNode> working = new HashMap<>(consts);
        boolean changed = false;
        for (JmmNode child : new ArrayList<>(stmt.getChildren())) {
            if (STMT.check(child)) {
                changed |= processStmt(child, working, locals);
            } else {
                changed |= propagateInExpr(child, working);
            }
        }
        return changed;
    }

    // Replaces every tracked variable reference inside an expression with a copy of its literal.
    private static boolean propagateInExpr(JmmNode node, Map<String, JmmNode> consts) {
        boolean changed = false;
        for (JmmNode child : new ArrayList<>(node.getChildren())) {
            changed |= propagateInExpr(child, consts);
        }
        if (VAR_REF_EXPR.check(node) && consts.containsKey(node.get("name"))) {
            node.replace(consts.get(node.get("name")).copy());
            changed = true;
        }
        return changed;
    }

    private static Set<String> assignedVars(JmmNode subtree) {
        Set<String> names = new HashSet<>();
        collectAssignedVars(subtree, names);
        return names;
    }

    private static void collectAssignedVars(JmmNode node, Set<String> names) {
        boolean isAssign = ASSIGN_STMT.check(node) || FOR_ASSIGN_EXPR.check(node);
        if (isAssign && VAR_REF_EXPR.check(node.getChild(0))) {
            names.add(node.getChild(0).get("name"));
        }
        for (JmmNode child : node.getChildren()) {
            collectAssignedVars(child, names);
        }
    }

    private static boolean isLiteral(JmmNode node) {
        return INTEGER_LITERAL.check(node) || BOOLEAN_LITERAL.check(node);
    }

    // keep only the entries both maps share with the exact same literal
    private static Map<String, JmmNode> intersect(Map<String, JmmNode> a, Map<String, JmmNode> b) {
        Map<String, JmmNode> merged = new HashMap<>();
        for (var entry : a.entrySet()) {
            JmmNode other = b.get(entry.getKey());
            if (other != null && sameLiteral(entry.getValue(), other)) {
                merged.put(entry.getKey(), entry.getValue());
            }
        }
        return merged;
    }

    private static boolean sameLiteral(JmmNode a, JmmNode b) {
        return a.getKind().equals(b.getKind()) && a.get("value").equals(b.get("value"));
    }

    private ConstantPropagation() { }
}
