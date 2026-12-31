# SPDX-License-Identifier: MIT
# CEXT, the compressed extensions of the core, for the task Makefiles that have it (T4 and T5). They
# include this file before they set the parameters of sim/task.mk.
#
#   CEXT=none (the default), c, zcb (with c) or zcmp (with c and zcb)
#
# With CEXT=none every variable below is empty, so each directory, file name and command is the one
# of a build without this option.
#
#   CEXT_ON      the extensions, empty for none
#   CEXT_NAME    a part of a model's directory name and of a file name: -zcmp
#   CEXT_LABEL   a part of the variant in reports: +zcmp
#   CEXT_ARCHS   the builds of the C programs that need the extensions

CEXTS := none c zcb zcmp
CEXT  ?= none
ifneq ($(words $(CEXT))$(filter-out $(CEXTS),$(CEXT)),1)
$(error CEXT must be one of: $(CEXTS); not '$(CEXT)')
endif

CEXT_ON    := $(filter-out none,$(CEXT))
CEXT_NAME  := $(addprefix -,$(CEXT_ON))
CEXT_LABEL := $(addprefix +,$(CEXT_ON))
CEXT_ARCHS := $(if $(CEXT_ON),rv32imc_zicsr)
CEXT_ARCHS += $(if $(filter zcb zcmp,$(CEXT)),rv32imc_zicsr_zcb)
CEXT_ARCHS += $(if $(filter zcmp,$(CEXT)),rv32imc_zicsr_zcb_zcmp)
