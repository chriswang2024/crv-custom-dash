#include <assert.h>
#include <string.h>

#include "../../main/native/loudness/eq.h"

static void check_tone(unsigned int rate, int hz, float nominal, int amplitude, double expected_db) {
    struct loudness_eq eq;
    loudness_init(&eq, rate);
    loudness_target(&eq, nominal);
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

    const unsigned int rates[] = {44100, 48000};
    for (unsigned int i = 0; i < 2; i++) {
        struct loudness_eq eq;
        loudness_init(&eq, rates[i]);
        const int16_t original[] = {INT16_MIN, INT16_MAX, -311, 20202};
        int16_t buffer[4];
        memcpy(buffer, original, sizeof buffer);
        loudness_process(&eq, buffer, 2);
        assert(memcmp(buffer, original, sizeof buffer) == 0);

        loudness_target(&eq, loudness_gain_db(5, LOUDNESS_EXTRA_HIGH));
        int16_t silence[512] = {0};
        for (int block = 0; block < 20; block++) loudness_process(&eq, silence, 256);
        assert(eq.wet > 0);
        loudness_target(&eq, loudness_gain_db(5, LOUDNESS_OFF));
        for (int block = 0; block < 20; block++) loudness_process(&eq, silence, 256);
        loudness_process(&eq, buffer, 2);
        assert(memcmp(buffer, original, sizeof buffer) == 0);

        // Match the 55 Hz audition at Honda volume 10.
        float med = loudness_gain_db(10, LOUDNESS_MED);
        check_tone(rates[i], 50, med, 3277, 2.03);
        check_tone(rates[i], 60, med, 3277, 2.05);
        check_tone(rates[i], 80, med, 3277, 0.84);
        check_tone(rates[i], 55, loudness_gain_db(5, LOUDNESS_EXTRA_HIGH), 32767, 0);
    }
}
