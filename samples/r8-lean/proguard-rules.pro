# The measurement's settings, not a lean install's: names stay readable in the dex, so
# tools/r8-lean/check.py can group classes by package. R8 writes what it removed to
# build/outputs/mapping/release/usage.txt (AGP's -printusage).
-dontobfuscate
-dontwarn **
