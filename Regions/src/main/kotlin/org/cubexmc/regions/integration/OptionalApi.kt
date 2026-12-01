package org.cubexmc.regions.integration

import java.lang.invoke.MethodType
import java.lang.reflect.Method

/**
 * 反射调用可选插件（Lands 等）的 API：按方法名、参数个数**和参数类型**挑重载。
 *
 * 以前两份本地副本里，工会提供方只看名字和个数就调用第一个匹配的方法；
 * `Class.getMethods()` 的顺序没有保证，遇到 `Land.getArea(String)` / `getArea(Location)`
 * 这种同名同参数个数的重载时，可能挑错方法、抛 `IllegalArgumentException` 后静默返回 null。
 * 现在统一在这里先比对参数类型（基本类型按包装类比较）再调用。
 */
internal object OptionalApi {

    fun invoke(target: Any, methodName: String, vararg args: Any?): Any? =
        invokeMethod(target.javaClass.methods, target, methodName, args)

    fun invokeStatic(type: Class<*>, methodName: String, vararg args: Any?): Any? =
        invokeMethod(type.methods, null, methodName, args)

    fun stringValue(target: Any, methodName: String): String? =
        invoke(target, methodName)?.toString()

    /** 参数能否原样传给这组形参；null 只能传给引用类型。 */
    fun accepts(parameterTypes: Array<Class<*>>, args: Array<out Any?>): Boolean =
        parameterTypes.size == args.size && parameterTypes.indices.all { index ->
            val arg = args[index]
            val type = parameterTypes[index]
            if (arg == null) !type.isPrimitive else boxed(type).isInstance(arg)
        }

    private fun invokeMethod(methods: Array<Method>, target: Any?, methodName: String, args: Array<out Any?>): Any? {
        val method = methods.firstOrNull { candidate ->
            candidate.name.equals(methodName, ignoreCase = true) && accepts(candidate.parameterTypes, args)
        } ?: return null
        return try {
            method.invoke(target, *args)
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun boxed(type: Class<*>): Class<*> =
        if (type.isPrimitive) MethodType.methodType(type).wrap().returnType() else type
}
