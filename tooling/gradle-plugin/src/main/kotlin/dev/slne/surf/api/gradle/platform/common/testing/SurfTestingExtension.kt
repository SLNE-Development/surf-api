package dev.slne.surf.api.gradle.platform.common.testing

import dev.slne.surf.api.gradle.generated.Constants
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.property
import javax.inject.Inject

/**
 * Configures the default-on testing support.
 *
 * All toggles default to enabled; versions default to the values baked into the
 * plugin at build time. The surf-api dependencies mirrored onto the test classpath use the
 * version of the plugin; surf-core dependencies keep their dynamic `+` version.
 */
public open class SurfTestingExtension @Inject constructor(objects: ObjectFactory) {
    public val enabled: Property<Boolean> = objects.property<Boolean>().convention(true)

    public val useJUnitPlatform: Property<Boolean> = objects.property<Boolean>().convention(true)

    public val mockk: Property<Boolean> = objects.property<Boolean>().convention(true)
    public val lincheck: Property<Boolean> = objects.property<Boolean>().convention(true)
    public val minestomTesting: Property<Boolean> = objects.property<Boolean>().convention(true)

    public val junitVersion: Property<String> = objects.property<String>()
        .convention(Constants.TEST_JUNIT_VERSION)
    public val junitPlatformLauncherVersion: Property<String> = objects.property<String>()
        .convention(Constants.TEST_JUNIT_PLATFORM_LAUNCHER_VERSION)
    public val mockkVersion: Property<String> = objects.property<String>()
        .convention(Constants.TEST_MOCKK_VERSION)
    public val lincheckVersion: Property<String> = objects.property<String>()
        .convention(Constants.TEST_LINCHECK_VERSION)
    public val minestomTestingVersion: Property<String> = objects.property<String>()
        .convention(Constants.TEST_MINESTOM_TESTING_VERSION)
    public val coroutinesTestVersion: Property<String> = objects.property<String>()
        .convention(Constants.TEST_COROUTINES_VERSION)
}
