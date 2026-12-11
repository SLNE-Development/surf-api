package dev.slne.surf.api.minestom.dialog.builder

import dev.slne.surf.api.minestom.dialog.search.SearchDialogAction
import dev.slne.surf.api.minestom.dialog.search.SearchInput
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

/**
 * Nested dialog builder blocks must not reach the members of an enclosing builder. Kotlin enforces
 * that only for receivers marked with a `@DslMarker` annotation, so an unmarked builder silently
 * lets `base { type { } }` resolve `type` on the outer receiver.
 */
class DialogDslMarkerTest {

    @Test
    fun `every dialog builder carries the dialog DSL marker`() {
        val unmarked = dialogBuilders()
            .filterNot { builder -> builder.isAnnotationPresent(SurfDialogDsl::class.java) }
            .map { builder -> builder.name }

        assertTrue(unmarked.isEmpty(), "Builders without @SurfDialogDsl: $unmarked")
    }

    @Test
    fun `the nested builders are among the checked builders`() {
        val names = dialogBuilders().map { builder -> builder.simpleName }

        assertTrue(
            names.containsAll(
                listOf(
                    "TextInputBuilder",
                    "BooleanInputBuilder",
                    "NumberRangeInputBuilder",
                    "SingleOptionInputBuilder",
                    "PlainDialogMessageBuilder",
                    "ItemDialogMessageBuilder",
                    "DialogListTypeBuilder",
                    "DialogConfirmationTypeBuilder",
                    "DialogMultiActionTypeBuilder",
                    "ServerLinksTypeBuilder",
                ),
            ),
            "The nested builders were not found: $names",
        )
    }

    private fun dialogBuilders(): List<Class<*>> {
        return TOP_LEVEL_BUILDERS.flatMap { builder -> listOf(builder) + nestedClasses(builder) }
    }

    private fun nestedClasses(type: Class<*>): List<Class<*>> {
        return type.declaredClasses
            .filterNot { nested -> nested.simpleName == "Companion" }
            .flatMap { nested -> listOf(nested) + nestedClasses(nested) }
    }

    private companion object {
        val TOP_LEVEL_BUILDERS = listOf(
            DialogActionBuilder::class.java,
            DialogActionButtonBuilder::class.java,
            DialogBaseBuilder::class.java,
            DialogBodyBuilder::class.java,
            DialogEntryBuilder::class.java,
            DialogInputBuilder::class.java,
            DialogTypeBuilder::class.java,
            SearchDialogAction::class.java,
            SearchInput::class.java,
        )
    }
}
