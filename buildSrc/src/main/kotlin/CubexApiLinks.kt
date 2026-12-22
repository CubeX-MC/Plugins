import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.Handle
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.Type
import java.io.Closeable
import java.io.File
import java.util.zip.ZipFile

/** 一条链接问题:插件类引用了目标服务端 API 里不存在(或类别变了)的类、字段或方法。 */
data class CubexApiLinkProblem(val reference: String, val reason: String, val usedBy: String)

/**
 * 目标服务端 API 的类索引,只读取链接期需要的形状。
 *
 * 按需解析:一份 paper-api 及其传递依赖有上万个类,插件实际只会碰到几百个。
 */
class CubexApiIndex(jars: Collection<File>) : Closeable {
    class Shape(
        val name: String,
        val isInterface: Boolean,
        val superName: String?,
        val interfaces: List<String>,
        val methods: Set<String>,
        val fields: Set<String>,
    )

    private val zips = jars.filter { it.isFile }.map(::ZipFile)
    private val shapes = HashMap<String, Shape?>()

    fun find(name: String): Shape? = shapes.getOrPut(name) { load(name) }

    private fun load(name: String): Shape? {
        val path = "$name.class"
        for (zip in zips) {
            val entry = zip.getEntry(path) ?: continue
            return zip.getInputStream(entry).use { read(it.readBytes()) }
        }
        if (!name.startsWith("java/")) return null
        return ClassLoader.getSystemResourceAsStream(path)?.use { read(it.readBytes()) }
    }

    override fun close() = zips.forEach(ZipFile::close)

    companion object {
        fun read(bytes: ByteArray): Shape {
            val reader = ClassReader(bytes)
            val methods = HashSet<String>()
            val fields = HashSet<String>()
            reader.accept(object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(access: Int, name: String, desc: String, sig: String?, ex: Array<out String>?): MethodVisitor? {
                    methods += name + desc
                    return null
                }

                override fun visitField(access: Int, name: String, desc: String, sig: String?, value: Any?): FieldVisitor? {
                    fields += "$name:$desc"
                    return null
                }
            }, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
            return Shape(
                reader.className,
                reader.access and Opcodes.ACC_INTERFACE != 0,
                reader.superName,
                reader.interfaces.toList(),
                methods,
                fields,
            )
        }
    }
}

/**
 * 编译期只针对最低 API,新版服务端删改 API 时只会在玩家触发到那一行时才炸。
 * 这里在构建期把"已编译的插件类"对着"目标版本的 API"重新链接一遍。
 *
 * 查不到的边界:反射字符串、CraftBukkit 对旧 api-version 插件做的字节码改写(见 [CubexCompat.rewritten])。
 */
class CubexApiLinker(private val api: CubexApiIndex) {
    private val problems = LinkedHashMap<String, CubexApiLinkProblem>()

    var checked: Int = 0
        private set

    fun check(classBytes: ByteArray): CubexApiLinker = apply {
        val reader = ClassReader(classBytes)
        val owner = reader.className
        reader.accept(References(owner), ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    }

    fun problems(): List<CubexApiLinkProblem> = problems.values.sortedBy { it.reference }

    private fun report(reference: String, reason: String, usedBy: String) {
        problems.putIfAbsent(reference, CubexApiLinkProblem(reference, reason, usedBy))
    }

    private fun checkType(type: Type, usedBy: String) {
        when (type.sort) {
            Type.ARRAY -> checkType(type.elementType, usedBy)
            Type.OBJECT -> checkClass(type.internalName, usedBy)
            Type.METHOD -> {
                checkType(type.returnType, usedBy)
                type.argumentTypes.forEach { checkType(it, usedBy) }
            }
        }
    }

    private fun checkClass(name: String, usedBy: String) {
        if (!CubexCompat.isServerApi(name)) return
        checked++
        if (api.find(name) == null) report("class $name", "类不存在", usedBy)
    }

    private fun checkField(owner: String, name: String, desc: String, usedBy: String) {
        if (!CubexCompat.isServerApi(owner)) return
        checked++
        val shape = api.find(owner) ?: return report("class $owner", "类不存在", usedBy)
        val found = search(shape) { "$name:$desc" in it.fields }
        if (found == Lookup.MISSING) report("field $owner.$name:$desc", "字段不存在", usedBy)
    }

    private fun checkMethod(owner: String, name: String, desc: String, viaInterface: Boolean, usedBy: String) {
        if (owner.startsWith("[") || !CubexCompat.isServerApi(owner)) return
        checked++
        val shape = api.find(owner) ?: return report("class $owner", "类不存在", usedBy)
        val reference = "method $owner.$name$desc"
        if (shape.isInterface != viaInterface) {
            val now = if (shape.isInterface) "接口" else "类"
            return report(reference, "所属类型已变成$now,调用指令不再匹配", usedBy)
        }
        val found = if (name == "<init>") {
            if (name + desc in shape.methods) Lookup.FOUND else Lookup.MISSING
        } else {
            search(shape) { name + desc in it.methods }
        }
        if (found == Lookup.MISSING) report(reference, "方法不存在", usedBy)
    }

    private enum class Lookup { FOUND, MISSING, UNKNOWN }

    /** 沿父类与接口查找;祖先不在索引里时返回 UNKNOWN,宁可漏报也不误报。 */
    private fun search(start: CubexApiIndex.Shape, matches: (CubexApiIndex.Shape) -> Boolean): Lookup {
        val pending = ArrayDeque(listOf(start))
        val visited = HashSet<String>()
        var unknown = false
        while (pending.isNotEmpty()) {
            val shape = pending.removeFirst()
            if (!visited.add(shape.name)) continue
            if (matches(shape)) return Lookup.FOUND
            val parents = shape.interfaces + listOfNotNull(shape.superName ?: "java/lang/Object".takeIf { shape.isInterface })
            for (parent in parents) {
                val resolved = api.find(parent)
                if (resolved == null) unknown = true else pending += resolved
            }
        }
        return if (unknown) Lookup.UNKNOWN else Lookup.MISSING
    }

    private inner class References(private val self: String) : ClassVisitor(Opcodes.ASM9) {
        override fun visit(version: Int, access: Int, name: String, sig: String?, superName: String?, interfaces: Array<out String>?) {
            superName?.let { checkClass(it, self) }
            interfaces?.forEach { checkClass(it, self) }
        }

        override fun visitField(access: Int, name: String, desc: String, sig: String?, value: Any?): FieldVisitor? {
            checkType(Type.getType(desc), self)
            return null
        }

        override fun visitMethod(access: Int, name: String, desc: String, sig: String?, ex: Array<out String>?): MethodVisitor {
            checkType(Type.getMethodType(desc), self)
            ex?.forEach { checkClass(it, self) }
            return Body(self)
        }
    }

    private inner class Body(private val self: String) : MethodVisitor(Opcodes.ASM9) {
        override fun visitTypeInsn(opcode: Int, type: String) = checkType(Type.getObjectType(type), self)

        override fun visitFieldInsn(opcode: Int, owner: String, name: String, desc: String) =
            checkField(owner, name, desc, self)

        override fun visitMethodInsn(opcode: Int, owner: String, name: String, desc: String, itf: Boolean) =
            checkMethod(owner, name, desc, itf, self)

        override fun visitLdcInsn(value: Any?) {
            if (value is Type) checkType(value, self)
        }

        override fun visitInvokeDynamicInsn(name: String, desc: String, bootstrap: Handle, vararg args: Any?) {
            args.forEach { argument ->
                when (argument) {
                    is Type -> checkType(argument, self)
                    is Handle -> checkHandle(argument)
                }
            }
        }

        override fun visitTryCatchBlock(start: org.objectweb.asm.Label?, end: org.objectweb.asm.Label?, handler: org.objectweb.asm.Label?, type: String?) {
            type?.let { checkClass(it, self) }
        }

        private fun checkHandle(handle: Handle) {
            if (handle.tag <= Opcodes.H_PUTSTATIC) checkField(handle.owner, handle.name, handle.desc, self)
            else checkMethod(handle.owner, handle.name, handle.desc, handle.isInterface, self)
        }
    }
}
