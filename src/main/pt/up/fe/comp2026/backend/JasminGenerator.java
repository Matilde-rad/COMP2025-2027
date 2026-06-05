package pt.up.fe.comp2026.backend;

import org.specs.comp.ollir.*;
import org.specs.comp.ollir.inst.*;
import org.specs.comp.ollir.tree.TreeNode;
import org.specs.comp.ollir.type.ArrayType;
import org.specs.comp.ollir.type.BuiltinKind;
import org.specs.comp.ollir.type.BuiltinType;
import org.specs.comp.ollir.type.ClassType;
import org.specs.comp.ollir.type.Type;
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

    // Highest local-variable register the current method actually loads or stores,
    // tracked as the body is generated. Reset per method.
    private int maxLocalRegister;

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
        generators.put(InvokeVirtualInstruction.class, this::generateInvokeVirtual);
        generators.put(InvokeStaticInstruction.class, this::generateInvokeStatic);
        generators.put(NewInstruction.class, this::generateNew);
        generators.put(ArrayLengthInstruction.class, this::generateArrayLength);
        generators.put(GetFieldInstruction.class, this::generateGetField);
        generators.put(PutFieldInstruction.class, this::generatePutField);
        // ArrayOperand extends Operand, so the dispatch map would otherwise route
        // array access (a[i]) to generateOperand and emit a plain load of the array
        // reference. The dedicated handler instead reads the element with iaload.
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

        // Emit one .field directive per class field.
        for (var field : classUnit.getFields()) {
            // JMM fields without an explicit modifier are implicitly public.
            var rawMod = field.getFieldAccessModifier();
            var accessMod = rawMod == AccessModifier.DEFAULT ? "public" : types.getModifier(rawMod).strip();
            var staticMod = field.isStaticField() ? " static" : "";
            var finalMod = field.isFinalField() ? " final" : "";
            var fieldName = field.getFieldName();
            var fieldType = types.getTypeDescriptor(field.getFieldType());
            code.append(".field ").append(accessMod).append(staticMod).append(finalMod)
                    .append(" '").append(fieldName).append("' ").append(fieldType).append(NL);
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
        maxLocalRegister = -1;

        // Initialize utils, to have fresh labels
        utils = new OptUtils(null);

        var code = new StringBuilder();

        // Constructors must always be public; regular methods use the OLLIR modifier.
        var modifier = method.getMethodName().equals("<init>")
                ? "public "
                : types.getModifier(method.getMethodAccessModifier());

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

            // A call used as a statement (its result unused, never assigned or
            // returned) leaves its return value on the stack. Discard it so the
            // stack is back at baseline between statements, as the JVM expects.
            if (inst instanceof CallInstruction call && !isVoid(call.getReturnType())) {
                bodyCode.append(TAB).append("pop").append(NL);
            }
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
        // Locals: the highest register the body actually loads or stores, plus one
        // (registers are 0-based), floored at 'this' + the parameters. We count the
        // registers we really touch (gathered while generating the body) rather than
        // reading the variable table, because the table can also list pseudo-operands
        // that never occupy a slot (the class name in a static call gets a
        // virtual register but is never loaded), which would inflate the count.
        var reservedLocals = method.getParams().size() + (method.isStaticMethod() ? 0 : 1);
        var limitLocals = Math.max(maxLocalRegister + 1, reservedLocals);
        // Stack: deepest the operand stack gets while running the body, derived
        // from the OLLIR instruction tree rather than the generated text.
        var limitStack = computeMaxStack(method);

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

    // The effect a node has on the operand stack: how much it leaves behind
    // (delta) and the highest the stack reaches while it is being evaluated
    // (peak), both measured relative to the stack height when it starts.
    private record StackUse(int peak, int delta) {}

    // Records that the method touches a register, feeding the .limit locals count.
    // Only registers reached this way (genuine loads/stores) are counted, so
    // var-table entries that never occupy a slot do not inflate the limit.
    private void useRegister(Descriptor reg) {
        maxLocalRegister = Math.max(maxLocalRegister, reg.getVirtualReg());
    }

    private boolean isVoid(Type type) {
        return type instanceof BuiltinType builtin && builtin.getKind() == BuiltinKind.VOID;
    }

    // Maximum operand stack depth a method needs. Each top-level OLLIR
    // instruction starts and ends at the method's baseline stack height, so the
    // method's requirement is simply the deepest any single one of them reaches.
    private int computeMaxStack(Method method) {
        var height = 0;
        var max = 0;
        for (var inst : method.getInstructions()) {
            var use = stackUse(inst);
            // A well-formed statement leaves the stack as it found it (delta 0), so
            // the height normally stays 0 and this is just the per-statement peak.
            // But if codegen ever leaves a value behind, such as a call whose
            // non-void result is unused and not popped, carrying the height forward
            // keeps the limit safe instead of under-counting and producing a VerifyError.
            max = Math.max(max, height + use.peak());
            height += use.delta();
        }
        return max;
    }

    // Chains evaluations that run one after another on the same stack: each one
    // starts where the previous left off, so its peak is offset by the running
    // height. Returns the combined peak and the total left on the stack.
    private StackUse chain(List<StackUse> parts) {
        var peak = 0;
        var height = 0;
        for (var part : parts) {
            peak = Math.max(peak, height + part.peak());
            height += part.delta();
        }
        return new StackUse(peak, height);
    }

    private StackUse stackUse(TreeNode node) {
        // An array access loads the array reference and the index, then the
        // aload pops both and pushes the element: a net gain of one.
        if (node instanceof ArrayOperand array) {
            var addressing = chain(List.of(new StackUse(1, 1), stackUse(array.getIndexOperands().get(0))));
            return new StackUse(addressing.peak(), 1);
        }
        // Any other operand or literal just pushes its value.
        if (node instanceof Element) {
            return new StackUse(1, 1);
        }
        if (node instanceof SingleOpInstruction single) {
            return stackUse(single.getSingleOperand());
        }
        if (node instanceof AssignInstruction assign) {
            var value = stackUse(assign.getRhs());
            // a[i] = v: array reference and index sit under the value, and the
            // iastore pops all three.
            if (assign.getDest() instanceof ArrayOperand array) {
                var store = chain(List.of(new StackUse(1, 1), stackUse(array.getIndexOperands().get(0)), value));
                return new StackUse(store.peak(), store.delta() - 3);
            }
            // x = v: the value is pushed, then the store pops it.
            return new StackUse(value.peak(), value.delta() - 1);
        }
        if (node instanceof BinaryOpInstruction binary) {
            var operands = chain(List.of(stackUse(binary.getLeftOperand()), stackUse(binary.getRightOperand())));
            // The operator pops both operands and pushes the result.
            return new StackUse(operands.peak(), operands.delta() - 1);
        }
        if (node instanceof UnaryOpInstruction unary) {
            // Pops its single operand and pushes the result: no net change.
            return stackUse(unary.getOperand());
        }
        if (node instanceof ReturnInstruction ret) {
            if (ret.getOperand().isPresent()) {
                var value = stackUse(ret.getOperand().get());
                return new StackUse(value.peak(), value.delta() - 1);
            }
            return new StackUse(0, 0);
        }
        if (node instanceof GetFieldInstruction) {
            // aload object, then getfield pops it and pushes the field value.
            return new StackUse(1, 1);
        }
        if (node instanceof PutFieldInstruction put) {
            // aload object, push value, then putfield pops both.
            var store = chain(List.of(new StackUse(1, 1), stackUse(put.getValue())));
            return new StackUse(store.peak(), store.delta() - 2);
        }
        if (node instanceof CallInstruction call) {
            return stackUseCall(call);
        }
        if (node instanceof CondBranchInstruction branch) {
            // The condition operands are pushed and then consumed by the branch,
            // which leaves the stack back at the baseline.
            var operands = chain(branch.getOperands().stream().map(this::stackUse).toList());
            return new StackUse(operands.peak(), 0);
        }
        // Goto and anything else with no operand-stack effect.
        return new StackUse(0, 0);
    }

    private StackUse stackUseCall(CallInstruction call) {
        // 'new C': pushes the fresh reference. 'new T[n]': pushes the sizes and
        // the newarray pops them, leaving the array reference. Either way it
        // contributes a single value once the sizes are evaluated.
        if (call instanceof NewInstruction) {
            var sizes = chain(call.getArguments().stream().map(this::stackUse).toList());
            return new StackUse(Math.max(sizes.peak(), 1), 1);
        }

        // The receiver (absent for static calls) and the arguments are pushed in
        // order, then the invoke pops them all and pushes the result if non-void.
        var pushes = new ArrayList<StackUse>();
        if (!(call instanceof InvokeStaticInstruction)) {
            pushes.add(stackUse(call.getCaller()));
        }
        call.getArguments().forEach(arg -> pushes.add(stackUse(arg)));
        var loaded = chain(pushes);

        var returnsValue = !(call.getReturnType() instanceof BuiltinType builtin
                && builtin.getKind() == BuiltinKind.VOID);
        var result = returnsValue ? 1 : 0;
        // The result is left on the stack after the call. For a call with no
        // receiver and no arguments (a 0-arg static call) nothing is pushed
        // beforehand, so that result is itself the deepest point reached.
        return new StackUse(Math.max(loaded.peak(), result), result);
    }

    private String generateAssign(AssignInstruction assign) {
        try {
            isInsideAssignment = true;


            var code = new StringBuilder();

            // store value in the stack in destination
            var lhs = assign.getDest();

            // Storing into an array element (a[i] = x): the dest is an ArrayOperand,
            // which needs the array reference and index on the stack under the value,
            // then iastore. Handle it apart from a plain register store, which the
            // ArrayOperand would otherwise fall into (it is also an Operand).
            if (lhs instanceof ArrayOperand arrayDest) {
                return generateArrayStore(arrayDest, assign.getRhs());
            }

            // Assume Operand
            var operand = (Operand) lhs;

            // get register
            var reg = currentMethod.getVarTable().get(operand.getName());

            // iinc updates the local variable in place without touching the stack.
            var iinc = tryGenerateIinc(operand, reg, assign.getRhs());
            if (iinc.isPresent()) {
                useRegister(reg);
                return iinc.get();
            }

            // generate code for loading what's on the right
            code.append(apply(assign.getRhs()));
            useRegister(reg);

            code.append(types.getStore(reg)).append(NL);

            return code.toString();
        } finally {
            isInsideAssignment = false;
        }
    }

    private Optional<String> tryGenerateIinc(Operand dest, Descriptor destReg, Instruction rhs) {
        if (!(destReg.getVarType() instanceof BuiltinType builtin)
                || builtin.getKind() != BuiltinKind.INT32) return Optional.empty();
        if (!(rhs instanceof BinaryOpInstruction binary)) return Optional.empty();

        var opType = binary.getOperation().getOpType();
        if (opType != OperationType.ADD && opType != OperationType.SUB) return Optional.empty();

        var left = binary.getLeftOperand();
        var right = binary.getRightOperand();
        var varName = dest.getName();

        if (opType == OperationType.ADD) {
            if (left instanceof Operand lOp && lOp.getName().equals(varName)
                    && right instanceof LiteralElement rLit) {
                return iincInstruction(destReg, rLit.getLiteral(), 1);
            }
            if (right instanceof Operand rOp && rOp.getName().equals(varName)
                    && left instanceof LiteralElement lLit) {
                return iincInstruction(destReg, lLit.getLiteral(), 1);
            }
        } else {
            // SUB is not commutative: only b = b - c qualifies, not b = c - b
            if (left instanceof Operand lOp && lOp.getName().equals(varName)
                    && right instanceof LiteralElement rLit) {
                return iincInstruction(destReg, rLit.getLiteral(), -1);
            }
        }
        return Optional.empty();
    }

    private Optional<String> iincInstruction(Descriptor reg, String literal, int sign) {
        try {
            int inc = Integer.parseInt(literal) * sign;
            if (inc >= -128 && inc <= 127) {
                return Optional.of("iinc " + reg.getVirtualReg() + " " + inc + NL);
            }
        } catch (NumberFormatException ignored) {}
        return Optional.empty();
    }

    private String generateSingleOp(SingleOpInstruction singleOp) {
        return apply(singleOp.getSingleOperand());
    }

    private String generateLiteral(LiteralElement literal) {
        if (literal.getType() instanceof BuiltinType builtin
                && (builtin.getKind() == BuiltinKind.INT32 || builtin.getKind() == BuiltinKind.BOOLEAN)) {
            try {
                return loadInt(Integer.parseInt(literal.getLiteral())) + NL;
            } catch (NumberFormatException ignored) {
            }
        }
        return "ldc " + literal.getLiteral() + NL;
    }

    private String loadInt(int val) {
        if (val >= -1 && val <= 5) return "iconst_" + (val == -1 ? "m1" : val);
        if (val >= Byte.MIN_VALUE && val <= Byte.MAX_VALUE) return "bipush " + val;
        if (val >= Short.MIN_VALUE && val <= Short.MAX_VALUE) return "sipush " + val;
        return "ldc " + val;
    }

    private String generateOperand(Operand operand) {
        // get register
        var reg = currentMethod.getVarTable().get(operand.getName());
        useRegister(reg);

        return types.getLoad(reg) + NL;
    }

    private String generateArrayOperand(ArrayOperand arrayOperand) {
        var reg = currentMethod.getVarTable().get(arrayOperand.getName());
        useRegister(reg);

        var code = new StringBuilder();
        // Read a[i]: load the array reference, push the index, then iaload pops both
        // and pushes the element.
        code.append(types.getLoad(reg)).append(NL);
        code.append(apply(arrayOperand.getIndexOperands().get(0)));
        code.append(arrayLoadInstruction(reg.getVarType())).append(NL);
        return code.toString();
    }

    private String generateArrayStore(ArrayOperand dest, Instruction value) {
        var reg = currentMethod.getVarTable().get(dest.getName());
        useRegister(reg);

        var code = new StringBuilder();
        // a[i] = v: load the array reference, push the index, push the value, then
        // iastore pops all three.
        code.append(types.getLoad(reg)).append(NL);
        code.append(apply(dest.getIndexOperands().get(0)));
        code.append(apply(value));
        code.append(arrayStoreInstruction(reg.getVarType())).append(NL);
        return code.toString();
    }

    private String generateArrayLength(ArrayLengthInstruction call) {
        var code = new StringBuilder();
        // arraylength pops the array reference and pushes its length.
        code.append(apply(call.getCaller()));
        code.append("arraylength").append(NL);
        return code.toString();
    }

    private String generateGetField(GetFieldInstruction getField) {
        var code = new StringBuilder();
        code.append(apply(getField.getObject()));

        var className = types.getClassName(getField.getObject().getType());
        var fieldName = getField.getField().getName();
        var fieldType = types.getTypeDescriptor(getField.getField().getType());

        code.append("getfield ").append(className).append("/").append(fieldName)
                .append(" ").append(fieldType).append(NL);

        return code.toString();
    }

    private String generatePutField(PutFieldInstruction putField) {
        var code = new StringBuilder();
        code.append(apply(putField.getObject()));
        code.append(apply(putField.getValue()));

        var className = types.getClassName(putField.getObject().getType());
        var fieldName = putField.getField().getName();
        var fieldType = types.getTypeDescriptor(putField.getField().getType());

        code.append("putfield ").append(className).append("/").append(fieldName)
                .append(" ").append(fieldType).append(NL);

        return code.toString();
    }

    // The element-load opcode for an array of the given type. Java-- reads primitive
    // arrays (int[] via iaload, boolean[] via baload); reference-element and
    // multidimensional reads are separate tasks, so fail loudly instead of guessing.
    private String arrayLoadInstruction(Type arrayType) {
        return arrayElementOpcode(arrayType, false);
    }

    // The element-store opcode for an array of the given type, mirroring
    // arrayLoadInstruction: int[] writes with iastore, boolean[] with bastore.
    private String arrayStoreInstruction(Type arrayType) {
        return arrayElementOpcode(arrayType, true);
    }

    // The element load/store opcode for an array, chosen from its element type:
    // int[] uses iaload/iastore and boolean[] uses baload/bastore, while an array
    // whose elements are themselves references uses aaload/aastore. OLLIR keeps a
    // multidimensional array as a single flat ArrayType (int[][] is dimensions=2,
    // element i32), so a dimension count above one means one access still yields an
    // array, a reference; object-element arrays are references the same way.
    private String arrayElementOpcode(Type arrayType, boolean store) {
        if (!(arrayType instanceof ArrayType array)) {
            throw new NotImplementedException("Jasmin generation for array access on non-array type: " + arrayType);
        }
        // Indexing a multidimensional array yields a sub-array: a reference.
        if (array.getNumDimensions() > 1) {
            return store ? "aastore" : "aaload";
        }
        var element = array.getElementType();
        if (element instanceof BuiltinType builtin) {
            return switch (builtin.getKind()) {
                case INT32 -> store ? "iastore" : "iaload";
                case BOOLEAN -> store ? "bastore" : "baload";
                // String is a reference element, loaded/stored like any object.
                case STRING -> store ? "aastore" : "aaload";
                case VOID -> throw new NotImplementedException(
                        "Jasmin generation for array of element type '" + builtin.getKind() + "'");
            };
        }
        // A single-dimension array whose element is a class reference.
        return store ? "aastore" : "aaload";
    }


    private String generateBinaryOp(BinaryOpInstruction binaryOp) {

        var code = new StringBuilder();
        var opType = binaryOp.getOperation().getOpType();

        // A comparison has no single bytecode: it consumes both operands with a
        // conditional branch and materializes a 0/1 boolean. Handle it apart from
        // the arithmetic operators, which map directly to one instruction.
        if (isComparison(opType)) {
            code.append(generateComparison(binaryOp));
            return code.toString();
        }

        // load values on the left and on the right
        code.append(apply(binaryOp.getLeftOperand()));
        code.append(apply(binaryOp.getRightOperand()));

        var typePrefix = types.getTypePrefix(binaryOp.getOperation().getTypeInfo());

        // apply operation
        var op = switch (opType) {
            case ADD -> "add";
            case SUB -> "sub";
            case MUL -> "mul";
            case DIV -> "div";
            case REM -> "rem";
            default -> throw new NotImplementedException(opType);
        };

        code.append(typePrefix + op).append(NL);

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
                && isComparison(binaryOp.getOperation().getOpType())) {
            code.append(generateComparisonJump(binaryOp, label));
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

    private boolean isComparison(OperationType opType) {
        return switch (opType) {
            case LTH, GTH, EQ, NEQ, LTE, GTE -> true;
            default -> false;
        };
    }

    // Materializes a boolean from a comparison whose two operands are already on
    // the stack: the branch pops both and jumps when it holds, so we push 1 on
    // that path and 0 otherwise, joining at the end label. Labels are unique per
    // method (utils is reset in generateMethod).
    private String generateComparison(BinaryOpInstruction binaryOp) {
        var code = new StringBuilder();

        var id = utils.nextTemp("cmp");
        var trueLabel = "true_" + id;
        var endLabel = "end_" + id;

        code.append(generateComparisonJump(binaryOp, trueLabel));
        code.append("iconst_0").append(NL);
        code.append("goto ").append(endLabel).append(NL);
        code.append(trueLabel).append(":").append(NL);
        code.append("iconst_1").append(NL);
        code.append(endLabel).append(":").append(NL);

        return code.toString();
    }

    private String generateComparisonJump(BinaryOpInstruction binaryOp, String label) {
        var left = binaryOp.getLeftOperand();
        var right = binaryOp.getRightOperand();

        return switch (binaryOp.getOperation().getOpType()) {
            case LTH -> generateLessThanJump(left, right, label);
            case GTH -> generateGreaterThanJump(left, right, label);
            case EQ -> generateEqualsJump(left, right, label);
            case NEQ -> generateNotEqualsJump(left, right, label);
            case LTE -> generateLessEqualJump(left, right, label);
            case GTE -> generateGreaterEqualJump(left, right, label);
            default -> throw new NotImplementedException(binaryOp.getOperation().getOpType());
        };
    }

    private String generateLessThanJump(Element left, Element right, String label) {
        var code = new StringBuilder();

        if (isLiteralZero(right)) {
            code.append(apply(left));
            code.append("iflt ").append(label).append(NL);
            return code.toString();
        }

        if (isLiteralZero(left)) {
            code.append(apply(right));
            code.append("ifgt ").append(label).append(NL);
            return code.toString();
        }

        code.append(apply(left));
        code.append(apply(right));
        code.append("if_icmplt ").append(label).append(NL);
        return code.toString();
    }

    private String generateGreaterThanJump(Element left, Element right, String label) {
        var code = new StringBuilder();

        if (isLiteralZero(right)) {
            code.append(apply(left));
            code.append("ifgt ").append(label).append(NL);
            return code.toString();
        }

        if (isLiteralZero(left)) {
            code.append(apply(right));
            code.append("iflt ").append(label).append(NL);
            return code.toString();
        }

        code.append(apply(left));
        code.append(apply(right));
        code.append("if_icmpgt ").append(label).append(NL);
        return code.toString();
    }

    private String generateEqualsJump(Element left, Element right, String label) {
        var code = new StringBuilder();

        if (isLiteralZero(right)) {
            code.append(apply(left));
            code.append("ifeq ").append(label).append(NL);
            return code.toString();
        }

        if (isLiteralZero(left)) {
            code.append(apply(right));
            code.append("ifeq ").append(label).append(NL);
            return code.toString();
        }

        code.append(apply(left));
        code.append(apply(right));
        code.append("if_icmpeq ").append(label).append(NL);
        return code.toString();
    }

    private String generateNotEqualsJump(Element left, Element right, String label) {
        var code = new StringBuilder();

        if (isLiteralZero(right)) {
            code.append(apply(left));
            code.append("ifne ").append(label).append(NL);
            return code.toString();
        }

        if (isLiteralZero(left)) {
            code.append(apply(right));
            code.append("ifne ").append(label).append(NL);
            return code.toString();
        }

        code.append(apply(left));
        code.append(apply(right));
        code.append("if_icmpne ").append(label).append(NL);
        return code.toString();
    }

    private String generateLessEqualJump(Element left, Element right, String label) {
        var code = new StringBuilder();

        if (isLiteralZero(right)) {
            code.append(apply(left));
            code.append("ifle ").append(label).append(NL);
            return code.toString();
        }

        if (isLiteralZero(left)) {
            code.append(apply(right));
            code.append("ifge ").append(label).append(NL);
            return code.toString();
        }

        code.append(apply(left));
        code.append(apply(right));
        code.append("if_icmple ").append(label).append(NL);
        return code.toString();
    }

    private String generateGreaterEqualJump(Element left, Element right, String label) {
        var code = new StringBuilder();

        if (isLiteralZero(right)) {
            code.append(apply(left));
            code.append("ifge ").append(label).append(NL);
            return code.toString();
        }

        if (isLiteralZero(left)) {
            code.append(apply(right));
            code.append("ifle ").append(label).append(NL);
            return code.toString();
        }

        code.append(apply(left));
        code.append(apply(right));
        code.append("if_icmpge ").append(label).append(NL);
        return code.toString();
    }

    private boolean isLiteralZero(Element element) {
        return element instanceof LiteralElement literal && "0".equals(literal.getLiteral());
    }

    private String generateInvokeSpecial(InvokeSpecialInstruction call) {
        var code = new StringBuilder();

        // Load the object being constructed (`this`). A reference operand
        // loads with 'aload'
        code.append(apply(call.getCaller()));

        // Load the constructor arguments left to right.
        for (var arg : call.getArguments()) {
            code.append(apply(arg));
        }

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

    private String generateInvokeVirtual(InvokeVirtualInstruction call) {
        var code = new StringBuilder();

        // Receiver first, then the arguments, left to right.
        code.append(apply(call.getCaller()));
        for (var arg : call.getArguments()) {
            code.append(apply(arg));
        }

        // The dispatch class is the static type of the receiver.
        var className = types.getClassName(call.getCaller().getType());
        var methodName = ((LiteralElement) call.getMethodName()).getLiteral().replace("\"", "");

        var args = call.getArguments().stream()
                .map(arg -> types.getTypeDescriptor(arg.getType()))
                .collect(Collectors.joining());
        var returnType = types.getTypeDescriptor(call.getReturnType());

        code.append("invokevirtual ").append(className).append("/").append(methodName)
                .append("(").append(args).append(")").append(returnType).append(NL);

        return code.toString();
    }

    private String generateInvokeStatic(InvokeStaticInstruction call) {
        var code = new StringBuilder();

        // Static calls take no receiver: only the arguments are loaded.
        for (var arg : call.getArguments()) {
            code.append(apply(arg));
        }

        // For a static call the caller operand names the target class rather
        // than an object to load, so resolve its name through the imports.
        var className = types.getFullClassName(((Operand) call.getCaller()).getName());
        var methodName = ((LiteralElement) call.getMethodName()).getLiteral().replace("\"", "");

        var args = call.getArguments().stream()
                .map(arg -> types.getTypeDescriptor(arg.getType()))
                .collect(Collectors.joining());
        var returnType = types.getTypeDescriptor(call.getReturnType());

        code.append("invokestatic ").append(className).append("/").append(methodName)
                .append("(").append(args).append(")").append(returnType).append(NL);

        return code.toString();
    }

    private String generateNew(NewInstruction call) {
        var returnType = call.getReturnType();

        // Object instantiation (new C). OLLIR keeps the 'new' and the '<init>' as
        // separate instructions, this one just pushes the fresh, uninitialized
        // reference. The surrounding assignment stores it into a register, and the
        // matching invokespecial reloads and initializes the object in place, so no
        // 'dup' is needed here.
        if (returnType instanceof ClassType classType) {
            var className = types.getFullClassName(classType.getName());
            return "new " + className + NL;
        }

        // Array instantiation (new int[n]). Unlike object creation this is a
        // single OLLIR instruction: the size is pushed and newarray pops it,
        // leaving the initialized array reference for the surrounding assignment
        // to store. No separate <init> follows.
        if (returnType instanceof ArrayType arrayType) {
            return generateNewArray(call, arrayType);
        }

        throw new NotImplementedException("Jasmin generation for new instruction: " + call);
    }

    private String generateNewArray(NewInstruction call, ArrayType arrayType) {
        var sizes = call.getArguments();

        var code = new StringBuilder();
        // Push each dimension size, outermost first.
        for (var size : sizes) {
            code.append(apply(size));
        }

        // Multidimensional arrays (new int[a][b]) allocate every requested dimension
        // at once: multianewarray takes the full array descriptor and the number of
        // sizes provided, popping them and leaving the nested array reference.
        if (arrayType.getNumDimensions() > 1) {
            code.append("multianewarray ").append(types.getTypeDescriptor(arrayType))
                    .append(" ").append(sizes.size()).append(NL);
            return code.toString();
        }

        // Single dimension: Java-- only instantiates primitive arrays via 'new' (the
        // grammar allows just 'new int[...]'), so newarray with the element's atype
        // covers the language. Reference-element arrays would instead need anewarray;
        // fail loudly until that is actually required.
        var elementType = arrayType.getElementType();
        if (!(elementType instanceof BuiltinType builtin)) {
            throw new NotImplementedException(
                    "Jasmin generation for array of reference type: " + call);
        }
        var atype = switch (builtin.getKind()) {
            case INT32 -> "int";
            case BOOLEAN -> "boolean";
            default -> throw new NotImplementedException(
                    "Jasmin generation for array of element type '" + builtin.getKind() + "': " + call);
        };

        code.append("newarray ").append(atype).append(NL);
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
