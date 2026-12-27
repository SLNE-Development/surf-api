package dev.slne.surf.api.command.impl.registration

import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience
import org.springframework.aop.framework.AopProxyUtils
import org.springframework.aop.support.AopUtils
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.beans.factory.getBeanNamesForType
import org.springframework.beans.factory.support.BeanDefinitionRegistry
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.ResolvableType
import java.lang.reflect.WildcardType

/**
 * Connects an [OwnedCommandRegistry] to the Spring contexts of its owner.
 */
@InternalSurfApi
object CommandBeans {
    private const val REGISTRY_BEAN = "surfCommandRegistry"

    /**
     * Adds [registry] to [context] as its primary `SurfCommandRegistry<S>` bean, where `S` is the
     * sender type of the registry.
     */
    fun <S : Audience> define(context: BeanDefinitionRegistry, registry: OwnedCommandRegistry<S>) {
        val registryDefinition = RootBeanDefinition(OwnedCommandRegistry::class.java).apply {
            setTargetType(
                ResolvableType.forClassWithGenerics(
                    OwnedCommandRegistry::class.java,
                    registry.senderType,
                ),
            )
            setInstanceSupplier { registry }
            isPrimary = true
        }

        context.registerBeanDefinition(REGISTRY_BEAN, registryDefinition)
    }

    /**
     * Registers with [registry] the [SurfCommand] beans that [contexts] define themselves, never
     * those of their ancestors.
     *
     * A bean that is a proxy registers its singleton target.
     *
     * @throws CommandDefinitionException if a definition is wrong or a label is taken
     * @throws IllegalStateException if a command bean does not declare a sender type that
     *   [registry] takes, or after [OwnedCommandRegistry.complete]
     */
    @Throws(CommandDefinitionException::class)
    fun <S : Audience> register(
        contexts: List<ConfigurableApplicationContext>,
        registry: OwnedCommandRegistry<S>,
    ) {
        for (context in contexts) {
            val factory = context.beanFactory

            for (name in commandBeanNames(factory)) {
                registry.add(commandOf(factory, name, registry.senderType))
            }
        }
    }

    private fun commandBeanNames(factory: ConfigurableListableBeanFactory): Set<String> {
        val names = LinkedHashSet<String>()
        factory.getBeanNamesForType<SurfCommand<*>>().toCollection(names)
        factory.singletonNames.filterTo(names) { name ->
            isJdkProxyOfCommand(factory.getSingleton(name))
        }

        return names
    }

    private fun isJdkProxyOfCommand(bean: Any?): Boolean {
        return bean != null &&
                AopUtils.isJdkDynamicProxy(bean) &&
                AopProxyUtils.ultimateSingletonTarget(bean) is SurfCommand<*>
    }

    private fun <S : Audience> commandOf(
        factory: ConfigurableListableBeanFactory,
        name: String,
        senderType: Class<S>,
    ): NamedCommand<S> {
        val bean = factory.getBean(name)
        val command = AopProxyUtils.ultimateSingletonTarget(bean) as SurfCommand<*>

        val declared = declaredSenderType(ResolvableType.forClass(command.javaClass))
            ?: definedSenderType(factory, name)
        check(declared != null) { "The command bean '$name' does not declare its sender type." }
        check(declared.isAssignableFrom(senderType)) {
            "The command bean '$name' is a command for ${declared.name} and not for " +
                    "${senderType.name}."
        }

        @Suppress("UNCHECKED_CAST")
        return NamedCommand(command as SurfCommand<S>, origin = "bean $name")
    }

    private fun definedSenderType(
        factory: ConfigurableListableBeanFactory,
        name: String,
    ): Class<*>? {
        // The merged definition of a mere instance would be the one of an ancestor.
        if (!factory.containsBeanDefinition(name)) return null

        return declaredSenderType(factory.getMergedBeanDefinition(name).resolvableType)
    }

    /**
     * Returns the sender type that [type] gives [SurfCommand], or `null` if it leaves it open.
     *
     * A [type] with a wildcard argument counts as open, because Spring resolves a sender type that
     * is projected through a subclass to its bound.
     */
    private fun declaredSenderType(type: ResolvableType): Class<*>? {
        if (type.generics.any { generic -> generic.type is WildcardType }) return null

        val command = type.`as`(SurfCommand::class.java)
        if (command.hasUnresolvableGenerics()) return null

        return command.getGeneric(0).resolve()
    }
}
