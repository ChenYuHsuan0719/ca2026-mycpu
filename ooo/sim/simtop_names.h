// SPDX-License-Identifier: MIT
// MyCPU is freely redistributable under the MIT License. See the file
// "LICENSE" for information on usage and redistribution of this file.
//
// The prototype's harness reads some signals by their names inside the prototype. main.cpp
// includes this file before the harness, to give it the ones of SimTop. public.vlt makes them visible.
#pragma once

#include <cstdint>
#include <cstdio>
#include <cstdlib>

#define chip__DOT__mem__DOT__mem SimTop__DOT__memory__DOT__ram_ext__DOT__Memory

// The counters of --stats.
#define chip__DOT__c__BRA__0__KET____DOT__cpu__DOT__loc__BRA__0__KET____DOT__csr_trap__DOT__r_cycle \
	SimTop__DOT__cycles
#define chip__DOT__c__BRA__0__KET____DOT__cpu__DOT__loc__BRA__0__KET____DOT__csr_trap__DOT__r_retired \
	SimTop__DOT__retired

// SimTop has no UART yet. A divisor of 0 means that the program has not set it up, so the harness
// sends no input. (These expressions follow "rootp->", so they start with a member of it.)
#define chip__DOT__io_switch__DOT__uart__DOT__uart__DOT__regs__DOT__dl vlSymsp ? 0 : 0

// SimTop has no SD card, so the harness option -b ends the simulation.
static uint64_t simtop_no_disk[1];
[[maybe_unused]] static void *simtop_no_sd_card()
{
	(void) simtop_no_disk;
	fprintf(stderr, "SimTop has no SD card: -b is not supported\n");
	exit(2);
}
#define chip__DOT__io_switch__DOT__sd__DOT__disk vlSymsp ? simtop_no_sd_card() : (void *) &simtop_no_disk
