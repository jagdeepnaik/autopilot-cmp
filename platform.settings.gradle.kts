// The reusable platform's modules: the one list of core (and, later, foundation) modules. An app's own settings file
// applies it and then adds the app's layers. A platform release is a tag `platform-vX.Y.Z` (core/VERSION).
include(":core:common")
include(":core:ui")
include(":core:logger")
include(":core:network")
include(":core:persistence")
include(":core:notifications")
include(":core:transfer")
include(":core:testing-ui")
include(":core:shell")
