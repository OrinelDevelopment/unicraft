#pragma once
#include <stdint.h>
int32_t unicraft_native_version(void);
void unicraft_native_stop(void);
void unicraft_refresh(void);
char *unicraft_list(void);
int32_t unicraft_open(int32_t, uint32_t, int32_t, int32_t, int32_t);
void unicraft_close(int32_t);
int32_t unicraft_status(int32_t);
int64_t unicraft_frame_size(int32_t);
int32_t unicraft_copy_frame(int32_t, void *, int32_t, int32_t);
int32_t unicraft_input(int32_t, int32_t, double, double, int32_t);
