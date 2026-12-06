package scopetest

import dev.slne.surf.api.velocity.plugin.SurfVelocityPlugin

/**
 * A plugin main class outside `dev.slne.surf.api`, whose package the root context does not scan.
 */
class ScopeTestPlugin : SurfVelocityPlugin()
