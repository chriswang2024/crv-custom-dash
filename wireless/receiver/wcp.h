/* The part of the library that sits between jmcs and the message code. Separate so the test can drive it. */
#ifndef WCP_H
#define WCP_H

#include <stddef.h>
#include <stdint.h>

#include "wcp_msg.h"

/* The jmcs functions used, with the signatures from its debug data. */
struct wcp_jmcs {
    void (*rcvd_control)(void *core, void *mbuf);
    int (*send_control)(void *core, uint16_t id, void *mbuf); /* takes the mbuf */
    int (*get_tr_type)(void *core);
    void *(*control_allocm)(void);
    void (*copydata)(void *mbuf, int offset, int length, void *to);
    int (*copyback)(void *mbuf, int offset, int length, const void *from);
    void (*freem)(void *mbuf, const char *file, int line);
    uint64_t (*primary_mac)(uint8_t *mac, int32_t *error);
    char *(*address_text)(const void *address, size_t size, char *text);
    int32_t (*pairing_identity)(char **identifier, uint8_t *public_key);
    int (*is_carplay)(void *device);    /* patched: yes only for a USB link */
    void *(*creator_ctx)(void *device); /* the iAP2 link a device belongs to; its transport is the fifth int */
    int (*tr_info)(void *context, int32_t *info); /* patched: fills in a device's transport, the fifth int */
};

/* The start of an mbuf, as far as its length needs. */
struct wcp_mbuf {
    struct wcp_mbuf *next;
    void *unused[2];
    int32_t length;       /* +0x0c */
    uint32_t unused2[2];
    uint16_t flags;       /* +0x18; 0x100: the total length follows */
    uint16_t unused3;
    int32_t total;        /* +0x1c */
};

extern struct wcp_jmcs wcp_jmcs;
extern struct wcp_config wcp_config;

void wcp_on_received(void *core, void *mbuf);
int wcp_on_send(void *core, uint16_t id, void *mbuf);
int wcp_on_is_carplay(void *device);
int wcp_on_tr_info(void *context, int32_t *info);

#ifndef WCP_HELPER_SOCKET
#define WCP_HELPER_SOCKET "com.crv.wcp" /* the helper app's; the same name is in AuthStart.java */
#endif
int wcp_announce(void);

#endif
