# =============================================================================
# Keep rules Quartz contributes to every app that consumes it (wired through
# `optimization.consumerKeepRules` in build.gradle.kts, so these end up merged
# into the consumer's own R8 configuration).
#
# Scope them tightly. A rule here applies to the CONSUMER's whole program, so
# the `-keepnames class ** { *; }` that used to sit in this file pinned every
# name in every app that depends on Quartz — ours included — and blocked R8
# from optimizing any member anywhere (`-keepnames` is `-keep,allowshrinking`).
# Only list what breaks at runtime if the name changes.
# =============================================================================

-keepdirectories libs

# secp256k1's JNI layer resolves these from native code.
-keep class fr.acinq.secp256k1.** { *; }

# Nothing keeps libscrypt any more: quartz replaced it with a pure-Kotlin
# implementation and `:quartz:dependencies` shows no com.lambdaworks on any
# configuration. These rules are merged into the R8 config of EVERY app that
# depends on quartz, so a rule we do not need is noise in somebody else's build.

# No serializer keeps. Every wire format Quartz speaks is handled by code that
# names its fields as string literals: Kite (Event, Filter, Message, Command,
# Rumor, EventTemplate, TagArray), JsonMapperNip55 (IntentResult, Permission),
# and the kotlinx serializers everything else routes through. None of it reads
# a Kotlin constructor parameter name at runtime, so none of it has to survive R8.

# Quartz serialises enums by name (Enum.name out, Enum.valueOf in, which
# resolves that string against the static field name), so the
# constants of its own enums have to keep their names. Consumers that persist
# their OWN enums by name need the equivalent rule in their own configuration.
-keepclassmembers enum com.vitorpamplona.quartz.** {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# On Android, KindRegistry finds each Quartz module's KindModule through ServiceLoader
# (META-INF/services/com.vitorpamplona.quartz.kinds.KindModule). R8 rewrites that lookup into
# direct construction (KindModuleDiscovery.android.kt keeps the one call shape it rewrites); this
# keeps the no-argument constructors it calls either way.
-keep class * implements com.vitorpamplona.quartz.kinds.KindModule { public <init>(); }
