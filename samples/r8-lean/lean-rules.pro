# The lean install (quartz/CLIENT.md › Lean Android install): the app installs its own kinds at
# startup, so the registry's default install of every module is folded away.
-assumevalues class com.vitorpamplona.quartz.kinds.KindAutoInstall {
    public static boolean installsAllKinds() return false;
}
