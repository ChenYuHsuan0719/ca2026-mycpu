#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Check the retire log of a core with random programs.

Usage: scripts/check-retire-log.py --sim <simulator> [--programs <n>] [--seed <n>]
                                   [--jobs <n>] [--out <dir>] [--cross <prefix>] [--integer]

Each program is a loop of random RV32IM instructions, with many of the cases that an
out-of-order core or its log can get wrong: instructions that only write x0, pairs that
can be fused, short branches over dropped instructions, calls, stores and loads to the
same addresses, and exceptions. It runs on the simulator (`+elf=`, `+max-cycles=`,
`+retire-log=`) and on the interpreter of scripts/rv32im.py, and the two logs have to be
equal line by line. The instructions of the boot ROM (0x80000000 and up) are skipped.

With `--integer` the programs keep to what a core without loads, stores, the M extension,
CSRs and exceptions can run: integer instructions, branches, jumps and calls.

The exit status is 0 when every program passes with equal logs. The programs and the
logs stay in the output directory, so a difference can be read there.
"""

import argparse
import concurrent.futures
import os
import pathlib
import random
import re
import subprocess
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
import rv32im  # noqa: E402

BOOT_ROM = 0x80000000
REGISTER = "add sub sll slt sltu xor srl sra or and mul mulh mulhsu mulhu div divu rem remu".split()
M_EXTENSION = 8  # the last names of REGISTER
IMMEDIATE = "addi slti sltiu xori ori andi".split()
BRANCH = "beq bne blt bge bltu bgeu".split()
WORK = [f"x{i}" for i in (1, *range(5, 16))]

HEAD = """.globl _start
_start: la t0, handler
csrw mtvec, t0
la s11, buffer
la sp, buffer+2048
li s10, 12
"""
INTEGER_HEAD = """.globl _start
_start: li s10, 12
"""
TAIL = """addi s10, s10, -1
beqz s10, done
j top
done: li a0, 1
csrw 0x8f4, a0
stop: j stop
f0: addi sp, sp, -32
ret
f1: li a1, 5
ret
f2: addi a2, a1, 9
ret
f3: mv a3, a2
ret
"""
HANDLER = """.balign 4
handler: csrr t4, mepc
addi t4, t4, 4
csrw mepc, t4
mret
.bss
.balign 64
buffer: .skip 4096
"""


def fragment(rng, label, integer):
    """Return a few random instructions that belong together."""
    register = REGISTER[:-M_EXTENSION] if integer else REGISTER
    a, b, c = (rng.choice(WORK) for _ in range(3))
    dest = rng.choice([a] * 5 + ["x0"])
    low = rng.randrange(-2048, 2048)
    kind = rng.choice([*range(12), 15]) if integer else rng.randrange(17)
    if kind < 4:
        return [f"{rng.choice(register)} {dest}, {b}, {c}"]
    if kind == 4:
        return [f"{rng.choice(IMMEDIATE)} {dest}, {rng.choice([b, 'x0'])}, {low}"]
    if kind == 5:
        return [f"{rng.choice(['slli', 'srli', 'srai'])} {dest}, {b}, {rng.randrange(32)}"]
    if kind in (6, 7):
        return [f"{'lui' if kind == 6 else 'auipc'} {a}, {rng.randrange(1 << 20)}", f"addi {a}, {a}, {low}"]
    if kind == 8:
        operands = rng.choice([f"{a}, {b}", f"{b}, {a}"])
        lines = [f"addi {a}, x0, {rng.randrange(-4, 4)}"] + rng.choice([[], ["nop"]])
        return lines + [f"{rng.choice(BRANCH)} {operands}, {label}", f"xori {c}, {c}, 1", f"{label}:"]
    if kind == 9:
        return [f"{rng.choice(BRANCH)} {b}, {c}, {label}", f"addi {a}, {a}, 3", "nop", f"{label}:"]
    if kind == 10:
        name = "xor" if integer else "mul"
        return [rng.choice(["nop", "slti x0, x0, 1", "slti x0, x0, 2", f"{name} x0, {b}, {c}"])]
    if kind == 11:
        return [f"j {label}", f"addi {a}, {a}, 7", f"{label}:"]
    if kind in (12, 13):
        names = ("sw", "sh", "sb") if kind == 12 else ("lw", "lh", "lb", "lhu", "lbu")
        name = rng.choice(names)
        size = {"w": 4, "h": 2, "b": 1}[name[1]]
        return [f"{name} {dest}, {rng.randrange(1024 // size) * size}(s11)"]
    if kind == 14:
        address = f"buffer+{4 * rng.randrange(400)}"
        return [f"lui {a}, %hi({address})", f"{rng.choice(['lw', 'sw'])} {c}, %lo({address})({a})"]
    if kind == 15:
        return [f"call f{rng.randrange(4)}"]
    trap = ["ecall", ".word 0xffffffff", f"lw {a}, 1(s11)", f"sh {a}, 3(s11)"]
    return [rng.choice(trap + [f"csrr {a}, mscratch", f"csrw mscratch, {b}"])]


def program(seed, integer=False, fragments=400):
    rng = random.Random(seed)
    lines = [f"li {name}, {rng.randrange(-(2**31), 2**31)}" for name in WORK] + ["top:"]
    for i in range(fragments):
        lines += fragment(rng, f"l{i}", integer)
    body = "\n".join(lines) + "\n" + TAIL
    return INTEGER_HEAD + body if integer else HEAD + body + HANDLER


def read_log(path):
    """Return the lines of a core's log after the boot ROM, without the cycle count."""
    lines = path.read_text(encoding="ascii").splitlines()
    if not lines or not re.fullmatch(r"cycles \d+", lines[-1]):
        raise ValueError("the log does not end with its cycle count")
    start = 0
    while start < len(lines) - 1 and int(lines[start][:8], 16) >= BOOT_ROM:
        start += 1
    return lines[start:-1]


def first_difference(expected, actual):
    for i, (want, got) in enumerate(zip(expected, actual)):
        if want != got:
            return f"instruction {i + 1}: expected {want!r}, got {got!r}"
    if len(expected) != len(actual):
        return f"expected {len(expected)} instructions, got {len(actual)}"
    return None


def check(args, seed):
    """Run one program. Return the number of its instructions and what went wrong."""
    base = args.out / f"random-{seed}"
    source, elf, log = (base.with_suffix(suffix) for suffix in (".S", ".elf", ".log"))
    source.write_text(program(seed, args.integer), encoding="ascii")
    log.unlink(missing_ok=True)
    build = [args.cross + "gcc", "-march=rv32im_zicsr", "-mabi=ilp32", "-nostdlib", "-nostartfiles"]
    build += ["-Wl,--no-relax", "-Wl,-Ttext=0", str(source), "-o", str(elf)]
    done = subprocess.run(build, capture_output=True, text=True, check=False)
    if done.returncode:
        return 0, "does not build: " + done.stderr.strip()[-300:]
    expected, _ = rv32im.run(rv32im.load_elf(elf))
    base.with_suffix(".expected").write_text("\n".join(expected) + "\n", encoding="ascii")
    command = [args.sim, f"+elf={elf}", "+max-cycles=1000000", f"+retire-log={log}"]
    done = subprocess.run(command, stdin=subprocess.DEVNULL, capture_output=True, text=True, check=False)
    try:
        difference = first_difference(expected, read_log(log))
    except (OSError, ValueError) as error:
        difference = str(error)
    if difference is None and done.returncode:
        difference = f"the simulator exits with {done.returncode}: {done.stderr.strip()[-300:]}"
    return len(expected), difference


def main():
    parser = argparse.ArgumentParser(
        description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter
    )
    parser.add_argument("--sim", required=True)
    parser.add_argument("--programs", type=int, default=40)
    parser.add_argument("--seed", type=int, default=1, help="seed of the first program")
    parser.add_argument("--jobs", type=int, default=max(1, (os.cpu_count() or 2) // 2))
    parser.add_argument("--out", type=pathlib.Path, default=pathlib.Path("build/retire-check"))
    parser.add_argument("--cross", default="riscv-none-elf-")
    parser.add_argument("--integer", action="store_true", help="only integer instructions and jumps")
    args = parser.parse_args()
    if args.programs < 1:
        parser.error("--programs must be at least 1")
    args.sim = os.path.abspath(args.sim)
    args.out.mkdir(parents=True, exist_ok=True)

    seeds = range(args.seed, args.seed + args.programs)
    failed = total = 0
    with concurrent.futures.ThreadPoolExecutor(args.jobs) as pool:
        for seed, (count, problem) in zip(seeds, pool.map(lambda seed: check(args, seed), seeds)):
            total += count
            if problem:
                failed += 1
                print(f"FAIL random-{seed}: {problem}")
    print(f"{args.programs - failed} of {args.programs} programs pass, {total} instructions compared")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()
