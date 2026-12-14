#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "unicraft.h"

#define BRIDGE(name) Java_com_orinel_unicraft_client_NativeBridge_##name
#define RECEIVER JNIEnv *env, jobject self

JNIEXPORT jint JNICALL BRIDGE(getVersion)(RECEIVER) { return unicraft_native_version(); }
JNIEXPORT void JNICALL BRIDGE(stop)(RECEIVER) { unicraft_native_stop(); }
JNIEXPORT void JNICALL BRIDGE(refresh)(RECEIVER) { unicraft_refresh(); }
JNIEXPORT jbyteArray JNICALL BRIDGE(listSources)(RECEIVER) {
    char *json = unicraft_list();
    if (!json) return NULL;
    jsize n = (jsize)strlen(json);
    jbyteArray data = (*env)->NewByteArray(env, n);
    if (data) (*env)->SetByteArrayRegion(env, data, 0, n, (const jbyte *)json);
    free(json);
    return data;
}
JNIEXPORT jint JNICALL BRIDGE(open)(RECEIVER, jint slot, jint kind, jint id, jint pid, jint limit, jint fps) {
    return unicraft_open(slot, kind, (uint32_t)id, pid, limit, fps);
}
JNIEXPORT jint JNICALL BRIDGE(stopReason)(RECEIVER, jint slot) { return unicraft_stop_reason(slot); }
JNIEXPORT void JNICALL BRIDGE(tune)(RECEIVER, jint slot, jint limit, jint fps) { unicraft_tune(slot, limit, fps); }
JNIEXPORT jdoubleArray JNICALL BRIDGE(bounds)(RECEIVER, jint slot) {
    double out[4] = {0, 0, 0, 0};
    unicraft_bounds(slot, out);
    jdoubleArray data = (*env)->NewDoubleArray(env, 4);
    if (data) (*env)->SetDoubleArrayRegion(env, data, 0, 4, out);
    return data;
}
JNIEXPORT jint JNICALL BRIDGE(manage)(RECEIVER, jint slot, jint op, jdouble w, jdouble h, jint edges) {
    return unicraft_manage(slot, op, w, h, edges);
}
JNIEXPORT void JNICALL BRIDGE(close)(RECEIVER, jint slot) { unicraft_close(slot); }
JNIEXPORT jint JNICALL BRIDGE(status)(RECEIVER, jint slot) { return unicraft_status(slot); }
JNIEXPORT jlong JNICALL BRIDGE(frameSize)(RECEIVER, jint slot) { return unicraft_frame_size(slot); }
JNIEXPORT jint JNICALL BRIDGE(copyFrame)(RECEIVER, jint slot, jobject buffer, jint w, jint h) {
    if (!buffer || w <= 0 || h <= 0) return -2;
    void *ptr = (*env)->GetDirectBufferAddress(env, buffer);
    jlong capacity = (*env)->GetDirectBufferCapacity(env, buffer);
    if (!ptr || capacity / 4 / w < h) return -2;
    return unicraft_copy_frame(slot, ptr, w, h);
}
JNIEXPORT jint JNICALL BRIDGE(input)(RECEIVER, jint slot, jint kind, jdouble x, jdouble y, jint key) {
    return unicraft_input(slot, kind, x, y, key);
}
JNIEXPORT jint JNICALL BRIDGE(openShared)(RECEIVER, jint slot, jstring path, jint fps) {
    if (!path) return 0;
    const char *chars = (*env)->GetStringUTFChars(env, path, NULL);
    if (!chars) return 0;
    jint result = unicraft_open_shared(slot, chars, fps);
    (*env)->ReleaseStringUTFChars(env, path, chars);
    return result;
}
JNIEXPORT jstring JNICALL BRIDGE(chooseFile)(RECEIVER, jstring title) {
    const char *chars = title ? (*env)->GetStringUTFChars(env, title, NULL) : NULL;
    char *path = unicraft_choose_file(chars);
    if (chars) (*env)->ReleaseStringUTFChars(env, title, chars);
    if (!path) return NULL;
    jstring result = (*env)->NewStringUTF(env, path);
    free(path);
    return result;
}
JNIEXPORT jstring JNICALL BRIDGE(chooseDirectory)(RECEIVER, jstring title) {
    const char *chars = title ? (*env)->GetStringUTFChars(env, title, NULL) : NULL;
    char *path = unicraft_choose_directory(chars);
    if (chars) (*env)->ReleaseStringUTFChars(env, title, chars);
    if (!path) return NULL;
    jstring result = (*env)->NewStringUTF(env, path);
    free(path);
    return result;
}
JNIEXPORT jint JNICALL BRIDGE(icon)(RECEIVER, jint pid, jstring symbol, jint size, jobject buffer) {
    if (!buffer || size <= 0) return 0;
    void *ptr = (*env)->GetDirectBufferAddress(env, buffer);
    jlong capacity = (*env)->GetDirectBufferCapacity(env, buffer);
    if (!ptr || capacity < (jlong)size * size * 4) return 0;
    const char *chars = symbol ? (*env)->GetStringUTFChars(env, symbol, NULL) : NULL;
    jint result = unicraft_icon(pid, chars, size, ptr);
    if (chars) (*env)->ReleaseStringUTFChars(env, symbol, chars);
    return result;
}
