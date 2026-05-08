package pt.up.fe.comp2026.optimization.regalloc;

import org.specs.comp.ollir.ArrayOperand;
import org.specs.comp.ollir.Element;
import org.specs.comp.ollir.Method;
import org.specs.comp.ollir.Operand;
import org.specs.comp.ollir.inst.ArrayLengthInstruction;
import org.specs.comp.ollir.inst.AssignInstruction;
import org.specs.comp.ollir.inst.BinaryOpInstruction;
import org.specs.comp.ollir.inst.CallInstruction;
import org.specs.comp.ollir.inst.CondBranchInstruction;
import org.specs.comp.ollir.inst.GetFieldInstruction;
import org.specs.comp.ollir.inst.Instruction;
import org.specs.comp.ollir.inst.PutFieldInstruction;
import org.specs.comp.ollir.inst.ReturnInstruction;
import org.specs.comp.ollir.inst.SingleOpInstruction;
import org.specs.comp.ollir.inst.UnaryOpInstruction;

import java.util.HashSet;
import java.util.List;
import java.util.Set;


public class LivenessAnalysis {
    // FUll analysis
    public static LivenessResult run(Method method) {
        LivenessResult result = new LivenessResult(method);

        for (Instruction n : method.getInstructions()) {
            computeUseDef(n, result.use(n), result.def(n));
        }

        solve(method, result);

        return result;
    }



    private static void computeUseDef(Instruction n, Set<String> use, Set<String> def) {
        if (n instanceof AssignInstruction assign) {
            Element dest = assign.getDest();

            if (dest instanceof ArrayOperand arr) {

                use.add(arr.getName());
                for (Element idx : arr.getIndexOperands()) {
                    addOperand(idx, use);
                }
            } else if (dest instanceof Operand op) {
                def.add(op.getName());
            }


            addInstructionReads(assign.getRhs(), use);
            return;
        }

        // Non-assign instructions never define a local, only uses.
        addInstructionReads(n, use);
    }

   // gets every variable read by `inst`
    private static void addInstructionReads(Instruction inst, Set<String> use) {
        if (inst instanceof BinaryOpInstruction bin) {
            addOperand(bin.getLeftOperand(), use);
            addOperand(bin.getRightOperand(), use);
        } else if (inst instanceof UnaryOpInstruction un) {
            addOperand(un.getOperand(), use);
        } else if (inst instanceof SingleOpInstruction single) {
            addOperand(single.getSingleOperand(), use);
        } else if (inst instanceof CallInstruction call) {
            // getOperands() = caller + method-name + arguments.
            // addOperand() filters out LiteralElement
            for (Element e : call.getOperands()) {
                addOperand(e, use);
            }
        } else if (inst instanceof ArrayLengthInstruction al) {
            for (Element e : al.getOperands()) {
                addOperand(e, use);
            }
        } else if (inst instanceof GetFieldInstruction get) {
            // Read of the object whose field is being fetched.
            addOperand(get.getObject(), use);
        } else if (inst instanceof PutFieldInstruction put) {
            addOperand(put.getObject(), use);
            addOperand(put.getValue(), use);
        } else if (inst instanceof ReturnInstruction ret) {
            ret.getOperand().ifPresent(e -> addOperand(e, use));
        } else if (inst instanceof CondBranchInstruction br) {
            for (Element e : br.getOperands()) {
                addOperand(e, use);
            }
        }
       
    }


    // adds the name of e to target if e is a real operand, if e is an ArrayOperand, uses recursion
    private static void addOperand(Element e, Set<String> target) {
        if (!(e instanceof Operand op)) return;
        target.add(op.getName());
        if (e instanceof ArrayOperand arr) {
            for (Element idx : arr.getIndexOperands()) {
                addOperand(idx, target);
            }
        }
    }

    // round robin in reverse order
    private static void solve(Method method, LivenessResult result) {
        List<Instruction> instructions = method.getInstructions();

        boolean changed = true;
        while (changed) {
            changed = false;

            //last to first
            for (int i = instructions.size() - 1; i >= 0; i--) {
                Instruction n = instructions.get(i);

                Set<String> newOut = new HashSet<>();
                for (Instruction s : n.getSuccessorsAsInst()) {
                    newOut.addAll(result.liveIn(s));
                }

                Set<String> newIn = new HashSet<>(newOut);
                // out[n] − def[n]
                newIn.removeAll(result.def(n));
                // ∪ use[n]
                newIn.addAll(result.use(n));

                if (!newIn.equals(result.liveIn(n)) || !newOut.equals(result.liveOut(n))) {
                    result.liveInMap().put(n, newIn);
                    result.liveOutMap().put(n, newOut);
                    changed = true;
                }
            }
        }
    }

}
