package dev.slne.surf.api.nats

import org.springframework.beans.factory.config.BeanDefinition
import org.springframework.beans.factory.support.BeanDefinitionRegistry
import org.springframework.beans.factory.support.BeanDefinitionRegistryPostProcessor

/**
 * Registers a service proxy for every generated service interface that a bean of the context asks
 * to have injected.
 *
 * [proxyDefinition] builds the definition of one proxy. A proxy is registered once per interface,
 * under [proxyBeanName], and never replaces a definition of the same name. [RequestedNatsServices]
 * decides which interfaces a bean asks for.
 *
 * An interface that a `@NatsService` bean of the context also implements is not proxied: the local
 * bean would win the injection, so calls would run locally, skipping other instances, JetStream and
 * `@NatsTransactional` handling. The refresh fails with an [IllegalStateException] instead. The
 * check sees a `@NatsService` bean by its declared class, so a `@Bean` method that declares the
 * interface or another supertype as its return type escapes it.
 *
 * Runs after the bean definitions of `@Bean` methods and imported configurations exist, because it
 * is not ordered and Spring invokes unordered registry post-processors last.
 */
internal class NatsServiceProxyRegistrar(
    classLoader: ClassLoader,
    private val proxyDefinition: (Class<*>) -> BeanDefinition,
) : BeanDefinitionRegistryPostProcessor {

    private val beanClasses = BeanClassResolver(classLoader)

    override fun postProcessBeanDefinitionRegistry(registry: BeanDefinitionRegistry) {
        val requesters = LinkedHashMap<Class<*>, String>()
        val serviceBeans = LinkedHashMap<String, Class<*>>()

        for (name in registry.beanDefinitionNames) {
            val beanClass = beanClasses.beanClassOf(registry, name) ?: continue

            if (NatsServiceBeans.isNatsService(beanClass)) {
                serviceBeans[name] = beanClass
            }

            val definition = registry.getBeanDefinition(name)
            val requested = RequestedNatsServices.requestedBy(
                beanClass = beanClass,
                beanName = name,
                includeConstructors = definition.factoryMethodName == null,
            )

            for (type in requested) {
                requesters.putIfAbsent(type, name)
            }
        }

        for ((type, requester) in requesters) {
            checkNoLocalService(type, requester, serviceBeans)

            val name = proxyBeanName(type)

            if (!registry.containsBeanDefinition(name)) {
                registry.registerBeanDefinition(name, proxyDefinition(type))
            }
        }
    }

    private fun checkNoLocalService(
        type: Class<*>,
        requester: String,
        serviceBeans: Map<String, Class<*>>,
    ) {
        val (serviceBeanName, serviceBeanClass) = serviceBeans.entries
            .firstOrNull { (_, beanClass) -> type.isAssignableFrom(beanClass) }
            ?: return

        error(
            "Bean '$requester' injects ${type.name}, which the @NatsService bean " +
                "'$serviceBeanName' (${serviceBeanClass.name}) and the NATS service proxy " +
                "'${proxyBeanName(type)}' both satisfy; inject ${serviceBeanClass.simpleName} " +
                "to use the local bean, or call NatsClient.service<${type.simpleName}>() for " +
                "the remote proxy",
        )
    }

    internal companion object {

        /**
         * Returns the bean name of the service proxy of [type].
         */
        fun proxyBeanName(type: Class<*>): String = "${type.name}#natsServiceProxy"
    }
}
