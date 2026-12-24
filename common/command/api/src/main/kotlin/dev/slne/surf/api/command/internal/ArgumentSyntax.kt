package dev.slne.surf.api.command.internal

import com.mojang.brigadier.arguments.ArgumentType
import dev.slne.surf.api.shared.api.util.InternalSurfApi

/**
 * What the client and Brigadier's parser see of an argument.
 *
 * @property key identifies the parser; two arguments with the same key cannot be told apart in a
 *   command line
 * @property isGreedy whether the argument reads the rest of the line
 * @property needsExecutor whether the value can only be read against the executor, which
 *   suggestions do not see
 * @property createType creates the Brigadier type, anew for every compilation, because a native
 *   type can hold the registries of one data pack load
 */
@InternalSurfApi
class ArgumentSyntax<T : Any>(
    val key: String,
    val isGreedy: Boolean,
    val needsExecutor: Boolean,
    val createType: () -> ArgumentType<T>,
)
