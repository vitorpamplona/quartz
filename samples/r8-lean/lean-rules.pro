# The lean install (quartz/CLIENT.md › Lean Android install): the app installs its own kinds at
# startup, so the registry's default install of every module is folded away.
-assumevalues class com.vitorpamplona.quartz.kinds.KindAutoInstall {
    public static boolean installsAllKinds() return false;
}
# The sample sends no private zaps, so NostrSignerSync.sign drops its private-zap branch (NIP-04,
# NIP-44 and the shared-key cache) and refuses an unsigned private zap instead of signing it.
-assumevalues class com.vitorpamplona.quartz.nip01Core.signers.PrivateZapAutoSign {
    public static boolean signsPrivateZaps() return false;
}
