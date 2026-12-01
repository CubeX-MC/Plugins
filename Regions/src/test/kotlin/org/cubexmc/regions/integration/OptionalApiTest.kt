package org.cubexmc.regions.integration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Lands 9.4.0 的 `Land` 同时有 `getArea(String)` 与 `getArea(Location)`；
 * 反射只按名字和参数个数挑方法时，会随 `getMethods()` 的顺序挑错重载并静默返回 null。
 */
class OptionalApiTest {

    @Suppress("unused")
    class FakeLand {
        fun getArea(location: java.net.URI): String = "by-location:$location"
        fun getArea(name: String): String = "by-name:$name"
        fun getEditLand(create: Boolean): String = "edit:$create"
        fun getArea(x: Int, y: Int, z: Int): String = "by-xyz:$x,$y,$z"
    }

    @Test
    fun `picks the overload whose parameter types fit the arguments`() {
        val land = FakeLand()

        assertEquals("by-name:arena", OptionalApi.invoke(land, "getArea", "arena"))
        assertEquals("by-location:x:y", OptionalApi.invoke(land, "getArea", java.net.URI("x:y")))
        assertEquals("by-xyz:1,2,3", OptionalApi.invoke(land, "getArea", 1, 2, 3))
    }

    @Test
    fun `primitive parameters are matched through their wrapper types`() {
        val land = FakeLand()

        assertEquals("edit:true", OptionalApi.invoke(land, "getEditLand", true))
        assertNull(OptionalApi.invoke(land, "getEditLand", "true"), "a String must not be passed to a boolean parameter")
        assertNull(OptionalApi.invoke(land, "getEditLand", null as Any?), "null cannot be passed to a primitive")
    }

    @Test
    fun `a missing method yields null instead of throwing`() {
        assertNull(OptionalApi.invoke(FakeLand(), "getNation"))
    }
}
