#!/usr/bin/env bash
# SPDX-License-Identifier: MIT
# Synthesize one design for an LFE5U-85 and place and route it with each seed.
#
# Usage: [SEEDS="1 2 3"] scripts/density/synth.sh <base|c|zcb|zcmp|early-zcmp>
#
# The work goes to build/synth/<model>/, the logs and run.txt (versions,
# commands, exit codes) to results/density/synth/<model>/, and one row per seed
# to results/density/synth.csv.

set -euo pipefail
cd "$(dirname "$0")/../.."
root=$PWD

model=${1:-}
case $model in
    base) params="variant=Forward cext=none" ;;
    c | zcb | zcmp) params="variant=Forward cext=$model" ;;
    early-zcmp) params="variant=EarlyBranch cext=zcmp" ;;
    *) echo "usage: synth.sh <base|c|zcb|zcmp|early-zcmp>" >&2; exit 2 ;;
esac
seeds=${SEEDS:-1 2 3}
tools=${OSS_CAD_SUITE:-$root/externals/oss-cad-suite}/bin
out=$root/build/synth/$model
save=$root/results/density/synth/$model
csv=$root/results/density/synth.csv

commit=$(git rev-parse HEAD)
[ -z "$(git status --porcelain -- . ':!results')" ] || commit=$commit-dirty

# a file of an earlier run must never pass for one of this run
rm -rf "$out" "$save"
mkdir -p "$out" "$save"
note() { printf '%s\n' "$*" | tee -a "$save/run.txt"; }

make -s -C 5-soc boot
sbt -batch "soc/runMain mycpu.soc.EmitSynth $out $params" > "$out/emit.log" 2>&1 ||
    { tail -n 30 "$out/emit.log" >&2; exit 1; }

note "model:    $model ($params)"
note "commit:   $commit"
note "sha256:   $(sha256sum < "$out/SynthSoc.sv" | cut -d' ' -f1)  SynthSoc.sv"
note "yosys:    $("$tools/yosys" -V)"
note "nextpnr:  $("$tools/nextpnr-ecp5" --version 2>&1)"

# --- Yosys
script='read_verilog -sv SynthSoc.sv; hierarchy -check -top SynthSoc; synth_ecp5 -top SynthSoc -json soc.json'
note "\$ yosys -p '$script'"
SECONDS=0 rc=0
(cd "$out" && "$tools/yosys" -p "$script") > "$save/yosys.log" 2>&1 || rc=$?
note "exit code $rc after $SECONDS s"
if [ $rc != 0 ] || [ ! -s "$out/soc.json" ]; then
    note "$(grep -m1 'ERROR' "$save/yosys.log" || echo 'no ERROR line in yosys.log')"
    echo "synth: Yosys failed, so nextpnr does not run (log: ${save#"$root"/}/yosys.log)" >&2
    exit 1
fi
# cells without a definition, and block RAMs, in the netlist
read -r unresolved brams < <(python3 - "$out/soc.json" <<'PY'
import json, sys
modules = json.load(open(sys.argv[1]))["modules"]
types = [c["type"] for c in modules["SynthSoc"]["cells"].values()]
print(sum(t not in modules and not t.startswith("$") for t in types), types.count("DP16KD"))
PY
)
note "unresolved cells: $unresolved, DP16KD: $brams"
if [ "$unresolved" != 0 ] || [ "$brams" = 0 ]; then
    echo "synth: the netlist is not complete" >&2
    exit 1
fi

# --- nextpnr
[ -f "$csv" ] || echo "model,seed,routed,luts,ffs,brams,dsps,fmax_mhz,log" > "$csv"
for seed in $seeds; do
    dir=$out/seed$seed log=$save/nextpnr-seed$seed.log
    mkdir "$dir"
    ln -s ../soc.json "$dir/soc.json"
    args="--85k --package CABGA381 --freq 50 --json soc.json --report report.json --seed $seed"
    note "\$ nextpnr-ecp5 $args"
    SECONDS=0 rc=0
    # shellcheck disable=SC2086
    (cd "$dir" && "$tools/nextpnr-ecp5" $args) > "$log" 2>&1 || rc=$?
    note "exit code $rc after $SECONDS s"
    # The exit code is not 0 either when the design does not fit or when it only
    # misses 50 MHz, so the log and the report decide whether it is routed.
    row=$(python3 - "$model" "$seed" "$log" "$dir/report.json" "${log#"$root"/}" <<'PY'
import json, os, sys
model, seed, log, report, name = sys.argv[1:]
fields = ["0", "", "", "", "", ""]
if "Routing complete" in open(log, errors="replace").read() and os.path.exists(report):
    r = json.load(open(report))
    used = lambda cell: str(r["utilization"].get(cell, {}).get("used", 0))
    fmax = min((c["achieved"] for c in r["fmax"].values()), default=None)
    if fmax is not None:
        fields = ["1", used("TRELLIS_COMB"), used("TRELLIS_FF"), used("DP16KD"), used("MULT18X18D"), f"{fmax:.2f}"]
print(",".join([model, seed, *fields, name]))
PY
    )
    # one row per model and seed: a new run replaces the old row
    { grep -v "^$model,$seed," "$csv" || true; echo "$row"; } > "$out/synth.csv"
    cp "$out/synth.csv" "$csv"
    note "$row"
done
