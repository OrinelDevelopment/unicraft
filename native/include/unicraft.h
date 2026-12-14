#pragma once
#include <stdint.h>
int32_t unicraft_native_version(void);
void unicraft_native_stop(void);
void unicraft_refresh(void);
char *unicraft_list(void);
int32_t unicraft_open(int32_t slot, int32_t kind, uint32_t id, int32_t pid, int32_t limit, int32_t fps);
void unicraft_close(int32_t slot);
int32_t unicraft_status(int32_t slot);
int32_t unicraft_stop_reason(int32_t slot);
void unicraft_tune(int32_t slot, int32_t limit, int32_t fps);
void unicraft_bounds(int32_t slot, double *out);
int64_t unicraft_frame_size(int32_t slot);
int32_t unicraft_copy_frame(int32_t slot, void *buffer, int32_t width, int32_t height);
int32_t unicraft_input(int32_t slot, int32_t kind, double x, double y, int32_t key);
int32_t unicraft_manage(int32_t slot, int32_t op, double width, double height, int32_t edges);
int32_t unicraft_open_shared(int32_t slot, const char *path, int32_t fps);
char *unicraft_choose_file(const char *title);
char *unicraft_choose_directory(const char *title);
int32_t unicraft_icon(int32_t pid, const char *symbol, int32_t size, void *out);
