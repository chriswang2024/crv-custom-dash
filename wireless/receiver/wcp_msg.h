/*
 * The iAP2 message contents wireless CarPlay needs. No Android or jmcs dependencies.
 * A parameter is [length u16][id u16][payload], big-endian, length including the 4-byte header.
 */
#ifndef WCP_MSG_H
#define WCP_MSG_H

#include <stddef.h>
#include <stdint.h>

struct wcp_config {
    char ssid[33];
    char passphrase[64];
    char interface[16];
    uint8_t security; /* 2 = WPA/WPA2 */
    uint8_t channel;
};

/* Where and how the iPhone should connect, for CarPlayStartSession. */
struct wcp_session {
    char addresses[2][46];
    int address_count;
    uint32_t port;
    char device_id[18];   /* as the receiver advertises it */
    char public_key[65];  /* the receiver's pairing key, hex */
    const char *source_version;
};

/* Reads the required SSID, passphrase and channel, with an optional AP interface (default wlan0). */
int wcp_config_parse(const char *text, struct wcp_config *config);

/*
 * Adds the wireless CarPlay transport component and its message IDs to the parameters of IdentificationInformation.
 * Returns the new length, or 0 to send the original unchanged (malformed, already wireless, or no room).
 */
size_t wcp_add_wireless(const uint8_t *in, size_t length, const char *name, uint8_t *out, size_t capacity);

/* The parameters of AccessoryWiFiConfigurationInformation (0x5703). Returns their length, or 0. */
size_t wcp_wifi_info(const struct wcp_config *config, uint8_t *out, size_t capacity);

/* The parameters of CarPlayStartSession (0x4301). Returns their length, or 0. */
size_t wcp_start_session(const struct wcp_config *config, const struct wcp_session *session, uint8_t *out,
        size_t capacity);

/* "id(length)" for each parameter, with the values of the two message ID lists, for the log. */
void wcp_describe(const uint8_t *in, size_t length, char *out, size_t capacity);

#endif
