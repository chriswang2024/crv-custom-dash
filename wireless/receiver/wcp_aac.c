#include <dlfcn.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "wcp_aac.h"

#define DECODER_LIBRARY "libstagefright_soft_aacdec.so" /* Android's AAC decoder: Fraunhofer FDK, exported */
#define TRANSPORT_RAW 0                                 /* TT_MP4_RAW: bare access units, as AirPlay sends */
#define MOST_SAMPLES (2048 * 8)                         /* room for any frame FDK can produce */
#define ERROR_PARAMETER (-50)                           /* kParamErr */
#define ERROR_MEMORY (-108)                             /* memFullErr */
#define ERROR_UNSUPPORTED (-6735)                       /* kUnsupportedErr */

/* The start of FDK's CStreamInfo. */
struct stream_info {
    int sample_rate;
    int frame_size;
    int channels;
};

static struct {
    void *(*open)(int transport, unsigned int layers);
    int (*config_raw)(void *decoder, unsigned char **config, const unsigned int *length);
    int (*fill)(void *decoder, unsigned char **buffer, const unsigned int *size, unsigned int *valid);
    int (*decode_frame)(void *decoder, int16_t *pcm, int size, unsigned int flags);
    struct stream_info *(*stream_info)(void *decoder);
    void (*close)(void *decoder);
} fdk;

static char problem[160];
static pthread_once_t loaded = PTHREAD_ONCE_INIT;
static int usable;

const char *wcp_aac_problem(void) {
    return problem;
}

static void load(void) {
    void *library = dlopen(DECODER_LIBRARY, RTLD_NOW);
    if (!library) {
        snprintf(problem, sizeof problem, "could not load %s: %s", DECODER_LIBRARY, dlerror());
        return;
    }
    *(void **) &fdk.open = dlsym(library, "aacDecoder_Open");
    *(void **) &fdk.config_raw = dlsym(library, "aacDecoder_ConfigRaw");
    *(void **) &fdk.fill = dlsym(library, "aacDecoder_Fill");
    *(void **) &fdk.decode_frame = dlsym(library, "aacDecoder_DecodeFrame");
    *(void **) &fdk.stream_info = dlsym(library, "aacDecoder_GetStreamInfo");
    *(void **) &fdk.close = dlsym(library, "aacDecoder_Close");
    usable = fdk.open && fdk.config_raw && fdk.fill && fdk.decode_frame && fdk.stream_info && fdk.close;
    if (!usable) snprintf(problem, sizeof problem, "%s lacks the decoder functions", DECODER_LIBRARY);
    /* Never closed: converters come and go with sessions. */
}

struct aac {
    void *decoder;
    struct wcp_converter *converter;
    unsigned int channels;
    int16_t pcm[MOST_SAMPLES]; /* one decoded frame */
    unsigned int frames;       /* frames in pcm */
    unsigned int used;         /* frames of it already handed out */
};

static int rate_index(uint32_t rate) {
    static const uint32_t rates[] = { 96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025,
            8000, 7350 };
    for (int i = 0; i < (int) (sizeof rates / sizeof rates[0]); i++) {
        if (rates[i] == rate) return i;
    }
    return -1;
}

static int32_t dispose(void *handle) {
    struct aac *aac = handle;
    if (aac) {
        fdk.close(aac->decoder);
        free(aac);
    }
    return 0;
}

static int32_t reset(void *handle) {
    struct aac *aac = handle;
    aac->frames = aac->used = 0;
    return 0;
}

/* Decoder settings jmcs may pass are not needed for AAC-LC. */
static int32_t set_property(void *handle, uint32_t property, uint32_t size, const void *data) {
    (void) handle;
    (void) property;
    (void) size;
    (void) data;
    return 0;
}

/* Decodes the next packet into aac->pcm. Returns the input's status when it has nothing. */
static int32_t decode_next(struct aac *aac, wcp_input input, void *user) {
    uint32_t packets = 1;
    struct wcp_buffer_list data;
    struct wcp_packet *descriptions = NULL;
    memset(&data, 0, sizeof data);
    data.count = 1;
    int32_t status = input(aac->converter, &packets, &data, &descriptions, user);
    if (status != 0 || packets == 0 || !data.buffers[0].data || data.buffers[0].size == 0) {
        return status ? status : ERROR_PARAMETER;
    }
    unsigned char *bytes = data.buffers[0].data;
    unsigned int size = data.buffers[0].size;
    if (descriptions && descriptions[0].size && descriptions[0].size <= size) {
        bytes += descriptions[0].start;
        size = descriptions[0].size;
    }
    unsigned int valid = size;
    int error = fdk.fill(aac->decoder, &bytes, &size, &valid);
    if (!error) error = fdk.decode_frame(aac->decoder, aac->pcm, MOST_SAMPLES, 0);
    struct stream_info *info = fdk.stream_info(aac->decoder);
    unsigned int frames = info && info->frame_size > 0 ? (unsigned int) info->frame_size : 1024;
    if (frames * aac->channels > MOST_SAMPLES) frames = MOST_SAMPLES / aac->channels;
    if (error || !info) {
        /* Keep time with silence rather than stall the stream. */
        memset(aac->pcm, 0, frames * aac->channels * sizeof aac->pcm[0]);
    } else if ((unsigned int) info->channels != aac->channels) {
        /* Rare: the stream says otherwise. Mono doubled to stereo, otherwise the first channels kept. */
        unsigned int have = info->channels > 0 ? (unsigned int) info->channels : 1;
        for (unsigned int f = 0; f < frames; f++) {
            for (unsigned int c = 0; c < aac->channels; c++) {
                aac->pcm[f * aac->channels + c] = aac->pcm[f * have + (c < have ? c : 0)];
            }
        }
    }
    aac->frames = frames;
    aac->used = 0;
    return 0;
}

static int32_t fill(void *handle, wcp_input input, void *user, uint32_t *frames, struct wcp_buffer_list *output,
        struct wcp_packet *descriptions) {
    struct aac *aac = handle;
    (void) descriptions;
    if (!aac || !frames || !output || output->count < 1 || !output->buffers[0].data) return ERROR_PARAMETER;
    unsigned int frame_bytes = aac->channels * sizeof(int16_t);
    unsigned int wanted = *frames, room = output->buffers[0].size / frame_bytes;
    if (wanted > room) wanted = room;
    unsigned char *to = output->buffers[0].data;
    unsigned int done = 0;
    int32_t status = 0;
    while (done < wanted) {
        if (aac->used >= aac->frames) {
            status = decode_next(aac, input, user);
            if (status) break;
        }
        unsigned int take = aac->frames - aac->used;
        if (take > wanted - done) take = wanted - done;
        memcpy(to + done * frame_bytes, aac->pcm + aac->used * aac->channels, take * frame_bytes);
        aac->used += take;
        done += take;
    }
    *frames = done;
    output->buffers[0].size = done * frame_bytes;
    output->buffers[0].channels = aac->channels;
    return done ? 0 : status;
}

int32_t wcp_aac_new(const struct wcp_asbd *from, const struct wcp_asbd *to, struct wcp_converter **out) {
    if (!from || !to || !out || from->format != WCP_FORMAT_AAC || to->format != WCP_FORMAT_LPCM) {
        return WCP_AAC_NOT_MINE;
    }
    if (to->bits != 16 || to->rate != from->rate || to->channels != from->channels || from->channels < 1
            || from->channels > 2 || rate_index(from->rate) < 0) {
        snprintf(problem, sizeof problem, "unsupported AAC conversion: %u Hz %u ch to %u Hz %u ch %u-bit",
                from->rate, from->channels, to->rate, to->channels, to->bits);
        return ERROR_UNSUPPORTED;
    }
    pthread_once(&loaded, load);
    if (!usable) return ERROR_UNSUPPORTED;

    struct aac *aac = calloc(1, sizeof *aac);
    struct wcp_converter *converter = calloc(1, sizeof *converter);
    if (!aac || !converter) {
        free(aac);
        free(converter);
        return ERROR_MEMORY;
    }
    aac->channels = from->channels;
    aac->converter = converter;
    aac->decoder = fdk.open(TRANSPORT_RAW, 1);
    /* AudioSpecificConfig: object type 2 (AAC-LC), rate index, channel configuration, then three zero bits. */
    unsigned int index = (unsigned int) rate_index(from->rate);
    unsigned char config[2] = { (unsigned char) (2 << 3 | index >> 1),
            (unsigned char) ((index & 1) << 7 | from->channels << 3) };
    unsigned char *configs[1] = { config };
    unsigned int length[1] = { sizeof config };
    if (!aac->decoder || fdk.config_raw(aac->decoder, configs, length) != 0) {
        snprintf(problem, sizeof problem, "the AAC decoder refused %u Hz %u ch", from->rate, from->channels);
        if (aac->decoder) fdk.close(aac->decoder);
        free(aac);
        free(converter);
        return ERROR_UNSUPPORTED;
    }
    converter->handle = aac;
    converter->dispose = dispose;
    converter->reset = reset;
    converter->set_property = set_property;
    converter->fill = fill;
    *out = converter;
    return 0;
}
