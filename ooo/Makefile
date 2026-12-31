# SPDX-License-Identifier: MIT
# MyCPU is freely redistributable under the MIT License. See the file
# "LICENSE" for information on usage and redistribution of this file.
#
# The out-of-order core of the term project.
#
#   make vsim      build/ooo/SimTop.sv and the Verilator model build/ooo/Vsim
#   make lint      verilator --lint-only -Wall on SimTop.sv, saved to results/lint.txt
#   make test      the ChiselSim specs
#   make clean
#
# The model is driven by the prototype's own C++ harness. VOOM_DIR names the prototype's source
# tree, with results/compare/original-harness.patch applied.

ROOT     := $(abspath ..)
OUT      := $(ROOT)/build/ooo
VOOM_DIR ?= $(HOME)/voom
HARNESS  := $(VOOM_DIR)/sim/testbench.cpp
SBT      ?= sbt
VERILATOR ?= verilator
SOURCES  := $(shell find src/main -name '*.scala') $(ROOT)/build.sbt

.PHONY: vsim lint test clean
vsim: $(OUT)/Vsim

$(OUT)/SimTop.sv: $(SOURCES)
	cd $(ROOT) && $(SBT) -batch "ooo/runMain ooo.EmitSimTop $(OUT)"

$(HARNESS):
	@echo "$@ not found: set VOOM_DIR to the source tree of the prototype" >&2; exit 1

# The harness includes "Vchip.h" and names signals inside the prototype. --prefix gives the model that
# class name, and sim/main.cpp maps the signals. OBJCACHE is empty, as in the prototype's build.
$(OUT)/Vsim: $(OUT)/SimTop.sv $(HARNESS) $(wildcard $(VOOM_DIR)/sim/*.h) $(wildcard sim/*) Makefile
	@grep -q '+retire-log=' $(HARNESS) || { \
	  echo "$(HARNESS): apply results/compare/original-harness.patch first" >&2; exit 1; }
	$(VERILATOR) --cc --exe --build -j 4 --prefix Vchip --top-module SimTop --assert --autoflush --threads 1 \
	  --output-groups 32 --compiler gcc -Mdir $(OUT)/obj -o $(OUT)/Vsim \
	  -CFLAGS "-I$(VOOM_DIR)/sim" -MAKEFLAGS "OBJCACHE= OPT_FAST=-O2" \
	  $(CURDIR)/sim/public.vlt $(OUT)/SimTop.sv $(CURDIR)/sim/main.cpp

lint: $(OUT)/SimTop.sv
	cd $(ROOT) && $(VERILATOR) --lint-only --quiet -Wall --top-module SimTop sim/lint.vlt \
	  build/ooo/SimTop.sv > results/lint.txt 2>&1

test:
	cd $(ROOT) && $(SBT) -batch ooo/test

clean:
	rm -rf $(OUT)
