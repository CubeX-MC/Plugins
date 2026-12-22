import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.objectweb.asm.ClassWriter
import org.objectweb.asm.Opcodes
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CubexApiLinksTest {
    @TempDir
    lateinit var directory: File

    @Test
    fun `members inherited through interfaces and superclasses resolve`() {
        val api = api(
            type("org/bukkit/Named", itf = true) { method("getName", "()Ljava/lang/String;") },
            type("org/bukkit/Player", itf = true, interfaces = listOf("org/bukkit/Named")),
        )

        val linker = check(api) { call("org/bukkit/Player", "getName", "()Ljava/lang/String;", itf = true) }

        assertEquals(emptyList<CubexApiLinkProblem>(), linker.problems())
        assertTrue(linker.checked > 0)
    }

    @Test
    fun `removed classes methods and fields are each reported once`() {
        val api = api(type("org/bukkit/Player", itf = true))

        val problems = check(api) {
            call("org/bukkit/Player", "gone", "()V", itf = true)
            call("org/bukkit/Player", "gone", "()V", itf = true)
            call("org/bukkit/Removed", "any", "()V", itf = false)
            read("org/bukkit/Player", "LEGACY", "I")
        }.problems()

        assertEquals(
            listOf("class org/bukkit/Removed", "field org/bukkit/Player.LEGACY:I", "method org/bukkit/Player.gone()V"),
            problems.map { it.reference },
        )
    }

    @Test
    fun `class turned into interface is reported because the call instruction no longer matches`() {
        val api = api(type("org/bukkit/InventoryView", itf = true) { method("close", "()V") })

        val problems = check(api) { call("org/bukkit/InventoryView", "close", "()V", itf = false) }.problems()

        assertEquals(1, problems.size)
        assertTrue("接口" in problems.single().reason)
    }

    @Test
    fun `an unknown ancestor suppresses the report instead of guessing`() {
        val api = api(type("org/bukkit/Player", itf = true, interfaces = listOf("net/kyori/adventure/Audience")))

        assertEquals(
            emptyList<CubexApiLinkProblem>(),
            check(api) { call("org/bukkit/Player", "sendMessage", "()V", itf = true) }.problems(),
        )
    }

    @Test
    fun `required java follows the server version`() {
        assertEquals(17, CubexCompat.requiredJava("1.20.4"))
        assertEquals(21, CubexCompat.requiredJava("1.20.6"))
        assertEquals(21, CubexCompat.requiredJava("1.21.11-R0.1-SNAPSHOT"))
        assertEquals(25, CubexCompat.requiredJava("26.4.1.build.83-alpha"))
    }

    private fun check(api: File, body: org.objectweb.asm.MethodVisitor.() -> Unit): CubexApiLinker {
        val writer = ClassWriter(ClassWriter.COMPUTE_MAXS)
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "org/cubexmc/demo/Plugin", null, "java/lang/Object", null)
        writer.visitMethod(Opcodes.ACC_STATIC, "run", "()V", null, null).apply {
            visitCode()
            body()
            visitInsn(Opcodes.RETURN)
            visitMaxs(0, 0)
            visitEnd()
        }
        writer.visitEnd()
        return CubexApiIndex(listOf(api)).use { index -> CubexApiLinker(index).check(writer.toByteArray()) }
    }

    private fun org.objectweb.asm.MethodVisitor.call(owner: String, name: String, desc: String, itf: Boolean) {
        visitInsn(Opcodes.ACONST_NULL)
        visitMethodInsn(if (itf) Opcodes.INVOKEINTERFACE else Opcodes.INVOKEVIRTUAL, owner, name, desc, itf)
        if (!desc.endsWith("V")) visitInsn(Opcodes.POP)
    }

    private fun org.objectweb.asm.MethodVisitor.read(owner: String, name: String, desc: String) {
        visitFieldInsn(Opcodes.GETSTATIC, owner, name, desc)
        visitInsn(Opcodes.POP)
    }

    private fun ClassWriter.method(name: String, desc: String) {
        visitMethod(Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT, name, desc, null, null).visitEnd()
    }

    private fun type(
        name: String,
        itf: Boolean,
        interfaces: List<String> = emptyList(),
        members: ClassWriter.() -> Unit = {},
    ): Pair<String, ByteArray> {
        val writer = ClassWriter(0)
        val access = Opcodes.ACC_PUBLIC or Opcodes.ACC_ABSTRACT or if (itf) Opcodes.ACC_INTERFACE else Opcodes.ACC_SUPER
        writer.visit(Opcodes.V17, access, name, null, "java/lang/Object", interfaces.toTypedArray())
        writer.members()
        writer.visitEnd()
        return name to writer.toByteArray()
    }

    private fun api(vararg types: Pair<String, ByteArray>): File =
        directory.resolve("api.jar").also { file ->
            ZipOutputStream(file.outputStream()).use { zip ->
                types.forEach { (name, bytes) ->
                    zip.putNextEntry(ZipEntry("$name.class"))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }
}
