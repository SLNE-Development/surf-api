package dev.slne.surf.api.command

import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import net.kyori.adventure.audience.Audience

internal interface TestSender : Audience

internal fun integer(): CommandArgumentType<Audience, Int> {
    return nativeArgument("brigadier:integer") { IntegerArgumentType.integer() }
}

internal fun boolean(): CommandArgumentType<Audience, Boolean> {
    return nativeArgument("brigadier:bool") { BoolArgumentType.bool() }
}

internal fun word(): CommandArgumentType<Audience, String> {
    return nativeArgument("brigadier:string") { StringArgumentType.word() }
}

internal fun string(): CommandArgumentType<Audience, String> {
    return nativeArgument("brigadier:string") { StringArgumentType.string() }
}

internal fun greedyString(): CommandArgumentType<Audience, String> {
    return nativeArgument("brigadier:string", isGreedy = true) { StringArgumentType.greedyString() }
}

internal fun offlinePlayer(): CommandArgumentType<Audience, String> {
    return word().parse { name -> name }
}

internal fun choice(vararg choices: String): CommandArgumentType<Audience, String> {
    return word().restrictedTo(choices.toList())
}
