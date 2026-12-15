package dev.slne.surf.api.minestom.command

import dev.slne.surf.api.minestom.command.argument.*
import dev.slne.surf.api.minestom.command.executor.CommandExecutable
import dev.slne.surf.api.minestom.command.executor.ExecutionInfo
import dev.slne.surf.api.minestom.command.executor.ExecutorDefinition
import dev.slne.surf.api.minestom.command.executor.ParsedArgument
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import kotlin.jvm.internal.Reflection
import kotlin.reflect.KAnnotatedElement
import kotlin.reflect.KFunction
import kotlin.reflect.KVisibility
import kotlin.reflect.full.declaredFunctions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pins the closed shape of the Minestom command model: consumers extend [CustomArgument] and
 * [ListArgument], and the compile model and the executor plumbing stay internal.
 */
class ClosedCommandModelTest {

    @Test
    fun `Argument has no constructor a consumer can call`() {
        val reachable = Argument::class.constructors.filter { constructor ->
            constructor.visibility in REACHABLE
        }

        assertEquals(emptyList(), reachable)
    }

    @Test
    fun `CustomArgument and ListArgument are the extension points`() {
        assertTrue(CustomArgument::class.isOpen, "CustomArgument is final")
        assertTrue(ListArgument::class.isOpen, "ListArgument is final")
    }

    @Test
    fun `Argument plumbing is not visible to consumers`() {
        val plumbing = setOf("kind", "rawType", "isGreedy", "listDelimiter", "stringify")
        val visible = Argument::class.members
            .filter { member -> member.name in plumbing && member.visibility in REACHABLE }
            .map { member -> member.name }

        assertEquals(emptyList(), visible)
    }

    @Test
    fun `the compile model is internal api`() {
        val unmarked = listOf(
            ArgumentKind::class,
            ArgumentDefinition::class,
            SuggestionMode::class,
            ParsedArgument::class,
        ).flatMap { type -> listOf(type) + type.nestedClasses }
            .filterNot { type -> type.isMarked() }
            .map { type -> type.qualifiedName }

        assertEquals(emptyList(), unmarked)
    }

    @Test
    fun `ExecutionInfo is a plain class with an internal constructor`() {
        val constructor = ExecutionInfo::class.constructors.single()

        assertFalse(ExecutionInfo::class.isData, "ExecutionInfo is a data class")
        assertTrue(constructor.isMarked(), "ExecutionInfo constructor is not internal api")
    }

    @Test
    fun `executor definitions are plain classes with internal constructors`() {
        val cases = ExecutorDefinition::class.sealedSubclasses
        val dataCases = cases.filter { case -> case.isData }
        val callable = cases.filterNot { case -> case.constructors.single().isMarked() }

        assertEquals(3, cases.size)
        assertEquals(emptyList(), dataCases)
        assertEquals(emptyList(), callable)
    }

    @Test
    fun `addExecutor is internal api`() {
        val addExecutor = CommandExecutable::class.declaredFunctions
            .single { function -> function.name == "addExecutor" }

        assertTrue(addExecutor.isMarked(), "addExecutor is not internal api")
    }

    @Test
    fun `executor functions are not inline`() {
        val facade = Class.forName("dev.slne.surf.api.minestom.command.dsl.ExecutorDslKt")
        val inline = Reflection.getOrCreateKotlinPackage(facade).members
            .filterIsInstance<KFunction<*>>()
            .filter { function -> function.isInline }
            .map { function -> function.name }
            .sorted()

        assertEquals(emptyList(), inline)
    }

    private fun KAnnotatedElement.isMarked(): Boolean {
        return annotations.any { marker -> marker.annotationClass == InternalSurfApi::class }
    }

    private companion object {
        val REACHABLE = setOf(KVisibility.PUBLIC, KVisibility.PROTECTED)
    }
}
