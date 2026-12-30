# surf-api-command-impl

The runtime of the Brigadier command DSL of `surf-api-command-api`. Everything in it is
`@InternalSurfApi`. The Paper, Velocity and Minestom runtimes bundle it, and the microservice
runtime depends on it.

- `OwnedCommandRegistry` is the `SurfCommandRegistry` of one owner. It collects commands while the
  owner starts. The platform calls `complete` once the enable has succeeded and offers the commands
  it returns, so a failed enable leaves none behind.
- `CommandLabels` rejects a label that another command on the same dispatcher has, and one that is
  empty or holds whitespace. A platform shares one instance between the registries of one
  dispatcher and says what the dispatcher tells labels apart by: Velocity, Minestom and the
  microservice runtime ignore their case. Minestom also names who holds a label outside these
  registries, the CommandAPI or Minestom itself.
- `CommandBeans` adds a registry to a plugin context as its `SurfCommandRegistry<S>` bean. It
  registers the `SurfCommand` beans of the plugin's own contexts and takes the target of a proxied
  bean.
- `CommandCompiler` builds the Brigadier nodes for the commands of one owner, for the source type of
  a platform. Permissions and requirements guard each node and its suggestions. The suggestion
  provider of a guarded argument checks them itself, because Paper replaces argument nodes by plain
  ones. A raw node is added as it is.
- `CommandPlatform` is what a platform answers for those nodes, and `CommandInvoker` runs their
  executors. Its `reply` decides who gets the answer of `sendReply`; the default sends it to the
  sender. Its `nodeCommand` returns the command that a node holds; Velocity wraps it there to name
  the plugin.
- `CommandExecution` is that invoker. It resolves the arguments and runs the executor in the scope
  of the owner, on the thread that owns the source, and turns failures into results, reports and
  log entries.
- `SuggestionRequests` holds the pending suggestion requests of each sender. The suggestion
  providers of an argument run in the scope of the owner. A node that is asked for another input of
  the same sender cancels them. A platform shares one instance between its compilers and calls
  `cancelAll` when a sender disconnects.
- `CommandOwner` is who a set of commands belongs to, a plugin or surf-api itself: its name and the
  scope that its commands run in.
- `CommandTranslations` holds the English texts of the translation keys that the DSL sends. A
  platform without Minecraft's language files renders a message with it for a sender that is no
  player, in `CommandPlatform.messageFor`. The microservice runtime renders every message
  with it.

It compiles against Brigadier 1.3.10 and ships none. `check` runs the tests a second time against
Velocity's fork of Brigadier (`velocityBrigadierTest`), so use only members that both have.

## Contract suite

The test fixtures hold `CommandContract`, the behaviour that every platform shows, as named cases
without a test framework. A platform implements `CommandContractHarness` and runs each case with
`CommandContract.run`. A harness names each `CommandContractFeature` that its platform lacks in
`missingFeatures`, with a reason; the cases that need one are reported as not offered. No two cases
use the same command label. `PlainBrigadierContractTest` runs the cases against plain Brigadier and
against Velocity's fork. The fixtures are not published; a platform module depends on them with
`testImplementation(testFixtures(projects.surfApiCommandImpl))`.
