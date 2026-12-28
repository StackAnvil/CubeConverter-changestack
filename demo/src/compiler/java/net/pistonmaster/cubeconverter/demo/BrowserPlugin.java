package net.pistonmaster.cubeconverter.demo;

import org.teavm.model.ClassHolder;
import org.teavm.model.ClassHolderTransformerContext;
import org.teavm.model.MethodReference;
import org.teavm.model.Program;
import org.teavm.model.ValueType;
import org.teavm.model.Variable;
import org.teavm.model.emit.ProgramEmitter;
import org.teavm.model.instructions.BinaryInstruction;
import org.teavm.model.instructions.BinaryOperation;
import org.teavm.model.instructions.CastNumberInstruction;
import org.teavm.model.instructions.InvocationType;
import org.teavm.model.instructions.InvokeInstruction;
import org.teavm.model.instructions.NumericOperandType;
import org.teavm.vm.spi.TeaVMHost;
import org.teavm.vm.spi.TeaVMPlugin;

/** Select portable implementations before TeaVM follows references to JVM-only APIs. */
public final class BrowserPlugin implements TeaVMPlugin {
    private static final MethodReference ROUND_FLOAT = new MethodReference(
            "net.pistonmaster.cubeconverter.demo.Browser", "roundFloat", ValueType.FLOAT, ValueType.FLOAT);

    @Override
    public void install(TeaVMHost host) {
        host.add(this::transform);
    }

    private void transform(ClassHolder cls, ClassHolderTransformerContext context) {
        boolean floatMath = cls.getName().startsWith("net.pistonmaster.cubeconverter.") ||
                cls.getName().startsWith("org.joml.");
        for (var method : cls.getMethods()) {
            if (floatMath && method.getProgram() != null) {
                roundFloats(method.getProgram());
            }
            if (cls.getName().equals("net.pistonmaster.cubeconverter.resource.EnvironmentSettings")) {
                var program = method.getProgram();
                if (program == null) continue;
                for (int i = 0; i < program.basicBlockCount(); i++) {
                    for (var instruction : program.basicBlockAt(i)) {
                        if (!(instruction instanceof InvokeInstruction call)) continue;
                        var ref = call.getMethod();
                        if (ref.getClassName().equals("java.util.Collections") &&
                                (ref.getName().equals("emptyNavigableMap") || ref.getName().equals("unmodifiableNavigableMap"))) {
                            call.setMethod(new MethodReference("net.pistonmaster.cubeconverter.demo.Studio", ref.getDescriptor()));
                        }
                    }
                }
            }
            switch (cls.getName() + "." + method.getName()) {
                case "org.joml.Options.decimalFormat" -> {
                    // TeaVM requires digits in both halves of a positive/negative format.
                    var code = ProgramEmitter.create(method, context.getHierarchy());
                    code.construct("java.text.DecimalFormat", code.constant(" 0.000E0;-0.000E0")).returnValue();
                }
                case "org.joml.MemUtil.createInstance" -> {
                    var code = ProgramEmitter.create(method, context.getHierarchy());
                    code.construct("org.joml.MemUtil$MemUtilNIO").returnValue();
                }
                case "org.joml.Math.fma" -> {
                    var code = ProgramEmitter.create(method, context.getHierarchy());
                    var type = method.getResultType();
                    code.var(1, type).mul(code.var(2, type)).add(code.var(3, type)).returnValue();
                }
                case "net.pistonmaster.cubeconverter.molang.MoLangControlFlow.compilerLookup",
                     "net.pistonmaster.cubeconverter.molang.MoLangControlFlow.compiler" -> {
                    // Browser sessions always use the interpreter, even after the hot loop threshold.
                    var code = ProgramEmitter.create(method, context.getHierarchy());
                    code.constantNull(method.getResultType()).returnValue();
                }
            }
        }
    }

    // TeaVM emits double arithmetic for Java floats. Round before the next operation, since
    // rounding just the exported result cannot repair a comparison or a trigonometric input.
    private static void roundFloats(Program program) {
        for (var block : program.getBasicBlocks()) {
            for (var instruction : block) {
                Variable result;
                Variable raw;
                if (instruction instanceof BinaryInstruction op && op.getOperandType() == NumericOperandType.FLOAT
                        && op.getOperation() != BinaryOperation.COMPARE_GREATER
                        && op.getOperation() != BinaryOperation.COMPARE_LESS) {
                    result = op.getReceiver();
                    raw = program.createVariable();
                    op.setReceiver(raw);
                } else if (instruction instanceof CastNumberInstruction cast && cast.getTargetType() == NumericOperandType.FLOAT) {
                    result = cast.getReceiver();
                    raw = program.createVariable();
                    cast.setReceiver(raw);
                } else {
                    continue;
                }
                var round = new InvokeInstruction();
                round.setType(InvocationType.SPECIAL);
                round.setMethod(ROUND_FLOAT);
                round.setArguments(raw);
                round.setReceiver(result);
                round.setLocation(instruction.getLocation());
                instruction.insertNext(round);
            }
        }
    }
}
