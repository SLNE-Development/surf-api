package dev.slne.surf.api.gradle.platform.core

import dev.slne.surf.api.gradle.platform.common.CommonSurfExtension
import org.gradle.api.model.ObjectFactory
import org.gradle.kotlin.dsl.listProperty
import javax.inject.Inject

/**
 * Configuration shared by all surf platform plugins.
 *
 * surf-core is not added by this plugin. A project that uses it pins the version in its version
 * catalog and declares the dependency and the plugin dependency itself:
 * ```
 * # gradle/libs.versions.toml
 * [versions]
 * surf-core = "3.0.0"
 *
 * [libraries]
 * surf-core-api-paper = { module = "dev.slne.surf.core:surf-core-api-paper", version.ref = "surf-core" }
 * ```
 * ```
 * dependencies {
 *     compileOnly(libs.surf.core.api.paper)
 * }
 * ```
 */
open class CoreSurfExtension @Inject constructor(objects: ObjectFactory) :
    CommonSurfExtension(objects) {
    val authors = objects.listProperty<String>().convention(mutableListOf("SLNE Development"))
}
