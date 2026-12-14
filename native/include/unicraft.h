#ifndef UNICRAFT_H
#define UNICRAFT_H

#include <stdint.h>


int32_t unicraft_native_version(void);
int32_t unicraft_native_init(void);
void unicraft_native_stop(void);
int64_t unicraft_frame_size(void);

int32_t unicraft_copy_frame(
    void *destination,
    int32_t width,
    int32_t height
);

#endif
