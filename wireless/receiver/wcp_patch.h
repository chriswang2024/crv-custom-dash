/* Redirects a Thumb function by overwriting its first instructions. */
#ifndef WCP_PATCH_H
#define WCP_PATCH_H

#include <stddef.h>
#include <stdint.h>

/*
 * target: 4-byte aligned start of the function (even address).
 * moved: how many bytes of whole instructions to move out of the way, at least 8. The only position-dependent
 * instruction allowed among them is a load from the literal pool.
 * original: receives a callable copy of the unpatched function.
 * Returns 1 on success; on failure nothing is changed.
 */
int wcp_patch(void *target, size_t moved, void *replacement, void **original);

/* Changes one 16-bit instruction, only if it is the one expected. 1 on success. */
int wcp_poke(void *target, uint16_t expected, uint16_t value);

#endif
