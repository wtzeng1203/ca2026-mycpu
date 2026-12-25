// SPDX-License-Identifier: MIT
// T5 Q3: the cost of a device store. Two loops do the same number of stores,
// one to SimCtrl PUTC and one to a word in the RAM. The counters cover each
// loop as in the perf program: event n is counted by mhpmcounter<n + 2>, so
// event 7 (D-side wait) shows what the stores wait for.
//
// The counts are printed on perf: lines; what the other lines say holds on
// every variant.
//
// Class privileged: the machine-mode counters and mcountinhibit, MyCPU with
// Zicsr only.

#include <mmio.h>
#include <stdint.h>
#include <stdio.h>

// Every program is built for every ARCH (also without Zicsr, where this one is
// never run): its CSR instructions are assembled with Zicsr enabled locally.
#define ZICSR_ON ".option push\n.option arch, +zicsr\n"
#define ZICSR_OFF "\n.option pop"

#define CSRR(csr)                                                         \
    ({                                                                    \
        uint32_t v_;                                                      \
        __asm__ volatile(ZICSR_ON "csrr %0, " #csr ZICSR_OFF : "=r"(v_)); \
        v_;                                                               \
    })
#define CSRW(csr, v) \
    __asm__ volatile(ZICSR_ON "csrw " #csr ", %0" ZICSR_OFF : : "r"(v))

#define INHIBIT_ALL 0x7fdu  // CY, IR, HPM3..HPM10
#define STORES 100u         // stores in each loop

static volatile uint32_t ram_word;  // the RAM loop stores here

__attribute__((noinline)) static void store_device(uint32_t count)
{
    while (count != 0) {
        mmio_write32(SIMCTRL_BASE + SIMCTRL_PUTC, '.');
        count--;
    }
}

__attribute__((noinline)) static void store_ram(uint32_t count)
{
    while (count != 0) {
        ram_word = '.';
        count--;
    }
}

static int measure(const char *name, void (*loop)(uint32_t))
{
    uint32_t c[10];

    CSRW(mcountinhibit, INHIBIT_ALL);
    CSRW(mhpmevent3, HPM_EVENT_DIVIDER_BUSY);
    CSRW(mhpmevent4, HPM_EVENT_TAKEN_BRANCH);
    CSRW(mhpmevent5, HPM_EVENT_TRAP_TAKEN);
    CSRW(mhpmevent6, HPM_EVENT_LOAD_USE_STALL);
    CSRW(mhpmevent7, HPM_EVENT_FLUSH_BUBBLE);
    CSRW(mhpmevent8, HPM_EVENT_INSTRUCTION_WAIT);
    CSRW(mhpmevent9, HPM_EVENT_DATA_WAIT);
    CSRW(mhpmevent10, HPM_EVENT_OTHER);
    CSRW(mcycle, 0);
    CSRW(minstret, 0);
    CSRW(mhpmcounter3, 0);
    CSRW(mhpmcounter4, 0);
    CSRW(mhpmcounter5, 0);
    CSRW(mhpmcounter6, 0);
    CSRW(mhpmcounter7, 0);
    CSRW(mhpmcounter8, 0);
    CSRW(mhpmcounter9, 0);
    CSRW(mhpmcounter10, 0);
    CSRW(mcountinhibit, 0);

    loop(STORES);

    CSRW(mcountinhibit, INHIBIT_ALL);
    c[0] = CSRR(mcycle);
    c[1] = CSRR(minstret);
    c[2] = CSRR(mhpmcounter3);
    c[3] = CSRR(mhpmcounter4);
    c[4] = CSRR(mhpmcounter5);
    c[5] = CSRR(mhpmcounter6);
    c[6] = CSRR(mhpmcounter7);
    c[7] = CSRR(mhpmcounter8);
    c[8] = CSRR(mhpmcounter9);
    c[9] = CSRR(mhpmcounter10);
    CSRW(mcountinhibit, 0);

    printf("\nperf: %s mcycle %u minstret %u\n", name, (unsigned) c[0],
           (unsigned) c[1]);
    for (int e = 1; e <= 8; e++)
        printf("perf: %s event %d %u\n", name, e, (unsigned) c[e + 1]);

    int exact = c[0] - c[1] == c[2] + c[5] + c[6] + c[7] + c[8] + c[9];
    printf("%s: the partition %s, %u traps\n", name,
           exact ? "is exact" : "is not exact", (unsigned) c[4]);
    return !exact;
}

int main(void)
{
    int fail = measure("device", store_device);
    fail |= measure("ram", store_ram);
    return fail;
}
