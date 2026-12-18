package mextensionserver.util

import com.googlecode.d2j.Method
import com.googlecode.d2j.node.DexFileNode
import com.googlecode.d2j.node.insn.MethodStmtNode
import com.googlecode.d2j.reader.Op
import org.objectweb.asm.Opcodes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class ExtensionDexReaderTest {
    @Test
    fun `preserves two concrete filters sharing an inlined parent constructor`() {
        val file = DexFileNode()
        val parent = "Lfilters/Base;"
        val first = "Lfilters/First;"
        val second = "Lfilters/Second;"
        val target = Method(parent, "<init>", arrayOf("J"), "V")
        file
            .visit(Opcodes.ACC_PUBLIC, first, parent, emptyArray())
            .visitMethod(Opcodes.ACC_PUBLIC, Method(first, "<init>", target.proto))
            .visitCode()
            .apply {
                visitRegister(3)
                visitMethodStmt(Op.INVOKE_DIRECT, intArrayOf(0, 1, 2), target)
                visitStmt0R(Op.RETURN_VOID)
            }
        file.visit(Opcodes.ACC_PUBLIC, second, "LIntermediate;", emptyArray())
        file.visit(Opcodes.ACC_ABSTRACT, "LIntermediate;", parent, emptyArray())
        val factory = file.visit(Opcodes.ACC_PUBLIC, "LFactory;", "Ljava/lang/Object;", emptyArray())
        factory.visitMethod(Opcodes.ACC_STATIC, Method("LFactory;", "create", emptyArray(), "V")).visitCode().apply {
            visitRegister(56)
            visitTypeStmt(Op.NEW_INSTANCE, 0, 0, first)
            visitStmt2R(Op.MOVE_OBJECT_16, 55, 0)
            visitStmt2R(Op.MOVE_OBJECT_FROM16, 4, 55)
            visitTypeStmt(Op.NEW_INSTANCE, 1, 0, second)
            visitMethodStmt(Op.INVOKE_DIRECT, intArrayOf(1, 2, 3), target)
            visitMethodStmt(Op.INVOKE_DIRECT, intArrayOf(4, 2, 3), target)
            visitStmt0R(Op.RETURN_VOID)
        }

        restoreInlinedConstructors(file)
        restoreInlinedConstructors(file)

        val calls =
            file.clzs
                .last()
                .methods
                .single()
                .codeNode.stmts
                .filterIsInstance<MethodStmtNode>()
        assertEquals(listOf(second, first), calls.map { it.method.owner })
        for (child in file.clzs.take(3)) {
            val call =
                child.methods
                    .single()
                    .codeNode.stmts
                    .filterIsInstance<MethodStmtNode>()
                    .single()
            assertEquals(Method(child.superClass, "<init>", target.proto), call.method)
            assertContentEquals(intArrayOf(0, 1, 2), call.args)
        }
    }
}
