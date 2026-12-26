# surf-api-command-impl

The runtime of the Brigadier command DSL of `surf-api-command-api`. Everything in it is
`@InternalSurfApi`, and no platform runtime bundles it yet.

- `CommandCompiler` builds the Brigadier nodes for the commands of one owner, for the source type of
  a platform. Permissions and requirements guard each node and its suggestions. A raw node is added
  as it is.
- `CommandPlatform` is what a platform answers for those nodes, and `CommandInvoker` runs their
  executors.
- `CommandOwner` is who a set of commands belongs to, a plugin or surf-api itself: its name and the
  scope that its commands run in.

It compiles against Brigadier 1.3.10 and ships none. `check` runs the tests a second time against
Velocity's fork of Brigadier (`velocityBrigadierTest`), so use only members that both have.
