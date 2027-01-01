package io.github.artcraftandroid.capcraft

/**
 * Compatibility application class for older manifests.
 *
 * The configured manifest uses [CapCraftApplication]. This alias intentionally shares the same
 * engine startup and composition-root services so the two historical shells cannot drift apart.
 */
class LunarLuminarApplication : CapCraftApplication()
