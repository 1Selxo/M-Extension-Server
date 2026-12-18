package mextensionserver.util

import com.googlecode.d2j.Method
import com.googlecode.d2j.node.DexFileNode
import com.googlecode.d2j.node.insn.MethodStmtNode
import com.googlecode.d2j.node.insn.Stmt2RNode
import com.googlecode.d2j.node.insn.TypeStmtNode
import com.googlecode.d2j.reader.BaseDexFileReader
import com.googlecode.d2j.reader.Op
import com.googlecode.d2j.visitors.DexFileVisitor
import org.objectweb.asm.Opcodes

/**
 * R8 can allocate a concrete filter and invoke its parent's constructor
 * directly. dex2jar merges these instructions using the constructor owner,
 * losing the subtype before the JVM bytecode repair pass can see it.
 */
internal class ExtensionDexReader(
    private val reader: BaseDexFileReader,
) : BaseDexFileReader by reader {
    override fun accept(
        visitor: DexFileVisitor,
        config: Int,
    ) {
        reader.accept(visitor, config)
        if (visitor is DexFileNode) restoreInlinedConstructors(visitor)
    }
}

private val objectMoves = setOf(Op.MOVE_OBJECT, Op.MOVE_OBJECT_FROM16, Op.MOVE_OBJECT_16)

internal fun restoreInlinedConstructors(file: DexFileNode) {
    val classes = file.clzs.associateBy { it.className }
    val forwarders = mutableMapOf<Method, Method>()
    for (owner in file.clzs) {
        for (method in owner.methods.orEmpty()) {
            val statements = method.codeNode?.stmts ?: continue
            val allocations = mutableMapOf<Int, TypeStmtNode>()
            for ((index, instruction) in statements.withIndex()) {
                if (instruction is TypeStmtNode && instruction.op == Op.NEW_INSTANCE) {
                    allocations[instruction.a] = instruction
                    continue
                }
                if (instruction is Stmt2RNode && instruction.op in objectMoves) {
                    val from = allocations[instruction.b]
                    if (from == null) allocations.remove(instruction.a) else allocations[instruction.a] = from
                    continue
                }
                if (instruction !is MethodStmtNode || instruction.method.name != "<init>") continue
                val register = instruction.args.firstOrNull() ?: continue
                val allocation = allocations.remove(register) ?: continue
                // The same object may be moved through several registers while
                // evaluating arguments. All aliases become initialized together.
                allocations.values.removeAll { it === allocation }
                val allocated = allocation.type
                val target = instruction.method
                if (allocated == target.owner) continue

                // R8 may inline several constructors. Only forward through
                // known APK classes. Some call sites retain a public constructor
                // while other sites inline the very same constructor.
                val chain = mutableMapOf<Method, Method>()
                var current = Method(allocated, "<init>", target.proto)
                while (current != target && current !in chain) {
                    val child = classes[current.owner] ?: break
                    val parent = Method(child.superClass ?: break, "<init>", target.proto)
                    chain[current] = parent
                    current = parent
                }
                if (current != target) continue
                val existing =
                    chain.keys.associateWith { ctor ->
                        classes
                            .getValue(ctor.owner)
                            .methods
                            .orEmpty()
                            .find { it.method == ctor }
                    }
                if (existing.values.filterNotNull().any { it.access and Opcodes.ACC_PUBLIC == 0 }) continue
                forwarders.putAll(chain.filterKeys { existing[it] == null })
                statements[index] = MethodStmtNode(instruction.op, instruction.args, chain.keys.first())
            }
        }
    }

    for ((constructor, target) in forwarders) {
        val child = classes.getValue(constructor.owner)
        val method = child.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_SYNTHETIC, constructor)
        val registers = 1 + target.parameterTypes.size + target.parameterTypes.count { it == "J" || it == "D" }
        method.visitCode().apply {
            visitRegister(registers)
            visitMethodStmt(Op.INVOKE_DIRECT_RANGE, IntArray(registers) { it }, target)
            visitStmt0R(Op.RETURN_VOID)
            visitEnd()
        }
        method.visitEnd()
    }
}
