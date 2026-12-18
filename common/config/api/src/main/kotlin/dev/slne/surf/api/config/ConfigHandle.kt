package dev.slne.surf.api.config

import org.jetbrains.annotations.ApiStatus

/**
 * Gives access to one configuration file.
 *
 * A plugin gets a handle per [SurfConfig] class injected, or reads it statically through
 * [configHandle] and [surfConfig]; any other file is opened with [ConfigHandles.open]. Code keeps
 * the handle rather than the value, so it sees the value a [reload], [edit] or [update] installs.
 *
 * A handle loads its file on [load]. [value], [reload], [edit], [update] and [save] load it first
 * if that has not happened yet, so a lazy [SurfConfig] handle reads its file on the first access;
 * [close] never loads. A load that fails propagates its exception and leaves the handle unloaded;
 * the next access tries again.
 *
 * [edit], [update] and [save] check the value before they write it: they serialize it and read it
 * back, so its constraints and the post-processors of its class run as they do when the file is
 * read, and its serializers must be able to read what they just wrote. A value that fails the check
 * makes the call throw a [SerializationConfigException]; a file that cannot be written makes it
 * throw a [SaveConfigException]. In both cases the in-memory value and the file keep the state they
 * had before the call. Every failure a handle reports is a [ConfigException].
 *
 * Thread-safe: [load], [reload], [edit], [update], [save] and [close] run one at a time, so
 * concurrent first accesses read the file once. Once loaded, [value] takes no lock and returns the
 * instance the last load, [reload], [edit] or [update] installed. [edit] changes a copy, so a
 * reader never sees a change in progress.
 *
 * A closed handle keeps returning its last [value] and rejects every other operation; one closed
 * before it loaded rejects [value] as well. The handles of [SurfConfig] classes close with their
 * plugin's context.
 *
 * @param C the configuration class
 */
@ApiStatus.NonExtendable
interface ConfigHandle<C : Any> : AutoCloseable {

    /**
     * The current configuration; loads the file first if it is not loaded yet.
     *
     * @throws LoadConfigException if the file cannot be loaded
     * @throws SerializationConfigException if the file does not match [C]
     * @throws IllegalStateException if the handle was closed before it loaded
     */
    @get:Throws(LoadConfigException::class, SerializationConfigException::class)
    val value: C

    /**
     * Reads, migrates and writes back the file with its defaults if that has not happened yet;
     * otherwise returns the current value.
     *
     * @return the current value
     * @throws LoadConfigException if the file cannot be read, migrated or written
     * @throws SerializationConfigException if the file does not match [C]
     * @throws IllegalStateException if the handle is closed
     */
    @Throws(LoadConfigException::class, SerializationConfigException::class)
    fun load(): C

    /**
     * Reads the file into a candidate, applies pending migrations to it and installs it once
     * [validate] accepts it.
     *
     * The file is written only when a migration changed it. A file that holds no configuration,
     * such as an emptied one, keeps the current value, logs a warning and is left as it is.
     *
     * On a handle that has not loaded yet, the file is read, migrated and written back with its
     * defaults as by [load], and the result is installed once [validate] accepts it; when
     * [validate] throws, the handle stays unloaded.
     *
     * @param validate checks the candidate; when it throws, the exception propagates and nothing
     * is installed, and on a loaded handle the file stays unchanged as well
     * @return the installed value
     * @throws LoadConfigException if the file cannot be read or migrated, or if the handle is not
     * loaded yet and its file cannot be written
     * @throws SerializationConfigException if the file does not match [C]
     * @throws SaveConfigException if the handle is loaded and the migrated file cannot be written
     * @throws IllegalStateException if the handle is closed
     */
    @Throws(
        LoadConfigException::class,
        SerializationConfigException::class,
        SaveConfigException::class,
    )
    fun reload(validate: (C) -> Unit = {}): C

    /**
     * Applies [block] to a copy of the current value and saves the copy; for classes with mutable
     * properties.
     *
     * The copy replaces the current value once the file is written, so a reader that holds the
     * previous value keeps seeing it unchanged. It is made by serializing the current value and
     * reading it back, so state the file does not store is reset in it, and the call fails before
     * [block] runs if the current value cannot be read back.
     *
     * @param block changes the copy it receives; an exception it throws leaves value and file
     * unchanged and propagates
     * @throws SerializationConfigException if the changed copy violates a constraint or is refused
     * by a post-processor, or, on a handle that is not loaded yet, if the file does not match [C]
     * @throws SaveConfigException if the file cannot be written
     * @throws LoadConfigException if the handle is not loaded yet and its file cannot be loaded
     * @throws IllegalStateException if the handle is closed
     */
    @Throws(
        LoadConfigException::class,
        SerializationConfigException::class,
        SaveConfigException::class,
    )
    fun edit(block: C.() -> Unit)

    /**
     * Replaces the current value with the result of [transform] and saves it; for immutable
     * classes, such as a data class edited with `copy`.
     *
     * @param transform returns the new value for the current one
     * @return the new value
     * @throws SerializationConfigException if the new value violates a constraint or is refused by
     * a post-processor, or, on a handle that is not loaded yet, if the file does not match [C]
     * @throws SaveConfigException if the file cannot be written
     * @throws LoadConfigException if the handle is not loaded yet and its file cannot be loaded
     * @throws IllegalStateException if the handle is closed
     */
    @Throws(
        LoadConfigException::class,
        SerializationConfigException::class,
        SaveConfigException::class,
    )
    fun update(transform: (C) -> C): C

    /**
     * Writes the current value to the file.
     *
     * @throws SerializationConfigException if the value violates a constraint or is refused by a
     * post-processor, or, on a handle that is not loaded yet, if the file does not match [C]
     * @throws SaveConfigException if the file cannot be written
     * @throws LoadConfigException if the handle is not loaded yet and its file cannot be loaded
     * @throws IllegalStateException if the handle is closed
     */
    @Throws(
        LoadConfigException::class,
        SerializationConfigException::class,
        SaveConfigException::class,
    )
    fun save()

    /**
     * Closes the handle; closing it again does nothing.
     */
    override fun close()
}
