#include <stdint.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#include "wcp_patch.h"

#define JUMP_HIGH 0xf8df /* ldr.w pc, [pc, #imm] */
#define JUMP_LOW 0xf000
#define LONGEST 16

int wcp_poke(void *target, uint16_t expected, uint16_t value) {
    uintptr_t at = (uintptr_t) target;
    if (at % 2 || *(const uint16_t *) at != expected) return 0;
    uintptr_t size = (uintptr_t) sysconf(_SC_PAGESIZE);
    uintptr_t start = at & ~(size - 1);
    size_t span = at + 2 - start;
    if (mprotect((void *) start, span, PROT_READ | PROT_WRITE | PROT_EXEC)) return 0;
    *(uint16_t *) at = value;
    mprotect((void *) start, span, PROT_READ | PROT_EXEC);
    __builtin___clear_cache((char *) at, (char *) at + 2);
    return 1;
}

int wcp_patch(void *target, size_t moved, void *replacement, void **original) {
    uintptr_t at = (uintptr_t) target;
    if (at % 4 || moved < 8 || moved > LONGEST || moved % 2) return 0;

    /* The copy: the moved instructions, a jump back, then the values they load. */
    uint8_t *page = mmap(NULL, 4096, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (page == MAP_FAILED) return 0;
    uint16_t *code = (uint16_t *) page;
    uint32_t *pool = (uint32_t *) (page + 64);
    size_t out = 0, literals = 0;

    for (size_t in = 0; in < moved;) {
        const uint16_t *source = (const uint16_t *) (at + in);
        uint16_t first = source[0];
        size_t size = (first >> 11) >= 0x1d ? 4 : 2;
        if (in + size > moved) goto fail;

        uintptr_t pc = (at + in + 4) & ~(uintptr_t) 3, from = 0;
        unsigned int reg = 0;
        if ((first & 0xf800) == 0x4800) { /* ldr rN, [pc, #imm] */
            reg = first >> 8 & 7;
            from = pc + (first & 0xff) * 4;
        } else if (first == 0xf8df || first == 0xf85f) { /* ldr.w rN, [pc, #+-imm] */
            reg = source[1] >> 12;
            from = first == 0xf8df ? pc + (source[1] & 0xfff) : pc - (source[1] & 0xfff);
            if (reg == 15) goto fail;
        }

        if (from) {
            pool[literals] = *(const uint32_t *) from;
            size_t here = ((uintptr_t) (code + out) + 4) & ~(uintptr_t) 3;
            code[out++] = 0xf8df;
            code[out++] = (uint16_t) (reg << 12 | ((uintptr_t) &pool[literals] - here));
            literals++;
        } else {
            code[out++] = first;
            if (size == 4) code[out++] = source[1];
        }
        in += size;
    }

    pool[literals] = (uint32_t) (at + moved) | 1;
    size_t here = ((uintptr_t) (code + out) + 4) & ~(uintptr_t) 3;
    code[out++] = JUMP_HIGH;
    code[out++] = (uint16_t) (JUMP_LOW | ((uintptr_t) &pool[literals] - here));
    if (mprotect(page, 4096, PROT_READ | PROT_EXEC)) goto fail;
    __builtin___clear_cache((char *) page, (char *) page + 4096);

    uintptr_t size = (uintptr_t) sysconf(_SC_PAGESIZE);
    uintptr_t start = at & ~(size - 1);
    size_t span = at + 8 - start;
    if (mprotect((void *) start, span, PROT_READ | PROT_WRITE | PROT_EXEC)) goto fail;
    /* Before the patch is in place, so the replacement can call it from the first use. */
    *original = (void *) ((uintptr_t) page | 1);
    uint16_t *patch = (uint16_t *) at;
    uint32_t to = (uint32_t) (uintptr_t) replacement;
    patch[0] = JUMP_HIGH;
    patch[1] = JUMP_LOW;
    memcpy(patch + 2, &to, 4);
    mprotect((void *) start, span, PROT_READ | PROT_EXEC);
    __builtin___clear_cache((char *) at, (char *) at + 8);
    return 1;

fail:
    munmap(page, 4096);
    return 0;
}
