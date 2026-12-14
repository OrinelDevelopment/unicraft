#include <jni.h>
#include "unicraft.h"

JNIEXPORT jint JNICALL
Java_com_orinel_unicraft_client_NativeBridge_initialize(
    JNIEnv *env, jobject self
    ){
        return unicraft_native_init();
        }

    JNIEXPORT jint JNICALL
    Java_com_orinel_unicraft_client_NativeBridge_getVersion(
        JNIEnv *env, jobject self
        ) {
            return unicraft_native_version();
            }

JNIEXPORT jint JNICALL
Java_com_orinel_unicraft_client_NativeBridge_copyFrame(
    JNIEnv *env,
    jobject self,
    jobject buffer,
    jint width,
    jint height
) {
    if (!buffer || width <= 0 || height <= 0)
        return -2;

    void *ptr = (*env)->GetDirectBufferAddress(
        env, buffer
    );

    jlong capacity = (*env)->GetDirectBufferCapacity(
        env, buffer
    );

    if (!ptr || capacity / 4 / width < height)
        return -2;

    return unicraft_copy_frame(
        ptr, width, height
    );
}

JNIEXPORT jlong JNICALL
Java_com_orinel_unicraft_client_NativeBridge_frameSize(JNIEnv *env, jobject self) {
    return unicraft_frame_size();
}

JNIEXPORT void JNICALL
Java_com_orinel_unicraft_client_NativeBridge_stop(JNIEnv *env, jobject self) {
    unicraft_native_stop();
}
