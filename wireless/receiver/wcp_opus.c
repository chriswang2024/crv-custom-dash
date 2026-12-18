#include <opus.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "wcp_opus.h"

#define MOST_FRAMES 5760          /* 120 ms at 48 kHz: the longest packet Opus has */
#define ERROR_PARAMETER (-50)     /* kParamErr */
#define ERROR_MEMORY (-108)       /* memFullErr */
#define ERROR_UNSUPPORTED (-6735) /* kUnsupportedErr */
#define ERROR_ENCODE (-6700)      /* kUnknownErr */
#define COMPLEXITY 5              /* of 10; the unit's Cortex-A9 has room, and voice at 16 kHz needs little */

static char problem[160];

const char *wcp_opus_problem(void) {
    return problem;
}

struct opus {
    OpusDecoder *decoder; /* one of the two */
    OpusEncoder *encoder;
    struct wcp_converter *converter;
    unsigned int channels;
    unsigned int packet_frames; /* the encoder's packet length, from jmcs's description */
    unsigned int limit;         /* most bytes in one encoded packet; 0 for no limit */
    int16_t pcm[MOST_FRAMES * 2];
    unsigned int frames; /* decoder: frames in pcm; encoder: frames waiting to be encoded */
    unsigned int used;   /* decoder: frames of pcm already handed out */
};

static int32_t dispose(void *handle) {
    struct opus *opus = handle;
    if (opus) {
        if (opus->decoder) opus_decoder_destroy(opus->decoder);
        if (opus->encoder) opus_encoder_destroy(opus->encoder);
        free(opus);
    }
    return 0;
}

static int32_t reset(void *handle) {
    struct opus *opus = handle;
    opus->frames = opus->used = 0;
    if (opus->decoder) opus_decoder_ctl(opus->decoder, OPUS_RESET_STATE);
    if (opus->encoder) opus_encoder_ctl(opus->encoder, OPUS_RESET_STATE);
    return 0;
}

static int32_t set_property(void *handle, uint32_t property, uint32_t size, const void *data) {
    struct opus *opus = handle;
    if (property == WCP_PROPERTY_PACKET_LIMIT && size == sizeof(uint32_t) && data) {
        opus->limit = *(const uint32_t *) data;
    }
    return 0; /* anything else is a setting Opus does not need */
}

/* Decodes the next packet into opus->pcm. Returns the input's status when it has nothing. */
static int32_t decode_next(struct opus *opus, wcp_input input, void *user) {
    uint32_t packets = 1;
    struct wcp_buffer_list data;
    struct wcp_packet *descriptions = NULL;
    memset(&data, 0, sizeof data);
    data.count = 1;
    int32_t status = input(opus->converter, &packets, &data, &descriptions, user);
    if (status != 0 || packets == 0 || !data.buffers[0].data || data.buffers[0].size == 0) {
        return status ? status : ERROR_PARAMETER;
    }
    const unsigned char *bytes = data.buffers[0].data;
    unsigned int size = data.buffers[0].size;
    if (descriptions && descriptions[0].size && descriptions[0].size <= size) {
        bytes += descriptions[0].start;
        size = descriptions[0].size;
    }
    int frames = opus_decode(opus->decoder, bytes, (opus_int32) size, opus->pcm, MOST_FRAMES, 0);
    if (frames <= 0) {
        /* A bad packet: let the decoder conceal it for one packet's length, or keep time with silence. */
        int length = opus_packet_get_nb_samples(bytes, (opus_int32) size, 16000);
        frames = opus_decode(opus->decoder, NULL, 0, opus->pcm, length > 0 ? length : 320, 0);
        if (frames <= 0) {
            frames = 320;
            memset(opus->pcm, 0, (size_t) frames * opus->channels * sizeof opus->pcm[0]);
        }
    }
    opus->frames = (unsigned int) frames;
    opus->used = 0;
    return 0;
}

static int32_t decode_fill(void *handle, wcp_input input, void *user, uint32_t *frames,
        struct wcp_buffer_list *output, struct wcp_packet *descriptions) {
    struct opus *opus = handle;
    (void) descriptions;
    if (!opus || !frames || !output || output->count < 1 || !output->buffers[0].data) return ERROR_PARAMETER;
    unsigned int frame_bytes = opus->channels * sizeof(int16_t);
    unsigned int wanted = *frames, room = output->buffers[0].size / frame_bytes;
    if (wanted > room) wanted = room;
    unsigned char *to = output->buffers[0].data;
    unsigned int done = 0;
    int32_t status = 0;
    while (done < wanted) {
        if (opus->used >= opus->frames) {
            status = decode_next(opus, input, user);
            if (status) break;
        }
        unsigned int take = opus->frames - opus->used;
        if (take > wanted - done) take = wanted - done;
        memcpy(to + done * frame_bytes, opus->pcm + opus->used * opus->channels, take * frame_bytes);
        opus->used += take;
        done += take;
    }
    *frames = done;
    output->buffers[0].size = done * frame_bytes;
    output->buffers[0].channels = opus->channels;
    return done ? 0 : status;
}

/*
 * jmcs asks for one packet at a time and its input hands over whatever microphone audio it holds, so frames are
 * gathered here until there is a whole packet. *packets comes back 0 until then, and jmcs asks again later.
 */
static int32_t encode_fill(void *handle, wcp_input input, void *user, uint32_t *packets,
        struct wcp_buffer_list *output, struct wcp_packet *descriptions) {
    struct opus *opus = handle;
    if (!opus || !packets || !output || output->count < 1 || !output->buffers[0].data) return ERROR_PARAMETER;
    unsigned int frame_bytes = opus->channels * sizeof(int16_t);
    int32_t status = 0;
    while (opus->frames < opus->packet_frames) {
        uint32_t want = opus->packet_frames - opus->frames;
        struct wcp_buffer_list data;
        struct wcp_packet *none = NULL;
        memset(&data, 0, sizeof data);
        data.count = 1;
        status = input(opus->converter, &want, &data, &none, user);
        if (status != 0 || want == 0 || !data.buffers[0].data || data.buffers[0].size < frame_bytes) break;
        unsigned int got = data.buffers[0].size / frame_bytes;
        if (got > opus->packet_frames - opus->frames) got = opus->packet_frames - opus->frames;
        memcpy(opus->pcm + opus->frames * opus->channels, data.buffers[0].data, got * frame_bytes);
        opus->frames += got;
    }
    if (opus->frames < opus->packet_frames) {
        *packets = 0;
        output->buffers[0].size = 0;
        return status;
    }
    opus_int32 room = (opus_int32) output->buffers[0].size;
    if (opus->limit && room > (opus_int32) opus->limit) room = (opus_int32) opus->limit;
    int size = opus_encode(opus->encoder, opus->pcm, (int) opus->packet_frames, output->buffers[0].data, room);
    opus->frames = 0;
    if (size < 0) {
        snprintf(problem, sizeof problem, "Opus encoding failed: %s", opus_strerror(size));
        *packets = 0;
        output->buffers[0].size = 0;
        return ERROR_ENCODE;
    }
    output->buffers[0].size = (uint32_t) size;
    output->buffers[0].channels = opus->channels;
    if (descriptions) {
        descriptions[0].start = 0;
        descriptions[0].variable_frames = 0;
        descriptions[0].size = (uint32_t) size;
    }
    *packets = 1;
    return 0;
}

static int opus_rate(uint32_t rate) {
    return rate == 8000 || rate == 12000 || rate == 16000 || rate == 24000 || rate == 48000;
}

/* 2.5, 5, 10, 20, 40 or 60 ms. */
static int opus_packet(uint32_t frames, uint32_t rate) {
    static const unsigned int per_400[] = { 1, 2, 4, 8, 16, 24 };
    for (unsigned int i = 0; i < sizeof per_400 / sizeof per_400[0]; i++) {
        if (frames * 400 == per_400[i] * rate) return 1;
    }
    return 0;
}

int32_t wcp_opus_new(const struct wcp_asbd *from, const struct wcp_asbd *to, struct wcp_converter **out) {
    if (!from || !to || !out) return WCP_OPUS_NOT_MINE;
    int decoding = from->format == WCP_FORMAT_OPUS && to->format == WCP_FORMAT_LPCM;
    int encoding = from->format == WCP_FORMAT_LPCM && to->format == WCP_FORMAT_OPUS;
    if (!decoding && !encoding) return WCP_OPUS_NOT_MINE;
    const struct wcp_asbd *pcm = decoding ? to : from, *coded = decoding ? from : to;
    if (pcm->bits != 16 || pcm->rate != coded->rate || pcm->channels != coded->channels || coded->channels < 1
            || coded->channels > 2 || !opus_rate(coded->rate)
            || (encoding && !opus_packet(coded->frames_per_packet, coded->rate))) {
        snprintf(problem, sizeof problem, "unsupported Opus %s: %u Hz %u ch %u frames, PCM %u Hz %u ch %u-bit",
                decoding ? "decoding" : "encoding", coded->rate, coded->channels, coded->frames_per_packet,
                pcm->rate, pcm->channels, pcm->bits);
        return ERROR_UNSUPPORTED;
    }
    struct opus *opus = calloc(1, sizeof *opus);
    struct wcp_converter *converter = calloc(1, sizeof *converter);
    if (!opus || !converter) {
        free(opus);
        free(converter);
        return ERROR_MEMORY;
    }
    opus->channels = coded->channels;
    opus->converter = converter;
    int error = OPUS_OK;
    if (decoding) {
        opus->decoder = opus_decoder_create((opus_int32) coded->rate, (int) coded->channels, &error);
    } else {
        opus->packet_frames = coded->frames_per_packet;
        opus->encoder = opus_encoder_create((opus_int32) coded->rate, (int) coded->channels,
                OPUS_APPLICATION_VOIP, &error);
        if (opus->encoder) {
            /* 32 kbit/s per channel for voice, as MHI2Q used for 16 kHz mono; more at 48 kHz. */
            opus_int32 bitrate = (coded->rate > 24000 ? 64000 : 32000) * (opus_int32) coded->channels;
            opus_encoder_ctl(opus->encoder, OPUS_SET_BITRATE(bitrate));
            opus_encoder_ctl(opus->encoder, OPUS_SET_COMPLEXITY(COMPLEXITY));
            opus_encoder_ctl(opus->encoder, OPUS_SET_SIGNAL(OPUS_SIGNAL_VOICE));
        }
    }
    if (error != OPUS_OK || (!opus->decoder && !opus->encoder)) {
        snprintf(problem, sizeof problem, "libopus refused %u Hz %u ch: %s", coded->rate, coded->channels,
                opus_strerror(error));
        dispose(opus);
        free(converter);
        return ERROR_UNSUPPORTED;
    }
    converter->handle = opus;
    converter->dispose = dispose;
    converter->reset = reset;
    converter->set_property = set_property;
    converter->fill = decoding ? decode_fill : encode_fill;
    *out = converter;
    return 0;
}
