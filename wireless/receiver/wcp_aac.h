/*
 * AAC-LC decoding for the CarPlay receiver. jmcs's AirPlay code decodes compressed audio through Apple's
 * AudioConverter calls, which it looks up in /system/lib/libcarplay_proxy.so, and that library has none of them. This
 * provides them for AAC-LC to 16-bit PCM, using the unit's own Fraunhofer AAC decoder (Android's).
 */
#ifndef WCP_AAC_H
#define WCP_AAC_H

#include <stdint.h>

#define WCP_FORMAT_AAC 0x61616320u  /* 'aac ' */
#define WCP_FORMAT_LPCM 0x6c70636du /* 'lpcm' */

/* jmcs's AudioStreamBasicDescription: in this build the sample rate is a 32-bit integer. 36 bytes. */
struct wcp_asbd {
    uint32_t rate;
    uint32_t format;
    uint32_t flags;
    uint32_t bytes_per_packet;
    uint32_t frames_per_packet;
    uint32_t bytes_per_frame;
    uint32_t channels;
    uint32_t bits;
    uint32_t reserved;
};

struct wcp_buffer {
    uint32_t channels;
    uint32_t size; /* bytes */
    void *data;
};

struct wcp_buffer_list {
    uint32_t count;
    struct wcp_buffer buffers[1];
};

struct wcp_packet {
    int64_t start;
    uint32_t variable_frames;
    uint32_t size;
};

/* Supplies compressed packets: sets *packets to how many it gave (0 when it has none) and returns a status. */
typedef int32_t (*wcp_input)(void *converter, uint32_t *packets, struct wcp_buffer_list *data,
        struct wcp_packet **descriptions, void *user);

/*
 * What jmcs's AudioConverterNew returns and its other AudioConverter calls work on: the real converter, the library
 * it came from (closed on dispose), and the five functions. Every call passes `handle` as the first argument.
 */
struct wcp_converter {
    void *handle;
    void *library;
    void *create;
    int32_t (*dispose)(void *handle);
    int32_t (*reset)(void *handle);
    int32_t (*set_property)(void *handle, uint32_t property, uint32_t size, const void *data);
    int32_t (*fill)(void *handle, wcp_input input, void *user, uint32_t *frames, struct wcp_buffer_list *output,
            struct wcp_packet *descriptions);
};

#define WCP_AAC_NOT_MINE 1 /* not an AAC-LC to PCM conversion: leave it to jmcs */

/*
 * For AAC-LC to interleaved 16-bit PCM at the same rate and channel count (1 or 2): makes the converter, stores it
 * in *out and returns 0; a negative status if that fails. WCP_AAC_NOT_MINE for any other conversion.
 */
int32_t wcp_aac_new(const struct wcp_asbd *from, const struct wcp_asbd *to, struct wcp_converter **out);

/* What went wrong last, for the log. */
const char *wcp_aac_problem(void);

#endif
