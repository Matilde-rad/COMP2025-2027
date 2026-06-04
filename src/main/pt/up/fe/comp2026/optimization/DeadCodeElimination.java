package pt.up.fe.comp2026.optimization;

import pt.up.fe.comp.jmm.ast.JmmNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.ARRAY_ACCESS_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.ASSIGN_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.BLOCK_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.CALL_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.DO_WHILE_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.EXPR_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.FOR_ASSIGN_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.FOR_CONDITION_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.FOR_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.FOR_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.IF_ELSE_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.IF_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.IMPLICIT_CALL_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.METHOD_DECL;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.NEW_INT_ARRAY_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.NEW_INT_ARRAY_INITIALIZER_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.NEW_OBJECT_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.PARAM;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.RETURN_STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.STMT;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.VAR_DECL;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.VAR_REF_EXPR;
import static pt.up.fe.comp2026.jmm.ast.JmmKind.WHILE_STMT;

public class DeadCodeElimination {

    public static boolean apply(JmmNode root) {
        boolean changed = false;

        for (var child : new ArrayList<>(root.getChildren())) {
            changed |= apply(child);
        }

        return rewriteHere(root) || changed;
    }

    private static boolean rewriteHere(JmmNode node) {
        if (METHOD_DECL.check(node)) {
            return eliminateMethod(node);
        }

        return false;
    }

    private static boolean eliminateMethod(JmmNode method) {
        var info = MethodInfo.build(method);
        var statements = new ArrayList<>(method.getChildren(STMT));
        return sweepStatements(statements, new HashSet<>(), info).changed();
    }

    private static SweepResult sweepStatements(List<JmmNode> statements, Set<String> liveOut, MethodInfo info) {
        Set<String> live = new HashSet<>(liveOut);
        boolean changed = false;

        for (int i = statements.size() - 1; i >= 0; i--) {
            var result = sweepStatement(statements.get(i), live, info);
            live = result.liveIn();
            changed |= result.changed();
        }

        return new SweepResult(live, changed);
    }

    private static SweepResult sweepStatement(JmmNode stmt, Set<String> liveOut, MethodInfo info) {
        if (ASSIGN_STMT.check(stmt)) {
            return sweepAssignment(stmt, liveOut, info);
        }

        if (BLOCK_STMT.check(stmt)) {
            return sweepStatements(new ArrayList<>(stmt.getChildren(STMT)), liveOut, info);
        }

        if (IF_ELSE_STMT.check(stmt)) {
            return sweepIfElse(stmt, liveOut, info);
        }

        if (IF_STMT.check(stmt)) {
            return sweepIf(stmt, liveOut, info);
        }

        if (WHILE_STMT.check(stmt)) {
            return sweepLoop(stmt.getChild(0), stmt.getChild(1), liveOut, info);
        }

        if (DO_WHILE_STMT.check(stmt)) {
            return sweepLoop(stmt.getChild(1), stmt.getChild(0), liveOut, info);
        }

        if (FOR_STMT.check(stmt)) {
            return sweepFor(stmt, liveOut, info);
        }

        return new SweepResult(withUses(liveOut, stmt, info.trackedLocals()), false);
    }

    private static SweepResult sweepAssignment(JmmNode stmt, Set<String> liveOut, MethodInfo info) {
        var target = stmt.getChild(0);
        var value = stmt.getChild(1);

        if (isDeadReferenceStore(target, value, liveOut, info)) {
            stmt.delete();
            return new SweepResult(new HashSet<>(liveOut), true);
        }

        if (!VAR_REF_EXPR.check(target) || !info.trackedLocals().contains(target.get("name"))) {
            return new SweepResult(withUses(withUses(liveOut, target, info.trackedLocals()), value, info.trackedLocals()), false);
        }

        String name = target.get("name");
        if (!liveOut.contains(name) && isPure(value)) {
            var liveIn = new HashSet<>(liveOut);
            liveIn.remove(name);
            stmt.delete();
            return new SweepResult(liveIn, true);
        }

        var liveIn = new HashSet<>(liveOut);
        liveIn.remove(name);
        liveIn.addAll(usedLocals(value, info.trackedLocals()));
        return new SweepResult(liveIn, false);
    }

    private static SweepResult sweepIfElse(JmmNode stmt, Set<String> liveOut, MethodInfo info) {
        var thenResult = sweepBranch(stmt.getChild(1), liveOut, info);
        var elseResult = sweepBranch(stmt.getChild(2), liveOut, info);

        var liveIn = new HashSet<>(usedLocals(stmt.getChild(0), info.trackedLocals()));
        liveIn.addAll(thenResult.liveIn());
        liveIn.addAll(elseResult.liveIn());

        return new SweepResult(liveIn, thenResult.changed() || elseResult.changed());
    }

    private static SweepResult sweepIf(JmmNode stmt, Set<String> liveOut, MethodInfo info) {
        var thenResult = sweepBranch(stmt.getChild(1), liveOut, info);

        var liveIn = new HashSet<>(liveOut);
        liveIn.addAll(usedLocals(stmt.getChild(0), info.trackedLocals()));
        liveIn.addAll(thenResult.liveIn());

        return new SweepResult(liveIn, thenResult.changed());
    }

    private static SweepResult sweepLoop(JmmNode condition, JmmNode body, Set<String> liveOut, MethodInfo info) {
        var condUses = usedLocals(condition, info.trackedLocals());
        var liveAtHead = withUses(liveOut, condition, info.trackedLocals());
        boolean changed = false;

        boolean stable = false;
        while (!stable) {
            var bodyResult = sweepBranch(body, liveAtHead, info);
            var nextLive = new HashSet<>(liveOut);
            nextLive.addAll(condUses);
            nextLive.addAll(bodyResult.liveIn());

            stable = nextLive.equals(liveAtHead);
            liveAtHead = nextLive;
            changed |= bodyResult.changed();
        }

        return new SweepResult(liveAtHead, changed);
    }

    private static SweepResult sweepFor(JmmNode stmt, Set<String> liveOut, MethodInfo info) {
        var body = stmt.getChildren(STMT).isEmpty() ? null : stmt.getChildren(STMT).getFirst();
        var init = firstChild(stmt, FOR_EXPR);
        var cond = firstChild(stmt, FOR_CONDITION_EXPR);
        var update = secondChild(stmt, FOR_EXPR);

        var liveAtHead = withUses(liveOut, cond, info.trackedLocals());
        boolean changed = false;

        boolean stable = false;
        while (!stable) {
            var updateResult = sweepForClause(update, liveAtHead, info);
            var bodyResult = body == null
                    ? new SweepResult(new HashSet<>(updateResult.liveIn()), false)
                    : sweepBranch(body, updateResult.liveIn(), info);

            var nextLive = withUses(bodyResult.liveIn(), cond, info.trackedLocals());
            nextLive.addAll(liveOut);

            stable = nextLive.equals(liveAtHead);
            liveAtHead = nextLive;
            changed |= updateResult.changed() || bodyResult.changed();
        }

        var initResult = sweepForClause(init, liveAtHead, info);
        return new SweepResult(initResult.liveIn(), changed || initResult.changed());
    }

    private static SweepResult sweepForClause(JmmNode clause, Set<String> liveOut, MethodInfo info) {
        if (clause == null || clause.getNumChildren() == 0) {
            return new SweepResult(new HashSet<>(liveOut), false);
        }

        var expr = clause.getChild(0);
        if (!FOR_ASSIGN_EXPR.check(expr)) {
            return new SweepResult(withUses(liveOut, expr, info.trackedLocals()), false);
        }

        var target = expr.getChild(0);
        var value = expr.getChild(1);

        if (!VAR_REF_EXPR.check(target) || !info.trackedLocals().contains(target.get("name"))) {
            return new SweepResult(withUses(withUses(liveOut, target, info.trackedLocals()), value, info.trackedLocals()), false);
        }

        String name = target.get("name");
        if (!liveOut.contains(name) && isPure(value)) {
            var liveIn = new HashSet<>(liveOut);
            liveIn.remove(name);
            return new SweepResult(liveIn, false);
        }

        var liveIn = new HashSet<>(liveOut);
        liveIn.remove(name);
        liveIn.addAll(usedLocals(value, info.trackedLocals()));
        return new SweepResult(liveIn, false);
    }

    private static SweepResult sweepBranch(JmmNode stmt, Set<String> liveOut, MethodInfo info) {
        if (BLOCK_STMT.check(stmt)) {
            return sweepStatements(new ArrayList<>(stmt.getChildren(STMT)), liveOut, info);
        }

        return sweepStatement(stmt, liveOut, info);
    }

    private static Set<String> withUses(Set<String> liveOut, JmmNode node, Set<String> trackedLocals) {
        var liveIn = new HashSet<>(liveOut);
        if (node != null) {
            liveIn.addAll(usedLocals(node, trackedLocals));
        }
        return liveIn;
    }

    private static Set<String> usedLocals(JmmNode root, Set<String> trackedLocals) {
        var used = new HashSet<String>();

        if (root == null) {
            return used;
        }

        for (var node : descendantsAndSelf(root)) {
            if (VAR_REF_EXPR.check(node) && trackedLocals.contains(node.get("name"))) {
                used.add(node.get("name"));
            }
        }

        return used;
    }

    private static boolean isDeadReferenceStore(JmmNode target, JmmNode value, Set<String> liveOut, MethodInfo info) {
        if (!ARRAY_ACCESS_EXPR.check(target) || !VAR_REF_EXPR.check(target.getChild(0))) {
            return false;
        }

        String name = target.getChild(0).get("name");
        return info.discardableReferences().contains(name)
                && !liveOut.contains(name)
                && isPure(target.getChild(1))
                && isPure(value);
    }

    private static boolean isPure(JmmNode node) {
        if (node == null) {
            return true;
        }

        if (CALL_EXPR.check(node) || IMPLICIT_CALL_EXPR.check(node)) {
            return false;
        }

        for (var child : node.getChildren()) {
            if (!isPure(child)) {
                return false;
            }
        }

        return true;
    }

    private static JmmNode firstChild(JmmNode node, pt.up.fe.comp.jmm.ast.Kind kind) {
        for (var child : node.getChildren()) {
            if (kind.check(child)) {
                return child;
            }
        }
        return null;
    }

    private static JmmNode secondChild(JmmNode node, pt.up.fe.comp.jmm.ast.Kind kind) {
        boolean foundFirst = false;
        for (var child : node.getChildren()) {
            if (!kind.check(child)) {
                continue;
            }

            if (!foundFirst) {
                foundFirst = true;
                continue;
            }

            return child;
        }
        return null;
    }

    private static Set<String> findDiscardableReferences(JmmNode method, Set<String> declaredLocals) {
        var candidates = new HashSet<>(declaredLocals);
        var mentioned = new HashSet<String>();

        for (var node : descendantsAndSelf(method)) {
            if (ASSIGN_STMT.check(node) && VAR_REF_EXPR.check(node.getChild(0))) {
                String name = node.getChild(0).get("name");
                if (declaredLocals.contains(name)) {
                    mentioned.add(name);
                    if (!isFreshReference(node.getChild(1))) {
                        candidates.remove(name);
                    }
                }
            }

            if (VAR_REF_EXPR.check(node) && declaredLocals.contains(node.get("name"))) {
                mentioned.add(node.get("name"));
                if (isObservableUse(node)) {
                    candidates.remove(node.get("name"));
                }
            }
        }

        candidates.retainAll(mentioned);
        return candidates;
    }

    private static boolean isFreshReference(JmmNode expr) {
        return NEW_INT_ARRAY_EXPR.check(expr)
                || NEW_INT_ARRAY_INITIALIZER_EXPR.check(expr)
                || NEW_OBJECT_EXPR.check(expr);
    }

    private static boolean isObservableUse(JmmNode varRef) {
        var parent = varRef.getParent();
        if (parent == null) {
            return true;
        }

        if ((ASSIGN_STMT.check(parent) || FOR_ASSIGN_EXPR.check(parent)) && parent.getChild(0) == varRef) {
            return false;
        }

        if (ARRAY_ACCESS_EXPR.check(parent) && parent.getChild(0) == varRef) {
            var grandParent = parent.getParent();
            return grandParent == null || !ASSIGN_STMT.check(grandParent) || grandParent.getChild(0) != parent;
        }

        return true;
    }

    private static List<JmmNode> descendantsAndSelf(JmmNode root) {
        var nodes = new ArrayList<JmmNode>();
        collect(root, nodes);
        return nodes;
    }

    private static void collect(JmmNode node, List<JmmNode> nodes) {
        nodes.add(node);
        for (var child : node.getChildren()) {
            collect(child, nodes);
        }
    }

    private record MethodInfo(Set<String> trackedLocals, Set<String> discardableReferences) {
        private static MethodInfo build(JmmNode method) {
            var trackedLocals = new HashSet<String>();
            var declaredLocals = new HashSet<String>();

            for (var varDecl : method.getChildren(VAR_DECL)) {
                trackedLocals.add(varDecl.get("name"));
                declaredLocals.add(varDecl.get("name"));
            }

            for (var param : method.getChildren(PARAM)) {
                trackedLocals.add(param.get("name"));
            }

            return new MethodInfo(trackedLocals, findDiscardableReferences(method, declaredLocals));
        }
    }

    private record SweepResult(Set<String> liveIn, boolean changed) {}

    private DeadCodeElimination() {}
}
