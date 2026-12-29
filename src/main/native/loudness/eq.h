#ifndef CRV_WIRED_EQ_H
#define CRV_WIRED_EQ_H

#include <math.h>
#include <stddef.h>
#include <stdint.h>

struct loudness_eq {
    double b0, a1, a2;
    double x1[2], x2[2], y1[2], y2[2];
    float wet, preamp, limiter, release;
    float target_wet, target_preamp, wet_step, preamp_step;
    unsigned int ramp_frames, remaining;
};

enum loudness_preset { LOUDNESS_OFF, LOUDNESS_LOW, LOUDNESS_MED, LOUDNESS_HIGH, LOUDNESS_EXTRA_HIGH };

static float loudness_gain_db(int volume, enum loudness_preset preset) {
    static const struct { int volume; float gain; } medium[] = {
        {1, 8.2f}, {3, 8.2f}, {5, 7.8f}, {7, 6.3f}, {8, 5.2f},
        {9, 4.0f}, {10, 3.1f}, {12, 1.5f}, {14, 0.6f}, {15, 0}
    };
    if (volume < 1 || volume >= 15 || preset < LOUDNESS_LOW || preset > LOUDNESS_EXTRA_HIGH) return 0;
    for (unsigned int i = 1; i < sizeof medium / sizeof medium[0]; i++) {
        if (volume > medium[i].volume) continue;
        float fraction = (float) (volume - medium[i - 1].volume)
                / (medium[i].volume - medium[i - 1].volume);
        float gain = medium[i - 1].gain + fraction * (medium[i].gain - medium[i - 1].gain);
        if (preset == LOUDNESS_LOW) return gain * 0.70f;
        if (preset == LOUDNESS_HIGH) return fminf(gain * 1.15f, 9.0f);
        if (preset == LOUDNESS_EXTRA_HIGH) return fminf(gain * 1.55f, 10.5f);
        return gain;
    }
    return 0;
}

static void loudness_init(struct loudness_eq *eq, unsigned int rate) {
    *eq = (struct loudness_eq) {0};
    double omega = 2 * 3.141592653589793 * 55 / rate;
    double alpha = sin(omega) / (2 * 1.35);
    eq->b0 = alpha / (1 + alpha);
    eq->a1 = -2 * cos(omega) / (1 + alpha);
    eq->a2 = (1 - alpha) / (1 + alpha);
    eq->preamp = eq->target_preamp = eq->limiter = 1;
    eq->ramp_frames = rate / 16;
    eq->release = 1 - expf(-1.0f / (0.065f * rate));
}

static void loudness_target(struct loudness_eq *eq, float gain_db) {
    float wet = powf(10.0f, gain_db / 20) - 1;
    float preamp = powf(10.0f, -0.30f * gain_db / 20);
    if (wet == eq->target_wet && preamp == eq->target_preamp) return;
    eq->target_wet = wet;
    eq->target_preamp = preamp;
    eq->remaining = eq->ramp_frames;
    eq->wet_step = (wet - eq->wet) / eq->remaining;
    eq->preamp_step = (preamp - eq->preamp) / eq->remaining;
}

static int16_t loudness_sample(float sample) {
    if (sample > 32767.0f) return 32767;
    if (sample < -32768.0f) return -32768;
    return (int16_t) (sample + (sample < 0 ? -0.5f : 0.5f));
}

static unsigned int loudness_process(struct loudness_eq *eq, int16_t *pcm, size_t frames) {
    if (!eq->remaining && eq->wet == 0 && eq->limiter == 1) return 0;
    unsigned int limited = 0;
    for (size_t f = 0; f < frames; f++) {
        if (eq->remaining) {
            eq->wet += eq->wet_step;
            eq->preamp += eq->preamp_step;
            if (--eq->remaining == 0) {
                eq->wet = eq->target_wet;
                eq->preamp = eq->target_preamp;
            }
        }

        float output[2];
        for (unsigned int c = 0; c < 2; c++) {
            double input = pcm[2 * f + c];
            double band = eq->b0 * (input - eq->x2[c]) - eq->a1 * eq->y1[c] - eq->a2 * eq->y2[c];
            eq->x2[c] = eq->x1[c];
            eq->x1[c] = input;
            eq->y2[c] = eq->y1[c];
            eq->y1[c] = fabs(band) < 1e-12 ? 0 : band;
            output[c] = (float) (input + eq->wet * band) * eq->preamp;
        }

        // Both channels share peak reduction so the stereo image stays in place.
        float peak = fmaxf(fabsf(output[0]), fabsf(output[1]));
        float cap = eq->wet > 0 && peak > 32767 ? 32767 / peak : 1;
        eq->limiter += eq->release * (1 - eq->limiter);
        if (eq->limiter > 0.99999f) eq->limiter = 1;
        if (cap < eq->limiter) {
            eq->limiter = cap;
            limited++;
        }
        pcm[2 * f] = loudness_sample(output[0] * eq->limiter);
        pcm[2 * f + 1] = loudness_sample(output[1] * eq->limiter);
    }
    return limited;
}

#endif
