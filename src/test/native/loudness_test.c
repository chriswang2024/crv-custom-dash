#include <assert.h>
#include <string.h>

#include "../../main/native/loudness/eq.h"

static const int flat[EQ_BANDS] = {0};

static void check_tone(unsigned int rate, int hz, float nominal, const int steps[EQ_BANDS],
        int amplitude, double expected_db) {
    struct loudness_eq eq;
    loudness_init(&eq, rate);
    loudness_target(&eq, nominal, steps, eq_peak_db(steps));
    double dry = 0, wet = 0;
    unsigned int limited = 0;
    for (unsigned int start = 0; start < 2 * rate; start += 100) {
        int16_t pcm[200];
        for (unsigned int i = 0; i < 100; i++) {
            long sample = lround(amplitude * sin(2 * 3.141592653589793 * hz * (start + i) / rate));
            pcm[2 * i] = pcm[2 * i + 1] = (int16_t) sample;
            if (start >= rate) dry += (double) sample * sample;
        }
        limited += loudness_process(&eq, pcm, 100);
        if (start >= rate) {
            for (unsigned int i = 0; i < 100; i++) {
                assert(pcm[2 * i] == pcm[2 * i + 1]);
                wet += (double) pcm[2 * i] * pcm[2 * i];
            }
        }
    }
    if (amplitude == 32767) {
        assert(limited > 0 && eq.limiter < 1);
    } else {
        assert(limited == 0);
        assert(fabs(10 * log10(wet / dry) - expected_db) < 0.02);
    }
}

/** Once the new level has faded in, a loud tone at the top of the curve must not need the limiter. */
static void check_full_scale(unsigned int rate, int hz, const int steps[EQ_BANDS]) {
    struct loudness_eq eq;
    loudness_init(&eq, rate);
    loudness_target(&eq, 0, steps, eq_peak_db(steps));
    for (unsigned int i = 0; i < 2 * rate; i++) {
        int16_t sample = (int16_t) lround(32000 * sin(2 * 3.141592653589793 * hz * i / rate));
        int16_t pcm[2] = {sample, sample};
        unsigned int limited = loudness_process(&eq, pcm, 1);
        assert(i < rate / 4 || limited == 0);
    }
}

int main(void) {
    const int volumes[] = {1, 3, 5, 7, 8, 9, 10, 12, 14};
    const float medium[] = {8.2f, 8.2f, 7.8f, 6.3f, 5.2f, 4.0f, 3.1f, 1.5f, 0.6f};
    for (unsigned int i = 0; i < sizeof volumes / sizeof volumes[0]; i++) {
        assert(fabsf(loudness_gain_db(volumes[i], LOUDNESS_MED) - medium[i]) < 0.0001f);
    }
    for (int volume = 1; volume < 15; volume++) {
        float low = loudness_gain_db(volume, LOUDNESS_LOW);
        float med = loudness_gain_db(volume, LOUDNESS_MED);
        float high = loudness_gain_db(volume, LOUDNESS_HIGH);
        float extra = loudness_gain_db(volume, LOUDNESS_EXTRA_HIGH);
        assert(low > 0 && low < med && med < high && high <= 9);
        assert(extra > high && extra <= 10.5f);
        assert(loudness_gain_db(volume, LOUDNESS_OFF) == 0);
        assert(loudness_gain_db(volume + 1, LOUDNESS_MED) <= med);
        assert(loudness_gain_db(volume + 1, LOUDNESS_EXTRA_HIGH) <= extra);
    }
    assert(fabsf(loudness_gain_db(10, LOUDNESS_EXTRA_HIGH) - 4.805f) < 0.0001f);
    for (int preset = LOUDNESS_LOW; preset <= LOUDNESS_EXTRA_HIGH; preset++) {
        assert(loudness_gain_db(-1, preset) == 0);
        assert(loudness_gain_db(0, preset) == 0);
        for (int volume = 15; volume <= 40; volume++) assert(loudness_gain_db(volume, preset) == 0);
    }

    const int one_boost[EQ_BANDS] = {0, 0, 12};
    const int only_cuts[EQ_BANDS] = {-12, -3, 0, -1};
    const int most[EQ_BANDS] = {12, 12, 12, 12, 12, 12, 12, 12};
    assert(eq_peak_db(flat) == 0 && eq_peak_db(only_cuts) == 0);
    assert(fabsf(eq_peak_db(one_boost) - 6) < 0.02f);
    assert(fabsf(eq_peak_db(most) - 11.52f) < 0.02f); // must fit the 11 bits in receiver.c

    const unsigned int rates[] = {44100, 48000};
    for (unsigned int i = 0; i < 2; i++) {
        struct loudness_eq eq;
        loudness_init(&eq, rates[i]);
        const int16_t original[] = {INT16_MIN, INT16_MAX, -311, 20202};
        int16_t buffer[4];
        memcpy(buffer, original, sizeof buffer);
        loudness_process(&eq, buffer, 2);
        assert(memcmp(buffer, original, sizeof buffer) == 0);

        loudness_target(&eq, loudness_gain_db(5, LOUDNESS_EXTRA_HIGH), flat, 0);
        int16_t silence[512] = {0};
        for (int block = 0; block < 20; block++) loudness_process(&eq, silence, 256);
        assert(eq.bass.wet > 0);
        loudness_target(&eq, loudness_gain_db(5, LOUDNESS_OFF), flat, 0);
        for (int block = 0; block < 20; block++) loudness_process(&eq, silence, 256);
        loudness_process(&eq, buffer, 2);
        assert(memcmp(buffer, original, sizeof buffer) == 0);

        // Match the 55 Hz audition at Honda volume 10.
        float med = loudness_gain_db(10, LOUDNESS_MED);
        check_tone(rates[i], 50, med, flat, 3277, 2.03);
        check_tone(rates[i], 60, med, flat, 3277, 2.05);
        check_tone(rates[i], 80, med, flat, 3277, 0.84);
        check_tone(rates[i], 55, loudness_gain_db(5, LOUDNESS_EXTRA_HIGH), flat, 32767, 0);

        const int small_cut[EQ_BANDS] = {0, 0, -1};
        const int deep_cut[EQ_BANDS] = {0, 0, -12};
        const int boost[EQ_BANDS] = {0, 0, 12};
        check_tone(rates[i], 100, 0, small_cut, 3277, -0.5);
        check_tone(rates[i], 100, 0, deep_cut, 3277, -6.0);
        check_tone(rates[i], 63, 0, deep_cut, 3277, -0.55);
        check_tone(rates[i], 1000, 0, deep_cut, 3277, 0);
        check_tone(rates[i], 100, 0, boost, 3277, 0);
        check_tone(rates[i], 1000, 0, boost, 3277, -5.98);
        check_tone(rates[i], 100, med, deep_cut, 3277, -5.91);

        // Neighboring boosts add up. At the top of the combined curve, a full-scale tone must still fit.
        const int stacked[EQ_BANDS] = {12, 12, 12, 12};
        const int all[EQ_BANDS] = {12, 12, 12, 12, 12, 12, 12, 12};
        check_tone(rates[i], 64, 0, stacked, 3277, 0);
        check_tone(rates[i], 158, 0, all, 3277, 0);
        check_full_scale(rates[i], 64, stacked);
        check_full_scale(rates[i], 158, all);

        loudness_target(&eq, 0, deep_cut, 0);
        memset(silence, 0, sizeof silence);
        for (int block = 0; block < 20; block++) loudness_process(&eq, silence, 256);
        int16_t stereo[512] = {10000, 0};
        loudness_process(&eq, stereo, 256);
        for (unsigned int frame = 0; frame < 256; frame++) assert(stereo[2 * frame + 1] == 0);
        loudness_target(&eq, 0, flat, 0);
        for (int block = 0; block < 20; block++) loudness_process(&eq, silence, 256);
        loudness_process(&eq, buffer, 2);
        assert(memcmp(buffer, original, sizeof buffer) == 0);
    }
}
