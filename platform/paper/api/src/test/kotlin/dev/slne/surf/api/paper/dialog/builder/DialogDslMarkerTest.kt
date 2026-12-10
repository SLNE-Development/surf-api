package dev.slne.surf.api.paper.dialog.builder

import dev.slne.surf.api.paper.dialog.search.SearchDialogAction
import dev.slne.surf.api.paper.dialog.search.SearchInput
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry
import org.junit.jupiter.api.Test
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.full.declaredFunctions
import kotlin.reflect.jvm.kotlinFunction
import kotlin.test.assertTrue

/**
 * Nested dialog builder blocks must not reach the members of an enclosing builder. Kotlin enforces
 * that only for receivers marked with a `@DslMarker` annotation, so an unmarked receiver silently
 * lets `base { type { } }` resolve `type` on the outer receiver.
 *
 * Two mechanisms carry the marker and each has its own test:
 * - every builder class is annotated with [SurfDialogDsl];
 * - the receiver of the `dialog { }`, `noticeDialog { }` and `showDialog { }` blocks is Paper's
 *   [DialogRegistryEntry.Builder], which cannot be annotated, so the marker sits on the function
 *   type of the block parameter. Kotlin keeps that type annotation in the class metadata, where
 *   kotlin-reflect reads it.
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

    @Test
    fun `every block that receives the registry entry builder carries the dialog DSL marker`() {
        val blocks = registryEntryBlockParameters()
        val unmarked = blocks
            .filterNot { (_, parameter) -> parameter.hasDialogMarker() }
            .map { (function, _) -> function.name }

        assertTrue(unmarked.isEmpty(), "Blocks without @SurfDialogDsl on the receiver: $unmarked")
    }

    @Test
    fun `the registry entry builder blocks of the factories are among the checked blocks`() {
        val names = registryEntryBlockParameters().map { (function, _) -> function.name }

        assertTrue(
            names.containsAll(listOf("dialog", "noticeDialog", "showDialog")),
            "The registry entry builder blocks were not found: $names",
        )
    }

    private fun registryEntryBlockParameters(): List<Pair<KFunction<*>, KParameter>> {
        val functions = FACTORY_CLASSES.flatMap { type -> type.factoryFunctions() }

        return functions.flatMap { function ->
            function.parameters
                .filter { parameter -> parameter.kind == KParameter.Kind.VALUE }
                .filter { parameter -> parameter.receiverIsRegistryEntryBuilder() }
                .map { parameter -> function to parameter }
        }
    }

    private fun Class<*>.factoryFunctions(): List<KFunction<*>> {
        return if (name.endsWith("Kt")) {
            declaredMethods.mapNotNull { method -> method.kotlinFunction }
        } else {
            kotlin.declaredFunctions.toList()
        }
    }

    private fun KParameter.receiverIsRegistryEntryBuilder(): Boolean {
        val receiver = type.arguments.firstOrNull()?.type?.classifier

        return receiver == DialogRegistryEntry.Builder::class
    }

    private fun KParameter.hasDialogMarker(): Boolean {
        return type.annotations.any { annotation -> annotation is SurfDialogDsl }
    }

    private fun dialogBuilders(): List<Class<*>> {
        return TOP_LEVEL_BUILDERS.flatMap { builder -> listOf(builder) + nestedClasses(builder) }
    }

    private fun nestedClasses(type: Class<*>): List<Class<*>> {
        return type.declaredClasses.flatMap { nested -> listOf(nested) + nestedClasses(nested) }
    }

    private companion object {
        val FACTORY_CLASSES = listOf(
            Class.forName("dev.slne.surf.api.paper.dialog.DialogBuilderKt"),
            Class.forName("dev.slne.surf.api.paper.dialog.CommonDialogsKt"),
            DialogActionBuilder::class.java,
        )

        val TOP_LEVEL_BUILDERS = listOf(
            DialogActionBuilder::class.java,
            DialogActionButtonBuilder::class.java,
            DialogBaseBuilder::class.java,
            DialogBodyBuilder::class.java,
            DialogInputBuilder::class.java,
            DialogTypeBuilder::class.java,
            SearchDialogAction::class.java,
            SearchInput::class.java,
        )
    }
}
