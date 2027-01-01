<!-- SPDX-License-Identifier: MIT -->
# Pinned Versions

Every result under `results/density/` was made with the versions below.

## Commits

| What | Commit |
| --- | --- |
| `base_commit`, the finished T5 | `34a645d701e56586cf2160fe471171203bffc7d0` |
| MyCPU, the course's base | `2fa9cfd9968dbf0dc6e327660d382062180373a6` |
| Spike | `135ce5c95c8fca7d62bd6e47d04a7eb5cdcd3e4e` |
| riscv-arch-test (ACT4) | `70907fc6710829794739d48ae7a8be861360263f` |

## Tools

```
$ java -version
openjdk version "17.0.21.1" 2026-11-17
OpenJDK Runtime Environment Temurin-17.0.21.1+2 (build 17.0.21.1+2)
OpenJDK 64-Bit Server VM Temurin-17.0.21.1+2 (build 17.0.21.1+2, mixed mode, sharing)

$ sbt --version
sbt version in this project: 1.13.1
sbt runner version: 1.13.1
[info] sbt runner (sbt-the-shell-script) is a runner to run any declared version of sbt.
[info] Actual version of the sbt is declared using project/build.properties for each build.

$ verilator --version
Verilator 5.054 2026-11-01 rev v5.054

$ riscv-none-elf-gcc --version
riscv-none-elf-gcc (xPack GNU RISC-V Embedded GCC x86_64) 15.2.0
Copyright (C) 2025 Free Software Foundation, Inc.
This is free software; see the source for copying conditions.  There is NO
warranty; not even for MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.

$ sha256sum riscv-none-elf-gcc
f0aeb21d7c8aeac5dbbccbcdc2b3c80ecff615a1d7f7f3db3b507836b1c1c398  riscv-none-elf-gcc
```

## Instruction counts of -Os

`rv32im_zicsr` on the base core, T5 Forward, `RAM_WAIT=1`. The `-O2` counts are
those of `results/density/base-bench-w1.csv`.

| Benchmark | instret, `-O2` | instret, `-Os` | `-Os` / `-O2` |
| --- | ---: | ---: | ---: |
| Dhrystone | 243,020 | 292,021 | 1.202 |
| DureMark | 921,133 | 1,137,361 | 1.235 |
| QR encoder, table, level M | 637,716 | 674,270 | 1.057 |

No ratio is above 1.3, so the instruction counts alone do not predict a miss of
T-DENSE.

## Synthesis

OSS CAD Suite `2026-12-31`, in `externals/oss-cad-suite`. It stays the same for
every synthesis result. The device is an LFE5U-85 in a CABGA381 package.

```
$ sha256sum oss-cad-suite-linux-x64-20261231.tgz
2c4bf79b845b1b8b53762ab16326ba1833221b7d169df0c3a58999d9340d9d23  oss-cad-suite-linux-x64-20261231.tgz

$ yosys -V
Yosys 0.72+162 (git sha1 4d3a41fae, Release, Clang /usr/bin/clang++ 21.1.8)

$ nextpnr-ecp5 --version
"nextpnr-ecp5" -- Next Generation Place and Route (Version nextpnr-0.11.1-263-gf6fc8a4a)
```
