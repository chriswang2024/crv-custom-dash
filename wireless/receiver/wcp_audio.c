/*
 * CarPlay sound over Wi-Fi. Wireless CarPlay needs compressed audio (Apple, WWDC 2016: "AAC-LC is used for media");
 * the car offers PCM only, so the iPhone never sends its sound to the car. This offers AAC-LC for media on stream type
 * 102 (main high audio, the buffered media stream) and supplies the AAC decoder jmcs looks for and does not have.
 *
 * Test 13 showed that is not enough: the iPhone took main audio but set up no stream and did not list the car as an
 * audio output. MHI2Q found that over Wi-Fi iOS accepts an audio type only if a compressed format is offered for it,
 * so calls, Siri, alerts and prompts (stream types 100 and 101) also get Opus at 16 kHz next to their PCM, decoded
 * and, for the microphone, encoded by the linked libopus.
 *
 * Test 14: with Opus offered, the iPhone set up AAC media on 102, and Honda's audio code refused it
 * (mc_AudioStreamPrepare: "Unhandled stream type [MainHighAudio]"); its prepare, start and stop know only main (100)
 * and alt (101). As MHI2Q did, the 102 stream is shown to Honda's code as main audio: its type field is rewritten
 * once set. The AirPlay plugin keeps its own record of the type, so it still treats the stream as 102.
 */
#include <android/log.h>
#include <string.h>

#include "wcp_aac.h"
#include "wcp_audio.h"
#include "wcp_opus.h"
#include "wcp_patch.h"

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "WCP", __VA_ARGS__)

#define MAIN_AUDIO 100
#define ALT_AUDIO 101
#define MAIN_HIGH_AUDIO 102
#define AAC_LC_44100_STEREO (1ull << 22) /* AirPlayAudioFormatToASBD: 'aac ', 1024 frames, 2 channels */
#define AAC_LC_48000_STEREO (1ull << 23)
#define OPUS_16000_MONO (1ull << 28)     /* 'opus', 320 frames (20 ms), 1 channel */
#define MEDIA_OUT_LATENCY_44100 12860   /* microseconds, as j_config.xml gives MainAudio/Media */
#define MEDIA_OUT_LATENCY_48000 11883

/* Offsets in the analysed jmcs, each checked against its first bytes before use. */
#define SERVER_COPY_PROPERTY 0xb495c /* _AirPlayHandleServerCopyProperty */
#define CONVERTER_NEW 0x2c01d0       /* AudioConverterNew, the wrapper that looks in libcarplay_proxy.so */
#define ADD_AUDIO_FORMAT 0x29c070    /* AirPlayInfoArrayAddAudioFormat */
#define ADD_AUDIO_LATENCY 0x29bf38   /* AirPlayInfoArrayAddAudioLatency */
#define STREAM_SET_PROPERTY 0xc045c  /* mc_AudioStreamSetProperty, Honda's audio code */
#define STREAM_CONTEXT_GETTER 0x210edc  /* what Honda's stream functions call first */
#define STREAM_CONTEXT 8            /* the stream's context pointer: Honda's code keeps its own state there */
#define STREAM_TYPE 0x48             /* where it stores the streamType property, in that context */
#define CF_EQUAL 0x2a3afe
#define MEDIA 0x2f64a8               /* constant CFString "media" */
#define AUDIO_FORMATS 0x2f6698       /* constant CFString "audioFormats" */
#define AUDIO_LATENCIES 0x2f66b0     /* constant CFString "audioLatencies" */

static struct {
    void *(*copy_property)(void *server, const void *property, const void *qualifier, int32_t *error);
    int32_t (*converter_new)(const struct wcp_asbd *from, const struct wcp_asbd *to, struct wcp_converter **out);
    int32_t (*add_format)(void **array, int type, const void *audio_type, uint64_t input, uint64_t output);
    int32_t (*add_latency)(void **array, int type, const void *audio_type, uint32_t rate, uint32_t sample_size,
            uint32_t channels, uint32_t input_latency, uint32_t output_latency);
    int32_t (*stream_set_property)(void *stream, const void *property, const void *value);
    int (*cf_equal)(const void *a, const void *b);
    const void *media, *audio_formats, *audio_latencies;
} jm;

/* The text of one of jmcs's constant CFStrings, or "?" for any other. */
static const char *cf_text(const void *string) {
    static const uint8_t header[] = { 0x56, 0x07, 0x01, 0x00, 0xff, 0xff, 0xff, 0x7f };
    return string && memcmp(string, header, sizeof header) == 0 ? (const char *) string + sizeof header : "?";
}

/* Every entry of the factory's list goes through here: Opus is added to main and alt audio, both ways. */
static int32_t on_add_format(void **array, int type, const void *audio_type, uint64_t input, uint64_t output) {
    uint64_t in = input, out = output;
    if (type == MAIN_AUDIO || type == ALT_AUDIO) {
        if (in) in |= OPUS_16000_MONO;
        if (out) out |= OPUS_16000_MONO;
    }
    int32_t result = jm.add_format(array, type, audio_type, in, out);
    LOG("audio format: type %d %.24s, in 0x%llx -> 0x%llx, out 0x%llx -> 0x%llx: result %d", type,
            cf_text(audio_type), (unsigned long long) input, (unsigned long long) in, (unsigned long long) output,
            (unsigned long long) out, (int) result);
    return result;
}

static int32_t on_stream_set_property(void *stream, const void *property, const void *value) {
    int32_t result = jm.stream_set_property(stream, property, value);
    /* Honda's functions all start with context = stream->context (jmcs 0x210edc: ldr r0, [r0, #8]). */
    char *context = stream ? *(char **) ((char *) stream + STREAM_CONTEXT) : NULL;
    if (context) {
        int32_t *type = (int32_t *) (context + STREAM_TYPE);
        if (*type == MAIN_HIGH_AUDIO) {
            *type = MAIN_AUDIO;
            LOG("audio stream %p: type 102 handed to Honda's audio code as main audio (100)", stream);
        }
    }
    return result;
}

static void *on_copy_property(void *server, const void *property, const void *qualifier, int32_t *error) {
    void *value = jm.copy_property(server, property, qualifier, error);
    if (!value || !property) return value;
    if (jm.cf_equal(property, jm.audio_formats)) {
        int32_t result = jm.add_format(&value, MAIN_HIGH_AUDIO, jm.media, 0,
                AAC_LC_44100_STEREO | AAC_LC_48000_STEREO);
        LOG("audio formats: offered AAC-LC media on stream type 102: result %d", (int) result);
    } else if (jm.cf_equal(property, jm.audio_latencies)) {
        int32_t a = jm.add_latency(&value, MAIN_HIGH_AUDIO, jm.media, 44100, 16, 2, 0, MEDIA_OUT_LATENCY_44100);
        int32_t b = jm.add_latency(&value, MAIN_HIGH_AUDIO, jm.media, 48000, 16, 2, 0, MEDIA_OUT_LATENCY_48000);
        LOG("audio latencies: added stream type 102 media: results %d %d", (int) a, (int) b);
    }
    return value;
}

static const char *format_name(uint32_t format, char *text) {
    for (int i = 0; i < 4; i++) {
        char c = (char) (format >> (24 - 8 * i));
        text[i] = c >= 32 && c < 127 ? c : '?';
    }
    text[4] = 0;
    return text;
}

static int32_t on_converter_new(const struct wcp_asbd *from, const struct wcp_asbd *to,
        struct wcp_converter **out) {
    char a[5], b[5];
    int32_t result = wcp_opus_new(from, to, out);
    if (result != WCP_OPUS_NOT_MINE) {
        int encoding = to->format == WCP_FORMAT_OPUS;
        if (result) {
            LOG("Opus %s: could not make one (%d): %s", encoding ? "encoder" : "decoder", (int) result,
                    wcp_opus_problem());
        } else {
            LOG("Opus %s ready: %u Hz, %u channels, %u frames a packet", encoding ? "encoder" : "decoder",
                    from->rate, from->channels, encoding ? to->frames_per_packet : from->frames_per_packet);
        }
        return result;
    }
    result = wcp_aac_new(from, to, out);
    if (result == WCP_AAC_NOT_MINE) {
        result = jm.converter_new(from, to, out);
        LOG("audio converter %s %u Hz %u ch -> %s %u Hz %u ch: left to jmcs, result %d",
                format_name(from->format, a), from->rate, from->channels, format_name(to->format, b), to->rate,
                to->channels, (int) result);
        return result;
    }
    if (result) {
        LOG("AAC decoder: could not make one (%d): %s", (int) result, wcp_aac_problem());
    } else {
        LOG("AAC decoder ready: %u Hz, %u channels", from->rate, from->channels);
    }
    return result;
}

struct expected {
    uint32_t offset;
    uint8_t bytes[8];
};

static const struct expected code[] = {
    { SERVER_COPY_PROPERTY, { 0x2d, 0xe9, 0xf0, 0x4f, 0x0f, 0x46, 0xdf, 0xf8 } },
    { CONVERTER_NEW, { 0xf7, 0xb5, 0x07, 0x46, 0x0e, 0x46, 0x01, 0x20 } },
    { ADD_AUDIO_FORMAT, { 0x2d, 0xe9, 0xf8, 0x4f, 0x04, 0x46, 0x00, 0x68 } },
    { ADD_AUDIO_LATENCY, { 0x2d, 0xe9, 0xf8, 0x4f, 0x04, 0x46, 0x0d, 0xf1 } },
    { CF_EQUAL, { 0x0d, 0xf0, 0xc9, 0xbe, 0x07, 0xb5, 0x02, 0xab } },
    { STREAM_SET_PROPERTY, { 0x2d, 0xe9, 0xf0, 0x4f, 0x8d, 0xb0, 0x0f, 0x46 } },
};

/* A constant CFString in jmcs: an 8-byte header, then the text. */
static int is_constant_string(uintptr_t at, const char *text) {
    static const uint8_t header[] = { 0x56, 0x07, 0x01, 0x00, 0xff, 0xff, 0xff, 0x7f };
    return memcmp((const void *) at, header, sizeof header) == 0
            && strcmp((const char *) (at + sizeof header), text) == 0;
}

int wcp_audio_start(uintptr_t base) {
    for (unsigned int i = 0; i < sizeof code / sizeof code[0]; i++) {
        if (memcmp((const void *) (base + code[i].offset), code[i].bytes, sizeof code[i].bytes) != 0) {
            LOG("audio: jmcs differs at +0x%x: no AAC", (unsigned int) code[i].offset);
            return 0;
        }
    }
    static const uint8_t context_getter[] = { 0x80, 0x68, 0x70, 0x47 }; /* ldr r0, [r0, #STREAM_CONTEXT]; bx lr */
    if (memcmp((const void *) (base + STREAM_CONTEXT_GETTER), context_getter, sizeof context_getter) != 0) {
        LOG("audio: jmcs differs at +0x%x: no AAC", (unsigned int) STREAM_CONTEXT_GETTER);
        return 0;
    }
    if (!is_constant_string(base + MEDIA, "media") || !is_constant_string(base + AUDIO_FORMATS, "audioFormats")
            || !is_constant_string(base + AUDIO_LATENCIES, "audioLatencies")) {
        LOG("audio: jmcs's property names are not where expected: no AAC");
        return 0;
    }
    *(void **) &jm.add_latency = (void *) (base + ADD_AUDIO_LATENCY + 1); /* Thumb */
    *(void **) &jm.cf_equal = (void *) (base + CF_EQUAL + 1);
    jm.media = (const void *) (base + MEDIA);
    jm.audio_formats = (const void *) (base + AUDIO_FORMATS);
    jm.audio_latencies = (const void *) (base + AUDIO_LATENCIES);

    /* The converters first, so that nothing is offered without them. push, mov, mov, movs: 8 bytes. */
    if (!wcp_patch((void *) (base + CONVERTER_NEW), 8, (void *) on_converter_new, (void **) &jm.converter_new)) {
        LOG("audio: could not patch AudioConverterNew: no AAC");
        return 0;
    }
    /* push.w, mov r4, r0, ldr r0, [r0]: 8 bytes. jm.add_format becomes the unpatched copy, used for 102 too. */
    if (!wcp_patch((void *) (base + ADD_AUDIO_FORMAT), 8, (void *) on_add_format, (void **) &jm.add_format)) {
        LOG("audio: could not patch the format list: no Opus, no AAC");
        return 0;
    }
    /* push.w, sub sp, mov r7, r1: 8 bytes. Before 102 is offered, so Honda's code never sees a 102 stream. */
    if (!wcp_patch((void *) (base + STREAM_SET_PROPERTY), 8, (void *) on_stream_set_property,
            (void **) &jm.stream_set_property)) {
        LOG("audio: could not patch the stream properties: AAC not offered");
        return 0;
    }
    /* push.w, mov, ldr.w from the literal pool: 10 bytes. */
    if (!wcp_patch((void *) (base + SERVER_COPY_PROPERTY), 10, (void *) on_copy_property,
            (void **) &jm.copy_property)) {
        LOG("audio: could not patch the property handler: AAC not offered");
        return 0;
    }
    return 1;
}
