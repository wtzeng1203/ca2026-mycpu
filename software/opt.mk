# SPDX-License-Identifier: MIT
# OPT, the compiler setting of the C programs, for software/Makefile and sim/task.mk.
#
#   OPT=O2       -O2 (the default)
#   OPT=O2nsw    -O2 without separate shrink-wrapping, so that GCC emits push and pop
#   OPT=Os       -Os
#   OPT=Osalign  -Os with functions, jumps, labels and loops on word boundaries
#   OPT=hybrid   -Os, and the flags of O2nsw for the hot objects of docs/density/hot.txt
#
#   OPT_CFLAGS   the flags of OPT
#   OPT_NAME     a part of a file name: empty for O2, so its names stay as they are, else -$(OPT)
#   SW_TAG       the output directory of a build of $(ARCH): $(ARCH) for O2, else $(ARCH)-$(OPT)

OPTS := O2 O2nsw Os Osalign hybrid
OPT  ?= O2
ifneq ($(words $(OPT))$(filter-out $(OPTS),$(OPT)),1)
$(error OPT must be one of: $(OPTS); not '$(OPT)')
endif
ifeq ($(OPT),hybrid)
$(error OPT=hybrid needs the hot objects of docs/density/hot.txt, which are not built yet)
endif

OPT_CFLAGS_O2      := -O2
OPT_CFLAGS_O2nsw   := -O2 -fno-shrink-wrap-separate
OPT_CFLAGS_Os      := -Os
OPT_CFLAGS_Osalign := -Os -falign-functions=4 -falign-jumps=4 -falign-labels=4 -falign-loops=4

OPT_CFLAGS := $(OPT_CFLAGS_$(OPT))
OPT_NAME   := $(addprefix -,$(filter-out O2,$(OPT)))
SW_TAG      = $(ARCH)$(OPT_NAME)
