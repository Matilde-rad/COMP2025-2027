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
        generators.put(LiteralElement.class, this::generateLiteral);
        generators.put(Operand.class, this::generateOperand);
        generators.put(BinaryOpInstruction.class, this::generateBinaryOp);
        generators.put(ReturnInstruction.class, this::generateReturn);
        generators.put(InvokeSpecialInstruction.class, this::generateInvokeSpecial);
        generators.put(GetFieldInstruction.class, this::generateGetField);
        generators.put(PutFieldInstruction.class, this::generatePutField);
        // Guard: ArrayOperand extends Operand, so the dispatch map would otherwise
        // route array access (a[i]) to generateOperand and silently emit a plain
        // load of the array reference, producing invalid bytecode. Until array
        // access is implemented, fail loudly instead.
        generators.put(ArrayOperand.class, this::generateArrayOperand);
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

        // Declare class fields before the methods.
        for (var field : classUnit.getFields()) {
            var modifier   = types.getModifier(field.getFieldAccessModifier());
            var descriptor = types.getTypeDescriptor(field.getFieldType());
            code.append(".field ").append(modifier)
                    .append("'").append(field.getFieldName()).append("'")
                    .append(" ").append(descriptor).append(NL);
        }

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

        // Access modifier (public / private / protected) read from the OLLIR.
        var modifier = types.getModifier(method.getMethodAccessModifier());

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
            var instCode = StringLines.getLines(apply(inst)).stream()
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

        // Limits, computed from the method instead of a fixed over-estimate.
        // Locals: highest register used, plus one (registers are 0-based).
        var limitLocals = method.getVarTable().values().stream()
                .mapToInt(Descriptor::getVirtualReg)
                .max()
                .orElse(-1) + 1;
        // Stack: deepest the operand stack gets while running the body.
        var limitStack = computeMaxStack(bodyCode.toString());

        code.append(TAB).append(".limit stack ").append(limitStack).append(NL);
        code.append(TAB).append(".limit locals ").append(limitLocals).append(NL);

        code.append(TAB).append(bodyCode);

        code.append(".end method\n");
        //System.out.println("METHOD:\n" + code);
        // unset method
        currentMethod = null;
        //System.out.println("ENDING METHOD " + method.getMethodName());
        return code.toString();
    }

    // Walks the generated body and tracks the deepest the operand stack reaches.
    // Each instruction has a known effect on the stack height.
    private int computeMaxStack(String body) {
        var current = 0;
        var max = 0;
        for (var raw : StringLines.getLines(body)) {
            current += stackDelta(raw.trim());
            max = Math.max(max, current);
        }
        return max;
    }

    // How many words an instruction pushes (+) or pops (-) from the operand stack.
    private int stackDelta(String line) {
        if (line.isEmpty()) {
            return 0;
        }
        var op = line.split("\\s+")[0];

        // Pushes one value
        if (op.equals("ldc") || op.startsWith("iload") || op.startsWith("aload")
                || op.startsWith("iconst") || op.startsWith("bipush") || op.startsWith("sipush")
                || op.equals("new") || op.equals("dup")) {
            return 1;
        }
        // Pops one value
        if (op.startsWith("istore") || op.startsWith("astore") || op.equals("pop")) {
            return -1;
        }
        // Binary op: pops two, pushes one
        if (op.equals("iadd") || op.equals("isub") || op.equals("imul")
                || op.equals("idiv") || op.equals("irem")) {
            return -1;
        }
        // Returning a value pops it; a bare 'return' leaves the stack alone
        if (op.equals("ireturn") || op.equals("areturn")) {
            return -1;
        }
        // Calls pop the receiver (except static) and the arguments, then push a
        // non-void result.
        if (op.equals("invokespecial") || op.equals("invokevirtual")) {
            return -(1 + countDescriptorArgs(line)) + (returnsVoidDescriptor(line) ? 0 : 1);
        }
        if (op.equals("invokestatic")) {
            return -countDescriptorArgs(line) + (returnsVoidDescriptor(line) ? 0 : 1);
        }
        // getfield: pops objectref, pushes value
        if (op.equals("getfield")) {
            return 0;
        }
        // putfield: pops objectref + value
        if (op.equals("putfield")) {
            return -2;
        }
        // Labels, directives, comments: no effect
        return 0;
    }

    // Counts the parameters in a method descriptor like "(ILjava/lang/String;)V".
    private int countDescriptorArgs(String invokeLine) {
        var open = invokeLine.indexOf('(');
        var close = invokeLine.indexOf(')', open);
        if (open < 0 || close < 0) {
            return 0;
        }
        var params = invokeLine.substring(open + 1, close);
        var count = 0;
        var i = 0;
        while (i < params.length()) {
            var c = params.charAt(i);
            if (c == '[') {           // array marker, belongs to the next type
                i++;
            } else if (c == 'L') {    // object type runs until ';'
                i = params.indexOf(';', i) + 1;
                count++;
            } else {                  // a primitive (I, Z, ...)
                i++;
                count++;
            }
        }
        return count;
    }

    // True when a method descriptor's return type (right after ')') is void.
    private boolean returnsVoidDescriptor(String invokeLine) {
        var close = invokeLine.indexOf(')');
        return close >= 0 && close + 1 < invokeLine.length() && invokeLine.charAt(close + 1) == 'V';
    }

    private String generateAssign(AssignInstruction assign) {
        try {
            isInsideAssignment = true;


            var code = new StringBuilder();

            // store value in the stack in destination
            var lhs = assign.getDest();

            // Storing into an array element (a[i] = x) is not generated yet. The
            // dest is an ArrayOperand, which is also an Operand, so without this
            // guard it would be treated as a plain register store and emit invalid
            // bytecode. Fail loudly until array stores are implemented.
            if (lhs instanceof ArrayOperand) {
                throw new NotImplementedException("Jasmin generation for array element store: " + assign);
            }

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

    private String generateArrayOperand(ArrayOperand arrayOperand) {
        // Array access (a[i]) is not generated yet. Registered explicitly so the
        // gap surfaces as a clear error here, rather than as a VerifyError at
        // class-load time from silently loading just the array reference.
        throw new NotImplementedException("Jasmin generation for array access (ArrayOperand): " + arrayOperand);
    }

    // getfield pops the object reference and pushes the field value.
    private String generateGetField(GetFieldInstruction getField) {
        var code = new StringBuilder();

        // Push the object whose field we're reading onto the stack.
        code.append(apply(getField.getObject()));

        var className  = types.getClassName(getField.getObject().getType());
        var fieldName  = getField.getField().getName();
        var descriptor = types.getTypeDescriptor(getField.getFieldType());

        code.append("getfield ").append(className).append("/").append(fieldName).append(" ").append(descriptor).append(NL);

        return code.toString();
    }

    // putfield pops objectref + value and stores the value into the field.
    private String generatePutField(PutFieldInstruction putField) {
        var code = new StringBuilder();

        code.append(apply(putField.getObject()));
        code.append(apply(putField.getValue()));

        var className  = types.getClassName(putField.getObject().getType());
        var fieldName  = putField.getField().getName();
        // putField.getFieldType() is the instruction's *return* type (always VOID for putfield).
        var descriptor = types.getTypeDescriptor(putField.getField().getType());

        code.append("putfield ").append(className).append("/").append(fieldName).append(" ").append(descriptor).append(NL);

        return code.toString();
    }

    private String generateBinaryOp(BinaryOpInstruction binaryOp) {

        var code = new StringBuilder();

        // load values on the left and on the right
        code.append(apply(binaryOp.getLeftOperand()));
        code.append(apply(binaryOp.getRightOperand()));


        var typePrefix = types.getTypePrefix(binaryOp.getOperation().getTypeInfo());

        // apply operation
        var op = switch (binaryOp.getOperation().getOpType()) {
            case ADD -> "add";
            case MUL -> "mul";
            default -> throw new NotImplementedException(binaryOp.getOperation().getOpType());
        };

        code.append(typePrefix + op).append(NL);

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