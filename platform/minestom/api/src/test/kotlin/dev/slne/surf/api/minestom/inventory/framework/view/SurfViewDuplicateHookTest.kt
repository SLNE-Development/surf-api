package dev.slne.surf.api.minestom.inventory.framework.view

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

class SurfViewDuplicateHookTest {

    @Test
    fun `a second onInit throws`() {
        val failure = assertFailsWith<IllegalStateException> {
            surfView("Menu") {
                onInit { }
                onInit { }
            }
        }

        assertContains(failure.message.orEmpty(), "onInit")
    }

    @Test
    fun `a second onOpen throws`() {
        val failure = assertFailsWith<IllegalStateException> {
            surfView("Menu") {
                onOpen { }
                onOpen { }
            }
        }

        assertContains(failure.message.orEmpty(), "onOpen")
    }

    @Test
    fun `a second onFirstRender throws`() {
        val failure = assertFailsWith<IllegalStateException> {
            surfView("Menu") {
                onFirstRender { }
                onFirstRender { }
            }
        }

        assertContains(failure.message.orEmpty(), "onFirstRender")
    }

    @Test
    fun `a second onClick throws`() {
        val failure = assertFailsWith<IllegalStateException> {
            surfView("Menu") {
                onClick { }
                onClick { }
            }
        }

        assertContains(failure.message.orEmpty(), "onClick")
    }

    @Test
    fun `a second onClose throws`() {
        val failure = assertFailsWith<IllegalStateException> {
            surfView("Menu") {
                onClose { }
                onClose { }
            }
        }

        assertContains(failure.message.orEmpty(), "onClose")
    }

    @Test
    fun `a second onUpdate throws`() {
        val failure = assertFailsWith<IllegalStateException> {
            surfView("Menu") {
                onUpdate { }
                onUpdate { }
            }
        }

        assertContains(failure.message.orEmpty(), "onUpdate")
    }

    @Test
    fun `a second containerDefaults throws`() {
        val failure = assertFailsWith<IllegalStateException> {
            surfView("Menu") {
                containerDefaults { }
                containerDefaults { }
            }
        }

        assertContains(failure.message.orEmpty(), "containerDefaults")
    }

    @Test
    fun `a second settings block throws`() {
        val failure = assertFailsWith<IllegalStateException> {
            surfView("Menu") {
                settings { }
                settings { }
            }
        }

        assertContains(failure.message.orEmpty(), "settings")
    }

    @Test
    fun `a second settings block of a paginated view throws`() {
        val failure = assertFailsWith<IllegalStateException> {
            paginatedSurfView("Menu") {
                settings { }
                settings { }
            }
        }

        assertContains(failure.message.orEmpty(), "settings")
    }

    @Test
    fun `a second hook of a paginated view throws`() {
        val failure = assertFailsWith<IllegalStateException> {
            paginatedSurfView("Menu") {
                onClose { }
                onClose { }
            }
        }

        assertContains(failure.message.orEmpty(), "onClose")
    }
}
