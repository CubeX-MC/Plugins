package org.cubexmc.ecobalancer.commands

import org.bukkit.command.Command
import org.bukkit.command.CommandExecutor
import org.bukkit.command.CommandSender
import org.cubexmc.ecobalancer.EcoBalancer

class CheckPlayerCommand(private val plugin: EcoBalancer, private val help: EcoCommandHelp) : CommandExecutor {
    override fun onCommand(sender: CommandSender, command: Command, s: String, args: Array<String>): Boolean {
        if (args.isEmpty()) {
            help.sendUsage(sender, "checkplayer")
        } else {
            plugin.checkPlayer(sender, args[0])
        }
        return true
    }
}
