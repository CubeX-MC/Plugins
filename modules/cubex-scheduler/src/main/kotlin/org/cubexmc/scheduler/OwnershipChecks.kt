package org.cubexmc.scheduler

import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.entity.Entity
import java.lang.reflect.Method

/** Ownership checks stay runtime-selected to retain the Spigot 1.18.2 API baseline. */
internal object OwnershipChecks {
    private val entityMethod: Method? = method(Entity::class.java)
    private val locationMethod: Method? = method(Location::class.java)
    fun entity(entity: Entity): Boolean = check(entityMethod, entity)
    fun location(location: Location): Boolean = check(locationMethod, location)
    private fun check(method: Method?, argument: Any): Boolean =
        if (method != null) method.invoke(null, argument) == true
        else !CubexScheduler.detectFolia() && Bukkit.isPrimaryThread()
    private fun method(type: Class<*>): Method? = try {
        Bukkit::class.java.getMethod("isOwnedByCurrentRegion", type)
    } catch (_: NoSuchMethodException) { null }
}
