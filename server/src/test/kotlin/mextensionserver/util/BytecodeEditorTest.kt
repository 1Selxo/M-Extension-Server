package mextensionserver.util

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.tree.TypeInsnNode
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BytecodeEditorTest {
    @Test
    fun `passing an optional model to an Object parameter preserves its allocation`() {
        val jar = Files.createTempFile("optional-model", ".jar")
        try {
            val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
            writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "Mapper", null, "java/lang/Object", null)
            writer.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "links", "()Ljava/util/List;", null, null).apply {
                visitCode()
                visitTypeInsn(Opcodes.NEW, "optional/Link")
                visitInsn(Opcodes.DUP)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "optional/Link", "<init>", "()V", false)
                visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Collections", "singletonList", "(Ljava/lang/Object;)Ljava/util/List;", false)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(0, 0)
                visitEnd()
            }
            writer.visitEnd()
            writeJar(jar, mapOf("Mapper.class" to writer.toByteArray()))
            BytecodeEditor.fixAndroidClasses(jar)
            val node = ClassNode()
            ZipFile(jar.toFile()).use { zip ->
                ClassReader(zip.getInputStream(zip.getEntry("Mapper.class"))).accept(node, 0)
            }
            val allocation = node.methods.single().instructions.filterIsInstance<TypeInsnNode>().single()
            assertEquals("optional/Link", allocation.desc)
        } finally {
            Files.deleteIfExists(jar)
        }
    }

    @Test
    fun `repairs a static call whose owner is a JVM interface`() {
        val jar = Files.createTempFile("static-interface-test", ".jar")
        try {
            val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
            writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "StaticCall", null, "java/lang/Object", null)
            val signature = "()Ljava/util/List;"
            writer.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "create", signature, null, null).apply {
                visitCode()
                visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/List", "of", signature, false)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(0, 0)
                visitEnd()
            }
            writer.visitEnd()
            writeJar(jar, mapOf("StaticCall.class" to writer.toByteArray()))
            BytecodeEditor.fixAndroidClasses(jar)
            URLClassLoader(arrayOf(jar.toUri().toURL()), javaClass.classLoader).use { loader ->
                assertEquals(emptyList<Any>(), loader.loadClass("StaticCall").getMethod("create").invoke(null))
            }
        } finally {
            Files.deleteIfExists(jar)
        }
    }

    @Test
    fun `maps Android ICU method owners and return types to the bundled ICU4J`() {
        val jar = Files.createTempFile("icu-test", ".jar")
        try {
            val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
            writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "Icu", null, "java/lang/Object", null)
            val signature = "()Landroid/icu/text/Collator;"
            writer.visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "create", signature, null, null).apply {
                visitCode()
                visitMethodInsn(Opcodes.INVOKESTATIC, "android/icu/text/Collator", "getInstance", signature, false)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(0, 0)
                visitEnd()
            }
            writer.visitEnd()
            writeJar(jar, mapOf("Icu.class" to writer.toByteArray()))
            BytecodeEditor.fixAndroidClasses(jar)
            URLClassLoader(arrayOf(jar.toUri().toURL()), javaClass.classLoader).use { loader ->
                val create = loader.loadClass("Icu").getMethod("create")
                assertEquals("com.ibm.icu.text.Collator", create.returnType.name)
                assertTrue(create.returnType.isInstance(create.invoke(null)))
            }
        } finally {
            Files.deleteIfExists(jar)
        }
    }

    @Test
    fun `repairs missing frames and dex constructors`() {
        val jar = Files.createTempFile("bytecode-editor-test", ".jar")
        try {
            writeJar(
                jar,
                mapOf(
                    "a.class" to dexStyleFunction(),
                    "b.class" to dexStyleUnaryFunction(),
                    "b2.class" to dexStyleUnaryFunctionWithArgument(),
                    "h.class" to dexStyleLambda(),
                    "j.class" to dexStyleHolder(),
                    "SourceBase.class" to sourceBase(),
                    "SourceOne.class" to concreteSource("SourceOne"),
                    "SourceTwo.class" to concreteSource("SourceTwo"),
                    "VerifierFixture.class" to verifierFixture(),
                ),
            )

            BytecodeEditor.fixAndroidClasses(jar)

            URLClassLoader(arrayOf(jar.toUri().toURL()), javaClass.classLoader).use { loader ->
                val fixture = Class.forName("VerifierFixture", true, loader)
                val result = fixture.getMethod("create", Boolean::class.javaPrimitiveType).invoke(null, false)
                assertEquals("a", result.javaClass.name)
                assertEquals(
                    "j",
                    fixture
                        .getMethod("createHolder")
                        .invoke(null)
                        .javaClass.name,
                )
                assertEquals(
                    "h",
                    Class
                        .forName("h", true, loader)
                        .getField("INSTANCE")
                        .get(null)
                        .javaClass.name,
                )
                assertNull(fixture.getMethod("callFunction").invoke(null))
                val sources = fixture.getMethod("createSources").invoke(null) as Array<*>
                assertEquals(2, sources.size)
                assertTrue(
                    sources.map { it?.javaClass?.name }.toSet() == setOf("SourceOne", "SourceTwo"),
                )
            }
        } finally {
            Files.deleteIfExists(jar)
        }
    }

    @Test
    fun `restores allocations erased to a grandparent or hidden by a stale max stack`() {
        val jar = Files.createTempFile("bytecode-editor-ancestor-test", ".jar")
        try {
            writeJar(
                jar,
                mapOf(
                    "InlinedBase.class" to inlinedBase(),
                    "InlinedLeaf.class" to inlinedLeaf(),
                    "FlagHolder.class" to flagHolder(),
                    "StaleMaxStack.class" to staleMaxStack(),
                ),
            )

            BytecodeEditor.fixAndroidClasses(jar)

            URLClassLoader(arrayOf(jar.toUri().toURL()), javaClass.classLoader).use { loader ->
                // R8 inlined InlinedLeaf() -> InlinedBase() -> Object(), so
                // dex2jar allocated an Object two levels above the real class.
                assertEquals(
                    "InlinedLeaf",
                    Class
                        .forName("InlinedLeaf", true, loader)
                        .getField("INSTANCE")
                        .get(null)
                        .javaClass.name,
                )
                // The method declares a max stack below what it pushes, which
                // used to make ASM's analysis, and so the repair, skip it.
                assertEquals(
                    "FlagHolder",
                    Class
                        .forName("StaleMaxStack", true, loader)
                        .getMethod("create")
                        .invoke(null)
                        .javaClass.name,
                )
            }
        } finally {
            Files.deleteIfExists(jar)
        }
    }

    private fun inlinedBase(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, "InlinedBase", null, "java/lang/Object", null)
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun inlinedLeaf(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL, "InlinedLeaf", null, "InlinedBase", null)
        writer
            .visitField(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL,
                "INSTANCE",
                "LInlinedLeaf;",
                null,
                null,
            ).visitEnd()
        writer
            .visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null)
            .apply {
                visitCode()
                visitTypeInsn(Opcodes.NEW, "java/lang/Object")
                visitInsn(Opcodes.DUP)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
                visitFieldInsn(Opcodes.PUTSTATIC, "InlinedLeaf", "INSTANCE", "LInlinedLeaf;")
                visitInsn(Opcodes.RETURN)
                visitMaxs(2, 0)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun flagHolder(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL, "FlagHolder", null, "java/lang/Object", null)
        writer.visitField(Opcodes.ACC_PUBLIC, "flag", "Z", null, null).visitEnd()
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun staleMaxStack(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL, "StaleMaxStack", null, "java/lang/Object", null)
        writer
            .visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC, "create", "()Ljava/lang/Object;", null, null)
            .apply {
                visitCode()
                visitTypeInsn(Opcodes.NEW, "java/lang/Object")
                visitInsn(Opcodes.DUP)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
                visitVarInsn(Opcodes.ASTORE, 0)
                visitVarInsn(Opcodes.ALOAD, 0)
                visitInsn(Opcodes.ICONST_0)
                visitFieldInsn(Opcodes.PUTFIELD, "FlagHolder", "flag", "Z")
                visitInsn(Opcodes.ACONST_NULL)
                visitInsn(Opcodes.ACONST_NULL)
                visitInsn(Opcodes.ACONST_NULL)
                visitInsn(Opcodes.POP)
                visitInsn(Opcodes.POP)
                visitInsn(Opcodes.POP)
                visitVarInsn(Opcodes.ALOAD, 0)
                visitInsn(Opcodes.ARETURN)
                // Pushes three values; declares two, as dex2jar sometimes does.
                visitMaxs(2, 1)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun writeJar(
        jar: Path,
        entries: Map<String, ByteArray>,
    ) {
        ZipOutputStream(Files.newOutputStream(jar).buffered()).use { output ->
            entries.forEach { (name, bytes) ->
                output.putNextEntry(ZipEntry(name))
                output.write(bytes)
                output.closeEntry()
            }
        }
    }

    private fun dexStyleUnaryFunction(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(
            Opcodes.V1_8,
            Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL,
            "b",
            null,
            "java/lang/Object",
            arrayOf("kotlin/jvm/functions/Function1"),
        )
        writer
            .visitMethod(
                Opcodes.ACC_PUBLIC,
                "invoke",
                "(Ljava/lang/Object;)Ljava/lang/Object;",
                null,
                null,
            ).apply {
                visitCode()
                visitInsn(Opcodes.ACONST_NULL)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(1, 2)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun dexStyleUnaryFunctionWithArgument(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(
            Opcodes.V1_8,
            Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL,
            "b2",
            null,
            "java/lang/Object",
            arrayOf("kotlin/jvm/functions/Function1"),
        )
        writer
            .visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null)
            .apply {
                visitCode()
                visitVarInsn(Opcodes.ALOAD, 0)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
                visitInsn(Opcodes.RETURN)
                visitMaxs(1, 2)
                visitEnd()
            }
        writer
            .visitMethod(
                Opcodes.ACC_PUBLIC,
                "invoke",
                "(Ljava/lang/Object;)Ljava/lang/Object;",
                null,
                null,
            ).apply {
                visitCode()
                visitInsn(Opcodes.ACONST_NULL)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(1, 2)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun dexStyleLambda(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(
            Opcodes.V1_8,
            Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL,
            "h",
            null,
            "kotlin/jvm/internal/Lambda",
            arrayOf("kotlin/jvm/functions/Function0"),
        )
        writer
            .visitField(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC or Opcodes.ACC_FINAL,
                "INSTANCE",
                "Lh;",
                null,
                null,
            ).visitEnd()
        writer
            .visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null)
            .apply {
                visitCode()
                visitTypeInsn(Opcodes.NEW, "kotlin/jvm/internal/Lambda")
                visitInsn(Opcodes.DUP)
                visitInsn(Opcodes.ICONST_0)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "kotlin/jvm/internal/Lambda", "<init>", "(I)V", false)
                visitFieldInsn(Opcodes.PUTSTATIC, "h", "INSTANCE", "Lh;")
                visitInsn(Opcodes.RETURN)
                visitMaxs(3, 0)
                visitEnd()
            }
        writer
            .visitMethod(Opcodes.ACC_PUBLIC, "invoke", "()Ljava/lang/Object;", null, null)
            .apply {
                visitCode()
                visitInsn(Opcodes.ACONST_NULL)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(1, 1)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun dexStyleHolder(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL, "j", null, "java/lang/Object", null)
        writer.visitField(Opcodes.ACC_PUBLIC, "value", "I", null, null).visitEnd()
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun sourceBase(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(
            Opcodes.V1_8,
            Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT,
            "SourceBase",
            null,
            "java/lang/Object",
            null,
        )
        writer
            .visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null)
            .apply {
                visitCode()
                visitVarInsn(Opcodes.ALOAD, 0)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
                visitInsn(Opcodes.RETURN)
                visitMaxs(1, 1)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun concreteSource(name: String): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL, name, null, "SourceBase", null)
        writer
            .visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null)
            .apply {
                visitCode()
                visitVarInsn(Opcodes.ALOAD, 0)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "SourceBase", "<init>", "()V", false)
                visitInsn(Opcodes.RETURN)
                visitMaxs(1, 1)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun dexStyleFunction(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(
            Opcodes.V1_8,
            Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL,
            "a",
            null,
            "java/lang/Object",
            arrayOf("kotlin/jvm/functions/Function2"),
        )
        writer
            .visitMethod(
                Opcodes.ACC_PUBLIC,
                "invoke",
                "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
                null,
                null,
            ).apply {
                visitCode()
                visitInsn(Opcodes.ACONST_NULL)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(1, 3)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }

    private fun verifierFixture(): ByteArray {
        val writer = ClassWriter(0)
        writer.visit(
            Opcodes.V1_8,
            Opcodes.ACC_PUBLIC or Opcodes.ACC_FINAL,
            "VerifierFixture",
            null,
            "java/lang/Object",
            null,
        )
        writer
            .visitMethod(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
                "create",
                "(Z)Ljava/lang/Object;",
                null,
                null,
            ).apply {
                val construct = org.objectweb.asm.Label()
                visitCode()
                visitVarInsn(Opcodes.ILOAD, 0)
                visitJumpInsn(Opcodes.IFEQ, construct)
                visitInsn(Opcodes.ACONST_NULL)
                visitInsn(Opcodes.ARETURN)
                visitLabel(construct)
                visitTypeInsn(Opcodes.NEW, "a")
                visitVarInsn(Opcodes.ASTORE, 1)
                visitVarInsn(Opcodes.ALOAD, 1)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
                visitVarInsn(Opcodes.ALOAD, 1)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(1, 2)
                visitEnd()
            }
        writer
            .visitMethod(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
                "createHolder",
                "()Ljava/lang/Object;",
                null,
                null,
            ).apply {
                visitCode()
                visitTypeInsn(Opcodes.NEW, "java/lang/Object")
                visitInsn(Opcodes.DUP)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
                visitVarInsn(Opcodes.ASTORE, 0)
                visitVarInsn(Opcodes.ALOAD, 0)
                visitInsn(Opcodes.ICONST_1)
                visitFieldInsn(Opcodes.PUTFIELD, "j", "value", "I")
                visitVarInsn(Opcodes.ALOAD, 0)
                visitInsn(Opcodes.ARETURN)
                visitMaxs(2, 1)
                visitEnd()
            }
        writer
            .visitMethod(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
                "callFunction",
                "()Ljava/lang/Object;",
                null,
                null,
            ).apply {
                visitCode()
                visitTypeInsn(Opcodes.NEW, "java/lang/Object")
                visitInsn(Opcodes.DUP)
                visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false)
                visitInsn(Opcodes.ACONST_NULL)
                visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    "kotlin/jvm/functions/Function1",
                    "invoke",
                    "(Ljava/lang/Object;)Ljava/lang/Object;",
                    true,
                )
                visitInsn(Opcodes.ARETURN)
                visitMaxs(2, 0)
                visitEnd()
            }
        writer
            .visitMethod(
                Opcodes.ACC_PUBLIC or Opcodes.ACC_STATIC,
                "createSources",
                "()[LSourceBase;",
                null,
                null,
            ).apply {
                visitCode()
                visitInsn(Opcodes.ICONST_2)
                visitTypeInsn(Opcodes.ANEWARRAY, "SourceBase")
                repeat(2) { index ->
                    visitInsn(Opcodes.DUP)
                    visitInsn(if (index == 0) Opcodes.ICONST_0 else Opcodes.ICONST_1)
                    visitTypeInsn(Opcodes.NEW, "SourceBase")
                    visitInsn(Opcodes.DUP)
                    visitMethodInsn(Opcodes.INVOKESPECIAL, "SourceBase", "<init>", "()V", false)
                    visitInsn(Opcodes.AASTORE)
                }
                visitInsn(Opcodes.ARETURN)
                visitMaxs(5, 0)
                visitEnd()
            }
        writer.visitEnd()
        return writer.toByteArray()
    }
}
