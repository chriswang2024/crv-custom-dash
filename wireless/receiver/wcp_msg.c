#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "wcp_msg.h"

/* IdentificationInformation parameter IDs. */
#define MESSAGES_SENT 6
#define MESSAGES_RECEIVED 7
#define TRANSPORT_FIRST 14 /* serial, USB device, USB host and Bluetooth transport components: 14..17 */
#define TRANSPORT_LAST 17
#define WIRELESS_CARPLAY_TRANSPORT 24

static const uint16_t wireless_sent[] = { 0x5703, 0x4301 };
static const uint16_t wireless_received[] = { 0x5702, 0x4300, 0x4E0D, 0x4E0E };

static unsigned int get16(const uint8_t *p) {
    return (unsigned int) p[0] << 8 | p[1];
}

static void put16(uint8_t *p, unsigned int value) {
    p[0] = (uint8_t) (value >> 8);
    p[1] = (uint8_t) value;
}

/* Length of the parameter at `at`, or 0 if it does not fit. */
static size_t parameter(const uint8_t *in, size_t length, size_t at) {
    if (length - at < 4) return 0;
    size_t size = get16(in + at);
    return size >= 4 && size <= length - at ? size : 0;
}

static size_t append(uint8_t *out, size_t capacity, size_t used, unsigned int id, const void *value, size_t size) {
    if (used == 0 && capacity == 0) return 0;
    if (used == (size_t) -1 || size + 4 > 0xffff || used + size + 4 > capacity) return (size_t) -1;
    put16(out + used, (unsigned int) size + 4);
    put16(out + used + 2, id);
    if (size) memcpy(out + used + 4, value, size);
    return used + size + 4;
}

int wcp_config_parse(const char *text, struct wcp_config *config) {
    memset(config, 0, sizeof *config);
    strcpy(config->interface, "wlan0");
    config->security = 2;
    int channel = 0;
    while (*text) {
        size_t line = strcspn(text, "\r\n");
        if (line > 5 && strncmp(text, "ssid=", 5) == 0 && line - 5 < sizeof config->ssid) {
            memcpy(config->ssid, text + 5, line - 5);
        } else if (line > 11 && strncmp(text, "passphrase=", 11) == 0 && line - 11 < sizeof config->passphrase) {
            memcpy(config->passphrase, text + 11, line - 11);
        } else if (line > 8 && strncmp(text, "channel=", 8) == 0) {
            channel = atoi(text + 8);
        } else if (line >= 10 && strncmp(text, "interface=", 10) == 0) {
            size_t length = line - 10;
            if (!length || length >= sizeof config->interface) return 0;
            memcpy(config->interface, text + 10, length);
            config->interface[length] = '\0';
        }
        text += line;
        text += strspn(text, "\r\n");
    }
    if (channel < 1 || channel > 196) return 0;
    config->channel = (uint8_t) channel;
    return config->ssid[0] && strlen(config->passphrase) >= 8;
}

size_t wcp_add_wireless(const uint8_t *in, size_t length, const char *name, uint8_t *out, size_t capacity) {
    unsigned int highest_transport = 0;
    int lists = 0;
    for (size_t at = 0; at < length;) {
        size_t size = parameter(in, length, at);
        if (!size) return 0;
        unsigned int id = get16(in + at + 2);
        if (id == WIRELESS_CARPLAY_TRANSPORT) return 0;
        if (id == MESSAGES_SENT || id == MESSAGES_RECEIVED) {
            if ((size - 4) % 2) return 0;
            lists |= id == MESSAGES_SENT ? 1 : 2;
        }
        if (id >= TRANSPORT_FIRST && id <= TRANSPORT_LAST) {
            const uint8_t *group = in + at + 4;
            size_t inside = size - 4;
            for (size_t sub = 0; sub < inside;) {
                size_t sub_size = parameter(group, inside, sub);
                if (!sub_size) break;
                if (get16(group + sub + 2) == 0 && sub_size == 6 && get16(group + sub + 4) > highest_transport) {
                    highest_transport = get16(group + sub + 4);
                }
                sub += sub_size;
            }
        }
        at += size;
    }
    if (lists != 3) return 0;

    size_t used = 0;
    for (size_t at = 0; at < length;) {
        size_t size = parameter(in, length, at);
        unsigned int id = get16(in + at + 2);
        if (used + size > capacity) return 0;
        memcpy(out + used, in + at, size);
        size_t grown = size;
        if (id == MESSAGES_SENT || id == MESSAGES_RECEIVED) {
            const uint16_t *more = id == MESSAGES_SENT ? wireless_sent : wireless_received;
            size_t count = id == MESSAGES_SENT ? sizeof wireless_sent / 2 : sizeof wireless_received / 2;
            for (size_t i = 0; i < count; i++) {
                size_t j = 4;
                while (j < size && get16(in + at + j) != more[i]) j += 2;
                if (j < size) continue; /* already listed */
                if (used + grown + 2 > capacity) return 0;
                put16(out + used + grown, more[i]);
                grown += 2;
            }
            put16(out + used, (unsigned int) grown);
        }
        used += grown;
        at += size;
    }

    uint8_t group[128], transport[2];
    put16(transport, highest_transport + 1);
    size_t inside = append(group, sizeof group, 0, 0, transport, 2);
    inside = append(group, sizeof group, inside, 1, name, strlen(name) + 1);
    if (inside == (size_t) -1) return 0;
    inside = append(group, sizeof group, inside, 2, NULL, 0); /* supports iAP2 */
    inside = append(group, sizeof group, inside, 4, NULL, 0); /* supports CarPlay */
    used = append(out, capacity, used, WIRELESS_CARPLAY_TRANSPORT, group, inside);
    return used == (size_t) -1 ? 0 : used;
}

size_t wcp_wifi_info(const struct wcp_config *config, uint8_t *out, size_t capacity) {
    size_t used = append(out, capacity, 0, 1, config->ssid, strlen(config->ssid) + 1);
    if (used != (size_t) -1) used = append(out, capacity, used, 2, config->passphrase, strlen(config->passphrase) + 1);
    if (used != (size_t) -1) used = append(out, capacity, used, 3, &config->security, 1);
    if (used != (size_t) -1) used = append(out, capacity, used, 4, &config->channel, 1);
    return used == (size_t) -1 ? 0 : used;
}

static size_t append_text(uint8_t *out, size_t capacity, size_t used, unsigned int id, const char *text) {
    return append(out, capacity, used, id, text, strlen(text) + 1);
}

size_t wcp_start_session(const struct wcp_config *config, const struct wcp_session *session, uint8_t *out,
        size_t capacity) {
    uint8_t wireless[384];
    size_t inside = append_text(wireless, sizeof wireless, 0, 0, config->ssid);
    inside = append_text(wireless, sizeof wireless, inside, 1, config->passphrase);
    inside = append(wireless, sizeof wireless, inside, 2, &config->channel, 1);
    for (int i = 0; i < session->address_count; i++) {
        inside = append_text(wireless, sizeof wireless, inside, 3, session->addresses[i]);
    }
    inside = append(wireless, sizeof wireless, inside, 4, &config->security, 1);
    if (inside == (size_t) -1) return 0;

    uint8_t port[4];
    put16(port, session->port >> 16);
    put16(port + 2, session->port);
    size_t used = append(out, capacity, 0, 1, wireless, inside);
    used = append(out, capacity, used, 2, port, sizeof port);
    used = append_text(out, capacity, used, 3, session->device_id);
    used = append_text(out, capacity, used, 4, session->public_key);
    used = append_text(out, capacity, used, 5, session->source_version);
    return used == (size_t) -1 ? 0 : used;
}

void wcp_describe(const uint8_t *in, size_t length, char *out, size_t capacity) {
    size_t used = 0;
    if (!capacity) return;
    out[0] = 0;
    for (size_t at = 0; at < length && used + 16 < capacity;) {
        size_t size = parameter(in, length, at);
        if (!size) {
            snprintf(out + used, capacity - used, " malformed");
            return;
        }
        unsigned int id = get16(in + at + 2);
        used += snprintf(out + used, capacity - used, " %u(%u)", id, (unsigned int) size - 4);
        if (id == MESSAGES_SENT || id == MESSAGES_RECEIVED) {
            for (size_t j = 4; j + 1 < size && used + 6 < capacity; j += 2) {
                used += snprintf(out + used, capacity - used, "%c%04x", j == 4 ? '=' : ',', get16(in + at + j));
            }
        }
        at += size;
    }
}
