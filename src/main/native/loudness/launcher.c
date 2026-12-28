#include <stdlib.h>
#include <unistd.h>

#define DIR "/data/local/crv-loudness"

int main(int argc, char **argv) {
    if (argc < 1) return 1;
    // Honda's mcreset matches the first string in /proc/<pid>/cmdline exactly.
    // Keep init's arguments and run the verified copy behind the bind mount.
    argv[0] = "/system/bin/jmcs";
    if (setenv("LD_PRELOAD", DIR "/libcrv_loudness.so", 1) != 0) return 1;
    execv(DIR "/jmcs", argv);
    return 1;
}
