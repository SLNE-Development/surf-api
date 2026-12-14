package dev.slne.surf.api.minestom.command

import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class CommandApiBoundaryTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "dev.slne.surf.api.command.SurfCommandUtil",
            "dev.slne.surf.api.command.args.SuspendArgumentHelperKt",
            "dev.slne.surf.api.command.exception.CommandMessageFactory",
            "dev.slne.surf.api.command.exception.WrapperCommandExceptionComponent",
            "dev.jorel.commandapi.CommandAPI",
        ],
    )
    fun `types bound to the upstream CommandAPI are not on the Minestom classpath`(
        className: String,
    ) {
        assertFailsWith<ClassNotFoundException> { Class.forName(className) }
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "dev.slne.surf.api.command.CommandRegistrar",
            "dev.slne.surf.api.command.builder.CommandExceptionBuilder",
        ],
    )
    fun `types that name no CommandAPI type stay on the Minestom classpath`(className: String) {
        assertEquals(className, Class.forName(className).name)
    }
}
