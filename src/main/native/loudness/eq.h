#ifndef CRV_WIRED_EQ_H
#define CRV_WIRED_EQ_H

#include <math.h>
#include <stddef.h>
#include <stdint.h>

enum { EQ_BANDS = 8, EQ_MAX_STEPS = 12 };

// Match the control order in CardSettings. Use narrower bands around door resonances.
static const struct { unsigned int hz; double q; } eq_layout[EQ_BANDS] = {
    {40, 2.4}, {63, 2.4}, {100, 2.4}, {160, 2.4}, {315, 1.0}, {1000, 1.0}, {3000, 1.0}, {8000, 1.0}
};

struct eq_band {
    double b0, a1, a2;
    double x1[2], x2[2], y1[2], y2[2];
    float wet, target, step;
};

struct loudness_eq {
    struct eq_band bass, bands[EQ_BANDS];
    float preamp, limiter, release;
    float target_preamp, preamp_step;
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

static void band_init(struct eq_band *band, unsigned int rate, unsigned int hz, double q) {
    double omega = 2 * 3.141592653589793 * hz / rate;
    double alpha = sin(omega) / (2 * q);
    *band = (struct eq_band) {
        .b0 = alpha / (1 + alpha),
        .a1 = -2 * cos(omega) / (1 + alpha),
        .a2 = (1 - alpha) / (1 + alpha)
    };
}

static void loudness_init(struct loudness_eq *eq, unsigned int rate) {
    *eq = (struct loudness_eq) {0};
    band_init(&eq->bass, rate, 55, 1.35);
    for (unsigned int i = 0; i < EQ_BANDS; i++) {
        band_init(&eq->bands[i], rate, eq_layout[i].hz, eq_layout[i].q);
    }
    eq->preamp = eq->target_preamp = eq->limiter = 1;
    eq->ramp_frames = rate / 16;
    eq->release = 1 - expf(-1.0f / (0.065f * rate));
}

static void band_target(struct eq_band *band, float db, unsigned int frames) {
    if (band->wet == 0 && band->target == 0 && db != 0) {
        // Inactive bands skip processing. Start with a clean delay line when re-enabled.
        band->x1[0] = band->x1[1] = band->x2[0] = band->x2[1] = 0;
        band->y1[0] = band->y1[1] = band->y2[0] = band->y2[1] = 0;
    }
    band->target = powf(10.0f, db / 20) - 1;
    band->step = (band->target - band->wet) / frames;
}

/**
 * The highest point of the combined EQ curve in dB, or 0 for a curve that only cuts. Neighboring boosts
 * overlap and add up, so this can be more than the largest band. Too slow for the audio callback.
 */
static float eq_peak_db(const int steps[EQ_BANDS]) {
    const double radians = 2 * 3.141592653589793 / 48000;
    double peak = 1;
    // 24 points an octave from 20 Hz to 20 kHz.
    for (unsigned int point = 0; point < 240; point++) {
        double omega = radians * 20 * pow(2, point / 24.0);
        double power = 1;
        for (unsigned int i = 0; i < EQ_BANDS; i++) {
            if (steps[i] == 0) continue;
            // |1 + wet * bandpass|^2 for the filter in band_init, whose bandpass is 1 / (1 - j * offset).
            double center = radians * eq_layout[i].hz;
            double offset = (cos(omega) - cos(center)) * 2 * eq_layout[i].q / (sin(center) * sin(omega));
            double gain = pow(10, steps[i] * 0.5 / 20);
            power *= (gain * gain + offset * offset) / (1 + offset * offset);
        }
        if (power > peak) peak = power;
    }
    return (float) (10 * log10(peak));
}

/** eq_peak is eq_peak_db() for these steps, worked out ahead of time. */
static void loudness_target(struct loudness_eq *eq, float gain_db, const int steps[EQ_BANDS], float eq_peak) {
    band_target(&eq->bass, gain_db, eq->ramp_frames);
    for (unsigned int i = 0; i < EQ_BANDS; i++) {
        band_target(&eq->bands[i], steps[i] * 0.5f, eq->ramp_frames);
    }
    float headroom = 0.30f * gain_db + eq_peak;
    eq->target_preamp = powf(10.0f, -headroom / 20);
    eq->remaining = eq->ramp_frames;
    eq->preamp_step = (eq->target_preamp - eq->preamp) / eq->remaining;
}

static double band_sample(struct eq_band *band, double input, unsigned int channel) {
    double filtered = band->b0 * (input - band->x2[channel])
            - band->a1 * band->y1[channel] - band->a2 * band->y2[channel];
    band->x2[channel] = band->x1[channel];
    band->x1[channel] = input;
    band->y2[channel] = band->y1[channel];
    band->y1[channel] = fabs(filtered) < 1e-12 ? 0 : filtered;
    return input + band->wet * filtered;
}

static int16_t loudness_sample(float sample) {
    if (sample > 32767.0f) return 32767;
    if (sample < -32768.0f) return -32768;
    return (int16_t) (sample + (sample < 0 ? -0.5f : 0.5f));
}

static unsigned int loudness_process(struct loudness_eq *eq, int16_t *pcm, size_t frames) {
    struct eq_band *active[EQ_BANDS + 1];
    unsigned int count = 0;
    if (eq->bass.wet != 0 || eq->bass.target != 0) active[count++] = &eq->bass;
    for (unsigned int i = 0; i < EQ_BANDS; i++) {
        struct eq_band *band = &eq->bands[i];
        if (band->wet != 0 || band->target != 0) active[count++] = band;
    }
    if (count == 0 && !eq->remaining && eq->limiter == 1) return 0;
    unsigned int limited = 0;
    for (size_t f = 0; f < frames; f++) {
        if (eq->remaining) {
            eq->preamp += eq->preamp_step;
            eq->remaining--;
            for (unsigned int i = 0; i < count; i++) {
                struct eq_band *band = active[i];
                band->wet = eq->remaining ? band->wet + band->step : band->target;
            }
            if (!eq->remaining) eq->preamp = eq->target_preamp;
        }

        float output[2];
        for (unsigned int c = 0; c < 2; c++) {
            double sample = pcm[2 * f + c];
            for (unsigned int i = 0; i < count; i++) sample = band_sample(active[i], sample, c);
            output[c] = (float) sample * eq->preamp;
        }

        // Both channels share peak reduction so the stereo image stays in place.
        float peak = fmaxf(fabsf(output[0]), fabsf(output[1]));
        float cap = count > 0 && peak > 32767 ? 32767 / peak : 1;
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
