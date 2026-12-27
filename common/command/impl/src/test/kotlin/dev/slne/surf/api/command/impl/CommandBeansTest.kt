package dev.slne.surf.api.command.impl

import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.CommandScope
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.SurfCommandRegistry
import dev.slne.surf.api.command.impl.registration.CommandBeans
import net.kyori.adventure.audience.Audience
import org.springframework.aop.framework.ProxyFactory
import org.springframework.aop.support.AopUtils
import org.springframework.beans.factory.UnsatisfiedDependencyException
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.beans.factory.getBean
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import kotlin.test.*

class CommandBeansTest {
    private val registry = registryOf("Shop")
    private val contexts = ArrayList<AnnotationConfigApplicationContext>()

    @AfterTest
    fun closeContexts() {
        for (context in contexts.asReversed()) {
            context.close()
        }
    }

    @Test
    fun `only the command beans of the given contexts are registered`() {
        val ancestor = contextOf { bean<HomeCommand>("home") }
        val context = contextOf(ancestor) {
            bean<WarpCommand>("warp")
            bean<Any>("plain")
        }

        CommandBeans.register(listOf(context), registry)

        assertEquals(listOf("warp"), registry.completedNames())
    }

    @Test
    fun `the command beans of every given context are registered`() {
        val bootstrap = contextOf { bean<HomeCommand>("home") }
        val context = contextOf(bootstrap) { bean<WarpCommand>("warp") }

        CommandBeans.register(listOf(bootstrap, context), registry)

        assertEquals(listOf("home", "warp"), registry.completedNames())
    }

    @Test
    fun `a duplicate label among the beans names both`() {
        val context = contextOf {
            bean<WarpCommand>("warp")
            bean<HomeCommand>("home")
            bean<TeleportCommand>("teleport")
        }

        val failure = assertFailsWith<CommandDefinitionException> {
            CommandBeans.register(listOf(context), registry)
        }

        assertEquals(
            "Command '/teleport': the label 'warp' of /teleport (bean teleport) is already " +
                    "taken by /warp (bean warp) of Shop",
            failure.message,
        )
    }

    @Test
    fun `a mistake in define names the command`() {
        val context = contextOf {
            bean<WarpCommand>("warp")
            bean<BrokenCommand>("broken")
        }

        val failure = assertFailsWith<CommandDefinitionException> {
            CommandBeans.register(listOf(context), registry)
        }

        assertContains(assertNotNull(failure.message), "/broken")
    }

    @Test
    fun `a command of another platform fails with the name of its bean`() {
        val context = contextOf {
            bean<WarpCommand>("warp")
            bean<ForeignCommand>("elsewhere")
        }

        val failure = assertFailsWith<IllegalStateException> {
            CommandBeans.register(listOf(context), registry)
        }

        assertEquals(
            "The command bean 'elsewhere' is a command for ${ForeignSender::class.java.name} " +
                    "and not for ${TestSender::class.java.name}.",
            failure.message,
        )
    }

    @Test
    fun `a command of every platform registers`() {
        val context = contextOf { bean<SharedCommand>("shared") }

        CommandBeans.register(listOf(context), registry)

        assertEquals(listOf("shared"), registry.completedNames())
    }

    @Test
    fun `a bean method declares the sender type of a command block`() {
        val context = contextOf { register(DeclaredBlockConfiguration::class.java) }

        CommandBeans.register(listOf(context), registry)

        assertEquals(listOf("ping"), registry.completedNames())
    }

    @Test
    fun `a command without a declared sender type fails with the name of its bean`() {
        val context = contextOf { register(UndeclaredBlockConfiguration::class.java) }

        val failure = assertFailsWith<IllegalStateException> {
            CommandBeans.register(listOf(context), registry)
        }

        assertEquals("The command bean 'ping' does not declare its sender type.", failure.message)
    }

    @Test
    fun `a command instance without a definition needs a sender type of its class`() {
        val context = contextOf {}
        context.beanFactory.registerSingleton("ping", emptyCommand("ping"))

        val failure = assertFailsWith<IllegalStateException> {
            CommandBeans.register(listOf(context), registry)
        }

        assertEquals("The command bean 'ping' does not declare its sender type.", failure.message)
    }

    @Test
    fun `a projected sender type of a generic command class counts as undeclared`() {
        val context = contextOf { register(ProjectedGenericConfiguration::class.java) }

        val failure = assertFailsWith<IllegalStateException> {
            CommandBeans.register(listOf(context), registry)
        }

        assertEquals("The command bean 'ping' does not declare its sender type.", failure.message)
    }

    @Test
    fun `a CGLIB proxy registers its target`() {
        val context = contextOf {
            proxyCommands(isClassProxy = true)
            bean<WarpCommand>("warp")
        }
        assertTrue(AopUtils.isCglibProxy(context.getBean("warp")))

        CommandBeans.register(listOf(context), registry)

        assertEquals(listOf("warp"), registry.completedNames())
    }

    @Test
    fun `a JDK proxy registers its target`() {
        val context = contextOf {
            proxyCommands(isClassProxy = false)
            bean<GreetCommand>("greet")
        }
        assertTrue(AopUtils.isJdkDynamicProxy(context.getBean("greet")))

        CommandBeans.register(listOf(context), registry)

        assertEquals(listOf("greet"), registry.completedNames())
    }

    @Test
    fun `the registry can be injected by its generic type`() {
        val context = contextOf {
            CommandBeans.define(this, registry)
            bean<RegistryUser>("setup")
        }

        assertSame(registry, context.getBean<RegistryUser>().registry)
    }

    @Test
    fun `the registry can be injected for the commands of every platform`() {
        val context = contextOf {
            CommandBeans.define(this, registry)
            bean<SharedRegistryUser>("setup")
        }

        assertSame(registry, context.getBean<SharedRegistryUser>().registry)
    }

    @Test
    fun `the registry is not injected for the sender type of another platform`() {
        assertFailsWith<UnsatisfiedDependencyException> {
            contextOf {
                CommandBeans.define(this, registry)
                bean<ForeignRegistryUser>("setup")
            }
        }
    }

    @Test
    fun `a context injects its own registry and not the one of its ancestor`() {
        val rootRegistry = registryOf("surf-api")
        val ancestor = contextOf { CommandBeans.define(this, rootRegistry) }
        val context = contextOf(ancestor) {
            CommandBeans.define(this, registry)
            bean<RegistryUser>("setup")
        }

        assertSame(registry, context.getBean<RegistryUser>().registry)
    }

    private fun contextOf(
        parent: AnnotationConfigApplicationContext? = null,
        configure: AnnotationConfigApplicationContext.() -> Unit,
    ): AnnotationConfigApplicationContext {
        val context = AnnotationConfigApplicationContext()
        contexts += context
        if (parent != null) {
            context.parent = parent
        }

        context.configure()
        context.refresh()

        return context
    }

    private inline fun <reified T : Any> AnnotationConfigApplicationContext.bean(name: String) {
        registerBeanDefinition(name, RootBeanDefinition(T::class.java))
    }

    /**
     * Wraps every command bean in a proxy, as an aspect such as `@Transactional` does.
     */
    private fun AnnotationConfigApplicationContext.proxyCommands(isClassProxy: Boolean) {
        val processor = object : BeanPostProcessor {
            override fun postProcessAfterInitialization(bean: Any, beanName: String): Any {
                if (bean !is SurfCommand<*>) return bean

                val factory = ProxyFactory(bean)
                factory.isProxyTargetClass = isClassProxy

                return factory.proxy
            }
        }
        beanFactory.addBeanPostProcessor(processor)
    }
}

internal class ForeignSender : Audience

internal class HomeCommand : SurfCommand<TestSender>("home") {
    override fun CommandScope<TestSender>.define() {
        executes {}
    }
}

internal class ForeignCommand : SurfCommand<ForeignSender>("elsewhere") {
    override fun CommandScope<ForeignSender>.define() {
        executes {}
    }
}

internal class SharedCommand : SurfCommand<Audience>("shared") {
    override fun CommandScope<Audience>.define() {
        executes {}
    }
}

internal class GenericCommand<S : Audience> : SurfCommand<S>("generic") {
    override fun CommandScope<S>.define() {
        executes {}
    }
}

internal class BrokenCommand : SurfCommand<TestSender>("broken") {
    override fun CommandScope<TestSender>.define() {}
}

internal interface Greeter {
    fun greet(): String
}

internal class GreetCommand : SurfCommand<TestSender>("greet"), Greeter {
    override fun greet(): String = "hello"

    override fun CommandScope<TestSender>.define() {
        executes {}
    }
}

@Configuration(proxyBeanMethods = false)
internal class DeclaredBlockConfiguration {
    @Bean
    fun ping(): SurfCommand<TestSender> = emptyCommand("ping")
}

@Configuration(proxyBeanMethods = false)
internal class UndeclaredBlockConfiguration {
    @Bean
    fun ping(): SurfCommand<*> = emptyCommand("ping")
}

@Configuration(proxyBeanMethods = false)
internal class ProjectedGenericConfiguration {
    @Bean
    fun ping(): GenericCommand<out Audience> = GenericCommand<ForeignSender>()
}

internal class RegistryUser(val registry: SurfCommandRegistry<TestSender>)

internal class SharedRegistryUser(val registry: SurfCommandRegistry<Audience>)

internal class ForeignRegistryUser(val registry: SurfCommandRegistry<ForeignSender>)
