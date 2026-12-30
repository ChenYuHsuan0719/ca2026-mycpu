<!-- SPDX-License-Identifier: MIT -->
# CoreMark 1.0

The CPU benchmark of EEMBC: a linked list, a matrix and a state machine, with
a CRC over the results. It is one of the two workloads that compare the
out-of-order core with its prototype.

## Provenance and license

`core_list_join.c`, `core_main.c`, `core_matrix.c`, `core_state.c`,
`core_util.c`, `coremark.h` and `LICENSE.md` are copied unchanged from
CoreMark (https://github.com/eembc/coremark), tag `v1.02`, commit
`96a71e474305e2ba177bcc5427a46f5429582bc8`. They are under the CoreMark
Acceptable Use Agreement and the Apache License 2.0: see `LICENSE.md`.

`core_portme.c` and `core_portme.h` come from `barebones/` of the same commit.
The changes are:

| File | Change |
|---|---|
| `core_portme.h` | No floating point, C99 or `time.h`; `stdio.h` and `printf` of the runtime, so `ee_printf` is `printf` |
| `core_portme.h` | `CLOCKS_PER_SEC` is 100,000,000, a nominal clock rate |
| `core_portme.h` | `NULL` comes from `stddef.h`; `FLAGS_STR` comes from `software/Makefile` |
| `core_portme.c` | `barebones_clock()` returns `read_cycle()` |
| `core_portme.c` | `start_time()` and `stop_time()` call the benchmark markers, with no cycle read between them |
| `core_portme.c` | `portable_init()` initializes no board, because `crt0.S` has called `platform_init()` |

## Build

```shell
make -C software coremark PLATFORM=ooo ARCH=rv32im_zicsr COREMARK_ITERATIONS=10
```

`COREMARK_ITERATIONS` is 10 by default. The report then contains `Must execute
for at least 10 secs`, because a simulated run is short. The CRC values show
whether the core computed the right results.
