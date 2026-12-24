/* Creates or removes Dashi's temporary AP interface without changing wlan0. */
#include <errno.h>
#include <linux/genetlink.h>
#include <linux/netlink.h>
#include <linux/nl80211.h>
#include <net/if.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/socket.h>
#include <unistd.h>

#define AP_INTERFACE "dashiap0"

struct request {
    struct nlmsghdr header;
    struct genlmsghdr generic;
    uint8_t attributes[128];
};

static void attribute(struct request *request, uint16_t type, const void *data, size_t length) {
    struct nlattr *attr = (void *)((uint8_t *)request + request->header.nlmsg_len);
    attr->nla_type = type;
    attr->nla_len = NLA_HDRLEN + length;
    memcpy((uint8_t *)attr + NLA_HDRLEN, data, length);
    request->header.nlmsg_len += NLA_ALIGN(attr->nla_len);
}

static int exchange(int fd, struct request *request, void *response, size_t capacity) {
    const struct sockaddr_nl kernel = { .nl_family = AF_NETLINK };
    if (sendto(fd, request, request->header.nlmsg_len, 0,
            (const struct sockaddr *)&kernel, sizeof kernel) < 0) return -errno;
    struct sockaddr_nl sender;
    socklen_t address_length = sizeof sender;
    ssize_t length = recvfrom(fd, response, capacity, 0, (struct sockaddr *)&sender, &address_length);
    if (length < 0) return -errno;
    const struct nlmsghdr *header = response;
    if (address_length != sizeof sender || sender.nl_pid != 0 ||
            !NLMSG_OK(header, (size_t)length) || header->nlmsg_seq != request->header.nlmsg_seq) return -EPROTO;
    if (header->nlmsg_type == NLMSG_ERROR) {
        if (header->nlmsg_len < NLMSG_LENGTH(sizeof(struct nlmsgerr))) return -EPROTO;
        const struct nlmsgerr *error = NLMSG_DATA(header);
        return error->error;
    }
    return header->nlmsg_len;
}

static int family_id(int fd) {
    const char family[] = "nl80211";
    struct request request = {
        .header = { .nlmsg_len = NLMSG_LENGTH(GENL_HDRLEN), .nlmsg_type = GENL_ID_CTRL,
                    .nlmsg_flags = NLM_F_REQUEST, .nlmsg_seq = 1 },
        .generic = { .cmd = CTRL_CMD_GETFAMILY, .version = 1 }
    };
    attribute(&request, CTRL_ATTR_FAMILY_NAME, family, sizeof family);
    struct nlmsghdr response[256];
    int length = exchange(fd, &request, response, sizeof response);
    if (length < 0) return length;
    if ((size_t)length < NLMSG_LENGTH(GENL_HDRLEN) || response->nlmsg_type != GENL_ID_CTRL) return -EPROTO;
    const uint8_t *position = (const uint8_t *)NLMSG_DATA(response) + GENL_HDRLEN;
    int remaining = length - NLMSG_LENGTH(GENL_HDRLEN);
    while (remaining >= NLA_HDRLEN) {
        const struct nlattr *attr = (const struct nlattr *)position;
        if (attr->nla_len < NLA_HDRLEN || NLA_ALIGN(attr->nla_len) > remaining) return -EPROTO;
        if (attr->nla_type == CTRL_ATTR_FAMILY_ID && attr->nla_len == NLA_HDRLEN + sizeof(uint16_t)) {
            uint16_t id;
            memcpy(&id, position + NLA_HDRLEN, sizeof id);
            return id;
        }
        position += NLA_ALIGN(attr->nla_len);
        remaining -= NLA_ALIGN(attr->nla_len);
    }
    return -ENOENT;
}

static int change_interface(int fd, int family, int add, uint32_t index) {
    struct request request = {
        .header = { .nlmsg_len = NLMSG_LENGTH(GENL_HDRLEN), .nlmsg_type = family,
                    .nlmsg_flags = NLM_F_REQUEST | NLM_F_ACK, .nlmsg_seq = 2 },
        .generic = { .cmd = add ? NL80211_CMD_NEW_INTERFACE : NL80211_CMD_DEL_INTERFACE }
    };
    attribute(&request, NL80211_ATTR_IFINDEX, &index, sizeof index);
    if (add) {
        const uint32_t type = NL80211_IFTYPE_AP;
        attribute(&request, NL80211_ATTR_IFNAME, AP_INTERFACE, sizeof AP_INTERFACE);
        attribute(&request, NL80211_ATTR_IFTYPE, &type, sizeof type);
    }
    struct nlmsghdr response[16];
    int result = exchange(fd, &request, response, sizeof response);
    if (result <= 0) return result;
    return add && response->nlmsg_type == family && if_nametoindex(AP_INTERFACE) ? 0 : -EPROTO;
}

int main(int argc, char **argv) {
    if (argc != 2 || (strcmp(argv[1], "add") && strcmp(argv[1], "remove"))) {
        fprintf(stderr, "Usage: wifi-ap add|remove\n");
        return 2;
    }
    int add = strcmp(argv[1], "add") == 0;
    uint32_t index = if_nametoindex(add ? "wlan0" : AP_INTERFACE);
    if (!index) {
        if (!add && (errno == ENODEV || errno == ENXIO)) return 0;
        perror("Wi-Fi interface");
        return 1;
    }
    int fd = socket(AF_NETLINK, SOCK_RAW, NETLINK_GENERIC);
    if (fd < 0) {
        perror("nl80211 socket");
        return 1;
    }
    const struct sockaddr_nl local = { .nl_family = AF_NETLINK };
    int result = bind(fd, (const struct sockaddr *)&local, sizeof local) < 0 ? -errno : family_id(fd);
    if (result > 0) result = change_interface(fd, result, add, index);
    close(fd);
    if (result < 0) {
        fprintf(stderr, "nl80211 %s: %s\n", argv[1], strerror(-result));
        return 1;
    }
    return 0;
}
