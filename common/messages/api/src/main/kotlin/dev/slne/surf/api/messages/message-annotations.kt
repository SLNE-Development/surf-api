package dev.slne.surf.api.messages

import org.intellij.lang.annotations.Pattern

@Pattern("^[a-zA-Z0-9_]+(\\.[a-zA-Z0-9_]+)*$")
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.TYPE)
annotation class BundlePath