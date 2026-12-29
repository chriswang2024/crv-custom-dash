#include <android/log.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#include "eq.h"
#include "wcp_patch.h"

#define RECEIVER "/data/local/crv-loudness/jmcs"
#define CONTROL "/data/data/com.crv.dash/files/loudness.control"
#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "CrvLoudness", __VA_ARGS__)

struct audio_format {
    uint32_t rate, id, flags, bytes_per_packet, frames_per_packet, bytes_per_frame, channels, bits, reserved;
};

typedef void (*output_callback)(uint32_t, uint64_t, void *, size_t, void *);

static int32_t (*start_original)(void *);
static output_callback output_original;
static atomic_uint media_config, target_gain;
static _Atomic(void *) active_context;
static atomic_flag processing = ATOMIC_FLAG_INIT;

static int read_number(const char *path, int fallback) {
    FILE *file = fopen(path, "r");
    if (!file) return fallback;
    int value;
    int parsed = fscanf(file, "%d", &value);
    fclose(file);
    return parsed == 1 ? value : fallback;
}

static void *watch_volume(void *unused) {
    (void) unused;
    int last_preset = -1, last_volume = -2;
    for (;;) {
        int preset = LOUDNESS_OFF, volume = -1;
        if (read_number("/sys/class/net/usb0/carrier", 0) == 1) {
            FILE *file = fopen(CONTROL, "r");
            if (file) {
                struct stat state;
                double age = fstat(fileno(file), &state) == 0 ? difftime(time(NULL), state.st_mtime) : 60;
                if (age < -2 || age > 5 || fscanf(file, "%d %d", &preset, &volume) != 2
                        || preset < LOUDNESS_LOW || preset > LOUDNESS_EXTRA_HIGH || volume < 0 || volume > 40) {
                    preset = LOUDNESS_OFF;
                    volume = -1;
                }
                fclose(file);
            }
        }

        if (preset != last_preset || volume != last_volume) {
            float gain = loudness_gain_db(volume, preset);
            atomic_store_explicit(&target_gain, (unsigned int) (gain * 100 + 0.5f), memory_order_relaxed);
            LOG("media volume=%d preset=%d bass=%.2f dB at 55 Hz", volume, preset, gain);
            last_preset = preset;
            last_volume = volume;
        }
        usleep(100000);
    }
    return NULL;
}

static void output_after_factory(uint32_t sample_time, uint64_t host_time, void *buffer,
        size_t bytes, void *context) {
    output_original(sample_time, host_time, buffer, bytes, context);
    if (!buffer || bytes == 0 || bytes % 4 || (uintptr_t) buffer % 2) return;
    if (context != atomic_load_explicit(&active_context, memory_order_acquire)) return;
    if (atomic_flag_test_and_set_explicit(&processing, memory_order_acquire)) return;
    static struct loudness_eq eq;
    static unsigned int last_media, last_gain = 10000;
    unsigned int config = atomic_load_explicit(&media_config, memory_order_relaxed);
    unsigned int gain = atomic_load_explicit(&target_gain, memory_order_relaxed);
    if (config != last_media) {
        loudness_init(&eq, (config & 1) ? 48000 : 44100);
        last_media = config;
        last_gain = 10000;
    }
    if (gain != last_gain) {
        loudness_target(&eq, gain / 100.0f);
        last_gain = gain;
    }
    loudness_process(&eq, buffer, bytes / 4);
    atomic_flag_clear_explicit(&processing, memory_order_release);
}

static int32_t start_media(void *stream) {
    char *state = stream ? *(char **) ((char *) stream + 8) : NULL;
    if (!state) return start_original(stream);

    // Honda's AudioStreamPrivate layout, checked against the factory binary and its debug data.
    const struct audio_format *format = (const struct audio_format *) (state + 0x20);
    const uint32_t type = *(const uint32_t *) (state + 0x48);
    const uint32_t audio = *(const uint32_t *) (state + 0x4c);
    const unsigned char input = *(const unsigned char *) (state + 0x1c);
    output_callback *callback = (output_callback *) (state + 0x14);
    if (type != 100 || audio != 2 || input || (format->rate != 44100 && format->rate != 48000)
            || format->id != 0x6c70636d || format->flags != 12 || format->bytes_per_frame != 4
            || format->channels != 2 || format->bits != 16
            || (*callback != output_original && *callback != output_after_factory)) {
        LOG("Factory stream unchanged: stream=%u audio=%u input=%u rate=%u channels=%u",
                type, audio, input, format->rate, format->channels);
        return start_original(stream);
    }

    void *context = *(void **) (state + 0x18);
    if (!context) return start_original(stream);
    unsigned int config = atomic_load_explicit(&media_config, memory_order_relaxed);
    atomic_store_explicit(&media_config, ((config & ~1u) + 2) | (format->rate == 48000), memory_order_relaxed);
    atomic_store_explicit(&active_context, context, memory_order_release);
    *callback = output_after_factory;
    LOG("Factory Media callback selected: %u Hz stereo PCM", format->rate);
    int32_t result = start_original(stream);
    if (result) {
        *callback = output_original;
        atomic_store_explicit(&active_context, NULL, memory_order_release);
        LOG("Factory stream start returned %d", result);
    }
    return result;
}

static uintptr_t receiver_base(void) {
    FILE *maps = fopen("/proc/self/maps", "r");
    if (!maps) return 0;
    char line[512];
    uintptr_t base = 0;
    while (fgets(line, sizeof line, maps)) {
        unsigned long start, offset;
        char mode[5];
        if (strstr(line, RECEIVER) && sscanf(line, "%lx-%*x %4s %lx", &start, mode, &offset) == 3
                && mode[2] == 'x' && offset == 0) {
            base = (uintptr_t) start;
            break;
        }
    }
    fclose(maps);
    return base;
}

__attribute__((constructor)) static void install(void) {
    uintptr_t base = receiver_base();
    if (!base) return;
    unsetenv("LD_PRELOAD");

    static const unsigned char start_bytes[] = {0x2d, 0xe9, 0xf0, 0x4f, 0xa7, 0xb0, 0x07, 0x46};
    static const unsigned char output_bytes[] = {0x2d, 0xe9, 0xf0, 0x43, 0x85, 0xb0, 0x04, 0x46};
    static const unsigned char context_bytes[] = {0x80, 0x68, 0x70, 0x47};
    void *start = (void *) (base + 0xbc688);
    void *output = (void *) (base + 0x29424e);
    if (memcmp(start, start_bytes, sizeof start_bytes) || memcmp(output, output_bytes, sizeof output_bytes)
            || memcmp((void *) (base + 0x210edc), context_bytes, sizeof context_bytes)) {
        LOG("Receiver code differs, using factory playback");
        return;
    }

    output_original = (output_callback) ((uintptr_t) output | 1);
    void *original;
    if (!wcp_patch(start, sizeof start_bytes, (void *) start_media, &original)) {
        LOG("Could not install the Media callback, using factory playback");
        return;
    }
    start_original = (int32_t (*)(void *)) original;
    pthread_t observer;
    if (pthread_create(&observer, NULL, watch_volume, NULL) == 0) {
        pthread_detach(observer);
        LOG("Wired CarPlay loudness ready");
    } else {
        LOG("Could not start the volume observer, using bypass");
    }
}
