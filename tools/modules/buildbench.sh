#!/bin/bash
# Times one Gradle task: no change, then a public edit in a leaf file, then a private and a public
# edit in a core file (each edit is reverted). Used for the before/after table of
# quartz/plans/2026-12-12-modular-artifacts.md.
# usage: buildbench.sh <task> <leaf-file> <core-file>   ; prints seconds for: noop, leaf ABI edit, core non-ABI edit
cd "$(dirname "$0")/../.."
T=$1; LEAF=$2; CORE=$3
run(){ local s=$(date +%s.%N); ./gradlew $T -PwarningsAsErrors=false -q --console=plain >/dev/null 2>&1 || echo FAIL; echo "$(echo "$(date +%s.%N) - $s" | bc)"; }
# Untimed: compiles a reverted edit, so the next timing holds only its own edit.
settle(){ ./gradlew $T -PwarningsAsErrors=false -q >/dev/null 2>&1; }
settle
echo "noop $(run)"
cp $LEAF "${TMPDIR:-/tmp}/leaf.bak"; printf '\nfun benchLeafAbi%s(): Int = 1\n' $RANDOM >> $LEAF; echo "leaf-abi $(run)"; cp "${TMPDIR:-/tmp}/leaf.bak" $LEAF; settle
cp $CORE "${TMPDIR:-/tmp}/core.bak"; printf '\nprivate fun benchCoreBody%s(): Int = 2\n' $RANDOM >> $CORE; echo "core-private $(run)"; cp "${TMPDIR:-/tmp}/core.bak" $CORE; settle
cp $CORE "${TMPDIR:-/tmp}/core.bak"; printf '\nfun benchCoreAbi%s(): Int = 3\n' $RANDOM >> $CORE; echo "core-abi $(run)"; cp "${TMPDIR:-/tmp}/core.bak" $CORE; settle
