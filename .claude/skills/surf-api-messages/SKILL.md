---
name: surf-api-messages
description: Use when producing player-facing text in surf-api - building a chat message with buildText or sendText, reaching for a Colors constant or a prefix, adding a click or hover event, formatting a collection, map or Duration into a Component, parsing or writing MiniMessage through the configured instance, adding a MiniMessage tag, building a Pagination or SuspendPagination, sending a repeating action bar, converting text to small caps, measuring text in pixels, using Rarity, or deciding between the SurfComponentBuilder DSL and raw Adventure.
---

# surf-api messages and text

Every claim below comes from `common/messages/api/src/main/kotlin/dev/slne/surf/api/messages/`
(`adventure/`, `builder/`, `bundle/`, `pagination/`, `minimessage/`, `actionbar/`, `rarity/`),
`common/common/api/.../common/font/` and the implementations under `common/core/impl`. Read those files when in doubt; they are the only source of truth.

Text is its own module, `surf-api-messages-api`. You do not name it: every published coordinate
that carried these types re-exports it, so a build file depending on `surf-api-core`,
`surf-api-paper`, `surf-api-minestom`, `surf-api-velocity` or `surf-api-standalone` resolves them
unchanged.

## "Component" means two different things here

- **Adventure's `net.kyori.adventure.text.Component`** - an immutable text object. That is what this
  skill is about. When this file says *text component*, it means this.
- **Spring's `org.springframework.stereotype.Component`** - the annotation that makes a class a
  bean. Nothing to do with text. The `surf-api-components` skill covers beans; do not explain them
  from here.

When a file needs both, import the typealiases `dev.slne.surf.api.messages.AdventureComponent` and
`dev.slne.surf.api.spring.SpringComponent` instead of declaring an import alias.
`AdventureComponent` is the same type as Adventure's `Component`.

Text lives in `surf-api-messages-api`.

## Build text with `buildText`, send it with `sendText`

`SurfComponentBuilder` wraps Adventure's `TextComponent.Builder` and adds the Surf vocabulary -
the palette, the prefixes, collection and time formatting, click helpers. Two entry points:

```kotlin
import dev.slne.surf.api.messages.adventure.buildText
import dev.slne.surf.api.messages.adventure.sendText

// build a TextComponent: "Name: Steve"
val line = buildText {
    keyValue("Name", player.name)
}

// build and send in one step
audience.sendText {
    appendSuccessPrefix()
    success("Du hast ")
    variableValue(amount)
    success(" Münzen erhalten.")
}
```

`buildText { }` returns a `TextComponent`. `SurfComponentBuilder()` returns the builder itself when
you need to hand it around; `SurfComponentBuilder { }` is the same thing as `buildText { }`.
`build()` is just `asComponent()` on the wrapped Adventure builder, so the builder stays mutable and
can be built more than once.

The colour helpers are plain members of `SurfComponentBuilder` (`primary`, `secondary`, `info`,
`success`, `warning`, `error`, `note`, `variableKey`, `variableValue`, `spacer`, `darkSpacer`,
plus the sixteen Minecraft colours `black` … `white`). Each comes in `String`, `Boolean`, `Char`
and `Number` overloads with a trailing `vararg decoration: TextDecoration`; `colored(text, color)`
covers any other colour. Outside a builder, use `Colors.PRIMARY` and `Component.text(...)`.

Three members build the recurring parts of a message, so every plugin renders them alike:

| Member | Appends |
| --- | --- |
| `keyValue(key, value)` | `key` in variable-key colour, `": "` in spacer colour, `value` in variable-value colour; `value` takes `String`, `Boolean`, `Char` or `Number` |
| `appendEmDash()` | `" — "` (space, em dash, space) in spacer colour, between two parts of a sentence |
| `appendEnDash()` | `"–"` without spaces in spacer colour, for a range such as `1–5` |

`SurfComponentBuilder` is an abstract class that only surf-api implements. Its block members
(`append { }`, `appendNewline { }`, `appendNewInfoPrefixedLine { }`, `appendKickDisconnectMessage`,
…) are `inline`, so a block may call suspending functions whenever the caller can.

### When to use raw Adventure instead

Use the builder for anything a player reads: it keeps the palette and the prefix consistent. Drop to
raw Adventure for a shared constant (`Component.text(...)` in a `val`, as `CommonComponents` and
`Colors` do), for a component type the builder does not produce (`Component.keybind`,
`Component.selector` - `translatable` is on the builder), and in an API signature, where the
parameter should be `ComponentLike`: `SurfComponentBuilder` implements it, so a builder is accepted
wherever a component is. The platform APIs take both - `SidebarBuilder` has
`line(text: Component)` and `buildLine { }`.

Full builder surface, the Adventure DSLs (`title`, `book`, `bossBar`, `sound`, `resourcePackRequest`),
the audience and pointer extensions, `CommonComponents`, `SurfMessageBundle` and the kotlinx
serializers: `references/component-builder.md`.

## The palette

`Colors` is an interface whose companion object holds every constant, so they are all reached as
`Colors.PRIMARY`:

| Constant | Use for |
| --- | --- |
| `PRIMARY` `#3b92d1` | branded headings, titles |
| `SECONDARY` `#5b5b5b` | subtitles, de-emphasised text |
| `INFO` `#97B3F7` | neutral system information, not a reply to an action |
| `NOTE` `#6EA6D9` | supplemental tips next to a primary message |
| `SUCCESS` `#65ff64` | positive outcome of a user action, only |
| `WARNING` `#ffa64d` | caution before something can go wrong |
| `ERROR` `#ee3d51` | failures |
| `VARIABLE_KEY` / `VARIABLE_VALUE` | the two halves of `Key: value` |
| `SPACER` / `DARK_SPACER` | `-`, `...`, `/` and the `>>`, `\|` of a prefix |

`PREFIX` is `» | ` in `PREFIX_COLOR` (= `PRIMARY`); `INFO_PREFIX`, `SUCCESS_PREFIX`,
`WARNING_PREFIX` and `ERROR_PREFIX` are the same shape in their own colour. In a builder, use
`appendInfoPrefix()` / `appendSuccessPrefix()` / `appendWarningPrefix()` / `appendErrorPrefix()`, and
`appendNewInfoPrefixedLine { }` (and the three siblings) to start a new prefixed line.

## MiniMessage: one configured instance

`dev.slne.surf.api.messages.minimessage.miniMessage` - a top-level `val` delegating to
`SurfMiniMessageHolder.miniMessage()`. It is the **standard tag set plus** these:

| Tag | Effect |
| --- | --- |
| `<primary>` `<secondary>` `<info>` `<note>` `<success>` `<warning>` `<error>` `<variable_key>` `<variable_value>` `<spacer>` `<dark_spacer>` `<prefix_color>` | styling tag setting that `Colors` colour |
| `<prefix>` | self-closing, inserts `Colors.PREFIX`. Takes a type: `<prefix:info>`, `<prefix:success>`, `<prefix:warning>`, `<prefix:error>`. Any other value throws a parsing exception |
| `<small>` | modifying tag running `toSmallCaps()` over all text it wraps, nested tags included |

`stylingOnlyMiniMessage` (`SurfMiniMessageHolder.stylingOnlyMiniMessage()`) is the one restricted
variant. It resolves the standard colour, decoration, shadow colour, `<gradient>`, `<rainbow>`,
`<transition>`, `<pride>` and `<reset>` tags plus the Surf colour tags and `<small>`; every other
tag - `<click>`, `<hover>`, `<insert>`, `<font>`, `<prefix>`, `<newline>` - stays literal text
instead of failing.

**The rule for user-supplied input: never deserialize it with the full instance.** Everything the
standard tag set can do - `<click:run_command>`, `<hover>`, `<insert>` - is available to whatever
string you pass to `miniMessage.deserialize`. Config files are trusted (an operator wrote them).
`miniMessageArgument` in the command layer parses player input with the full instance by default;
pass `parser = stylingOnlyMiniMessage` for text players type, or keep the default only behind a
permission. To put untrusted text *into* a template, pass it as a component placeholder
(`miniMessage.deserialize(template, Placeholder.component("name", Component.text(raw)))`) or build the
whole thing with `buildText` and skip MiniMessage entirely.

Watch which instance you have: `MiniMessage.miniMessage()` is the vanilla instance, where the Surf
tags do not exist. Detail and the full tag list: `references/minimessage-and-fonts.md`.

## Pagination

Two parallel APIs under `messages/pagination/`, identical in shape:

- **`Pagination<T>`** - `render(content, page = 1): List<Component>` and
  `renderComponent(content, page = 1): Component` (joined with newlines). Everything is computed
  inline on the calling thread. Reach for this one by default.
- **`SuspendPagination<T>`** - the same two functions, `suspend`. Use it only when rendering a row
  has to suspend (a database or cache lookup per row). It renders inside
  `withContext(Dispatchers.Default + ...)` and `async`s the header, every row and the footer in
  parallel, so a row renderer must not touch main-thread-only game state. The default page
  buttons run their click work in the builder's `clickScope`, which is surf-api's runtime scope
  unless you assign the plugin's `CoroutineScope`.

```kotlin
val pagination = Pagination<ExampleData> {
    title { primary("Example Pagination") }
    rowRenderer { data, index ->
        listOf(
            buildText {
                append(CommonComponents.EM_DASH)
                appendSpace()
                variableValue(data.name)
                appendSpace()
                info("(${data.age})")
            }
        )
    }
}

sender.sendMessage(pagination.renderComponent(exampleDataList))
```

`title` and `rowRenderer` are required - the builder throws
`Title must be set before building` / `Row renderer must be set before building` at `build()`.
Defaults: `width = 33`, `indent = 2`, `resultsPerPage = 6`, the four German page buttons, and a
click event provider that re-sends the target page to the clicker. Page numbers are 1-based; an
out-of-range page renders the "Unbekannte Seite" line instead of throwing, and empty content renders
"Es wurden keine Ergebnisse gefunden."

Builder properties, custom renderers, overriding single parts of the frame, and the suspend variant's
pitfalls: `references/pagination.md`.

## Action bar

`ActionBarService` repeats one action bar for a `Duration`, recomputing the component every
`interval` (default `1.seconds`):

```kotlin
@Service
class TeleportCountdown(private val scope: CoroutineScope) {
    fun start(player: Player, secondsLeft: Int): Job =
        player.sendActionBar(scope = scope, duration = 10.seconds) {
            info("Teleport in ")
            variableValue(secondsLeft)
            info("s")
        }
}
```

`scope` is the owning plugin's scope: inject `CoroutineScope` into the bean, and the plugin context
hands it its own scope, which is cancelled after the plugin's disable hooks. The returned `Job` is
the only handle you get.

It **guarantees nothing about overlapping sends.** There is no per-audience registry: a second call
for the same audience starts a second job, both write to the same single action bar slot, and the
loser is whichever ticked first. Worse, a job that finishes normally with `fadeOut = false` sends
`Component.empty()` - clearing the *other* job's action bar too. If a feature can send twice, keep
the returned `Job` and `cancel()` it before starting the next one.

What it does guarantee: positive `duration` and `interval` (`require`); a throwing `computation` is
logged at most every 900 ms and that tick is skipped, the loop continues; with
`autoCancelPlayer = true` (the default) a player audience going offline ends the job as
`AUTO_CANCELLED`; `onFinish` runs exactly once with an `ActionBarFinishReason` of `COMPLETED`,
`AUTO_CANCELLED`, `CANCELLED` or `FAILED`; a cancelled job does **not** clear the bar.

For a single frame use `Audience.sendActionBar { }` from `messages/adventure/` - no scope, no
repetition. `references/actionbar-and-sidebar.md` has the full contract plus the sidebar, the
Paper consumer of this layer.

## Small caps, glyphs and fonts

- `CharSequence.toSmallCaps()` in `surf-api-common-api`'s `font/` maps every letter to the Unicode small-caps block via
  `lowercaseChar()` - so uppercase is folded in too and capitalisation is lost, whatever its KDoc
  claims. Digits, punctuation and non-Latin characters pass through; `s` and `x` have no small-caps
  code point and stay as themselves, so mixed text looks slightly uneven. This is **not** a font: it
  substitutes characters, works in vanilla clients, and survives serialization. The `<small>`
  MiniMessage tag is the same function and converts nested text as well.
- `builder.font(key: Key?)` is Adventure's font passthrough. It only matters with a resource pack: a
  custom font is how the inventory framework draws shift glyphs and row-aligned header text. No
  message in this layer sets a font.
- `DefaultFontInfo` (in `messages/`) is the chat-side width table - `pixelWidth(text)` sums
  `length + 1` per character over a hand-written 5px table. The pagination footer uses it to centre
  the navigation row. It is approximate and ASCII-only.
- `DefaultFontWidths`, `TextAlignmentMath` and `ShiftGlyphs` under
  `inventory/framework/internal/` are a *different*, measured table for inventory headers and are
  `@InternalSurfApi`. Do not use them for chat, and do not use `DefaultFontInfo` for an inventory
  header - the `surf-api-inventory` skill owns that side.

## Rarity

`messages/rarity/Rarity` is presentation only: six entries (`COMMON` … `MYTHIC`), each a German
`displayName` already coloured, and the enum implements `ComponentLike`, so
`buildText { append(rarity) }` works and `rarity.color` is there when you need the raw colour. It
carries no weight and does not implement `Weighted` - it is unused in the repository, and the
`Rarity` enums in the `RandomSelector` and `Weighted` doc comments are unrelated examples.

## Traps

| Trap | What actually happens |
| --- | --- |
| `error("...")` inside a builder block | resolves to the ERROR-coloured text helper, **not** `kotlin.error`. It appends text and returns normally. Use `throw IllegalStateException(...)` to fail inside a builder |
| building text off the main thread | safe - Adventure components are immutable and the builder is local. **Reading game state** while building is not. `SuspendPagination` renders on `Dispatchers.Default`, sidebar renderers run on a background dispatcher: switch with `withContext(dispatchers.entity(viewer))`, using the plugin's injected `PaperDispatchers`, before touching the world |
| `miniMessage.deserialize(playerInput)` | gives that player `<click:run_command>` and `<hover>`. Parse it with `stylingOnlyMiniMessage`, permission-gate it, or pass the text as a `Placeholder.component` |
| the wrong MiniMessage instance | `MiniMessage.miniMessage()` has no `<primary>`, `<prefix>` or `<small>`; `dev.slne.surf.api.messages.minimessage.miniMessage` has them |
| platform-specific serialization | `GsonComponentSerializer.gson()` (used by the kotlinx `AdventureComponentSerializer`) is portable. `Component.toNms()` is `PaperAdventure.asVanilla` and only exists inside a Paper NMS version module - see `surf-api-nms`. `PlainTextComponentSerializer` via `Component.plain()` loses all styling, so never round-trip through it |
| `joinToComponentNewLine` / `Map.joinToComponent` | prepend a newline **and** the line prefix before the *first* entry too, so the result starts on its own line |
| `appendTime` / `CommonComponents.formatTime` | German words, and omits any unit whose value is 0 - a 2-hour duration renders `2 Stunden`, not `0 Tage : 2 Stunden` |

## References

Read on demand, not up front:

- `references/component-builder.md` - the whole `SurfComponentBuilder` surface, `CommonComponents`,
  collection/map/time formatting, click callbacks with options, the Adventure DSLs, audience
  extensions, `SurfMessageBundle` and the kotlinx serializers.
- `references/pagination.md` - every builder property with its default, the renderer and
  click-provider interfaces, how to override one part of the frame, and the suspend variant in full.
- `references/minimessage-and-fonts.md` - the tag table with exact names, writing a new tag,
  untrusted input, small caps, and the two pixel-width tables.
- `references/actionbar-and-sidebar.md` - `ActionBarService` contract and finish reasons, and how
  the Paper sidebar consumes this layer.
