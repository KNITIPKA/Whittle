# Coil 3 is R8/ProGuard friendly and ships its own consumer rules.
# Keep Compose-related entry points are handled by the AndroidX consumer rules.
# Add any project-specific rules below.

# Let R8 widen access modifiers (private -> public where useful) so it can inline
# and merge more code. Nothing in this app reflects over private members, so this is
# safe and produces a smaller, faster-to-load dex.
-allowaccessmodification

# Flatten all obfuscated classes into a single package, shrinking the dex string pool.
-repackageclasses ''
