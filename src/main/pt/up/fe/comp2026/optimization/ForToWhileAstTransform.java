package pt.up.fe.comp2026.optimization;

import pt.up.fe.comp.jmm.ast.JmmNode;
import pt.up.fe.comp.jmm.ast.JmmNodeImpl;
import pt.up.fe.comp2026.jmm.ast.JmmAttributes;

import java.util.ArrayList;
import java.util.List;

import static pt.up.fe.comp2026.jmm.ast.JmmKind.*;

/**
 * AST transformation pass that converts for loops to while loops.
 * Transforms ForStmt nodes into BlockStmt containing init statement, WhileStmt with update.
 */
public class ForToWhileAstTransform {

    public JmmNode transform(JmmNode root) {
        return transformNode(root);
    }

    private JmmNode transformNode(JmmNode node) {
        if (node == null) {
            return null;
        }

        // For package/class level nodes, don't try to clone them - just process their children as-is
        if (PACKAGE_DECL.check(node) || CLASS_DECL.check(node) || CLASS_MEMBER.check(node)) {
            // Just recursively transform the children without cloning
            List<JmmNode> transformedChildren = new ArrayList<>();
            for (var child : node.getChildren()) {
                var transformed = transformNode(child);
                if (transformed != null) {
                    transformedChildren.add(transformed);
                }
            }
            
            // Replace children in place if they changed
            // But this won't work without access to internal structures,
            // so we need to rebuild but only with proper list handling
            JmmNodeImpl result = new JmmNodeImpl(node.getKind());
            
            // Copy attributes carefully - preserve object attributes (nodes, lists) as objects,
            // and copy string attributes as strings. Prefer object map when available to avoid
            // stringifying lists or nodes.
            for (var attr : node.getAttributes()) {
                // Try to get the raw object attribute first (lists, nodes, etc.)
                Object obj = node.getObject(attr, Object.class);
                if (obj != null) {
                    if (obj instanceof JmmNode jmmNode) {
                        result.putObject(attr, jmmNode);
                    } else if (obj instanceof List<?> listValue) {
                        result.putObject(attr, listValue);
                    } else if (obj instanceof String stringValue) {
                        result.put(attr, stringValue);
                    } else {
                        // Preserve other object types as objects
                        result.putObject(attr, obj);
                    }
                } else {
                    // Fallback to string attribute map
                    var optionalValue = node.getOptional(attr);
                    optionalValue.ifPresent(s -> result.put(attr, s));
                }
            }
            
            // Add transformed children
            for (var child : transformedChildren) {
                result.add(child);
            }
            return result;
        }

        // Recursively transform all children
        List<JmmNode> transformedChildren = new ArrayList<>();
        for (var child : node.getChildren()) {
            var transformed = transformNode(child);
            if (transformed != null) {
                transformedChildren.add(transformed);
            }
        }

        // Check if this is a ForStmt that needs transformation
        if (FOR_STMT.check(node)) {
            JmmNode initClause = node.getObject(JmmAttributes.FOR_STMT.INIT.getKey(), JmmNode.class);
            JmmNode conditionClause = node.getObject(JmmAttributes.FOR_STMT.CONDITION.getKey(), JmmNode.class);
            JmmNode updateClause = node.getObject(JmmAttributes.FOR_STMT.UPDATE.getKey(), JmmNode.class);
            JmmNode body = !transformedChildren.isEmpty() ? transformedChildren.get(transformedChildren.size() - 1) : null;
            return transformForStmt(initClause, conditionClause, updateClause, body);
        }

        // For non-ForStmt nodes, return a new node with transformed children
        JmmNodeImpl result = new JmmNodeImpl(node.getKind());

        // Copy all attributes - prefer copying object-stored attributes (nodes, lists)
        // to avoid accidentally converting them to strings. Fall back to string attributes.
        for (var attr : node.getAttributes()) {
            Object obj = node.getObject(attr, Object.class);
            if (obj != null) {
                if (obj instanceof JmmNode jmmNode) {
                    result.putObject(attr, jmmNode);
                } else if (obj instanceof List<?> listValue) {
                    result.putObject(attr, listValue);
                } else if (obj instanceof String stringValue) {
                    result.put(attr, stringValue);
                } else {
                    result.putObject(attr, obj);
                }
            } else {
                var optionalValue = node.getOptional(attr);
                optionalValue.ifPresent(s -> result.put(attr, s));
            }
        }

        // Add transformed children
        for (var child : transformedChildren) {
            result.add(child);
        }

        return result;
    }

    private JmmNode transformForStmt(JmmNode initClause, JmmNode conditionClause, JmmNode updateClause, JmmNode body) {
        JmmNodeImpl blockStmt = new JmmNodeImpl(BLOCK_STMT);

        // Add init statement
        if (initClause != null && !FOR_EMPTY.check(initClause)) {
            JmmNode initStmt = clauseToStatement(initClause);
            if (initStmt != null) {
                blockStmt.add(initStmt);
            }
        }

        // Create condition
        JmmNode whileCondition = getConditionExpression(conditionClause);

        // Create while body
        JmmNodeImpl whileBody = new JmmNodeImpl(BLOCK_STMT);
        if (body != null) {
            if (BLOCK_STMT.check(body)) {
                for (var child : body.getChildren()) {
                    whileBody.add(child);
                }
            } else {
                whileBody.add(body);
            }
        }

        // Add update statement at end of while body
        if (updateClause != null && !FOR_EMPTY.check(updateClause)) {
            JmmNode updateStmt = clauseToStatement(updateClause);
            if (updateStmt != null) {
                whileBody.add(updateStmt);
            }
        }

        // Create while statement
        JmmNodeImpl whileStmt = new JmmNodeImpl(WHILE_STMT);
        whileStmt.add(whileCondition);
        whileStmt.add(whileBody);

        blockStmt.add(whileStmt);
        return blockStmt;
    }

    private JmmNode getConditionExpression(JmmNode conditionClause) {
        if (conditionClause == null || FOR_CONDITION_EMPTY.check(conditionClause)) {
            return createBooleanLiteral("true");
        }
        if (FOR_CONDITION_EXPR.check(conditionClause)) {
            var children = conditionClause.getChildren();
            if (!children.isEmpty()) {
                return children.get(0);
            }
        }
        return createBooleanLiteral("true");
    }

    private JmmNode clauseToStatement(JmmNode clause) {
        if (clause == null || FOR_EMPTY.check(clause)) {
            return null;
        }
        if (FOR_EXPR.check(clause)) {
            var children = clause.getChildren();
            if (!children.isEmpty()) {
                return clauseExprToStatement(children.get(0));
            }
        }
        return null;
    }

    private JmmNode clauseExprToStatement(JmmNode clauseExpr) {
        if (FOR_ASSIGN_EXPR.check(clauseExpr)) {
            JmmNode target = clauseExpr.getObject(JmmAttributes.FOR_ASSIGN_EXPR.TARGET.getKey(), JmmNode.class);
            JmmNode value = clauseExpr.getObject(JmmAttributes.FOR_ASSIGN_EXPR.VALUE.getKey(), JmmNode.class);
            JmmNodeImpl assignStmt = new JmmNodeImpl(ASSIGN_STMT);
            // VAR attribute should store the target node reference, not just the name string
            assignStmt.putObject(JmmAttributes.ASSIGN_STMT.VAR.getKey(), target);
            assignStmt.add(target);
            assignStmt.add(value);
            return assignStmt;
        } else if (FOR_VALUE_EXPR.check(clauseExpr)) {
            var children = clauseExpr.getChildren();
            if (!children.isEmpty()) {
                JmmNodeImpl exprStmt = new JmmNodeImpl(EXPR_STMT);
                exprStmt.add(children.get(0));
                return exprStmt;
            }
        }
        return null;
    }

    private JmmNode createBooleanLiteral(String value) {
        JmmNodeImpl boolLiteral = new JmmNodeImpl(BOOLEAN_LITERAL);
        boolLiteral.put("value", value);
        return boolLiteral;
    }
}

