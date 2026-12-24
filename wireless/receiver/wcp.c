/*
 * Loaded into jmcs with LD_PRELOAD. On iAP2 links over Bluetooth only, it tells the iPhone the car supports wireless
 * CarPlay and answers its request for the Wi-Fi details. Links over USB (wired CarPlay) are passed through.
 */
#include <android/log.h>
#include <arpa/inet.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

#include "wcp.h"
#include "wcp_audio.h"
#include "wcp_patch.h"

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "WCP", __VA_ARGS__)
#define TRANSPORT_USB 1
#define TRANSPORT_BLUETOOTH 2 /* IAP_TR_BT */
#define LARGEST 16384
#define NETWORK_ADDRESS "192.168.43.1" /* assigned to the CarPlay access point by wireless.sh */
#define AIRPLAY_PORT 7000
#define RECEIVER_VERSION "320.17"

struct wcp_jmcs wcp_jmcs;
struct wcp_config wcp_config;

_Static_assert(offsetof(struct wcp_mbuf, length) == 0x0c, "mbuf length");
_Static_assert(offsetof(struct wcp_mbuf, flags) == 0x18, "mbuf flags");
_Static_assert(offsetof(struct wcp_mbuf, total) == 0x1c, "mbuf total");

static int mbuf_length(const struct wcp_mbuf *m) {
    if (m->flags & 0x100) return m->total;
    int length = 0;
    for (; m; m = m->next) length += m->length;
    return length;
}

static void log_long(const char *what, const char *text) {
    size_t length = strlen(text);
    for (size_t at = 0; at < length || at == 0; at += 900) {
        LOG("%s:%.900s", what, text + at);
        if (!length) break;
    }
}

static void log_parameters(const char *what, void *mbuf, int offset) {
    int length = mbuf_length(mbuf) - offset;
    if (length < 0 || length > LARGEST) return;
    uint8_t *bytes = malloc(length + 1);
    char text[2048];
    if (!bytes) return;
    wcp_jmcs.copydata(mbuf, offset, length, bytes);
    wcp_describe(bytes, length, text, sizeof text);
    log_long(what, text);
    free(bytes);
}

/* A new message body holding `length` bytes, or NULL. */
static void *message(const uint8_t *bytes, size_t length) {
    void *m = wcp_jmcs.control_allocm();
    if (m && wcp_jmcs.copyback(m, 0, (int) length, bytes) != 0) {
        wcp_jmcs.freem(m, "wcp", __LINE__);
        m = NULL;
    }
    return m;
}

static void *with_wireless(void *mbuf) {
    int length = mbuf_length(mbuf);
    if (length <= 0 || length > LARGEST) return mbuf;
    uint8_t *bytes = malloc(length), *changed = malloc(LARGEST + 256);
    if (bytes && changed) {
        wcp_jmcs.copydata(mbuf, 0, length, bytes);
        size_t size = wcp_add_wireless(bytes, length, wcp_config.ssid, changed, LARGEST + 256);
        void *replacement = size ? message(changed, size) : NULL;
        if (replacement) {
            wcp_jmcs.freem(mbuf, "wcp", __LINE__);
            mbuf = replacement;
            LOG("identification: added wireless CarPlay (%d -> %u bytes)", length, (unsigned int) size);
        } else {
            LOG("identification: left unchanged");
        }
    }
    free(bytes);
    free(changed);
    return mbuf;
}

int wcp_on_send(void *core, uint16_t id, void *mbuf) {
    if (mbuf && wcp_jmcs.get_tr_type(core) == TRANSPORT_BLUETOOTH) {
        LOG("send 0x%04x", id);
        if (id == 0x1D01) {
            log_parameters("factory identification", mbuf, 0);
            mbuf = with_wireless(mbuf);
            log_parameters("sent identification", mbuf, 0);
        }
    }
    return wcp_jmcs.send_control(core, id, mbuf);
}

static void send_wifi_info(void *core) {
    uint8_t bytes[256];
    size_t length = wcp_wifi_info(&wcp_config, bytes, sizeof bytes);
    void *m = length ? message(bytes, length) : NULL;
    if (!m) {
        LOG("Wi-Fi details: could not build the reply");
        return;
    }
    int result = wcp_jmcs.send_control(core, 0x5703, m);
    LOG("Wi-Fi details sent (0x5703, channel %u): result %d", wcp_config.channel, result);
}

static void log_bytes(const char *what, void *mbuf, int offset) {
    int length = mbuf_length(mbuf) - offset;
    uint8_t bytes[200];
    char text[sizeof bytes * 2 + 1] = "";
    if (length > (int) sizeof bytes) length = sizeof bytes;
    if (length <= 0) return;
    wcp_jmcs.copydata(mbuf, offset, length, bytes);
    for (int i = 0; i < length; i++) sprintf(text + 2 * i, "%02x", bytes[i]);
    log_long(what, text);
}

/* The interface's IPv6 link-local address, if it has one. */
static int link_local(const char *interface, char *out, size_t capacity) {
    FILE *file = fopen("/proc/net/if_inet6", "r");
    char hex[33], name[32];
    unsigned int index, prefix, scope, flags;
    int found = 0;
    if (!file) return 0;
    while (!found && fscanf(file, "%32s %x %x %x %x %31s", hex, &index, &prefix, &scope, &flags, name) == 6) {
        uint8_t address[16];
        if (scope != 0x20 || strcmp(name, interface) != 0) continue;
        for (int i = 0; i < 16; i++) {
            unsigned int byte = 0;
            sscanf(hex + 2 * i, "%2x", &byte);
            address[i] = (uint8_t) byte;
        }
        found = inet_ntop(AF_INET6, address, out, capacity) != NULL;
    }
    fclose(file);
    return found;
}

/* The device ID and pairing key are asked of the receiver, so they match what it says about itself. */
static void send_start_session(void *core) {
    struct wcp_session session;
    uint8_t mac[6] = { 0 }, key[32], bytes[768];
    int32_t error = 0;
    char *identifier = NULL;
    memset(&session, 0, sizeof session);
    session.port = AIRPLAY_PORT;
    session.source_version = RECEIVER_VERSION;
    wcp_jmcs.primary_mac(mac, &error);
    wcp_jmcs.address_text(mac, sizeof mac, session.device_id);
    error = wcp_jmcs.pairing_identity(&identifier, key);
    free(identifier);
    if (error) {
        LOG("start session: no pairing identity (%d)", (int) error);
        return;
    }
    for (int i = 0; i < 32; i++) sprintf(session.public_key + 2 * i, "%02x", key[i]);
    strcpy(session.addresses[0], NETWORK_ADDRESS);
    session.address_count = 1;
    if (link_local(wcp_config.interface, session.addresses[1], sizeof session.addresses[1])) session.address_count = 2;

    size_t length = wcp_start_session(&wcp_config, &session, bytes, sizeof bytes);
    void *m = length ? message(bytes, length) : NULL;
    if (!m) {
        LOG("start session: could not build the message");
        return;
    }
    int result = wcp_jmcs.send_control(core, 0x4301, m);
    LOG("start session sent (0x4301, device %s, %s%s%s, port %u): result %d", session.device_id,
            session.addresses[0], session.address_count > 1 ? " and " : "",
            session.address_count > 1 ? session.addresses[1] : "", (unsigned int) session.port, result);
}

/* The whole message, header included: 40 40, length, ID. */
void wcp_on_received(void *core, void *mbuf) {
    if (mbuf && wcp_jmcs.get_tr_type(core) == TRANSPORT_BLUETOOTH && mbuf_length(mbuf) >= 6) {
        uint8_t header[6];
        wcp_jmcs.copydata(mbuf, 0, sizeof header, header);
        if (header[0] == 0x40 && header[1] == 0x40) {
            unsigned int id = (unsigned int) header[4] << 8 | header[5];
            LOG("received 0x%04x (%d bytes)", id, mbuf_length(mbuf));
            /* The IDs added to the identification: jmcs does not know them, so they stop here. */
            if (id == 0x5702) {
                wcp_jmcs.freem(mbuf, "wcp", __LINE__);
                send_wifi_info(core);
                return;
            }
            if (id == 0x4300) {
                log_bytes("CarPlay availability", mbuf, 6);
                wcp_jmcs.freem(mbuf, "wcp", __LINE__);
                send_start_session(core);
                return;
            }
            if (id == 0x4E0D || id == 0x4E0E) {
                if (id == 0x4E0D) log_bytes("wireless CarPlay update", mbuf, 6);
                log_parameters("parameters", mbuf, 6);
                wcp_jmcs.freem(mbuf, "wcp", __LINE__);
                return;
            }
            if (id == 0x1D03) log_parameters("iPhone rejected the identification, parameters", mbuf, 6);
        }
    }
    wcp_jmcs.rcvd_control(core, mbuf);
}

/*
 * Asks the helper app to tell the car's CarPlay service that a phone is being authenticated, as happens when one is
 * plugged in, and waits for its answer so that this is done before the car hears of the device. 1 if it was.
 */
int wcp_announce(void) {
    struct sockaddr_un address;
    char answer = 0;
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) return 0;
    memset(&address, 0, sizeof address);
    address.sun_family = AF_UNIX;
    memcpy(address.sun_path + 1, WCP_HELPER_SOCKET, strlen(WCP_HELPER_SOCKET)); /* abstract namespace */
    socklen_t length = offsetof(struct sockaddr_un, sun_path) + 1 + strlen(WCP_HELPER_SOCKET);
    struct pollfd ready = { fd, POLLIN, 0 };
    if (connect(fd, (struct sockaddr *) &address, length) == 0 && send(fd, "a", 1, MSG_NOSIGNAL) == 1
            && poll(&ready, 1, 3000) == 1 && recv(fd, &answer, 1, 0) != 1) {
        answer = 0;
    }
    close(fd);
    return answer == 1;
}

/* The receiver sets up a CarPlay screen and audio only for a link it counts as CarPlay, which out of the box means USB. */
int wcp_on_is_carplay(void *device) {
    int carplay = wcp_jmcs.is_carplay(device);
    if (!carplay && device) {
        const int32_t *link = wcp_jmcs.creator_ctx(device);
        if (link && link[4] == TRANSPORT_BLUETOOTH) {
            LOG("iPhone on Bluetooth: counted as CarPlay");
            LOG(wcp_announce() ? "helper answered: the car expects a CarPlay phone" : "no answer from the helper");
            carplay = 1;
        }
    }
    return carplay;
}

/* Honda's apps ignore a CarPlay device that says it is on Bluetooth, so it is reported as the USB one they expect. */
int wcp_on_tr_info(void *context, int32_t *info) {
    int result = wcp_jmcs.tr_info(context, info);
    if (result == 0 && info && info[4] == TRANSPORT_BLUETOOTH) {
        info[4] = TRANSPORT_USB;
        LOG("iPhone on Bluetooth: reported to the car's apps as USB");
    }
    return result;
}

#ifndef WCP_TEST

struct expected {
    const char *name;
    uint32_t offset;
    uint8_t bytes[8];
};

/* In the order of the pointers in struct wcp_jmcs. */
#include "wcp_offsets.h"

/* The load address of the program this library is inside: its first mapping from the given path. */
static uintptr_t program_base(const char *path) {
    char line[512];
    uintptr_t base = 0;
    FILE *maps = fopen("/proc/self/maps", "r");
    if (!maps) return 0;
    while (fgets(line, sizeof line, maps)) {
        if (strstr(line, path)) {
            base = (uintptr_t) strtoul(line, NULL, 16);
            break;
        }
    }
    fclose(maps);
    return base;
}

static int read_config(void) {
    char text[512];
    FILE *file = fopen("/data/local/crv-wcp/wcp.conf", "r");
    if (!file) return 0;
    size_t length = fread(text, 1, sizeof text - 1, file);
    fclose(file);
    text[length] = 0;
    return wcp_config_parse(text, &wcp_config);
}

/*
 * The steering wheel's skip and back reach the iPhone as an iAP2 playback remote. jmcs offers one over Bluetooth only
 * if its HID_PB_REMOTE_OVER_BT setting is on, and the car ships with it off. This drops the branch that reads it.
 */
static void offer_playback_remote(uintptr_t base) {
    /* In acc_id_start: bne; ldr r3, [sp, #44]; cmp r3, #0; beq (not offered). */
    static const uint8_t around[] = { 0x3b, 0xd1, 0x0b, 0x9b, 0x00, 0x2b, 0x38, 0xd0 };
    const void *at = (const void *) (base + 0x183c9c);
    if (memcmp(at, around, sizeof around) != 0 || !wcp_poke((void *) (base + 0x183ca2), 0xd038, 0xbf00 /* nop */)) {
        LOG("could not add the playback remote: skip and back will not work");
    }
}

__attribute__((constructor)) static void start(void) {
    char path[256];
    ssize_t length = readlink("/proc/self/exe", path, sizeof path - 1);
    if (length < 0) return;
    path[length] = 0;

    /* Programs that jmcs starts must not load this too. */
    unsetenv("LD_PRELOAD");

    uintptr_t base = program_base(path);
    const char *name = strrchr(path, '/');
    if (!base || !name || strcmp(name, "/jmcs") != 0) return;

    void **pointers = (void **) &wcp_jmcs;
    unsigned int total = sizeof expected / sizeof expected[0];
    _Static_assert(sizeof expected / sizeof expected[0] == sizeof wcp_jmcs / sizeof(void *), "one per pointer");
    for (unsigned int i = 0; i < total; i++) {
        const void *at = (const void *) (base + expected[i].offset);
        if (memcmp(at, expected[i].bytes, sizeof expected[i].bytes) != 0) {
            LOG("%s is not at +0x%x: changing nothing", expected[i].name, expected[i].offset);
            return;
        }
        pointers[i] = (void *) (base + expected[i].offset + 1); /* Thumb */
    }
    if (!read_config()) {
        LOG("no usable wcp.conf: changing nothing");
        return;
    }

    void *receive = (void *) (base + expected[0].offset), *send = (void *) (base + expected[1].offset);
    /* Whole instructions at the start of each: 10 bytes of the first, 8 of the second. */
    if (!wcp_patch(receive, 10, (void *) wcp_on_received, (void **) &wcp_jmcs.rcvd_control)) {
        LOG("could not patch: changing nothing");
        return;
    }
    if (!wcp_patch(send, 8, (void *) wcp_on_send, (void **) &wcp_jmcs.send_control)) {
        LOG("could not patch the send function; only receiving is redirected");
        return;
    }
    /* push.w, mov, 16-bit literal load. */
    void *is_carplay = (void *) ((uintptr_t) wcp_jmcs.is_carplay & ~1u);
    if (!wcp_patch(is_carplay, 8, (void *) wcp_on_is_carplay, (void **) &wcp_jmcs.is_carplay)) {
        LOG("could not patch the CarPlay check; no screen will appear");
        return;
    }
    void *tr_info = (void *) ((uintptr_t) wcp_jmcs.tr_info & ~1u); /* the same first instructions */
    if (!wcp_patch(tr_info, 8, (void *) wcp_on_tr_info, (void **) &wcp_jmcs.tr_info)) {
        LOG("could not patch the transport report; the car's apps will ignore the iPhone");
        return;
    }
    offer_playback_remote(base);
    LOG(wcp_audio_start(base) ? "audio: AAC-LC media and Opus voice offered, converters in place"
                              : "audio: left as it was");
    LOG("wireless CarPlay additions active for network %s", wcp_config.ssid);
}

#endif
