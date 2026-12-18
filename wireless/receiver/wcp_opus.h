/*
 * Opus for the CarPlay receiver's main and alt audio (calls, Siri, alerts, prompts). Over Wi-Fi the iPhone accepts an
 * audio type only if a compressed format is offered for it, and main audio is two-way, so this both decodes what the
 * iPhone sends and encodes the microphone. libopus (BSD), fixed point, is linked in: the unit has no Opus of its own.
 */
#ifndef WCP_OPUS_H
#define WCP_OPUS_H

#include "wcp_aac.h"

#define WCP_FORMAT_OPUS 0x6f707573u /* 'opus' */
#define WCP_OPUS_NOT_MINE 1         /* neither Opus to PCM nor PCM to Opus: leave it to jmcs */

/*
 * Opus to interleaved 16-bit PCM, or 16-bit PCM to Opus, at the same rate (8, 12, 16, 24 or 48 kHz) and channel
 * count (1 or 2). Makes the converter, stores it in *out and returns 0; a negative status if that fails.
 * WCP_OPUS_NOT_MINE for any other conversion.
 */
int32_t wcp_opus_new(const struct wcp_asbd *from, const struct wcp_asbd *to, struct wcp_converter **out);

/* What went wrong last, for the log. */
const char *wcp_opus_problem(void);

#define WCP_PROPERTY_PACKET_LIMIT 0x70616b6cu /* 'pakl': most bytes in one encoded packet, as jmcs sets it */

#endif
