#include <assert.h>
#include <string.h>

#include "../../main/native/loudness/eq.h"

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
        assert(low > 0 && low < med && med < high && high <= 9);
        assert(loudness_gain_db(volume, LOUDNESS_OFF) == 0);
        assert(loudness_gain_db(volume + 1, LOUDNESS_MED) <= med);
    }
    for (int pose = LOUDNESS_LOW; pose <= LOUDNESS_HIGH; pose++) {
        assert(loudness_gain_db(-1, pose) == 0);
        assert(loudness_gain_db(0, pose) == 0);
        for (int volume = 15; volume <= 40; volume++) assert(loudness_gain_db(volume, pose) == 0);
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

        loudness_target(&eq, loudness_gain_db(5, LOUDNESS_HIGH));
        int16_t silence[512] = {0};
        for (int block = 0; block < 20; block++) loudness_process(&eq, silence, 256);
        assert(eq.wet > 0);
        loudness_target(&eq, loudness_gain_db(5, LOUDNESS_OFF));
        for (int block = 0; block < 20; block++) loudness_process(&eq, silence, 256);
        loudness_process(&eq, buffer, 2);
        assert(memcmp(buffer, original, sizeof buffer) == 0);
    }
}
