package dev.slne.surf.microservice.runtime.boot

import dev.slne.surf.api.command.impl.registration.CommandBeans
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.standalone.SurfApiStandaloneBootstrap
import dev.slne.surf.microservice.api.MicroserviceInfo
import dev.slne.surf.microservice.api.command.MicroserviceCommandSender
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandEndpoints
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandRegistrar
import dev.slne.surf.microservice.runtime.command.builtin.builtinCommands
import dev.slne.surf.microservice.runtime.command.console.MicroserviceConsoleListener
import dev.slne.surf.microservice.runtime.command.transport.MicroserviceCommandServer
import dev.slne.surf.microservice.runtime.command.transport.MicroserviceCommandSocket
import dev.slne.surf.microservice.runtime.health.MicroserviceHealth
import dev.slne.surf.microservice.runtime.lifecycle.MicroserviceShutdown
import dev.slne.surf.microservice.runtime.lifecycle.RuntimeComponentLifecycle
import dev.slne.surf.microservice.runtime.spark.MicroserviceSpark
import kotlinx.coroutines.CoroutineScope
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.SmartInitializingSingleton
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.health.registry.HealthContributorRegistry
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Bean
import kotlin.time.Duration.Companion.seconds

/**
 * Provides the runtime of a microservice that
 * [runMicroservice][dev.slne.surf.microservice.runtime.runMicroservice] started: the command
 * endpoints, the built-in commands, spark and the health checks.
 *
 * Every command bean is registered once all singletons exist, and the `MicroserviceCommandRegistry`
 * bean takes further commands until the endpoints start. spark starts before surf-api's hooks run;
 * the console and the command socket start after them and stop before them, so commands only run
 * while the application is enabled. Starting, they offer the registered commands and each built-in
 * whose labels none of these has. The health checks run every `HealthIndicator` bean.
 *
 * The configuration applies only when [MicroserviceShutdown] is a bean, which
 * [MicroserviceContextInitializer] registers and the application cannot. A [MicroserviceInfo] bean
 * on its own, as a test context registers it to enable the database and reliability modules, does
 * not start the runtime.
 */
@AutoConfiguration
@ConditionalOnBean(MicroserviceShutdown::class)
class MicroserviceAutoConfiguration {

    @Bean(HEALTH_BEAN)
    internal fun microserviceHealth(
        registry: ObjectProvider<HealthContributorRegistry>,
    ): MicroserviceHealth {
        return MicroserviceHealth({ registry.ifAvailable })
    }

    @Bean(SPARK_BEAN)
    internal fun microserviceSpark(info: MicroserviceInfo) = MicroserviceSpark(info.dataPath)

    @Bean(SPARK_LIFECYCLE_BEAN)
    internal fun microserviceSparkLifecycle(spark: MicroserviceSpark): RuntimeComponentLifecycle {
        return RuntimeComponentLifecycle(spark, SPARK_PHASE)
    }

    @Bean(COMMAND_REGISTRAR_BEAN)
    internal fun microserviceCommandRegistrar(
        info: MicroserviceInfo,
        scope: CoroutineScope,
    ): MicroserviceCommandRegistrar {
        return MicroserviceCommandRegistrar(CommandOwner(info.name, scope))
    }

    @Bean(COMMAND_REGISTRY_BEAN)
    internal fun microserviceCommandRegistry(
        commands: MicroserviceCommandRegistrar,
    ): OwnedCommandRegistry<MicroserviceCommandSender> {
        return commands.registry
    }

    @Bean(COMMAND_REGISTRATION_BEAN)
    internal fun microserviceCommandRegistration(
        context: ConfigurableApplicationContext,
        commands: MicroserviceCommandRegistrar,
    ): SmartInitializingSingleton {
        return SmartInitializingSingleton {
            CommandBeans.register(listOf(context), commands.registry)
        }
    }

    @Bean(COMMAND_ENDPOINTS_BEAN)
    internal fun microserviceCommandEndpoints(
        shutdown: MicroserviceShutdown,
        health: MicroserviceHealth,
        spark: MicroserviceSpark,
        commands: MicroserviceCommandRegistrar,
    ): RuntimeComponentLifecycle {
        val endpoints = MicroserviceCommandEndpoints(
            commands = commands,
            builtins = builtinCommands(health, spark, commands),
            server = MicroserviceCommandServer(
                commands = commands,
                requestShutdown = shutdown::request,
                socketPath = MicroserviceCommandSocket.resolvePath(),
                stopTimeout = COMMAND_STOP_TIMEOUT,
            ),
            console = MicroserviceConsoleListener(
                commands,
                shutdown::request,
                COMMAND_STOP_TIMEOUT,
            ),
        )

        return RuntimeComponentLifecycle(endpoints, COMMAND_ENDPOINTS_PHASE)
    }

    private companion object {
        const val HEALTH_BEAN = "microserviceHealth"
        const val SPARK_BEAN = "microserviceSpark"
        const val SPARK_LIFECYCLE_BEAN = "microserviceSparkLifecycle"
        const val COMMAND_REGISTRAR_BEAN = "microserviceCommandRegistrar"
        const val COMMAND_REGISTRY_BEAN = "microserviceCommandRegistry"
        const val COMMAND_REGISTRATION_BEAN = "microserviceCommandRegistration"
        const val COMMAND_ENDPOINTS_BEAN = "microserviceCommandEndpoints"
        const val SPARK_PHASE = SurfApiStandaloneBootstrap.LIFECYCLE_PHASE - 1000
        const val COMMAND_ENDPOINTS_PHASE = SurfApiStandaloneBootstrap.LIFECYCLE_PHASE + 1000
        val COMMAND_STOP_TIMEOUT = 5.seconds
    }
}
