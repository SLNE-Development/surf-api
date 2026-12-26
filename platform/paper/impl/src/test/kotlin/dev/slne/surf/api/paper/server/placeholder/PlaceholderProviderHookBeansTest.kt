package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.paper.placeholder.ManualPlaceholderExpansion
import dev.slne.surf.api.paper.placeholder.SurfPlaceholderHook
import dev.slne.surf.api.spring.PluginPresence
import org.springframework.beans.factory.getBean
import org.springframework.beans.factory.getBeansOfType
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner
import org.springframework.core.type.filter.AssignableTypeFilter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaceholderProviderHookBeansTest {

    @Test
    fun `no provider hook exists without a placeholder plugin`() {
        assertEquals(emptySet(), providerNames(installed = emptySet()))
    }

    @Test
    fun `each installed placeholder plugin has its own hook`() {
        assertEquals(setOf("PlaceholderAPI"), providerNames(installed = setOf("PlaceholderAPI")))
        assertEquals(
            setOf("MiniPlaceholders"),
            providerNames(installed = setOf("MiniPlaceholders")),
        )
        assertEquals(
            setOf("PlaceholderAPI", "MiniPlaceholders"),
            providerNames(installed = setOf("PlaceholderAPI", "MiniPlaceholders")),
        )
    }

    @Test
    fun `a MiniPlaceholders older than 3 gets no hook`() {
        val classLoader = javaClass.classLoader

        assertTrue(scanFindsMiniPlaceholdersHook(classLoader))
        assertFalse(scanFindsMiniPlaceholdersHook(WithoutResolverApi(classLoader)))
    }

    @Test
    fun `the presence of a parent context decides the condition`() {
        AnnotationConfigApplicationContext().use { parent ->
            parent.beanFactory.registerSingleton(
                PluginPresence.BEAN_NAME,
                PluginPresence { name -> name == "MiniPlaceholders" },
            )
            parent.refresh()

            AnnotationConfigApplicationContext().use { context ->
                context.parent = parent
                registerHookBeans(context)
                context.refresh()

                assertEquals(setOf("MiniPlaceholders"), providerNames(context))
            }
        }
    }

    @Test
    fun `an expansion registers without the classes of any placeholder plugin`() {
        val loader = WithoutProviderPlugins(javaClass.classLoader)
        val hook = loader.loadClass(SurfPlaceholderHookImpl::class.java.name)
            .declaredConstructors
            .single()
            .newInstance(emptyList<Any>()) as SurfPlaceholderHook
        val expansion = ManualPlaceholderExpansion(
            identifier = "manual",
            placeholder = emptyList(),
            author = "author",
            version = "1.0",
        )

        hook.register(expansion)
        hook.unregister(expansion)

        for (type in listOf(PlaceholderApiHook::class, MiniPlaceholdersHook::class)) {
            val provider = loader.loadClass(type.java.name)

            assertTrue(provider.declaredMethods.isNotEmpty())
            provider.getDeclaredConstructor().newInstance()
        }
    }

    /**
     * Scans as a plugin's context does, with MiniPlaceholders installed.
     */
    private fun scanFindsMiniPlaceholdersHook(classLoader: ClassLoader): Boolean {
        val hook = MiniPlaceholdersHook::class.java

        AnnotationConfigApplicationContext().use { context ->
            context.classLoader = classLoader
            context.beanFactory.registerSingleton(
                PluginPresence.BEAN_NAME,
                PluginPresence { name -> name == "MiniPlaceholders" },
            )

            val scanner = ClassPathBeanDefinitionScanner(context, false)
            scanner.addIncludeFilter(AssignableTypeFilter(hook))
            scanner.scan(hook.packageName)

            return context.beanDefinitionNames.any { name ->
                context.getBeanDefinition(name).beanClassName == hook.name
            }
        }
    }

    private fun providerNames(installed: Set<String>): Set<String> {
        AnnotationConfigApplicationContext().use { context ->
            context.beanFactory.registerSingleton(
                PluginPresence.BEAN_NAME,
                PluginPresence { name -> name in installed },
            )
            registerHookBeans(context)
            context.refresh()

            return providerNames(context)
        }
    }

    private fun providerNames(context: AnnotationConfigApplicationContext): Set<String> {
        context.getBean<SurfPlaceholderHookImpl>()

        return context.getBeansOfType<PlaceholderProviderHook>()
            .values
            .mapTo(HashSet()) { it.pluginName }
    }

    private fun registerHookBeans(context: AnnotationConfigApplicationContext) {
        context.register(
            SurfPlaceholderHookImpl::class.java,
            PlaceholderApiHook::class.java,
            MiniPlaceholdersHook::class.java,
        )
    }

    /**
     * Hides the resolver types that MiniPlaceholders added in 3.0.
     */
    private class WithoutResolverApi(parent: ClassLoader) : ClassLoader(parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (name.startsWith("io.github.miniplaceholders.api.resolver.")) {
                throw ClassNotFoundException(name)
            }

            return super.loadClass(name, resolve)
        }
    }

    /**
     * Refuses the placeholder plugins' classes and defines surf-api's placeholder implementation
     * itself, so that its references resolve through this loader.
     */
    private class WithoutProviderPlugins(parent: ClassLoader) : ClassLoader(parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (REFUSED_PACKAGES.any(name::startsWith)) throw ClassNotFoundException(name)
            if (!name.startsWith(REDEFINED_PACKAGE)) return super.loadClass(name, resolve)

            return synchronized(getClassLoadingLock(name)) {
                findLoadedClass(name) ?: define(name)
            }
        }

        private fun define(name: String): Class<*> {
            val path = name.replace('.', '/') + ".class"
            val bytes = checkNotNull(parent.getResourceAsStream(path)) { "$path is missing" }
                .use { it.readBytes() }

            return defineClass(name, bytes, 0, bytes.size)
        }

        private companion object {
            const val REDEFINED_PACKAGE = "dev.slne.surf.api.paper.server.placeholder."
            val REFUSED_PACKAGES = listOf("me.clip.", "io.github.miniplaceholders.")
        }
    }
}
