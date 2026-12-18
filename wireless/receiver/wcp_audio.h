#ifndef WCP_AUDIO_H
#define WCP_AUDIO_H

#include <stdint.h>

/* Offers AAC-LC media and installs the decoder in jmcs loaded at `base`. 1 if both are in place. */
int wcp_audio_start(uintptr_t base);

#endif
