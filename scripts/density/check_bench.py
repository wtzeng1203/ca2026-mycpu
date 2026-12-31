#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Compare two benchmark files of `make bench`, row by row.

Usage: scripts/density/check_bench.py <base.csv> <new.csv>

Rows are joined on (variant, arch, benchmark). Fails on a missing, extra or
duplicate row, and on a row whose cycles, instret, hpm_cycles, hpm_instret or
hpm1 to hpm8 differ.
"""

import csv
import sys

KEY = ("variant", "arch", "benchmark")
VALUES = ("cycles", "instret", "hpm_cycles", "hpm_instret") + tuple(f"hpm{i}" for i in range(1, 9))


def load(path):
    """The rows of `path` by key, and the problems of the file itself."""
    rows, problems = {}, []
    with open(path, newline="") as f:
        reader = csv.DictReader(f)
        lost = [c for c in KEY + VALUES if c not in (reader.fieldnames or [])]
        if lost:
            sys.exit(f"check_bench: {path}: no column {', '.join(lost)}")
        for row in reader:
            key = tuple(row[c] for c in KEY)
            if key in rows:
                problems.append(f"{path}: duplicate row {' '.join(key)}")
            rows[key] = row
    if not rows:
        problems.append(f"{path}: no rows")
    return rows, problems


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    base_path, new_path = sys.argv[1:]
    base, problems = load(base_path)
    new, more = load(new_path)
    problems += more
    problems += [f"{new_path}: missing row {' '.join(k)}" for k in base if k not in new]
    problems += [f"{new_path}: extra row {' '.join(k)}" for k in new if k not in base]
    for key in base.keys() & new.keys():
        for c in VALUES:
            if base[key][c] != new[key][c]:
                problems.append(f"{' '.join(key)}: {c} is {new[key][c]}, the base has {base[key][c]}")
    for p in sorted(problems):
        print(f"check_bench: {p}", file=sys.stderr)
    if problems:
        sys.exit(1)
    print(f"  OK      {new_path}: {len(new)} rows equal {base_path}")


if __name__ == "__main__":
    main()
