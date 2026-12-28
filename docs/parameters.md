# Parameters of the original prototype

All values are for the default `sim` build of Voom. Paths are relative to the Voom source tree.

| Parameter | Value | Source |
|---|---|---|
| Fetch width | 16 bytes, up to 4 instructions per cycle | `rtl/frontend/fetch.sv:24`, `rtl/core/cpu.sv:140` |
| Dispatch width | Up to 4 instructions per cycle | `rtl/core/cpu.sv:136` |
| Issue queue | No separate queue; instructions wait in the 32 commit-queue entries | `rtl/core/commit.sv:417`, `rtl/core/cpu.sv:519` |
| ROB (commit queue) | 32 entries | `rtl/core/cpu.sv:141` |
| Rename scheme | ROB-based: each architectural register maps to the register file or to the newest commit-queue entry that writes it | `rtl/core/scoreboard.sv:102`, `rtl/core/scoreboard.sv:104` |
| L1 TLBs | 32 entries for instructions, 32 entries for data | `rtl/frontend/fetch.sv:590`, `rtl/memory/load_store.sv:1932` |
| L2 TLB | Shared, 4-way, 256 entries per way, plus 4 entries for 4 MiB pages | `rtl/mmu/l2_tlb.sv:51`, `rtl/mmu/l2_tlb.sv:52`, `rtl/mmu/l2_tlb.sv:53` |
