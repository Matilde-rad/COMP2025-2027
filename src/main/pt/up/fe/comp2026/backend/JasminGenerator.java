package pt.up.fe.comp2026.backend;

import org.specs.comp.ollir.*;
import org.specs.comp.ollir.inst.*;
import org.specs.comp.ollir.tree.TreeNode;
import org.specs.comp.ollir.type.ArrayType;
import org.specs.comp.ollir.type.BuiltinKind;
import org.specs.comp.ollir.type.BuiltinType;
import pt.up.fe.comp.jmm.ollir.OllirResult;
import pt.up.fe.comp.jmm.report.Report;
import pt.up.fe.comp2026.optimization.OptUtils;
import pt.up.fe.specs.util.SpecsCheck;
import pt.up.fe.specs.util.classmap.FunctionClassMap;
import pt.up.fe.specs.util.exceptions.NotImplementedException;
import pt.up.fe.specs.util.utilities.StringLines;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Generates Jasmin code from an OllirResult.
 * <p>
 * One JasminGenerator instance per OllirResult.
 */
public class JasminGenerator {

    private static final String NL = "\n";
    private static final String TAB = "   ";

    private final OllirResult ollirResult;

    private List<Report> reports;

    private String code;

    private Method currentMethod;

    boolean isInsideAssignment;

    private final JasminUtils types;
    private OptUtils utils;
    private final FunctionClassMap<TreeNode, String> generators;

    public JasminGenerator(OllirResult ollirResult) {
        this.ollirResult = ollirResult;

        reports = new ArrayList<>();
        code = null;
        currentMethod = null;
        isInsideAssignment = false;

        types = new JasminUtils(ollirResult);
        // Initialize everytime we start a method
        utils = null;
        this.generators = new FunctionClassMap<>();
        generators.put(ClassUnit.class, this::generateClassUnit);
        generators.put(Method.class, this::generateMethod);
        generators.put(AssignInstruction.class, this::generateAssign);
        generators.put(SingleOpInstruction.class, this::generateSingleOp);
        generators.put(SingleOpCondInstruction.class, this::generateSingleOpCond);
        generators.put(OpCondInstruction.class, this::generateOpCond);
        generators.put(GotoInstruction.class, this::generateGoto);
        generators.put(LiteralElement.class, this::generateLiteral);
        generators.put(Operand.class, this::generateOperand);
        generators.put(BinaryOpInstruction.class, this::generateBinaryOp);
        generators.put(UnaryOpInstruction.class, this::generateUnaryOp);
        generators.put(ReturnInstruction.class, this::generateReturn);
        generators.put(InvokeSpecialInstruction.class, this::generateInvokeSpecial);
    }


    private String apply(TreeNode node) {
        var code = new StringBuilder();

        // Print the corresponding OLLIR code as a comment
        //code.append("; ").append(node).append(NL);

        code.append(generators.apply(node));

        return code.toString();
    }

    public List<Report> getReports() {
        return reports;
    }

    public String build() {

        // This way, build is idempotent
        if (code == null) {
            code = apply(ollirResult.getOllirClass());
        }

        return code;
    }


    private String generateClassUnit(ClassUnit classUnit) {

        var code = new StringBuilder();

        // generate class name
        var nameWithPackage = ollirResult.getOllirClass().getClassFullyQualifiedName().replace('.', '/');
        code.append(".class public ").append(nameWithPackage).append(NL).append(NL);

        // Super class comes from the OLLIR. A class with no 'extends' has no
        // super class there, so fall back to Object.
        var superClass = classUnit.getSuperClass();
        var fullSuperClass = superClass == null ? "java/lang/Object" : types.getFullClassName(superClass);

        code.append(".super ").append(fullSuperClass).append(NL);

        // Generate every method, the constructor (<init>) included. Its body
        // comes from walking its OLLIR instructions, same as any method.
        for (var method : ollirResult.getOllirClass().getMethods()) {
            code.append(apply(method));
        }

        return code.toString();
    }

    private String generateMethod(Method method) {
        //System.out.println("STARTING METHOD " + method.getMethodName());
        // set method
        currentMethod = method;

        // Initialize utils, to have fresh labels
        utils = new OptUtils(null);

        var code = new StringBuilder();

        // TODO: Modifier is hard-coded
        var modifier = types.getModifier(AccessModifier.PUBLIC);


        var staticMod = method.isStaticMethod() ? "static " : "";

        var methodName = method.getMethodName();

        var params = method.getParams().stream()
                .map(p -> types.getTypeDescriptor(p.getType()))
                .collect(Collectors.joining());

        var returnType = types.getTypeDescriptor(method.getReturnType());

        code.append("\n.method ").append(modifier)
                .append(staticMod)
                .append(methodName)
                .append("(" + params + ")" + returnType).append(NL);


        var bodyCode = new StringBuilder();
        for (var inst : method.getInstructions()) {
            var labelsCode = method.getLabels(inst).stream()
                    .map(label -> label + ":" + NL)
                    .collect(Collectors.joining());

            var instCode = StringLines.getLines(labelsCode + apply(inst)).stream()
                    .collect(Collectors.joining(NL + TAB, TAB, NL));

            bodyCode.append(instCode);
        }

        // OLLIR leaves the trailing return implicit for void methods (the
        // constructor among them), but Jasmin needs every method to end in one.
        var instructions = method.getInstructions();
        var endsWithReturn = !instructions.isEmpty()
                && instructions.get(instructions.size() - 1) instanceof ReturnInstruction;
        if (!endsWithReturn && method.getReturnType() instanceof BuiltinType builtinReturn
                && builtinReturn.getKind() == BuiltinKind.VOID) {
            bodyCode.append(TAB).append("return").append(NL);
        }

        // Add limits
        code.append(TAB).append(".limit stack 99").append(NL);
        code.append(TAB).append(".limit locals 99").append(NL);

        code.append(TAB).append(bodyCode);

        code.append(".end method\n");
        //System.out.println("METHOD:\n" + code);
        // unset method
        currentMethod = null;
        //System.out.println("ENDING METHOD " + method.getMethodName());
        return code.toString();
    }

    private String generateAssign(AssignInstruction assign) {
        try {
            isInsideAssignment = true;


            var code = new StringBuilder();

            // store value in the stack in destination
            var lhs = assign.getDest();

            // generate code for loading what's on the right
            code.append(apply(assign.getRhs()));


            // Assume Operand
            var operand = (Operand) lhs;


            // get register
            var reg = currentMethod.getVarTable().get(operand.getName());

            code.append(types.getStore(reg)).append(NL);

            return code.toString();
        } finally {
            isInsideAssignment = false;
        }
    }

    private String generateSingleOp(SingleOpInstruction singleOp) {
        return apply(singleOp.getSingleOperand());
    }

    private String generateLiteral(LiteralElement literal) {
        return "ldc " + literal.getLiteral() + NL;
    }

    private String generateOperand(Operand operand) {
        // get register
        var reg = currentMethod.getVarTable().get(operand.getName());

        return types.getLoad(reg) + NL;
    }


    private String generateBinaryOp(BinaryOpInstruction binaryOp) {

        var code = new StringBuilder();

        switch (binaryOp.getOperation().getOpType()) {
            case ADD, SUB, MUL, DIV -> {
                code.append(apply(binaryOp.getLeftOperand()));
                code.append(apply(binaryOp.getRightOperand()));

                var typePrefix = types.getTypePrefix(binaryOp.getOperation().getTypeInfo());
                var op = switch (binaryOp.getOperation().getOpType()) {
                    case ADD -> "add";
                    case SUB -> "sub";
                    case MUL -> "mul";
                    case DIV -> "div";
                    default -> throw new NotImplementedException(binaryOp.getOperation().getOpType());
                };

                code.append(typePrefix).append(op).append(NL);
            }
            case LTH -> code.append(generateComparison(binaryOp.getLeftOperand(), binaryOp.getRightOperand(), "if_icmplt"));
            case EQ -> code.append(generateComparison(binaryOp.getLeftOperand(), binaryOp.getRightOperand(), "if_icmpeq"));
            default -> throw new NotImplementedException(binaryOp.getOperation().getOpType());
        }

        return code.toString();
    }

    private String generateUnaryOp(UnaryOpInstruction unaryOp) {
        return switch (unaryOp.getOperation().getOpType()) {
            case LOGICAL_NOT -> generateLogicalNot(unaryOp.getOperand());
            default -> throw new NotImplementedException(unaryOp.getOperation().getOpType());
        };
    }

    private String generateSingleOpCond(SingleOpCondInstruction branch) {
        return generateBranch(branch.getCondition(), branch.getLabel());
    }

    private String generateOpCond(OpCondInstruction branch) {
        return generateBranch(branch.getCondition(), branch.getLabel());
    }

    private String generateGoto(GotoInstruction gotoInstruction) {
        return "goto " + gotoInstruction.getLabel() + NL;
    }

    private String generateBranch(Instruction condition, String label) {
        var code = new StringBuilder();

        if (condition instanceof SingleOpInstruction singleOp) {
            code.append(apply(singleOp.getSingleOperand()));
            code.append("ifne ").append(label).append(NL);
            return code.toString();
        }

        if (condition instanceof UnaryOpInstruction unaryOp
                && unaryOp.getOperation().getOpType() == OperationType.LOGICAL_NOT) {
            code.append(apply(unaryOp.getOperand()));
            code.append("ifeq ").append(label).append(NL);
            return code.toString();
        }

        if (condition instanceof BinaryOpInstruction binaryOp
                && binaryOp.getOperation().getOpType() == OperationType.LTH) {
            code.append(apply(binaryOp.getLeftOperand()));
            code.append(apply(binaryOp.getRightOperand()));
            code.append("if_icmplt ").append(label).append(NL);
            return code.toString();
        }

        code.append(apply(condition));
        code.append("ifne ").append(label).append(NL);
        return code.toString();
    }

    private String generateLogicalNot(Element operand) {
        var trueLabel = utils.nextTemp("notTrue");
        var endLabel = utils.nextTemp("notEnd");

        var code = new StringBuilder();
        code.append(apply(operand));
        code.append("ifeq ").append(trueLabel).append(NL);
        code.append("iconst_0").append(NL);
        code.append("goto ").append(endLabel).append(NL);
        code.append(trueLabel).append(":").append(NL);
        code.append("iconst_1").append(NL);
        code.append(endLabel).append(":").append(NL);

        return code.toString();
    }

    private String generateComparison(Element left, Element right, String branchInstruction) {
        var trueLabel = utils.nextTemp("cmpTrue");
        var endLabel = utils.nextTemp("cmpEnd");

        var code = new StringBuilder();
        code.append(apply(left));
        code.append(apply(right));
        code.append(branchInstruction).append(" ").append(trueLabel).append(NL);
        code.append("iconst_0").append(NL);
        code.append("goto ").append(endLabel).append(NL);
        code.append(trueLabel).append(":").append(NL);
        code.append("iconst_1").append(NL);
        code.append(endLabel).append(":").append(NL);

        return code.toString();
    }

    private String generateInvokeSpecial(InvokeSpecialInstruction call) {
        var code = new StringBuilder();

        // Load the object being constructed (`this`). A reference operand
        // loads with 'aload'
        code.append(apply(call.getCaller()));

        // The <init> belongs to the caller's class
        var className = types.getClassName(call.getCaller().getType());

        // Name of the invoked method (<init>)
        var methodName = ((LiteralElement) call.getMethodName()).getLiteral().replace("\"", "");

        var args = call.getArguments().stream()
                .map(arg -> types.getTypeDescriptor(arg.getType()))
                .collect(Collectors.joining());

        var returnType = types.getTypeDescriptor(call.getReturnType());

        code.append("invokespecial ").append(className).append("/").append(methodName)
                .append("(").append(args).append(")").append(returnType).append(NL);

        return code.toString();
    }

    private String generateReturn(ReturnInstruction returnInst) {
        var code = new StringBuilder();

        var returnType = returnInst.getReturnType();

        var typePrefix = types.getTypePrefix(returnType);

        // Load operand into the stack, if present
        returnInst.getOperand().ifPresent(op -> code.append(apply(op)));

        code.append(typePrefix).append("return").append(NL);

        return code.toString();
    }

}
