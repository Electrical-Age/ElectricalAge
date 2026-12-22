#!/bin/sh
# Checks the Lean 4 specs (FluidSpec: the fluid core; MnaSpec: the electrical solver) against the Java implementation:
# 1. Records hex vectors from a single JVM pass (unless --keep or --fast).
# 2. Builds all Lean proofs + `speccheck` + `limitercheck`, and runs the automated full-namespace axiom audit.
# 3. Compares Lean against Java via `speccheck` (and verifies `--control` catches mutated arithmetic).
#
# Usage:
#   spec/check.sh [--keep|--fast] [--suite=V|S|F|P|W|M|A] [--fluidcore-only]
#   --keep / --fast   reuse existing fluidcore/build/spec-vectors.txt without invoking Gradle
#   --suite=TAG       check only one suite (V=Limiter, S=Step, F=Flux, P=Split, W=WaterGasFast, M=MNA, A=AD)
#   --fluidcore-only  leave out the vectors that need the whole mod built: CoreStep's (`CoreStepSpecTest`), MNA's (`MnaSpecAuditTest`)
set -eu
cd "$(dirname "$0")"
spec=$(pwd)
root=$(cd .. && pwd)
out="$root/fluidcore/build"
vectors="$out/spec-vectors.txt"
mkdir -p "$out"

keep=0
suite_arg=""
whole_mod=1
for arg in "$@"; do
    case "$arg" in
        --keep|--fast) keep=1 ;;
        --suite=*) suite_arg="$arg" ;;
        --fluidcore-only) whole_mod=0 ;;
        *) echo "Unknown option: $arg" >&2; exit 2 ;;
    esac
done

if [ "$keep" -eq 0 ]; then
    echo "== recording spec vectors from Java (single JVM)"
    rm -f "$vectors"
    cd "$root"
    if ! FLUIDCORE_VECTORS="$vectors" FLUIDCORE_LOOPS=1 ./gradlew --no-daemon --console=plain :fluidcore:test --rerun \
            --tests 'mods.eln.fluidcore.SpecVectorTapTest' > "$out/spec-vectors.log" 2>&1; then
        tail -n 30 "$out/spec-vectors.log"
        echo "FAILED: Java vector tap (:fluidcore:test)"
        exit 1
    fi
    if [ "$whole_mod" -eq 1 ] && ! FLUIDCORE_VECTORS="$vectors" ./gradlew --no-daemon --console=plain :test --rerun \
            --tests mods.eln.sim.fluid.CoreStepSpecTest --tests mods.eln.sim.mna.MnaSpecAuditTest >> "$out/spec-vectors.log" 2>&1; then
        tail -n 30 "$out/spec-vectors.log"
        echo "FAILED: Java vector tap (:test)"
        exit 1
    fi
    cd "$spec"
fi

echo "== proofs & automated axiom audit"
if [ ! -f ".lake/packages/mathlib/.lake/build/lib/lean/Mathlib.olean" ]; then
    lake exe cache get > "$out/spec-cache.log" 2>&1
fi
if ! lake build FluidSpec MnaSpec limitercheck speccheck > "$out/spec-build.log" 2>&1; then
    grep -v "consider adding" "$out/spec-build.log" | tail -n 40
    echo "FAILED: the proofs or checker did not build"
    exit 1
fi
if grep -q "declaration uses .sorry." "$out/spec-build.log"; then
    echo "FAILED: an unfinished proof"
    exit 1
fi
if ! lake env lean FluidSpec/Audit.lean > "$out/spec-axioms.txt" 2>&1; then
    cat "$out/spec-axioms.txt"
    echo "FAILED: automated axiom audit"
    exit 1
fi
cat "$out/spec-axioms.txt"

echo "== Lean speccheck against Java vectors"
# shellcheck disable=SC2086
lake exe speccheck "$vectors" $suite_arg

echo "== control: mutated arithmetic must be caught"
# shellcheck disable=SC2086
if lake exe speccheck "$vectors" --control $suite_arg > "$out/spec-control.txt"; then
    cat "$out/spec-control.txt"
    echo "FAILED: the comparison did not notice the changed arithmetic"
    exit 1
fi
tail -n 1 "$out/spec-control.txt"
if ! tail -n 1 "$out/spec-control.txt" | grep -q "mismatches [1-9]"; then
    cat "$out/spec-control.txt"
    echo "FAILED: the control stopped for another reason"
    exit 1
fi
echo "spec: all checks passed"
