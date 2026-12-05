package dev.slne.surf.api.messages.bundle

import dev.slne.surf.api.messages.BundlePath
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.TranslatableComponent
import net.kyori.adventure.translation.GlobalTranslator
import net.kyori.adventure.translation.TranslationStore
import org.jetbrains.annotations.NonNls
import java.io.IOException
import java.io.InputStream
import java.nio.file.Path
import java.util.*
import java.util.function.Supplier
import kotlin.io.path.*

/**
 * A class for managing and loading message bundles used for translations in a plugin environment.
 *
 * This class provides functionality to:
 * - Load resource bundles from both the classpath and the plugin's data folder.
 * - Copy missing resource bundles from the classpath to the data folder.
 * - Update resource bundles in the data folder with missing keys from the bundled resources.
 * - Register all loaded bundles with the global Adventure translator.
 * - Provide utilities to fetch messages in a translatable format using keys.
 *
 * The [SurfMessageBundle] ensures that translations are updated and available for use across
 * the application by leveraging the Adventure library's translation capabilities.
 *
 * ### Bundle layout
 * For `pathToBundle = "messages.example"` the classpath holds `messages/example.properties` and one
 * `messages/example_<locale>.properties` per translation, for example `example_de.properties` or
 * `example_de_DE.properties`. The data folder mirrors that layout. [load] registers each file there
 * under the locale of its file name. Only locales from [Locale.getAvailableLocales] are recognized.
 *
 * The unsuffixed `example.properties` is the required fallback. Without it, a locale that has no
 * exact or language-only file renders the raw key.
 *
 * ### Optimal Usage Example
 * ```
 * // Create an object wrapper for the message bundle
 * object MessageBundleExample {
 *     // Define a constant for the bundle's base name
 *     private const val BUNDLE = "messages.ExampleBundle"
 *     private val bundle = SurfMessageBundle(javaClass, BUNDLE, plugin.dataPath).apply { load() }
 *
 *     // Retrieve a translatable message
 *     fun getMessage(@PropertyKey(resourceBundle = BUNDLE) key: String, vararg params: Component) = bundle.getMessage(key, *params)
 *
 *     // Retrieve a lazily-evaluated translatable message
 *     fun lazyMessage(@PropertyKey(resourceBundle = BUNDLE) key: String, vararg params: Component) = bundle.lazyMessage(key, *params)
 * }
 *
 * // Example usage
 * fun main() {
 *     val message = MessageBundleExample.getMessage("example.key")
 *     println(message)
 * }
 * ```
 * ### Basic Usage Example
 * ```
 * // Define the path to the message bundle
 * private const val BUNDLE = "messages.ExampleBundle"
 *
 * // Create an instance of SurfMessageBundle and load it
 * val bundle = SurfMessageBundle(javaClass, BUNDLE, plugin.dataPath).apply { load() }
 *
 * // Retrieve a translatable message
 * val message = bundle.getMessage("example.key")
 *
 * // Use the message in your application
 * println(message)
 * ```
 *
 * @property bundleClazz The class used to locate the resource bundles. Typically, this is the class
 * where the resource files are packaged or loaded.
 * @property pathToBundle The relative path to the base name of the resource bundle files, excluding
 * the file extension. For example, if the bundle is located at `messages/example.properties`, the
 * path would be `messages.example`.
 * @property dataFolder The directory where the plugin stores its data, including resource bundles.
 * This is used to store and manage localized message files.
 * @property classLoader The class loader used to load resource bundles from the classpath. Defaults
 * to the class loader of [bundleClazz].
 * @constructor Creates a new instance of [SurfMessageBundle].
 *
 * @param bundleClazz The class used for locating the resource bundles.
 * @param pathToBundle The relative path to the bundle files, excluding the file extension.
 * @param dataFolder The directory used for storing and managing resource bundles.
 * @param classLoader The class loader used to load bundled resources. Defaults to the class loader
 * of [bundleClazz].
 */
class SurfMessageBundle(
    val bundleClazz: Class<*>,
    val pathToBundle: @BundlePath @NonNls String,
    val dataFolder: Path,
    val classLoader: ClassLoader = bundleClazz.classLoader,
) {
    private val baseName = pathToBundle.substringAfterLast('.')
    private val resourceDirectory = pathToBundle.substringBeforeLast('.', "").replace('.', '/')
    private val resourcePrefix = if (resourceDirectory.isEmpty()) "" else "$resourceDirectory/"
    private val bundleFolder = dataFolder / resourceDirectory

    /**
     * The bundle file names this bundle recognizes, with the locale each one is registered under.
     * A file such as `<base>_gui.properties`, whose suffix is no available locale, belongs to
     * another bundle and is ignored.
     */
    private val localesByFileName: Map<String, Locale> by lazy {
        val locales = sequenceOf(Locale.ROOT) + Locale.getAvailableLocales()

        locales
            .map { Locale.of(it.language, it.country, it.variant) }
            .associateBy { fileName(it) }
    }

    /**
     * Loads and updates resource bundles from both the classpath and the data folder.
     * This method ensures that missing resource bundles and keys are added to the data folder,
     * and all bundles in the data folder are registered with the global translator.
     *
     * @throws IllegalStateException if a bundle file cannot be read or is malformed. The message
     * names the file.
     */
    fun load() {
        val bundledBundles = readBundledBundles()

        bundleFolder.createDirectories()

        for ((fileName, bundledBundle) in bundledBundles) {
            syncDataFolderFile(fileName, bundledBundle)
        }

        addBundlesToTranslator()
    }

    /**
     * Retrieves a translatable message as a [TranslatableComponent].
     *
     * @param key The key of the message in the resource bundle.
     * @param params Optional parameters to format the message.
     * @return The message as a translatable [TranslatableComponent].
     */
    fun getMessage(key: String, vararg params: Component): TranslatableComponent {
        return Component.translatable(key, *params)
    }

    /**
     * Retrieves a lazily-evaluated message supplier as a [TranslatableComponent].
     *
     * @param key The key of the message in the resource bundle.
     * @param params Optional parameters to format the message.
     * @return A [Supplier] that provides the message as a translatable [TranslatableComponent].
     */
    fun lazyMessage(key: String, vararg params: Component): Supplier<TranslatableComponent> {
        return Supplier { getMessage(key, *params) }
    }

    /**
     * Operator function for retrieving a translatable message as a [TranslatableComponent].
     *
     * @param key The key of the message in the resource bundle.
     * @param params Optional parameters to format the message.
     * @return The message as a translatable [TranslatableComponent].
     */
    operator fun get(key: String, vararg params: Component): TranslatableComponent {
        return getMessage(key, *params)
    }

    /**
     * Registers every bundle file in the data folder with the global translator, each under the
     * locale of its file name. The root file is the fallback for locales without a translation.
     *
     * The translation source is named after [bundleClazz]'s package and [pathToBundle], so a later
     * [load] of the same bundle replaces its earlier source and bundles of other owners keep
     * theirs.
     */
    private fun addBundlesToTranslator() {
        val store = TranslationStore.messageFormat(
            Key.key(
                "surf",
                "bundle/${bundleClazz.packageName.lowercase()}/${pathToBundle.lowercase()}",
            ),
        )

        store.defaultLocale(Locale.ROOT)

        for (file in bundleFolder.listDirectoryEntries("*.properties")) {
            if (!file.isRegularFile()) continue

            val locale = localesByFileName[file.name] ?: continue
            val bundle = readBundle(file.toString()) { file.inputStream() }

            try {
                store.registerAll(locale, bundle, true)
            } catch (e: IllegalArgumentException) {
                throw IllegalStateException("Invalid message bundle '$file'", e)
            }
        }

        val translator = GlobalTranslator.translator()
        translator.removeSource(store)
        translator.addSource(store)
    }

    /**
     * Copies a bundled file to the data folder, or adds the keys the data folder copy is missing.
     *
     * @param fileName The file name of the bundled file, relative to the bundle directory.
     * @param bundledBundle The bundled resource bundle.
     */
    private fun syncDataFolderFile(fileName: String, bundledBundle: ResourceBundle) {
        val target = bundleFolder / fileName

        if (target.notExists()) {
            writeBundle(target, bundledBundle.toMap(), comment = "Generated by SurfAPI")
            return
        }

        val dataFolderBundle = readBundle(target.toString()) { target.inputStream() }
        val missingKeys = bundledBundle.keySet() - dataFolderBundle.keySet()
        if (missingKeys.isEmpty()) return

        val missingEntries = missingKeys.associateWith { bundledBundle.getString(it) }
        writeBundle(target, dataFolderBundle.toMap() + missingEntries, comment = null)
    }

    private fun writeBundle(target: Path, entries: Map<String, String>, comment: String?) {
        val properties = Properties()
        properties.putAll(entries)

        target.bufferedWriter().use { properties.store(it, comment) }
    }

    /**
     * Reads the bundle files that exist on the classpath for the root locale and every available
     * locale.
     *
     * @return The bundles by file name, relative to the bundle directory.
     */
    private fun readBundledBundles(): Map<String, ResourceBundle> {
        val bundles = mutableMapOf<String, ResourceBundle>()

        for (fileName in localesByFileName.keys) {
            val resourceName = resourcePrefix + fileName
            val stream = classLoader.getResourceAsStream(resourceName) ?: continue

            bundles[fileName] = readBundle(resourceName) { stream }
        }

        return bundles
    }

    private fun readBundle(source: String, openStream: () -> InputStream): ResourceBundle {
        try {
            return openStream().use { PropertyResourceBundle(it) }
        } catch (e: IOException) {
            throw IllegalStateException("Cannot read message bundle '$source'", e)
        } catch (e: IllegalArgumentException) {
            throw IllegalStateException("Malformed message bundle '$source'", e)
        }
    }

    private fun fileName(locale: Locale): String {
        val localeName = listOf(locale.language, locale.country, locale.variant)
            .joinToString("_")
            .trimEnd('_')

        if (localeName.isEmpty()) {
            return "$baseName.properties"
        }

        return "${baseName}_$localeName.properties"
    }

    private fun ResourceBundle.toMap(): Map<String, String> {
        return keySet().associateWith { getString(it) }
    }
}
