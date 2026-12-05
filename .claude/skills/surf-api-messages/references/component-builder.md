# The component builder in full

`messages/builder/SurfComponentBuilder.kt`, `messages/CommonComponents.kt`, `messages/adventure/`.
"Component" here always means Adventure's text `Component`.

## Entry points

| Call | Returns |
| --- | --- |
| `buildText { }` | `TextComponent` - the one you want |
| `SurfComponentBuilder { }` | `TextComponent`, identical (`buildText` just forwards) |
| `SurfComponentBuilder()` / `SurfComponentBuilder.builder()` | the mutable `SurfComponentBuilder` |
| `audience.sendText { }` | `Unit`, builds and sends |
| `audience.sendActionBar { }` | `Unit`, one-shot action bar (no repetition) |

`SurfComponentBuilder` is an abstract class with an `internal` constructor, marked
`@ApiStatus.NonExtendable`, and implements `ComponentLike`, so it can be passed anywhere a component
is expected without calling `build()`. The implementation (`SurfComponentBuilderImpl`) is `internal`
and delegates every abstract call to a wrapped `TextComponent.Builder`; `build()` is
`delegate.asComponent() as TextComponent`.

Every member that takes a block is `inline` and final. It builds its blocks into components and
passes them to a non-inline overload: `append(block)` is `append(SurfComponentBuilder(block))`. A
block can therefore call suspending functions whenever the caller can.

## Appending

```kotlin
append(component: Component)                 // and ComponentLike, Iterable<ComponentLike>,
append(builder: ComponentBuilder<*, *>)      // vararg Component, vararg ComponentLike
append(block: SurfComponentBuilder.() -> Unit)          // nested builder, inline
appendNewline()
appendNewline(amount: Int)
appendNewline(block: SurfComponentBuilder.() -> Unit)   // newline, then the block, inline
appendSpace()
```

## Text and colour

```kotlin
text(text: String,    color: TextColor? = null, vararg decoration: TextDecoration)
text(boolean: Boolean, color: TextColor? = null, vararg decoration: TextDecoration)
text(char: Char,       color: TextColor? = null, vararg decoration: TextDecoration)
text(number: Number,   color: TextColor? = null, vararg decoration: TextDecoration)
appendText(text: String, color: TextColor? = null)
appendText(text: String, color: TextColor? = null, block: TextComponent.Builder.() -> Unit)
ellipsis(color: TextColor? = SPACER)                     // "..."
translatable(key: String, color: TextColor? = Colors.WHITE, vararg decoration: TextDecoration)
```

`text(number)` dispatches on the runtime type: `Double`, `Float`, `Int` and `Long` go to the matching
Adventure overload, anything else through `toString()`.

The colour vocabulary is a set of plain members. Each name has the same four overloads (`String`,
`Boolean`, `Char`, `Number`) plus `vararg decoration: TextDecoration`, and delegates to
`colored(value, color, vararg decoration)`, which takes any `TextColor`:

- Surf: `primary`, `secondary`, `info`, `success`, `warning`, `error`, `note`, `variableKey`,
  `variableValue`, `spacer`, `darkSpacer`
- Minecraft: `black`, `darkBlue`, `darkGreen`, `darkAqua`, `darkRed`, `darkPurple`, `gold`, `gray`,
  `darkGray`, `blue`, `green`, `aqua`, `red`, `lightPurple`, `yellow`, `white`

Message parts, all plain (non-inline) members:

```kotlin
keyValue(key: String, value: String)    // also Boolean, Char, Number: "key: value"
appendEmDash()                          // " — " in SPACER, spaces included
appendEnDash()                          // "–" in SPACER, no spaces
```

`keyValue` colours the key `VARIABLE_KEY`, the `": "` separator `SPACER` and the value
`VARIABLE_VALUE`.

Inside a builder block, `error` shadows `kotlin.error`.

Prefix helpers, one family per status colour (`info`, `success`, `warning`, `error`):

```kotlin
appendInfoPrefix()
appendNewInfoPrefixedLine(amount: Int = 1)
appendNewInfoPrefixedLine(block: SurfComponentBuilder.() -> Unit)   // inline
```

## Style

The Adventure builder surface is mirrored one-for-one and returns `SurfComponentBuilder`:
`color`, `colorIfAbsent`, `decorate(decoration)`, `decorate(vararg)`, `decoration(decoration, flag)`,
`decoration(decoration, state)`, `decorationIfAbsent`, `decorations(map)`, `decorations(set, flag)`,
`font(Key?)`, `hoverEvent(HoverEventSource<*>?)`, `insertion(String?)`, `mergeStyle` (three
overloads), `resetStyle`, `style(Style)`, `style(Consumer<Style.Builder>)`, `shadowColor(ARGBLike?)`,
`shadowColorIfAbsent`, `mapChildren`, `mapChildrenDeep`, `applicableApply`, `apply`, `applyDeep`,
`content()`, `content(String)`, `children()`.

Style applies to the builder, i.e. to the component being built - not retroactively to children that
already carry their own colour. That is why `renderHeader` in the pagination renderer does
`append(title.colorIfAbsent(Colors.PRIMARY))`.

## Clicks and callbacks

```kotlin
clickOpensUrl(url: String)
clickRunsCommand(command: String)
clickSuggestsCommand(command: String)
clickCopiesToClipboard(value: String)
clickEvent(event: ClickEvent<*>?)
clickCallback(callback: ClickCallback<Audience>)
clickCallbackWithOptions { }
```

The same four `click*` helpers also exist as extensions on any Adventure
`ComponentBuilder<C, B>` in `messages/adventure/component-extension.kt`.

For a typed or permission-gated callback (`messages/adventure/callback-extension.kt`):

```kotlin
builder.clickCallbackTyped<Player> { player -> /* ... */ }

builder.clickCallbackTypedWithOptions<Player> {
    requiresPermissionOrElse("surf.admin") { audience ->
        audience.sendText { appendErrorPrefix(); error("Keine Rechte.") }
    }
    callback { player -> /* ... */ }
    options {
        uses(1)
        lifetime(5.minutes)   // Kotlin Duration overload added by this file
    }
}
```

`ClickCallbackWithOptionsBuilder` builds nothing if `callback` was never set - it returns an empty
callback. `requiresPermission(p)` without an else branch silently does nothing on failure.

## `CommonComponents`

Constants: `ELLIPSIS` (`...`), `MAP_SEPARATOR` (` -> `, SPACER), `TIME_SEPARATOR` (` : `, SPACER),
`EM_DASH` (`—`, SPACER), `DISCORD_LINK` (clickable `discord.gg/castcrafter`), `DISCONNECT_HEADER`,
`RETRY_LATER_FOOTER`, `ISSUE_FOOTER`. All German, all `@JvmField`.

Disconnect and kick screens - `renderKickDisconnectMessage` and `renderDisconnectMessage` take the
message as a `Component` or as an inline `SurfComponentBuilder` block, and the footer as a
component, a block or an `issue: Boolean` that picks `ISSUE_FOOTER` or `RETRY_LATER_FOOTER`. The
builder's `appendKickDisconnectMessage` and `appendDisconnectMessage` render the same layout into
the builder itself:

```kotlin
buildText {
    appendKickDisconnectMessage(
        messageRenderer = { error("Du wurdest gekickt.") },
        footerRenderer = { appendDisconnectFooterTryAgainLater(issue = false) },
    )
}
```

Collections, maps and durations - as builder calls or as free extensions:

```kotlin
// builder
appendCollection(collection) { text(it) }
appendCollectionNewLine(collection, linePrefix = Colors.PREFIX) { text(it) }
appendMap(map, keyFormatter = { text(it) }, valueFormatter = { text(it) },
          linePrefix = Colors.PREFIX, keyValueSeparator = CommonComponents.MAP_SEPARATOR)
appendTime(duration, showSeconds = true, shortForms = false,
           separator = CommonComponents.TIME_SEPARATOR, timeColor = Colors.VARIABLE_VALUE)

// extensions
iterable.joinToComponent { text(it) }                        // ", " separated, SPACER comma
iterable.joinToComponentNewLine(linePrefix) { text(it) }     // one per line, "— " bullet
map.joinToComponent(keyFormatter, valueFormatter)            // one per line, key -> value
```

Every collection and map formatter has a non-inline overload that takes components that are
already formatted: `formatCollection(List<Component>)`,
`formatCollectionNewLine(List<Component>, linePrefix)` and
`formatMap(List<Pair<Component, Component>>, linePrefix, keyValueSeparator)`. The lambda forms map
their input and call these.

Both newline forms emit the separator *before the first element as well*, so the output opens with a
newline, the prefix and `— `. `joinToComponent` on a map applies `colorIfAbsent(VARIABLE_KEY)` to
every key and `colorIfAbsent(VARIABLE_VALUE)` to every value.

`formatTime` walks centuries, decades, years, days, hours, minutes and seconds, skipping every unit
whose value is 0, and writes German singular/plural (`1 Tag` / `2 Tage`) or short forms
(`Jh`, `Jz`, `J`, `d`, `h`, `m`, `s`) when `shortForms = true`.

## Free functions and Audience extensions

`messages/adventure/component-extension.kt`: `text(content/number/boolean/char/any, color = null)`
as top-level constructors, and `Component.plain()` (`PlainTextComponentSerializer`, loses all
styling - measurement and logging only).

`messages/adventure/audience-extension.kt`: `sendText { }`, `sendActionBar { }`, `openBook { }`,
`showBossBar { }`, `playSound { }`, `playSound(useSelfEmitter) { }`, `showTitle { }`, plus
`uuidOrNull()` / `uuid()`, `nameOrNull()` / `name()`, `displayNameOrNull()` / `displayName()`,
`testPermission(permission): TriState` and `hasPermission(permission): Boolean`. The non-`OrNull`
forms throw via `error(...)` when the pointer is absent, so prefer the nullable ones for arbitrary
audiences (the console has no UUID).

`messages/adventure/pointered-extensions.kt` replaces Adventure's `Optional`-returning
`Pointered.get` with a nullable `getPointer(pointer): T?`.

Other DSL builders in the same package, each with its own `@DslMarker`:

| Function | Builds |
| --- | --- |
| `title { title { } ; subtitle { } ; times { fadeIn(20); stay(100); fadeOut(40) } }` | `Title`. Times take ticks (`Long`), a `java.time.Duration` or a Kotlin `Duration` |
| `book { title { }; author { }; page { } }` | `Book` |
| `bossBar { }` | `BossBar` |
| `sound { }` | `Sound` |
| `resourcePackInfo { }`, `resourcePackRequest { pack { }; prompt { } }`, `addingResourcePackRequest(vararg infos)` | resource pack requests |
| `key(string)`, `key(namespace, value)`, `String.toKey()`, `Key.asMinimal()` | `Key` |
| `pointer<V>(key)`, `identity(uuid)` | pointers and identities |

`Title(block)`, `Book(block)`, `BossBar(block)` and `Sound(block)` are capitalised aliases for the
lowercase functions.

## Translations

`SurfMessageBundle(bundleClazz, pathToBundle, dataFolder, classLoader = bundleClazz.classLoader)`
copies the bundled `.properties` files into the data folder, fills in keys the operator's copy is
missing, and registers everything with Adventure's `GlobalTranslator`:

```kotlin
object MyMessages {
    private const val BUNDLE = "messages.MyBundle"
    private val bundle = SurfMessageBundle(javaClass, BUNDLE, plugin.dataPath).apply { load() }

    fun message(@PropertyKey(resourceBundle = BUNDLE) key: String, vararg params: Component) =
        bundle.getMessage(key, *params)
}
```

`getMessage(key, vararg params)` is just `Component.translatable(key, *params)`; `get` is the same as
an operator and `lazyMessage` wraps it in a `Supplier`. The translation happens client-side or in
`GlobalTranslator`, so the bundle must be loaded before any component reaches a player.

`pathToBundle` is annotated `@BundlePath` (pattern `^[a-zA-Z0-9_]+(\.[a-zA-Z0-9_]+)*$`) - dots, not
slashes. `@NoLowercase` in the same file marks parameters that must start with a capital, used by
`appendDisconnectMessage`.

For `pathToBundle = "messages.MyBundle"` the classpath holds `messages/MyBundle.properties` and
`messages/MyBundle_<locale>.properties` per translation, for example `MyBundle_de.properties` or
`MyBundle_de_DE.properties`. `load()` mirrors that layout in the data folder: it copies a bundled
file that is missing there, adds the keys a data-folder file lacks (existing values stay), and
registers the data-folder files under the locale of their file names, in UTF-8. Only file names
whose suffix is a locale from `Locale.getAvailableLocales()` count, in the data folder as on the
classpath; an operator can add `MyBundle_fr.properties` there. The unsuffixed `MyBundle.properties`
is the required fallback: without it, a locale with no exact or language-only file renders the raw
key.

A file that cannot be read or is malformed makes `load()` throw an `IllegalStateException` naming
it. The translation source is named after the owner's package and `pathToBundle`, so a repeated
`load()` replaces the earlier registration and equally named bundles of other plugins coexist.

## Storage

`surf-api-serialization-api`'s `adventure/` holds kotlinx-serialization serializers for `Component`, `TextColor`,
`TextDecoration`, `ShadowColor`, `Key`, `Book`, `BossBar`, `Sound`, `Sound.Stop`, `Title` and
`ResourcePackInfo`. `AdventureComponentSerializer` encodes
`GsonComponentSerializer.gson().serialize(value.compact())` - version-independent JSON, the right
choice for a database or a config. The config layer's own `Component` serializer
(`ComponentSerializer` in surf-api-config-api) stores MiniMessage strings through the Surf instance instead, so a
component written by the config layer must be readable as MiniMessage.
