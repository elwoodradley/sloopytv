Desktop stand-ins for the few Android and androidx.tv APIs the shared screens call. Each keeps the
Android package and name so the app's source compiles here unchanged, and implements only what
that source uses. Not a general Android emulation layer: add to a shim only when a shared file
needs it.
